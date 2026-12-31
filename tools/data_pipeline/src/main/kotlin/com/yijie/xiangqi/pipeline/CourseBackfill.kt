package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.training.explain.StepNoteSource
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDateTime

/**
 * Cycle 3C 三层可复现课程全量回灌管线（零 Pikafish 重算、零 Schema 变更）：
 * 1. 解析 `docs/courses/huangdanqing_48_lessons/C03..C47.md` + `C02_*.md`；
 * 2. 100.00% 校验并回灌至 `content/huangdanqing-moves/C03.json..C47.json`（655 变例、11,178 步，0 失配，0 裸 Markdown）；
 * 3. 复用 `SeedContent` 全量核验走法与 FEN 连续性，在单事务中增量原子更新 `core-data/src/main/assets/xiangqi_knowledge.db`
 *    中的 `lines(kind='course')`、`course_vars`、`course_lessons(id='C02')` 与 `meta.built_at`；
 * 4. 校验所有非课程表 100% 零改动，执行 `ANALYZE` + `VACUUM` + `KnowledgeGate.verify()`（0 非法着）后原子覆写正式库。
 */
object CourseBackfill {

    @OptIn(ExperimentalSerializationApi::class)
    private val prettyJson = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }
    private val rawJson = Json { ignoreUnknownKeys = true }

    private val MD_LESSON_PREFIX = Regex("""^(C\d+(?:\.\d+)?)_.*\.md$""")
    private val VAR_SECTION_SPLIT = Regex("""(?=^###\s+[^\n]*HDQ-)""", RegexOption.MULTILINE)
    private val VAR_ID_REGEX = Regex("""HDQ-C[\d.]+-\d+""")
    private val HEADING_GIST_REGEX = Regex("""HDQ-C[\d.]+-\d+`?\s*[—\-–：:]\s*(.+)$""")
    private val NATURE_REGEX = Regex("""\*\*性质\*\*[：:]\s*(.+?)\s*$""", RegexOption.MULTILINE)
    private val QUOTE_REGEX = Regex("""\*\*精校版黄老师[^\n]*原话[^\n]*\n((?:\s*>.*\n?)+)""")
    private val SEPARATOR_ROW = Regex("""^\|\s*:?---""")
    private val PLY_NUM = Regex("""^(\d+)""")
    private val BACKTICK_MOVE = Regex("""`([^`]+)`""")
    private val FALLBACK_CN_MOVE = Regex("""([车马炮相象仕士帅将兵卒前后中一二三四五六七八九1-9进平退]+)""")
    private val CANONICAL_NATURE_PREFIX = listOf("✅", "⚔️", "⚖️", "🧭", "⚠️", "❌")

    data class ParsedStepRow(
        val ply: Int,
        val chinese: String,
        val source: StepNoteSource,
        val detail: String,
        val summary: String,
    )

    data class ParsedVariation(
        val varId: String,
        val quote: String,
        val explanation: String,
        val directSteps: Map<Int, ParsedStepRow>,
    )

    data class BackfillSummary(
        val lessonsUpdated: Int,
        val variationsUpdated: Int,
        val movesUpdated: Int,
        val c02NotesLength: Int,
        val builtAt: String,
        val gateChecked: Int,
    )

    fun run(repoRoot: File): BackfillSummary {
        val docsDir = File(repoRoot, "docs/courses/huangdanqing_48_lessons")
        val contentDir = File(repoRoot, "content")
        val movesDir = File(contentDir, "huangdanqing-moves")
        val dbFile = File(repoRoot, "core-data/src/main/assets/xiangqi_knowledge.db")
        require(docsDir.isDirectory) { "课程验收稿目录不存在: ${docsDir.absolutePath}" }
        require(movesDir.isDirectory) { "课程走法 JSON 目录不存在: ${movesDir.absolutePath}" }
        require(dbFile.isFile) { "知识库文件不存在: ${dbFile.absolutePath}" }

        // Step 1: 解析 C03..C47 验收稿并精确回灌至 47 份 JSON
        val mdByCourseId = docsDir.listFiles()
            .orEmpty()
            .mapNotNull { f -> MD_LESSON_PREFIX.matchEntire(f.name)?.let { it.groupValues[1] to f } }
            .toMap()

        val indexObj = rawJson.parseToJsonElement(File(movesDir, "index.json").readText()).jsonObject
        val courseEntries = indexObj["courses"]!!.jsonArray
        require(courseEntries.size == 47) { "index.json 课程数量应为 47，实际 ${courseEntries.size}" }

        var totalVars = 0
        var totalMoves = 0
        for (entry in courseEntries) {
            val co = entry.jsonObject
            val courseId = co["course_id"].str() ?: error("index.json 缺少 course_id")
            val jsonFileName = co["file"].str() ?: error("index.json 缺少 file ($courseId)")
            val mdFile = mdByCourseId[courseId] ?: error("缺少验收稿 Markdown: $courseId")
            val jsonFile = File(movesDir, jsonFileName)
            require(jsonFile.isFile) { "缺少走法 JSON: ${jsonFile.absolutePath}" }

            val (varsCount, movesCount) = backfillLessonJson(courseId, mdFile, jsonFile)
            totalVars += varsCount
            totalMoves += movesCount
        }
        require(totalVars == 655) { "回灌变例总数必须为 655，实际 $totalVars" }
        require(totalMoves == 11_178) { "回灌总步数必须为 11178，实际 $totalMoves" }

        // Step 1b: 提取 C02（0 变例纯导论课）三大原则导读讲义
        val c02Md = mdByCourseId["C02"] ?: error("缺少 C02 验收稿")
        val c02Notes = buildC02Notes(c02Md.readText())
        require(c02Notes.isNotBlank()) { "C02 讲义提取为空" }
        require('|' !in c02Notes && '`' !in c02Notes) { "C02 讲义不得包含管道表格或反引号" }

        // Step 2: 复用 SeedContent 复核全量 47 份 JSON 合法性与 FEN 连续性，然后原子增量更新知识库
        val stats = Stats()
        val seed = SeedContent(contentDir, stats)
        val seedLines = seed.lines()
        require(seed.courseVars.size == 655) { "SeedContent 加载课程变化数应为 655，实际 ${seed.courseVars.size}" }
        for (cv in seed.courseVars) {
            val line = seedLines[cv.seedIndex]
            require(line.comments.size == line.moves.size) { "${cv.id} comments 与 moves 长度不一致" }
            require(line.comments.all { !it.isNullOrBlank() }) { "${cv.id} 存在空白逐着评论" }
            require(!cv.quote.isNullOrBlank()) { "${cv.id} 缺少 source_quote" }
            require(!cv.explanation.isNullOrBlank()) { "${cv.id} 缺少 source_explanation" }
        }

        val builtAt = LocalDateTime.now().toString()
        val gateChecked = updateKnowledgeDbAtomically(dbFile, seed, seedLines, c02Notes, builtAt)
        return BackfillSummary(
            lessonsUpdated = courseEntries.size + 1,
            variationsUpdated = totalVars,
            movesUpdated = totalMoves,
            c02NotesLength = c02Notes.length,
            builtAt = builtAt,
            gateChecked = gateChecked,
        )
    }

    /**
     * Cycle 4C 原子同步入口：直接以已审计的 `content/huangdanqing-moves/C03.json..C47.json` 为权威源，
     * 校验全部 655 变 / 11,178 步单步 [com.yijie.xiangqi.training.explain.StepQuality] 完整性与 FEN 连续性，
     * 复用 [SeedContent] + [KnowledgeGate] 原子更新 `xiangqi_knowledge.db` 并刷新 `meta.built_at`。
     */
    fun syncJsonToKnowledgeDb(repoRoot: File): BackfillSummary {
        val contentDir = File(repoRoot, "content")
        val dbFile = File(repoRoot, "core-data/src/main/assets/xiangqi_knowledge.db")
        require(dbFile.isFile) { "知识库文件不存在: ${dbFile.absolutePath}" }

        val stats = Stats()
        val seed = SeedContent(contentDir, stats)
        val seedLines = seed.lines()
        require(seed.courseVars.size == 655) { "SeedContent 加载课程变化数应为 655，实际 ${seed.courseVars.size}" }
        var totalMoves = 0
        for (cv in seed.courseVars) {
            val line = seedLines[cv.seedIndex]
            require(line.comments.size == line.moves.size) { "${cv.id} comments 与 moves 长度不一致" }
            require(!cv.quote.isNullOrBlank()) { "${cv.id} 缺少 source_quote" }
            require(!cv.explanation.isNullOrBlank()) { "${cv.id} 缺少 source_explanation" }
            for ((idx, raw) in line.comments.withIndex()) {
                val note = CourseStepNote.parse(raw)
                    ?: error("${cv.id} 第 ${idx + 1} 步无法通过 CourseStepNote 解析: $raw")
                require(note.isStructuredCourseNote) { "${cv.id} 第 ${idx + 1} 步缺少 [原声]/[基础] 标记" }
                require(note.quality != null) { "${cv.id} 第 ${idx + 1} 步缺少单步 StepQuality 编码: $raw" }
                require(note.summary.isNotBlank()) { "${cv.id} 第 ${idx + 1} 步摘要为空" }
                totalMoves++
            }
        }
        require(totalMoves == 11_178) { "同步总步数必须为 11178，实际 $totalMoves" }

        val builtAt = LocalDateTime.now().toString()
        val gateChecked = updateKnowledgeDbAtomically(dbFile, seed, seedLines, c02Notes = null, builtAt = builtAt)
        return BackfillSummary(
            lessonsUpdated = 47,
            variationsUpdated = seed.courseVars.size,
            movesUpdated = totalMoves,
            c02NotesLength = 0,
            builtAt = builtAt,
            gateChecked = gateChecked,
        )
    }

    internal fun backfillLessonJson(courseId: String, mdFile: File, jsonFile: File): Pair<Int, Int> {
        val mdText = mdFile.readText()
        val parts = VAR_SECTION_SPLIT.split(mdText)
        val preamble = parts.firstOrNull().orEmpty()
        val commonRows = parseStepTables(preamble)
        val commonByPlyCn = HashMap<Pair<Int, String>, ParsedStepRow>()
        val commonByPly = HashMap<Int, MutableList<ParsedStepRow>>()
        for (r in commonRows) {
            commonByPlyCn[r.ply to r.chinese] = r
            commonByPly.getOrPut(r.ply) { ArrayList() } += r
        }

        val parsedVars = LinkedHashMap<String, ParsedVariation>()
        for (sec in parts.drop(1)) {
            val pv = parseVariationSection(sec)
            require(pv.varId !in parsedVars) { "$courseId 验收稿存在重复变例标题: ${pv.varId}" }
            parsedVars[pv.varId] = pv
        }

        val root = rawJson.parseToJsonElement(jsonFile.readText()).jsonObject
        val variations = root["variations"]!!.jsonArray.map { it.jsonObject }
        require(parsedVars.size == variations.size) {
            "$courseId 变例数量不一致：MD=${parsedVars.size}, JSON=${variations.size}"
        }

        val jsonByVarId = variations.associateBy { it["variation_id"].str()!! }
        // 收集本讲内每个精确着法前缀已显式讲解过的步骤（用于跨兄弟共享前缀回溯）
        val prefixIndex = HashMap<List<String>, ParsedStepRow>()
        for (vo in variations) {
            val vid = vo["variation_id"].str()!!
            val direct = parsedVars[vid]?.directSteps ?: error("$courseId 缺少变例 $vid")
            val mvObjs = vo["moves"]!!.jsonArray.map { it.jsonObject }
            val ucciList = mvObjs.map { it["ucci"].str()!! }
            for ((idx, _) in mvObjs.withIndex()) {
                val ply = idx + 1
                val hit = direct[ply] ?: continue
                prefixIndex.putIfAbsent(ucciList.subList(0, ply).toList(), hit)
            }
        }

        var lessonMoves = 0
        val updatedVariations = ArrayList<JsonObject>(variations.size)
        for (vo in variations) {
            val vid = vo["variation_id"].str()!!
            val pv = parsedVars[vid] ?: error("$courseId 验收稿缺少变例 $vid")
            val mvObjs = vo["moves"]!!.jsonArray.map { it.jsonObject }
            val ucciList = mvObjs.map { it["ucci"].str()!! }
            val updatedMoves = ArrayList<JsonObject>(mvObjs.size)

            for ((idx, mvObj) in mvObjs.withIndex()) {
                val ply = idx + 1
                val expectedCn = mvObj["chinese"].str() ?: error("$vid 第 $ply 步缺少 chinese")
                val row = resolveStep(
                    vid = vid,
                    ply = ply,
                    expectedCn = expectedCn,
                    ucciList = ucciList,
                    vo = vo,
                    parsedVars = parsedVars,
                    jsonByVarId = jsonByVarId,
                    commonByPlyCn = commonByPlyCn,
                    commonByPly = commonByPly,
                    prefixIndex = prefixIndex,
                ) ?: error("失配(fail-fast): $vid 第 $ply 步 ($expectedCn) 在验收稿中未找到匹配讲解")

                require(row.chinese == expectedCn) {
                    "着法名不一致(fail-fast): $vid 第 $ply 步 JSON=$expectedCn vs MD=${row.chinese}"
                }
                val encoded = CourseStepNote(row.source, row.summary, row.detail).encode()
                assertCleanText("$vid#$ply comment", encoded)
                val parsedBack = CourseStepNote.parse(encoded)
                require(parsedBack != null && parsedBack.summary.isNotBlank()) {
                    "编解码往返校验失败: $vid#$ply"
                }

                val newMvMap = LinkedHashMap<String, JsonElement>(mvObj.size)
                for ((k, v) in mvObj) {
                    newMvMap[k] = if (k == "comment") JsonPrimitive(encoded) else v
                }
                if ("comment" !in newMvMap) newMvMap["comment"] = JsonPrimitive(encoded)
                updatedMoves += JsonObject(newMvMap)
                lessonMoves++
            }

            assertCleanText("$vid quote", pv.quote)
            assertCleanText("$vid explanation", pv.explanation)
            require("逐帧核验" !in pv.quote && "逐帧核验" !in pv.explanation) {
                "$vid 仍含旧元数据字样「逐帧核验」"
            }

            val newVoMap = LinkedHashMap<String, JsonElement>(vo.size)
            for ((k, v) in vo) {
                newVoMap[k] = when (k) {
                    "moves" -> JsonArray(updatedMoves)
                    "source_quote" -> JsonPrimitive(pv.quote)
                    "source_explanation" -> JsonPrimitive(pv.explanation)
                    else -> v
                }
            }
            if ("source_quote" !in newVoMap) newVoMap["source_quote"] = JsonPrimitive(pv.quote)
            if ("source_explanation" !in newVoMap) newVoMap["source_explanation"] = JsonPrimitive(pv.explanation)
            updatedVariations += JsonObject(newVoMap)
        }

        val newRootMap = LinkedHashMap<String, JsonElement>(root.size)
        for ((k, v) in root) {
            newRootMap[k] = if (k == "variations") JsonArray(updatedVariations) else v
        }
        val rendered = prettyJson.encodeToString(JsonObject.serializer(), JsonObject(newRootMap)) + "\n"
        jsonFile.writeText(rendered)
        return variations.size to lessonMoves
    }

    private fun resolveStep(
        vid: String,
        ply: Int,
        expectedCn: String,
        ucciList: List<String>,
        vo: JsonObject,
        parsedVars: Map<String, ParsedVariation>,
        jsonByVarId: Map<String, JsonObject>,
        commonByPlyCn: Map<Pair<Int, String>, ParsedStepRow>,
        commonByPly: Map<Int, List<ParsedStepRow>>,
        prefixIndex: Map<List<String>, ParsedStepRow>,
    ): ParsedStepRow? {
        // 1. 本变例直接逐着表
        parsedVars[vid]?.directSteps?.get(ply)?.let { return it }

        // 2. 沿 parent_variation_id 链向上承接（校验完整前缀 UCI 一致）
        var curParent = vo["parent_variation_id"].str()
        val visited = HashSet<String>()
        while (curParent != null && visited.add(curParent)) {
            val parentMoves = jsonByVarId[curParent]?.get("moves")?.jsonArray?.map { it.jsonObject["ucci"].str()!! }
            val parentDirect = parsedVars[curParent]?.directSteps
            if (parentDirect != null && parentMoves != null && parentMoves.size >= ply) {
                var samePrefix = true
                for (k in 0 until ply) {
                    if (parentMoves[k] != ucciList[k]) { samePrefix = false; break }
                }
                if (samePrefix) {
                    parentDirect[ply]?.let { return it }
                }
            }
            curParent = jsonByVarId[curParent]?.get("parent_variation_id").str()
        }

        // 3. 本讲公共开局铺垫表（精确匹配 ply + chinese）
        commonByPlyCn[ply to expectedCn]?.let { return it }

        // 4. 本讲内其他变例完全一致着法前缀
        prefixIndex[ucciList.subList(0, ply).toList()]?.let { return it }

        // 5. 公共铺垫表按 ply 唯一匹配
        commonByPly[ply]?.singleOrNull()?.let { return it }

        return null
    }

    internal fun parseVariationSection(section: String): ParsedVariation {
        val firstLine = section.lineSequence().first().trim()
        val vid = VAR_ID_REGEX.find(firstLine)?.value
            ?: error("无法解析变例编号: $firstLine")

        val headingGistRaw = HEADING_GIST_REGEX.find(firstLine)?.groupValues?.get(1).orEmpty()
        val headingGist = CourseStepNote.cleanMarkdown(headingGistRaw)

        val natureRaw = NATURE_REGEX.find(section)?.groupValues?.get(1)
            ?: error("$vid 缺少 **性质** 元数据")
        val natureClean = normalizeNaturePrefix(CourseStepNote.cleanMarkdown(natureRaw))
        require(CANONICAL_NATURE_PREFIX.any { natureClean.startsWith(it) }) {
            "$vid 性质标签前导符号未归一: $natureClean"
        }

        val explanation = if (headingGist.isNotBlank() && headingGist !in natureClean) {
            "$natureClean｜$headingGist"
        } else {
            natureClean
        }

        val quoteMatch = QUOTE_REGEX.find(section)
            ?: error("$vid 缺少 **精校版黄老师原话** 引用块")
        val quoteRaw = quoteMatch.groupValues[1]
            .lineSequence()
            .map { it.trim().removePrefix(">").trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val quoteClean = CourseStepNote.cleanMarkdown(quoteRaw, stripOuterQuotes = true)
            .replace("盘面逐帧核验为", "盘面实为")
            .replace("逐帧核验", "盘面核实")
        require(quoteClean.isNotBlank()) { "$vid 原话清洗后为空" }

        val steps = LinkedHashMap<Int, ParsedStepRow>()
        for (row in parseStepTables(section)) {
            steps[row.ply] = row
        }
        return ParsedVariation(
            varId = vid,
            quote = quoteClean,
            explanation = explanation,
            directSteps = steps,
        )
    }

    internal fun parseStepTables(section: String): List<ParsedStepRow> {
        val out = ArrayList<ParsedStepRow>()
        var inTable = false
        for (rawLine in section.lineSequence()) {
            val s = rawLine.trim()
            if (s.startsWith("|") && "步序" in s && "回合与招法" in s) {
                inTable = true
                continue
            }
            if (!inTable) continue
            if (!s.startsWith("|")) {
                inTable = false
                continue
            }
            if (SEPARATOR_ROW.containsMatchIn(s)) continue
            val cells = s.trim('|').split('|').map { it.trim() }
            if (cells.size < 5) continue
            val ply = PLY_NUM.find(cells[0])?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val chinese = extractMoveChinese(cells[1])
            val sourceRaw = CourseStepNote.cleanMarkdown(cells[2])
            val source = when {
                "原声精讲" in sourceRaw -> StepNoteSource.ORIGINAL_VOICE
                "基础承接" in sourceRaw -> StepNoteSource.OPENING_BASIS
                else -> error("未知步序来源标注: ${cells[2]} (ply=$ply, move=$chinese)")
            }
            val detail = CourseStepNote.cleanMarkdown(cells[3])
            val summary = CourseStepNote.cleanMarkdown(cells[4])
            require(summary.isNotBlank()) { "精炼版文案为空: ply=$ply move=$chinese" }
            out += ParsedStepRow(
                ply = ply,
                chinese = chinese,
                source = source,
                detail = detail,
                summary = summary,
            )
        }
        return out
    }

    private fun extractMoveChinese(cell: String): String {
        BACKTICK_MOVE.find(cell)?.let { return it.groupValues[1].trim() }
        FALLBACK_CN_MOVE.find(cell)?.let { return it.groupValues[1].trim() }
        return CourseStepNote.cleanMarkdown(cell)
    }

    private fun normalizeNaturePrefix(nature: String): String {
        val trimmed = nature.trim()
        return when {
            trimmed.startsWith("🔥") -> "✅ " + trimmed.removePrefix("🔥").trimStart()
            trimmed.startsWith("⚔") && !trimmed.startsWith("⚔️") -> "⚔️" + trimmed.removePrefix("⚔")
            trimmed.startsWith("⚖") && !trimmed.startsWith("⚖️") -> "⚖️" + trimmed.removePrefix("⚖")
            trimmed.startsWith("⚠") && !trimmed.startsWith("⚠️") -> "⚠️" + trimmed.removePrefix("⚠")
            else -> trimmed
        }
    }

    private fun assertCleanText(label: String, text: String) {
        require("**" !in text) { "$label 泄露裸 Markdown 加粗符号(**): $text" }
        require("`" !in text) { "$label 泄露裸反引号(`): $text" }
    }

    /**
     * 从 `C02_布局三大原则课程简介.md` 提炼三大布局心法的精校原话、一句话口诀与正反例导读，
     * 严格使用 `CourseNotes.parse()` 原生支持的 `##`/`###`/`-`/段落格式，绝不泄露 Markdown 管道表格或反引号。
     */
    internal fun buildC02Notes(c02Md: String): String {
        val quoteRegex = Regex("""\*\*精校版黄老师原话[^\n]*\n\s*>\s*(.+)""")
        val sloganRegex = Regex("""\*\*一句话口诀\*\*[：:]\s*(.+)""")
        val cardBodyRegex = Regex("""\*\*卡片正文\*\*[：:]\s*(.+)""")
        val goodExRegex = Regex("""\*\*✅\s*实战正例[^*]*\*\*[：:]\s*(.+)""")
        val badExRegex = Regex("""\*\*❌\s*实战反例[^*]*\*\*[：:]\s*(.+)""")

        val principleSections = Regex("""(?=^###\s+原则[一二三][：:])""", RegexOption.MULTILINE)
            .split(c02Md)
            .drop(1)
            .take(3)
        require(principleSections.size == 3) { "C02 验收稿应包含 3 个原则章节，实际 ${principleSections.size}" }

        val sb = StringBuilder()
        sb.append("## 开局心法总纲\n")
        sb.append("黄老师原话：所有的布阵套路都是根据布局三大原则所设计的，这属于象棋开局中的心法。了解了心法之后，再来学习具体招式就更容易融会贯通。\n\n")
        sb.append("## 布局三大原则\n")
        for (sec in principleSections) {
            val heading = CourseStepNote.cleanMarkdown(sec.lineSequence().first().removePrefix("###").trim())
            val quote = quoteRegex.find(sec)?.groupValues?.get(1)?.let { CourseStepNote.cleanMarkdown(it, stripOuterQuotes = true) }.orEmpty()
            val slogan = sloganRegex.find(sec)?.groupValues?.get(1)?.let { CourseStepNote.cleanMarkdown(it) }.orEmpty()
            val cardBody = cardBodyRegex.find(sec)?.groupValues?.get(1)?.let { CourseStepNote.cleanMarkdown(it) }.orEmpty()
            val goodEx = goodExRegex.find(sec)?.groupValues?.get(1)?.let { CourseStepNote.cleanMarkdown(it) }.orEmpty()
            val badEx = badExRegex.find(sec)?.groupValues?.get(1)?.let { CourseStepNote.cleanMarkdown(it) }.orEmpty()

            sb.append("### ").append(heading).append('\n')
            if (slogan.isNotBlank()) sb.append("- **一句话口诀**：").append(slogan).append('\n')
            if (quote.isNotBlank()) sb.append("- **黄老师原话**：").append(quote).append('\n')
            if (cardBody.isNotBlank()) sb.append("- **核心要旨**：").append(cardBody).append('\n')
            if (goodEx.isNotBlank()) sb.append("- **实战正例**：").append(goodEx).append('\n')
            if (badEx.isNotBlank()) sb.append("- **实战反例**：").append(badEx).append('\n')
            sb.append('\n')
        }
        sb.append("## 全套 48 讲学习路线\n")
        sb.append("- **先主轴**：以中炮（当头炮）开局为主线，系统掌握所有主要布阵形式、原理与演变。\n")
        sb.append("- **后全面**：横向兼顾进兵局、跳马局、飞相局三类散手棋，做到学以致用。\n")
        sb.append("- **先心法后招式**：光懂心法不够，后续正课逐讲拆解如何把三大原则落地为具体步法。\n")
        return sb.toString().trim()
    }

    private fun updateKnowledgeDbAtomically(
        dbFile: File,
        seed: SeedContent,
        seedLines: List<SeedLine>,
        c02Notes: String?,
        builtAt: String,
    ): Int {
        val tmpDb = File(dbFile.parentFile, "${dbFile.name}.backfill.tmp")
        Files.copy(dbFile.toPath(), tmpDb.toPath(), StandardCopyOption.REPLACE_EXISTING)
        try {
            val nonCourseTables = listOf(
                "positions", "edges", "systems", "traps", "puzzles", "endgames", "games", "course_pos",
            )
            DriverManager.getConnection("jdbc:sqlite:${tmpDb.absolutePath}").use { conn ->
                val beforeCounts = snapshotCounts(conn, nonCourseTables)
                val beforeNonCourseLines = querySingleInt(conn, "SELECT COUNT(*) FROM lines WHERE kind != 'course'")
                val beforeOtherLessons = queryOtherLessonNotesHash(conn)
                val schemaVersion = queryMeta(conn, "schema_version")
                require(schemaVersion == KnowledgeSchema.VERSION.toString()) {
                    "schema_version 必须为 ${KnowledgeSchema.VERSION}，实际 $schemaVersion"
                }

                // 查出现有 course_vars -> line_id + moves 映射
                val dbVarLines = HashMap<String, Pair<Int, String>>()
                conn.createStatement().use { st ->
                    st.executeQuery(
                        "SELECT v.id, v.line_id, l.moves FROM course_vars v JOIN lines l ON l.id = v.line_id WHERE l.kind = 'course'",
                    ).use { rs ->
                        while (rs.next()) {
                            dbVarLines[rs.getString(1)] = rs.getInt(2) to rs.getString(3)
                        }
                    }
                }
                require(dbVarLines.size == 655) { "现有知识库课程变例数应为 655，实际 ${dbVarLines.size}" }

                conn.autoCommit = false
                try {
                    conn.prepareStatement("UPDATE lines SET comments = ?, explanation = ? WHERE id = ? AND kind = 'course'").use { updLine ->
                        conn.prepareStatement("UPDATE course_vars SET quote = ?, explanation = ? WHERE id = ?").use { updVar ->
                            for (cv in seed.courseVars) {
                                val (lineId, dbMoves) = dbVarLines[cv.id]
                                    ?: error("知识库缺少 course_vars.id=${cv.id}")
                                val sl = seedLines[cv.seedIndex]
                                val seedMoves = sl.moves.joinToString(" ") { it.uci }
                                require(dbMoves == seedMoves) {
                                    "${cv.id} 走法序列与现网 DB 不一致，中止增量回灌"
                                }
                                val commentsJson = JsonArray(
                                    sl.comments.map { if (it == null) JsonNull else JsonPrimitive(it) },
                                ).toString()
                                updLine.setString(1, commentsJson)
                                updLine.setString(2, sl.explanation)
                                updLine.setInt(3, lineId)
                                require(updLine.executeUpdate() == 1) { "更新 lines#$lineId 失败" }

                                updVar.setString(1, cv.quote)
                                updVar.setString(2, cv.explanation)
                                updVar.setString(3, cv.id)
                                require(updVar.executeUpdate() == 1) { "更新 course_vars#${cv.id} 失败" }
                            }
                        }
                    }

                    if (c02Notes != null) {
                        conn.prepareStatement("UPDATE course_lessons SET notes = ? WHERE id = 'C02'").use { ps ->
                            ps.setString(1, c02Notes)
                            require(ps.executeUpdate() == 1) { "更新 C02 讲义失败" }
                        }
                    }

                    conn.prepareStatement("UPDATE meta SET value = ? WHERE key = 'built_at'").use { ps ->
                        ps.setString(1, builtAt)
                        require(ps.executeUpdate() == 1) { "更新 meta.built_at 失败" }
                    }

                    conn.commit()
                } catch (e: Throwable) {
                    conn.rollback()
                    throw e
                }

                // 硬性隔离断言：非课程表行数、非课程 lines、C03..C47 讲义全部 100% 零改动
                val afterCounts = snapshotCounts(conn, nonCourseTables)
                require(beforeCounts == afterCounts) {
                    "非课程表行数被意外修改: before=$beforeCounts after=$afterCounts"
                }
                val afterNonCourseLines = querySingleInt(conn, "SELECT COUNT(*) FROM lines WHERE kind != 'course'")
                require(beforeNonCourseLines == afterNonCourseLines) {
                    "非课程 lines 行数变化: before=$beforeNonCourseLines after=$afterNonCourseLines"
                }
                val afterOtherLessons = queryOtherLessonNotesHash(conn)
                require(beforeOtherLessons == afterOtherLessons) {
                    "C03..C47 course_lessons.notes 被意外改动"
                }
                require(queryMeta(conn, "schema_version") == KnowledgeSchema.VERSION.toString()) {
                    "schema_version 发生变化"
                }

                conn.autoCommit = true
                conn.createStatement().use { st ->
                    st.executeUpdate("ANALYZE")
                    st.executeUpdate("VACUUM")
                }
            }

            // 终检门：0 非法着方可覆写正式库
            val gate = KnowledgeGate.verify(tmpDb)
            require(gate.totalIllegal == 0) {
                "KnowledgeGate 终检失败：发现 ${gate.totalIllegal} 处非法，样例=${gate.samples}"
            }

            Files.move(
                tmpDb.toPath(),
                dbFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            return gate.totalChecked
        } catch (e: Throwable) {
            tmpDb.delete()
            throw e
        }
    }

    private fun snapshotCounts(conn: Connection, tables: List<String>): Map<String, Int> =
        tables.associateWith { t -> querySingleInt(conn, "SELECT COUNT(*) FROM $t") }

    private fun querySingleInt(conn: Connection, sql: String): Int =
        conn.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }

    private fun queryMeta(conn: Connection, key: String): String? =
        conn.prepareStatement("SELECT value FROM meta WHERE key = ?").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { if (it.next()) it.getString(1) else null }
        }

    private fun queryOtherLessonNotesHash(conn: Connection): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        conn.createStatement().use { st ->
            st.executeQuery("SELECT id, notes FROM course_lessons WHERE id != 'C02' ORDER BY id").use { rs ->
                while (rs.next()) {
                    out[rs.getString(1)] = rs.getString(2).hashCode()
                }
            }
        }
        return out
    }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

fun main(args: Array<String>) {
    val rootProp = System.getProperty("yijie.repoRoot")
    val repoRoot = if (rootProp != null) File(rootProp) else File(".").canonicalFile
    val s = if ("--json-to-db" in args) {
        CourseBackfill.syncJsonToKnowledgeDb(repoRoot)
    } else {
        CourseBackfill.run(repoRoot)
    }
    println(
        "CourseBackfill 完成: lessons=${s.lessonsUpdated}, variations=${s.variationsUpdated}, " +
            "moves=${s.movesUpdated}, c02Notes=${s.c02NotesLength} chars, built_at=${s.builtAt}, " +
            "KnowledgeGate checked=${s.gateChecked} (0 illegal)",
    )
}
