package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File

data class SystemSeed(val id: String, val name: String, val blurb: String, val games: Int, val sort: Int)

/** 一条已校验合法的种子线路（起始局面 + 着法 + 逐步注释）。 */
data class SeedLine(
    val kind: String,
    val name: String,
    val startFen: String,
    val moves: List<Move>,
    val comments: List<String?>,
    val source: String,
    val games: Int = 0,
    val externalId: String? = null,
    val parentExternalId: String? = null,
    val explanation: String? = null,
)

/**
 * 仓库内置种子语料（content/，只读）：开局频率树、中炮深度树、定式分段、WXF 主线、黄丹青课程变化。
 * 所有着法逐步经规则内核校验，非法者计入报告并丢弃。
 */
class SeedContent(private val dir: File, private val stats: Stats) {
    private val json = Json { ignoreUnknownKeys = true }
    private fun load(name: String): JsonElement = json.parseToJsonElement(File(dir, name).readText())

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonElement?.int(): Int? = (this as? JsonPrimitive)?.intOrNull

    val systems = ArrayList<SystemSeed>()

    /** 黄丹青课程变化（时间段、原话、分支深度），seedIndex 指向 [lines] 返回列表中的位置。 */
    val courseVars = ArrayList<CourseVarRow>()

    /** 课程变化经过的局面索引（供变例星图定位课程与推荐着法）。 */
    val coursePositions = ArrayList<CoursePosRow>()

    /** 供开局 DAG 延伸的已核验/转录原谱课程着法序列（不含【待核】后续）。 */
    private val courseBookLines = ArrayList<Pair<String, List<Move>>>()

    /** 遍历一棵种子频率树，向 [book] 灌入着法频次与名称。 */
    private fun walkTree(node: JsonObject, pos: Position, book: BookBuilder, label: String) {
        val children = node["children"] as? JsonArray ?: return
        for (c in children) {
            val o = c.jsonObject
            val ucci = o["ucci"].str() ?: continue
            val m = Move.parseOrNull(ucci)
            if (m == null || !pos.isLegal(m)) { stats.inc("seed", "$label 非法着(丢弃)"); continue }
            stats.inc("seed", "$label 着法")
            book.addSeed(pos, m, o["count"].int() ?: 0, o["name"].str(), o["eco"].str())
            val cap = pos.makeMove(m)
            walkTree(o, pos, book, label)
            pos.unmakeMove(m, cap)
        }
    }

    fun feedBook(book: BookBuilder) {
        val op = load("openings.json").jsonObject
        for ((i, s) in op["systems"]!!.jsonArray.withIndex()) {
            val o = s.jsonObject
            val root = o["root"]!!.jsonObject
            systems += SystemSeed(o["id"].str()!!, o["name"].str()!!, o["blurb"].str().orEmpty(), root["count"].int() ?: 0, i)
            walkTree(root, Position.startpos(), book, "openings.json")
        }
        val deep = load("zhongpao-deep.json").jsonObject["root"]!!.jsonObject
        walkTree(deep, Position.startpos(), book, "zhongpao-deep.json")
    }

    /** 把 [lines] 还原出的课程深谱喂入开局 DAG（须在 [lines] 之后、[BookBuilder.build] 之前调用）。 */
    fun feedCourseBook(book: BookBuilder) {
        for ((label, moves) in courseBookLines) {
            val p = Position.startpos()
            for ((i, m) in moves.withIndex()) {
                if (!p.isLegal(m)) break
                book.addCourse(p, m, if (i == moves.lastIndex) label else null)
                stats.inc("seed", "huangdanqing 入库着法")
                p.makeMove(m)
            }
        }
    }

    /** 线路种子：WXF 主线、中炮定式分段、黄丹青课程。 */
    fun lines(): List<SeedLine> {
        val out = ArrayList<SeedLine>()
        // WXF 统计主线
        run {
            val o = load("mainline-wxf.json").jsonObject
            val ml = o["mainline"]!!.jsonArray.mapNotNull { it.jsonObject["ucci"].str() }
            legalLine(Position.START_FEN, ml, "mainline-wxf.json")?.let {
                out += SeedLine("mainline", "WXF 四万局统计主线", Position.START_FEN, it, List(it.size) { null }, "WXF 41,743 局统计", o["validGames"].int() ?: 0)
            }
        }
        // 中炮定式分段（中文纵线记谱）
        run {
            val o = load("zhongpao-sections.json").jsonObject
            for (s in o["sections"]!!.jsonArray) {
                val so = s.jsonObject
                val zh = (so["formPath"] as? JsonArray)?.mapNotNull { it.str() } ?: continue
                val p = Position.startpos()
                val moves = ArrayList<Move>()
                var ok = true
                for (t in zh) {
                    val m = Notation.parseAny(p, t)
                    if (m == null || !p.isLegal(m)) { ok = false; break }
                    p.makeMove(m); moves += m
                }
                if (!ok) { stats.inc("seed", "zhongpao-sections 非法线(丢弃)"); continue }
                stats.inc("seed", "zhongpao-sections 线路")
                out += SeedLine("section", so["name"].str() ?: "定式", Position.START_FEN, moves, List(moves.size) { null }, "中炮定式分段统计", so["count"].int() ?: 0,
                    externalId = "ZPS-${so["id"].int()}")
            }
        }
        // 黄丹青《布局一点通》课程（拓扑按父线还原从初始局面起的完整路径，支持父变例后置引用）
        run {
            val idx = load("huangdanqing-moves/index.json").jsonObject
            val startKey = Position.startpos().key
            data class RawVar(
                val vo: JsonObject,
                val varId: String?,
                val parentId: String?,
                val startParsed: Position,
                val isStartPos: Boolean,
                val mv: List<JsonObject>,
                val segMoves: List<Move>,
                val segComments: List<String?>,
            )
            for (c in idx["courses"]!!.jsonArray) {
                val co = c.jsonObject
                val file = co["file"].str() ?: continue
                val course = load("huangdanqing-moves/$file").jsonObject
                val courseTitle = course["title"].str().orEmpty()
                val rawVars = ArrayList<RawVar>()
                for (v in course["variations"]!!.jsonArray) {
                    val vo = v.jsonObject
                    val startFen = vo["start_fen"].str() ?: continue
                    val mv = vo["moves"]!!.jsonArray.map { it.jsonObject }
                    val segMoves = legalLine(startFen, mv.mapNotNull { it["ucci"].str() }, "huangdanqing") ?: continue
                    if (segMoves.size != mv.size) { stats.inc("seed", "huangdanqing 非法线(丢弃)"); continue }
                    // 逐步 FEN 连续性复核
                    val p = Fen.parse(startFen, strict = false)
                    var fenOk = true
                    for ((i, m) in segMoves.withIndex()) {
                        p.makeMove(m)
                        val expect = mv[i]["fen"].str()
                        if (expect != null && expect.substringBefore(' ') != Fen.format(p).substringBefore(' ')) fenOk = false
                    }
                    if (!fenOk) { stats.inc("seed", "huangdanqing FEN 不连续(丢弃)"); continue }
                    val startParsed = Fen.parse(startFen, strict = false)
                    rawVars += RawVar(
                        vo = vo,
                        varId = vo["variation_id"].str(),
                        parentId = vo["parent_variation_id"].str(),
                        startParsed = startParsed,
                        isStartPos = startParsed.key == startKey,
                        mv = mv,
                        segMoves = segMoves,
                        segComments = mv.map { it["comment"].str() },
                    )
                }
                // 多轮拓扑解析父线（解决 C42-05 -> C42-06 这类后置父变例引用）
                val resolved = HashMap<Int, Quad<String, List<Move>, List<String?>, Int>>()
                val byVarId = HashMap<String, Pair<List<Move>, List<String?>>>()
                var progress = true
                while (progress) {
                    progress = false
                    for ((ri, rv) in rawVars.withIndex()) {
                        if (ri in resolved) continue
                        if (rv.isStartPos) {
                            val bp = (rv.vo["branch_ply"].int() ?: 0).coerceIn(0, rv.segMoves.size)
                            resolved[ri] = Quad(Position.START_FEN, rv.segMoves, rv.segComments, bp)
                            if (rv.varId != null) byVarId[rv.varId] = rv.segMoves to rv.segComments
                            progress = true
                        } else if (rv.parentId != null && rv.parentId in byVarId) {
                            val (pm, pc) = byVarId.getValue(rv.parentId)
                            val pp = (rv.vo["parent_ply"].int() ?: pm.size).coerceIn(0, pm.size)
                            val prefM = pm.take(pp)
                            val prefC = pc.take(pp)
                            val checkPos = Position.startpos().also { q -> prefM.forEach { q.makeMove(it) } }
                            if (Fen.format(checkPos).substringBefore(' ') == Fen.format(rv.startParsed).substringBefore(' ')) {
                                val fm = prefM + rv.segMoves
                                val fc = prefC + rv.segComments
                                resolved[ri] = Quad(Position.START_FEN, fm, fc, pp)
                                if (rv.varId != null) byVarId[rv.varId] = fm to fc
                            } else {
                                stats.inc("seed", "huangdanqing 父线衔接不符(保留原起点)")
                                resolved[ri] = Quad(Fen.format(rv.startParsed), rv.segMoves, rv.segComments, 0)
                            }
                            progress = true
                        }
                    }
                }
                for ((ri, rv) in rawVars.withIndex()) {
                    val vo = rv.vo
                    val varId = rv.varId
                    val parentId = rv.parentId
                    val mv = rv.mv
                    val (fullStartFen, fullMoves, fullComments, branchPly) = resolved[ri]
                        ?: Quad(Fen.format(rv.startParsed), rv.segMoves, rv.segComments, 0)
                    // 识别核验级别
                    val verObj = vo["verification"] as? JsonObject
                    val verification = verObj?.get("status").str()
                        ?: if ((verObj?.get("video_checked") as? JsonPrimitive)?.booleanOrNull == true) "video"
                        else when (vo["provenance"].str()) {
                            "course_video" -> "video"
                            "transcript", "transcript_exact" -> "transcript"
                            "inferred", "transcript_inferred" -> "inferred"
                            "review", "needs_video_check" -> "review"
                            else -> "video"
                        }
                    // 喂入开局 DAG：仅纳入完整起点的已核验/转录原谱前缀（不把【待核】着法混入官方谱树）
                    if (fullStartFen == Position.START_FEN && fullMoves.isNotEmpty()) {
                        val safeBookPrefix = if (verification == "video" || verification == "transcript") {
                            fullMoves
                        } else {
                            val firstUnverified = mv.indexOfFirst { it["provenance"].str() == "needs_video_check" }
                            val cut = if (firstUnverified >= 0) {
                                if (rv.isStartPos) firstUnverified else branchPly + firstUnverified
                            } else fullMoves.size
                            fullMoves.take(cut)
                        }
                        if (safeBookPrefix.isNotEmpty()) {
                            courseBookLines += (vo["title"].str().orEmpty().ifBlank { courseTitle }) to safeBookPrefix
                        }
                    }
                    stats.inc("seed", "huangdanqing 线路")
                    val lessonId = vo["course_id"].str() ?: course["course_id"].str() ?: co["course_id"].str()
                    if (lessonId != null && varId != null) {
                        courseVars += CourseVarRow(
                            id = varId, lessonId = lessonId, seedIndex = out.size, parentId = parentId,
                            title = vo["title"].str().orEmpty(), startSec = Courses.parseTime(vo["source_start"].str()),
                            endSec = Courses.parseTime(vo["source_end"].str()), quote = vo["source_quote"].str(),
                            explanation = vo["source_explanation"].str(), sort = courseVars.count { it.lessonId == lessonId },
                            branchPly = branchPly, verification = verification,
                        )
                        // 建立局面 → 课程变化索引（第 1 步起）
                        val walk = Fen.parse(fullStartFen, strict = false)
                        for ((mi, m) in fullMoves.withIndex()) {
                            walk.makeMove(m)
                            val ply = mi + 1
                            val nextCanon = fullMoves.getOrNull(ply)?.let { canonicalMove(walk, it).uci }
                            coursePositions += CoursePosRow(walk.canonicalKey, varId, ply, nextCanon)
                        }
                    }
                    out += SeedLine(
                        kind = "course",
                        name = "$courseTitle · ${vo["title"].str().orEmpty()}",
                        startFen = fullStartFen,
                        moves = fullMoves,
                        comments = fullComments,
                        source = "黄丹青《布局一点通》",
                        externalId = varId,
                        parentExternalId = parentId,
                        explanation = vo["source_explanation"].str(),
                    )
                }
            }
        }
        return out
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun legalLine(startFen: String, ucci: List<String>, label: String): List<Move>? {
        val p = try { Fen.parse(startFen, strict = false) } catch (e: Exception) { stats.inc("seed", "$label FEN 非法"); return null }
        val out = ArrayList<Move>()
        for (u in ucci) {
            val m = Move.parseOrNull(u)
            if (m == null || !p.isLegal(m)) { stats.inc("seed", "$label 非法着(截断)"); break }
            p.makeMove(m); out += m
        }
        return out
    }
}
