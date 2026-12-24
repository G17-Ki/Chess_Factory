package com.yijie.xiangqi.ui.screens.spar

import com.yijie.xiangqi.core.GameResult
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.PlyAnalysis
import kotlin.random.Random

/** 开局库在某局面的信息（app 端由 OpeningGraph.lookup 提供）。 */
data class BookInfo(val moves: List<Move>, val best: Move?)

/** 第一手脱谱点。ply 为 1 起的着法序号（第 ply 手）。 */
data class Deviation(
    val ply: Int,
    val played: Move,
    val mover: Side,
    /** 参考主线 / 开局库在此处的推荐着法。 */
    val expected: Move?,
    val againstReference: Boolean,
    /** 此处开局库的全部已知着法（参考主线脱谱时为空）。 */
    val bookMoves: List<Move>,
)

/** 赛后“第一手脱谱点 / 致命转折点”等纯逻辑（JVM 可测）。 */
object SparLogic {

    /** 用户视角得分（考核局记分）：胜 1、和 0.5、负 0。 */
    fun scoreFor(result: GameResult, user: Side): Double? = when (result) {
        GameResult.Ongoing -> null
        is GameResult.Win -> if (result.winner == user) 1.0 else 0.0
        is GameResult.Draw -> 0.5
    }

    /**
     * 第一手脱谱点：先比对参考主线（自 startFen 起），主线走完仍一致则继续比对开局库：
     * 第一个“局面在库中、但实战着法不在库着法中”的手即为脱谱点。局面已不在库中（库自然走完）不算脱谱。
     */
    fun firstDeviation(
        start: Position,
        moves: List<Move>,
        referenceLine: List<Move>,
        lookup: (Position) -> BookInfo?,
        maxBookPly: Int = 60,
    ): Deviation? {
        val pos = start.copy()
        for ((i, m) in moves.withIndex()) {
            val mover = pos.sideToMove
            if (i < referenceLine.size) {
                val ref = referenceLine[i]
                if (ref != m) return Deviation(i + 1, m, mover, ref.takeIf { pos.isLegal(it) }, true, emptyList())
            } else {
                if (i >= maxBookPly) return null
                val info = lookup(pos) ?: return null
                if (info.moves.isEmpty()) return null
                if (m !in info.moves) return Deviation(i + 1, m, mover, info.best ?: info.moves.first(), false, info.moves)
            }
            pos.makeMove(m)
        }
        return null
    }

    /** 致命转折点：用户一方胜率跌幅最大的一手（跌幅不足 [minDrop] 视为无明显转折）。 */
    fun fatalTurningPoint(report: GameReport, user: Side, minDrop: Double = 0.08): PlyAnalysis? =
        report.plies.filter { it.mover == user }.maxByOrNull { it.winDrop }?.takeIf { it.winDrop >= minDrop }

    /** 陪练是否接受求和：至少走满 20 手，且陪练一方评估不占明显优势（≤ +0.30）。 */
    fun acceptsDraw(engineSideCp: Int?, plies: Int): Boolean = plies >= 20 && engineSideCp != null && engineSideCp <= 30

    /**
     * 拟人化思考时长（毫秒）：开局库着快、唯一应着快，复杂局面想得久。返回值已扣除实际搜索耗时由调用方处理。
     */
    fun thinkDelayMs(complexity: Double, legalCount: Int, fromBook: Boolean, random: Random = Random.Default): Long = when {
        legalCount <= 1 -> 350L
        fromBook -> 450L + random.nextLong(0, 650)
        else -> (650L + (complexity.coerceIn(0.0, 1.0) * 1_800).toLong() + random.nextLong(0, 600)).coerceAtMost(3_200L)
    }

    /** 走子方视角分数 → 用户视角 cp（用于求和判断等）。 */
    fun cpFor(side: Side, sideToMove: Side, score: Score): Int = if (side == sideToMove) score.toCp() else -score.toCp()

    /** 悔棋目标：退回到最近一次“轮到用户走”的局面，且不早于开局前置着法 [floor]。 */
    fun undoTarget(sideAt: (Int) -> Side, size: Int, user: Side, floor: Int): Int {
        var t = size - 1
        while (t > floor && sideAt(t) != user) t--
        return t.coerceAtLeast(floor)
    }
}
