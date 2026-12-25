package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.Rank

/** 解析空格分隔的 UCI 着法串（知识库存储格式）。 */
internal fun parseUciList(s: String?): List<Move> =
    s?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }?.map { Move.parse(it) } ?: emptyList()

/** 知识库 meta 表（schema_version、built_at、engine、nnue_sha256 等）。 */
data class KnowledgeMeta(val values: Map<String, String>) {
    val schemaVersion: Int get() = values["schema_version"]?.toIntOrNull() ?: 0
    val builtAt: String? get() = values["built_at"]
    val engine: String? get() = values["engine"]
    val nnueSha256: String? get() = values["nnue_sha256"]
    val isQuickBuild: Boolean get() = values["quick"] == "true"
    operator fun get(key: String): String? = values[key]
}

data class OpeningSystem(val id: String, val name: String, val blurb: String, val games: Int, val sort: Int)

/** lines.kind 的取值。 */
object LineKinds {
    const val MAINLINE = "mainline"
    const val SECTION = "section"
    const val SKELETON = "skeleton"
    const val COURSE = "course"
    const val PRESET = "preset"
}

/** 业5~业9 推荐套餐标签，数据库存储为 "L7|red"。side 为用户执的一方。 */
data class LinePreset(val rank: Rank, val side: Side) {
    val dbValue: String get() = "${rank.name}|${if (side == Side.RED) "red" else "black"}"
    val label: String get() = "${rank.label}${if (side == Side.RED) "先手" else "后手"}套餐"

    companion object {
        fun parse(s: String?): LinePreset? {
            if (s == null) return null
            val parts = s.split('|')
            if (parts.size != 2) return null
            val rank = Rank.entries.firstOrNull { it.name == parts[0] } ?: return null
            val side = when (parts[1].lowercase()) { "red" -> Side.RED; "black" -> Side.BLACK; else -> return null }
            return LinePreset(rank, side)
        }
    }
}

/** 开局线（骨架、分段、课程、主线、套餐）。 */
data class BookLine(
    val id: Long,
    val systemId: String?,
    val name: String,
    val startFen: String,
    val moves: List<Move>,
    val chinese: List<String>,
    val kind: String,
    val source: String,
    val games: Int,
    val parentId: Long?,
    /** 与 moves 等长的逐步注释（无注释为 null）。 */
    val comments: List<String?>,
    val preset: LinePreset?,
    val explanation: String?,
) {
    /** 推荐套餐中用户执的一方；其余线默认红方视角。 */
    val userSide: Side get() = preset?.side ?: Side.RED

    /** 逐步局面（长度 = moves.size + 1）。 */
    fun positions(): List<Position> {
        val p = Fen.parse(startFen, strict = false)
        val out = ArrayList<Position>(moves.size + 1)
        out += p.copy()
        for (m in moves) { p.makeMove(m); out += p.copy() }
        return out
    }
}

/** 飞刀/反飞刀。setup 走到 setupFen，非设陷方在此走 bait 后，设陷方以 refutation 痛击。 */
data class Trap(
    val id: Long,
    val systemId: String?,
    val name: String,
    val setup: List<Move>,
    val setupFen: String,
    val bait: Move,
    val refutation: Move,
    val followup: List<Move>,
    val safeMove: Move?,
    val safePlan: List<Move>,
    val trapper: Side,
    val cpDrop: Int,
    val gapCp: Int,
    val baitPct: Double,
    val evalSetupCp: Int,
    val evalAfterCp: Int,
    /** 业5..业9 遭遇率。 */
    val frequencies: List<Double>,
    val explanation: String,
    val source: String,
) {
    fun frequency(rank: Rank): Double = frequencies.getOrElse(rank.ordinal) { 0.0 }

    /** 杀伤评级 1..5（按局势骤降分差）。 */
    val stars: Int get() = starsFor(cpDrop)

    /** 诱着走后的局面 FEN（设陷方待走 refutation）。 */
    val baitFen: String get() = Fen.parse(setupFen, strict = false).also { it.makeMove(bait) }.toFen()

    /** 诱着本身是否为吃子着法（区分“贪吃中计”与非吃子“误走落套”）。 */
    val baitCaptures: Boolean get() = Fen.parse(setupFen, strict = false)[bait.to] != 0

    companion object {
        fun starsFor(cpDrop: Int): Int = when {
            cpDrop < 300 -> 1
            cpDrop < 450 -> 2
            cpDrop < 650 -> 3
            cpDrop < 900 -> 4
            else -> 5
        }

        /** 最低星级对应的最小分差。 */
        fun minCpDropForStars(stars: Int): Int = when (stars) {
            in Int.MIN_VALUE..1 -> 0
            2 -> 300
            3 -> 450
            4 -> 650
            else -> 900
        }
    }
}

/** 中局题 / 杀法题 / 抓失误题。solution 从 fen 走子方开始，解题方着法位于偶数下标。 */
data class Puzzle(
    val id: Long,
    val fen: String,
    val solution: List<Move>,
    val kind: String,
    val themes: List<String>,
    val rating: Int,
    val gapCp: Int,
    val mate: Int?,
    val title: String,
    val source: String,
    val explanation: String,
) {
    val solverSide: Side get() = Fen.parse(fen, strict = false).sideToMove
}

object PuzzleKinds {
    const val MATE = "mate"
    const val TACTIC = "tactic"
    const val PUNISH = "punish"
}

/** 实用残局关卡。goal = "win" / "draw"。 */
data class Endgame(
    val id: Long,
    val fen: String,
    val title: String,
    val category: String,
    val goal: String,
    val difficulty: Int,
    val evalCp: Int,
    val mate: Int?,
    val pv: List<Move>,
    val source: String,
) {
    val isWinGoal: Boolean get() = goal == "win"
    val side: Side get() = Fen.parse(fen, strict = false).sideToMove
}

data class GameSummary(
    val id: Long,
    val title: String,
    val event: String,
    val date: String,
    val red: String,
    val black: String,
    val result: String,
    val systemId: String?,
    val source: String,
    val turningPly: Int,
    val plies: Int,
)

/** 名局（完整着法 + 每个局面的红方评估）。 */
data class MasterGame(
    val summary: GameSummary,
    val startFen: String,
    val moves: List<Move>,
    /** 红方视角 cp，长度通常为 moves.size + 1。 */
    val evals: List<Int>,
) {
    val id: Long get() = summary.id
}

/** 开局 DAG 边（含胜和负统计）。 */
data class KnowledgeEdge(
    val id: Long,
    val fromKey: Long,
    val toKey: Long,
    val move: String,
    val name: String?,
    val eco: String?,
    val games: Int,
    val pct: Double,
    val cpLoss: Int?,
    val systemId: String?,
    val redWins: Int,
    val draws: Int,
    val blackWins: Int,
    val source: String,
)

/** 视频课程的一讲（如黄丹青《布局一点通》第 05 讲）。视频文件不入库，按 [videoKey]（文件名前缀编号，如 "05"、"22.2"）匹配本地文件。 */
data class CourseLesson(
    val id: String,
    val course: String,
    val seq: Int,
    val chapter: String,
    val title: String,
    val subtitle: String?,
    val videoKey: String,
    /** 讲义（轻量 Markdown：## / ### 标题、- 列表、**加粗**）。 */
    val notes: String,
    val variationCount: Int,
) {
    /** 显示用编号：05、22.2。 */
    val number: String get() = id.removePrefix("C")
}

/** 课程中的一条逐着变化，带视频时间段（秒）、分支起点与讲解原话；线路本身已经过规则内核与数据管线校验。 */
data class CourseVariation(
    val id: String,
    val lessonId: String,
    val line: BookLine,
    val parentId: String?,
    val title: String,
    val startSec: Int?,
    val endSec: Int?,
    val quote: String?,
    val explanation: String?,
    val sort: Int,
    /** 从初始局面起算，本条变化相较父线的新增分支起点（半回合数）。 */
    val branchPly: Int = 0,
    /** 核验级别："video"（视频画面已核）| "transcript"（转录原谱）| "inferred"（含规则补全）| "review"（含待核着法）。 */
    val verification: String = "video",
) {
    val verificationLabel: String get() = when (verification) {
        "video" -> "视频已核"
        "transcript" -> "转录原谱"
        "inferred" -> "含规则补全"
        "review" -> "含待核着法"
        else -> "课程谱"
    }
}

/** 某一局面在《布局一点通》中的课程命中记录（供变例星图高亮推荐着与跳转视频讲解）。 */
data class CoursePositionHit(
    val lessonId: String,
    val lessonNumber: String,
    val lessonTitle: String,
    val chapter: String,
    val varId: String,
    val varTitle: String,
    val lineId: Long,
    val ply: Int,
    val totalPlies: Int,
    /** 在规范朝向下，该课程变化在此局面的后续规范着法 UCI（若已是终点则为 null）。 */
    val nextMoveUci: String?,
    val startSec: Int?,
    val verification: String,
)
