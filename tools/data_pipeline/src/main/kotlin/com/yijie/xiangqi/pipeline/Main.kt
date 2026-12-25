package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.engine.HostEngine
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.opening.OpeningGraph
import com.yijie.xiangqi.training.sparring.HumanLikePlayer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random
import kotlin.system.exitProcess

/** 语料分组（相对 XQF-象棋谱大全 的目录前缀）。 */
private object Groups {
    val GAMES = listOf("近代国手名局", "大师专集", "比赛对局")
    val TRAPS = listOf("布局/象棋布局陷阱100局", "布局/布局陷阱", "布局/象棋布局基本战术", "布局/象棋布局疑形攻击")
    val TACTICS = listOf("实战中局夺子取胜技巧150局", "残局/中国象棋中局妙手300")
    val MATES = listOf("残局/绝对精妙杀局4000局", "残局/《象棋绝杀与妙和》（郑德丰、樊文兆、潘煜春编著）")
    val ENDGAMES = listOf("残局/《象棋实用残局》第一集", "残局/《象棋实用残局》第二集", "残局/《实用残局窥秘》（郑德丰著）", "残局/车马专集", "残局/炮卒专集")
}

fun main(args: Array<String>) {
    val root = HostEngine.repoRoot()
    val cfg = PipelineConfig.parse(args, root)
    val code = runBlocking { Pipeline(cfg).run() }
    exitProcess(code)
}

class Pipeline(private val cfg: PipelineConfig) {
    private val stats = Stats()
    private val started = System.currentTimeMillis()
    private var courseSummary = ""

    suspend fun run(): Int {
        Log.i("弈阶知识库管线启动：workers=${cfg.workers} quick=${cfg.quick} evalDepth=${cfg.evalDepth} verifyDepth=${cfg.verifyDepth}")
        // 1) 语料源（多源回退）
        val fetched = Sources.ALL.map { Sources.fetch(it, cfg) }
        fetched.forEach { Log.i("源 ${it.spec.id}: ${it.via} ${it.attempts.joinToString(" | ")}") }
        val qp = fetched.first { it.spec.id == Sources.QP_CORPUS.id }.dir

        // 2) 种子语料
        val book = BookBuilder(cfg.bookMaxPly, cfg.bookMinGames)
        val seed = SeedContent(File(cfg.repoRoot, "content"), stats)
        seed.feedBook(book)
        val seedLines = seed.lines()
        seed.feedCourseBook(book)
        Log.i("种子语料：体系 ${seed.systems.size}，线路 ${seedLines.size}")
        val courseLessons = Courses.lessons(File(cfg.repoRoot, "content"))
        val lessonIdSet = courseLessons.map { it.id }.toSet()
        val courseVars = seed.courseVars.filter { it.lessonId in lessonIdSet }
        val varIdSet = courseVars.map { it.id }.toSet()
        val coursePositions = seed.coursePositions.filter { it.varId in varIdSet }
        for (v in courseVars) check(seedLines[v.seedIndex].name.endsWith(v.title)) { "课程变化 ${v.id} 与种子线路错位" }
        val maxCoursePly = courseVars.maxOfOrNull { seedLines[it.seedIndex].moves.size } ?: 0
        courseSummary = "${courseLessons.size} 讲（有讲义 ${courseLessons.count { it.notes.isNotBlank() }} 讲，有逐着变化 ${courseVars.map { it.lessonId }.distinct().size} 讲），变化 ${courseVars.size} 条（视频已核 ${courseVars.count { it.verification == "video" }}，最深 $maxCoursePly 步，带视频时间段 ${courseVars.count { it.startSec != null }}，局面索引 ${coursePositions.size}）"
        Log.i("视频课程《${Courses.COURSE}》：$courseSummary")

        // 3) 公开对局（流式 PGN + XQF/CBL）
        val seen = HashSet<Long>()
        val pgnStats = LinkedHashMap<String, ImportStats>()
        val limitPerPgn = if (cfg.quick) 3000 else Int.MAX_VALUE
        if (qp != null) {
            for ((label, rel) in listOf("WXF" to "CGLemon-PGN/wxf/ICCS/WXF-41743games.pgns", "东萍" to "CGLemon-PGN/dpxq/ICCS/dpxq-99813games.pgns")) {
                val f = File(qp, rel)
                val st = ImportStats().also { pgnStats[label] = it }
                if (!f.exists()) continue
                IccsPgnReader.read(f, label, st, limitPerPgn) { g ->
                    if (seen.add(g.fingerprint())) book.addGame(g) else st.duplicates++
                }
                Log.i("PGN $label：读入 ${st.games}，接受 ${st.accepted}，截断 ${st.truncated}，重复 ${st.duplicates}")
            }
        }
        val binStats = ImportStats()
        val byGroup = LinkedHashMap<String, MutableList<CorpusGame>>()
        fun collect(group: String, dir: File, filter: (File) -> Boolean = { true }) {
            BinaryCorpusReader.read(dir, group, binStats, filter) { g -> byGroup.getOrPut(group) { ArrayList() } += g }
        }
        // 仓库内置的 1956 年全国赛 CBL（测试夹具，始终可用）
        collect("1956全国赛", File(cfg.repoRoot, "core-xiangqi/src/test/resources/formats")) { it.extension.equals("CBL", true) }
        if (qp != null) {
            val xqf = File(qp, "XQF-象棋谱大全")
            val quickCap = if (cfg.quick) 40 else Int.MAX_VALUE
            fun capped(): (File) -> Boolean { var n = 0; return { n++ < quickCap } }
            for (g in Groups.GAMES) collect("games:$g", File(xqf, g), capped())
            for (g in Groups.TRAPS) collect("traps", File(xqf, g), capped())
            for (g in Groups.TACTICS) collect("tactics", File(xqf, g), capped())
            for (g in Groups.MATES) collect("mates", File(xqf, g), capped())
            collect("mates", File(qp, "ChessQ-gamebooks/gamebooks"), capped())
            for (g in Groups.ENDGAMES) collect("endgames", File(xqf, g), capped())
        }
        Log.i("XQF/CBL：读入 ${binStats.games}，接受 ${binStats.accepted}，失败文件 ${binStats.failedFiles}，截断 ${binStats.truncated}")
        val masterGames = byGroup.filterKeys { it.startsWith("games:") || it == "1956全国赛" }.values.flatten()
        for (g in masterGames) if (seen.add(g.fingerprint())) book.addGame(g)
        stats.put("corpus", "对局计入开局库", book.gamesCounted)

        // 4) 开局 DAG
        val (nodes, edges) = book.build()
        Log.i("开局 DAG：结点 ${nodes.size}，边 ${edges.size}")
        val cache = EvalCache(File(cfg.workDir, if (cfg.quick) "evals-quick.tsv" else "evals.tsv"))
        Log.i("评估缓存：${cache.size} 条")
        val pool = EnginePool(cfg.workers, cache)
        pool.start()
        try {
            val miners = Miners(pool, cfg, stats)
            miners.evaluateBook(nodes, edges)
            val graph = OpeningGraph(DagSource(nodes, edges))

            // 5) 陷阱
            val bookTraps = miners.mineBookTraps(nodes, edges, book.seedKeys)
            Log.i("开局库陷阱：${bookTraps.size}")
            val curatedTraps = miners.mineCuratedTraps(byGroup["traps"].orEmpty(), graph)
            Log.i("名家陷阱谱复核通过：${curatedTraps.size} / ${byGroup["traps"]?.size ?: 0}")
            val traps = (curatedTraps + bookTraps).let { all ->
                val seenT = HashSet<String>()
                all.filter { r -> val p = Fen.parse(r.setupFen, strict = false); seenT.add("${p.canonicalKey}:${canonicalMove(p, r.trap.bait).uci}") }
            }

            // 6) 打谱对局
            val gameOrder = listOf("1956全国赛", "games:近代国手名局", "games:大师专集", "games:比赛对局")
            val gameSeen = HashSet<Long>()
            val selected = gameOrder.flatMap { byGroup[it].orEmpty() }
                .filter { it.isStandardStart && it.moves.size >= 30 && gameSeen.add(it.fingerprint()) }
                .take(cfg.maxGames)
            val gameRows = miners.analyzeGames(selected)
            Log.i("打谱对局：${gameRows.size}")

            // 7) 习题
            val tacticCap = cfg.maxPuzzles * 3 / 10
            val mateCap = cfg.maxPuzzles * 4 / 10
            val punishCap = cfg.maxPuzzles - tacticCap - mateCap
            val tactics = miners.puzzlesFromCollection(byGroup["tactics"].orEmpty(), "tactic", 7, tacticCap)
            val mates = miners.puzzlesFromCollection(spread(byGroup["mates"].orEmpty(), mateCap * 2), "mate", 9, mateCap)
            val punish = miners.puzzlesFromGames(gameRows, punishCap)
            val puzzles = (tactics + mates + punish).let { all -> val s = HashSet<String>(); all.filter { s.add(it.fen.substringBeforeLast(' ').substringBeforeLast(' ')) } }
            Log.i("习题：战术 ${tactics.size}，杀法 ${mates.size}，抓漏 ${punish.size}")

            // 8) 残局关卡
            val endgames = miners.endgames(byGroup["endgames"].orEmpty(), cfg.maxEndgames)
            Log.i("残局关卡：${endgames.size}")

            // 9) 线路
            val lb = LinesBuilder(nodes, edges, book.seedKeys)
            val lines = LinesBuilder.fromSeed(seedLines) + lb.skeletons(seed.systems) + lb.presets()
            Log.i("线路：${lines.size}")

            // 10) 陪练校准
            val calibration = calibrate(pool, nodes)

            // 11) 写库 + 终检
            val tmp = File(cfg.workDir, "xiangqi_knowledge.tmp.db")
            val systemGames = edges.filter { it.fromKey == Position.startpos().canonicalKey }.groupBy { it.systemId }.mapValues { (_, l) -> l.sumOf { it.acc.total } }
            val nnue = HostEngine.nnue(cfg.repoRoot)
            val meta = linkedMapOf(
                "schema_version" to KnowledgeSchema.VERSION.toString(),
                "built_at" to LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                "engine" to pool.engineName,
                "nnue_sha256" to sha256(nnue),
                "eval_depth" to cfg.evalDepth.toString(),
                "verify_depth" to cfg.verifyDepth.toString(),
                "book_games" to book.gamesCounted.toString(),
                "quick" to cfg.quick.toString(),
                "sources" to fetched.joinToString("; ") { "${it.spec.id}=${it.via}" },
            )
            KnowledgeDbWriter(tmp).use { w ->
                w.meta(meta)
                w.systems(seed.systems + SystemSeed("qita", "其他开局", "边马、金钩炮、过河炮等少见首着。", 0, 99), systemGames)
                w.book(nodes.values, edges)
                w.lines(lines)
                w.courses(courseLessons, courseVars, coursePositions)
                w.traps(traps)
                w.puzzles(puzzles)
                w.endgames(endgames)
                w.games(gameRows)
                w.commitAndVacuum()
            }
            val gate = KnowledgeGate.verify(tmp)
            Log.i("终检：复核 ${gate.totalChecked} 项，非法 ${gate.totalIllegal}")
            if (gate.totalIllegal == 0) {
                cfg.outDb.parentFile.mkdirs()
                tmp.copyTo(cfg.outDb, overwrite = true)
                tmp.delete()
            }
            writeReport(fetched, pgnStats, binStats, book, nodes.size, edges, traps, bookTraps.size, curatedTraps.size, byGroup, gameRows, tactics, mates, punish, puzzles.size, endgames, lines, calibration, gate, pool)
            Log.i("完成：${cfg.outDb} (${cfg.outDb.length() / 1024} KB)，报告 ${cfg.reportFile}")
            return if (gate.totalIllegal == 0) 0 else 2
        } finally {
            pool.close()
        }
    }

    private fun spread(list: List<CorpusGame>, n: Int): List<CorpusGame> {
        if (list.size <= n) return list
        val step = list.size.toDouble() / n
        return List(n) { list[(it * step).toInt()] }
    }

    data class CalibRow(val rank: Rank, val acpl: Double, val agree: Double, val n: Int)

    /** 在开局库中局局面上测量各段位陪练的平均损失与首选一致率（与 HumanLikePlayerTest 同法）。 */
    private suspend fun calibrate(pool: EnginePool, nodes: Map<Long, BookNode>): List<CalibRow> {
        val sample = nodes.values.filter { it.ply in 14..24 && it.games >= 20 }.sortedByDescending { it.games }
            .let { l -> if (l.size > 60) List(60) { l[it * l.size / 60] } else l }
        if (sample.isEmpty()) return emptyList()
        val refs = pool.map(sample, "陪练校准参考") { n -> pool.search(n.fen, SearchLimit(depth = cfg.verifyDepth), 8) }
        return Rank.entries.map { rank ->
            val res = pool.map(sample, "陪练校准 ${rank.label}") { n -> pool.search(n.fen, SearchLimit(nodes = rank.nodes), rank.multiPv) }
            val rnd = Random(4242 + rank.ordinal)
            var loss = 0.0; var agree = 0; var cnt = 0
            for ((i, n) in sample.withIndex()) {
                val p = Fen.parse(n.fen, strict = false)
                val ref = refs[i]
                val bestCp = ref.best?.score?.toCp()?.coerceIn(-2000, 2000) ?: continue
                val map = ref.lines.associate { Move.parse(it.move!!) to it.score.toCp().coerceIn(-2000, 2000) }
                repeat(30) {
                    val c = HumanLikePlayer.decide(p, res[i], HumanLikePlayer.Params(rank), rnd)
                    val cp = map[c.move] ?: (map.values.min() - 50)
                    loss += (bestCp - cp).coerceAtLeast(0); if (c.move.uci == ref.best?.move) agree++; cnt++
                }
            }
            CalibRow(rank, loss / cnt.coerceAtLeast(1), agree.toDouble() / cnt.coerceAtLeast(1), sample.size)
        }
    }

    private fun sha256(f: File): String {
        if (!f.exists()) return "missing"
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins -> val buf = ByteArray(1 shl 16); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun writeReport(
        fetched: List<FetchResult>, pgnStats: Map<String, ImportStats>, binStats: ImportStats, book: BookBuilder,
        nodeCount: Int, edges: List<BookEdge>, traps: List<TrapRow>, bookTrapCount: Int, curatedCount: Int,
        byGroup: Map<String, List<CorpusGame>>, games: List<GameRow>, tactics: List<PuzzleRow>, mates: List<PuzzleRow>, punish: List<PuzzleRow>,
        puzzleCount: Int, endgames: List<EndgameRow>, lines: List<LineRow>, calib: List<CalibRow>, gate: KnowledgeGate.Result, pool: EnginePool,
    ) {
        val sb = StringBuilder()
        val mins = (System.currentTimeMillis() - started) / 60000.0
        sb.appendLine("# 弈阶知识库数据报告（xiangqi_knowledge.db）")
        sb.appendLine()
        sb.appendLine("> 由 `./gradlew :tools:data_pipeline:buildKnowledgeDb` 自动生成${if (cfg.quick) "（快速模式）" else ""}。生成时间 ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}，耗时 ${"%.1f".format(mins)} 分钟。")
        sb.appendLine()
        sb.appendLine("## 终检结论")
        sb.appendLine()
        sb.appendLine("| 项目 | 值 |")
        sb.appendLine("|---|---|")
        sb.appendLine("| 复核项（局面/边/逐步着法/线路/陷阱/习题/残局/对局） | ${gate.totalChecked} |")
        sb.appendLine("| **非法着法** | **${gate.totalIllegal}** |")
        sb.appendLine("| 引擎 | ${pool.engineName}（宿主机由仓库内置源码构建，单线程进程池 × ${cfg.workers}） |")
        sb.appendLine("| 评估深度 / 复核深度 | ${cfg.evalDepth} / ${cfg.verifyDepth} |")
        sb.appendLine("| 新增引擎搜索 / 缓存命中 | ${pool.searches.get()} / ${pool.cacheHits.get()} |")
        sb.appendLine("| 数据库大小 | ${cfg.outDb.length() / 1024} KB |")
        sb.appendLine()
        for ((k, v) in gate.checked) sb.appendLine("- `$k` 复核 $v 项，非法 ${gate.illegal[k] ?: 0}")
        if (gate.samples.isNotEmpty()) { sb.appendLine(); sb.appendLine("非法样例："); gate.samples.forEach { sb.appendLine("- $it") } }
        sb.appendLine()
        sb.appendLine("## 数据源（多源回退）")
        sb.appendLine()
        sb.appendLine("| 源 | 获取方式 | 尝试记录 | 许可 |")
        sb.appendLine("|---|---|---|---|")
        for (f in fetched) sb.appendLine("| [${f.spec.id}](${f.spec.homepage}) | ${f.via} | ${f.attempts.joinToString("；")} | ${f.spec.license} |")
        sb.appendLine("| 仓库种子 `content/` | 本地只读 | — | 见 PROMPT 说明 |")
        sb.appendLine()
        sb.appendLine("### 规则校验门（入库前）")
        sb.appendLine()
        sb.appendLine("| 语料 | 读入局数 | 接受 | 含非法着被截断 | 被拒着法 | 重复 |")
        sb.appendLine("|---|---|---|---|---|---|")
        for ((k, s) in pgnStats) sb.appendLine("| PGN $k | ${s.games} | ${s.accepted} | ${s.truncated} | ${s.rejectedMoves} | ${s.duplicates} |")
        sb.appendLine("| XQF/CBL | ${binStats.games} | ${binStats.accepted} | ${binStats.truncated} | ${binStats.rejectedMoves} | — |")
        sb.appendLine()
        stats.sections["seed"]?.let { s -> sb.appendLine("种子语料："); for ((k, v) in s) sb.appendLine("- $k：$v"); sb.appendLine() }
        sb.appendLine("XQF 分组：" + byGroup.entries.joinToString("，") { "${it.key} ${it.value.size}" })
        sb.appendLine()
        sb.appendLine("## 各表计数")
        sb.appendLine()
        sb.appendLine("| 表 | 行数 | 说明 |")
        sb.appendLine("|---|---|---|")
        sb.appendLine("| positions | $nodeCount | 规范 Zobrist 去重（转置 + 左右镜像合并），≤ ${cfg.bookMaxPly} 步、频次 ≥ ${cfg.bookMinGames}（种子树延伸至 40 步） |")
        sb.appendLine("| edges | ${edges.size} | 计入 ${book.gamesCounted} 局；名称/ECCO 来自种子树；cp_loss 由 Pikafish depth ${cfg.evalDepth} 计算 |")
        sb.appendLine("| traps | ${traps.size} | 开局库频次挖掘 $bookTrapCount + 名家陷阱谱复核 $curatedCount（去重后） |")
        sb.appendLine("| puzzles | $puzzleCount | 战术 ${tactics.size} + 杀法 ${mates.size} + 抓漏 ${punish.size} |")
        sb.appendLine("| endgames | ${endgames.size} | 胜 ${endgames.count { it.goal == "win" }} / 和 ${endgames.count { it.goal == "draw" }} |")
        sb.appendLine("| games | ${games.size} | 附评估曲线与转折点 |")
        sb.appendLine("| lines | ${lines.size} | " + lines.groupBy { it.kind }.entries.joinToString("，") { "${it.key} ${it.value.size}" } + " |")
        if (courseSummary.isNotEmpty()) sb.appendLine("| course_lessons / course_vars | — | 黄丹青《${Courses.COURSE}》视频课：$courseSummary；变化均指向已校验的 lines，视频文件不入库 |")
        sb.appendLine()
        sb.appendLine("### 陷阱判定标准")
        sb.appendLine()
        sb.appendLine("诱着人类占比 ≥ 8%（名家陷阱谱不限）、被设陷方期望下降 ≥ 250cp、惩罚着领先次佳 ≥ 150cp（MultiPV=3, depth ${cfg.verifyDepth}）、被设陷方在诱着前不劣于 -150cp；附“对方不上当”时的稳妥着与计划。")
        if (traps.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("| 陷阱样例 | 诱着占比 | 损失 | 唯一性 | 业5/业7/业9 上钩率 |")
            sb.appendLine("|---|---|---|---|---|")
            for (t in traps.sortedByDescending { it.trap.baitPct * it.trap.cpDrop }.take(12)) {
                sb.appendLine("| ${t.name} | ${"%.1f".format(t.trap.baitPct)}% | ${t.trap.cpDrop} | ${t.trap.uniquenessGap} | ${"%.0f%% / %.0f%% / %.0f%%".format(t.freq[0] * 100, t.freq[2] * 100, t.freq[4] * 100)} |")
            }
        }
        sb.appendLine()
        sb.appendLine("### 体系分布（首着）")
        sb.appendLine()
        val startKey = Position.startpos().canonicalKey
        for ((sys, l) in edges.filter { it.fromKey == startKey }.groupBy { it.systemId }) sb.appendLine("- $sys：${l.sumOf { it.acc.total }} 局")
        sb.appendLine()
        sb.appendLine("## 拟人陪练校准（模型三）")
        sb.appendLine()
        sb.appendLine("在开局库第 14~24 步的 ${calib.firstOrNull()?.n ?: 0} 个高频局面上，每段位每局面抽样 30 次，以 depth ${cfg.verifyDepth} MultiPV 8 为参考：")
        sb.appendLine()
        sb.appendLine("| 段位 | 平均损失 (cp) | 与引擎首选一致率 | 节点预算 | 目标 ACPL |")
        sb.appendLine("|---|---|---|---|---|")
        for (c in calib) sb.appendLine("| ${c.rank.label} | ${"%.1f".format(c.acpl)} | ${"%.1f".format(c.agree * 100)}% | ${c.rank.nodes} | ${c.rank.targetAcpl} |")
        sb.appendLine()
        sb.appendLine("## 复现")
        sb.appendLine()
        sb.appendLine("```bash")
        sb.appendLine("./gradlew :tools:data_pipeline:buildKnowledgeDb            # 完整构建（自动抓取语料，失败时回退缓存/镜像/仅种子）")
        sb.appendLine("./gradlew :tools:data_pipeline:buildKnowledgeDb -Ppipeline.args=\"--quick\"   # 快速冒烟")
        sb.appendLine("```")
        cfg.reportFile.parentFile.mkdirs()
        cfg.reportFile.writeText(sb.toString())
    }
}
