package com.yijie.xiangqi.engine

import com.yijie.xiangqi.core.Side

/** 引擎评分（以“走子方”视角，UCI 原始约定）。 */
data class Score(val cp: Int? = null, val mate: Int? = null, val bound: Bound = Bound.EXACT) {
    enum class Bound { EXACT, LOWER, UPPER }

    val isMate: Boolean get() = mate != null

    /** 将杀分折算为大分值便于比较：杀棋 = ±(MATE_CP - 步数)。 */
    fun toCp(): Int = when {
        mate != null -> if (mate > 0) MATE_CP - mate else if (mate < 0) -MATE_CP - mate else -MATE_CP
        else -> cp ?: 0
    }

    fun negate(): Score = Score(cp?.let { -it }, mate?.let { -it }, bound)

    /** 中文显示，如 "+0.35"、"杀3"。 */
    fun display(): String = when {
        mate != null -> if (mate > 0) "胜杀$mate" else "被杀${-mate}"
        cp != null -> (if (cp >= 0) "+" else "") + String.format("%.2f", cp / 100.0)
        else -> "?"
    }

    companion object {
        const val MATE_CP = 30000
    }
}

/** 胜/和/负 千分比（走子方视角）。 */
data class Wdl(val win: Int, val draw: Int, val loss: Int) {
    val total: Int get() = win + draw + loss
    /** 期望得分 0..1。 */
    val expectation: Double get() = if (total == 0) 0.5 else (win + draw * 0.5) / total
    fun flip(): Wdl = Wdl(loss, draw, win)
}

/** 单条主变信息（info 行解析结果）。 */
data class PvInfo(
    val multipv: Int = 1,
    val depth: Int = 0,
    val seldepth: Int = 0,
    val score: Score = Score(cp = 0),
    val wdl: Wdl? = null,
    val nodes: Long = 0,
    val nps: Long = 0,
    val timeMs: Long = 0,
    val hashfull: Int = 0,
    val pv: List<String> = emptyList(),
) {
    val move: String? get() = pv.firstOrNull()
}

data class SearchLimit(
    val depth: Int? = null,
    val movetimeMs: Long? = null,
    val nodes: Long? = null,
    val infinite: Boolean = false,
) {
    fun toGo(): String = buildString {
        append("go")
        if (infinite) { append(" infinite"); return@buildString }
        depth?.let { append(" depth ").append(it) }
        movetimeMs?.let { append(" movetime ").append(it) }
        nodes?.let { append(" nodes ").append(it) }
        if (depth == null && movetimeMs == null && nodes == null) append(" depth 12")
    }

    companion object {
        fun depth(d: Int) = SearchLimit(depth = d)
        fun movetime(ms: Long) = SearchLimit(movetimeMs = ms)
    }
}

/** 搜索最终结果：每条 multipv 的最后一次完整信息。 */
data class SearchResult(
    val fen: String,
    val bestMove: String?,
    val ponder: String?,
    val lines: List<PvInfo>,
    val sideToMove: Side,
) {
    val best: PvInfo? get() = lines.firstOrNull()

    /** 红方视角分值（cp）。 */
    fun redCp(line: PvInfo? = best): Int {
        val s = line?.score?.toCp() ?: 0
        return if (sideToMove == Side.RED) s else -s
    }

    fun redWdl(line: PvInfo? = best): Wdl? = line?.wdl?.let { if (sideToMove == Side.RED) it else it.flip() }
}

data class EngineId(val name: String, val author: String, val options: Map<String, String>)
