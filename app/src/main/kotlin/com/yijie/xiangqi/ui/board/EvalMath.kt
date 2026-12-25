package com.yijie.xiangqi.ui.board

import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import kotlin.math.abs
import kotlin.math.exp

/** 评估曲线相关的纯计算。 */
object EvalMath {
    /** 红方 cp → 红方胜率期望 [0,1]（逻辑斯蒂，杀棋分自然饱和）。 */
    fun winProbability(redCp: Int): Float = (1.0 / (1.0 + exp(-0.00368208 * redCp))).toFloat()

    /**
     * 将走子方视角的引擎 PV 转为红方视角的直觉胜率 Wdl（千分比，无和棋白段）。
     * 与全盘复盘曲线和实战陪练采用同一口径（GameAnalyzer.humanWin），避免开局原始 Pikafish WDL 出现刺眼白条。
     */
    fun humanRedWdl(pv: PvInfo, sideToMove: Side): Wdl {
        val w = GameAnalyzer.humanWin(pv)
        val red = if (sideToMove == Side.RED) w else 1.0 - w
        val r = (red * 1000).toInt().coerceIn(0, 1000)
        return Wdl(r, 0, 1000 - r)
    }

    /** 曲线纵坐标：红优为正，范围 [-1,1]。 */
    fun graphValue(redCp: Int): Float = 2f * winProbability(redCp) - 1f

    /**
     * 胜负转折点：相邻两步胜率变化 ≥ [threshold] 的着法序号（ply，从 1 开始），按变化幅度取前 [max] 个，升序返回。
     * evals[i] 为第 i 步之后（i=0 为初始局面）的红方 cp，缺失值跳过。
     */
    fun turningPoints(evals: List<Int?>, threshold: Float = 0.18f, max: Int = 5): List<Int> {
        val swings = ArrayList<Pair<Int, Float>>()
        var prev: Float? = null
        for (i in evals.indices) {
            val e = evals[i] ?: continue
            val w = winProbability(e)
            val p = prev
            if (p != null && i > 0) {
                val s = abs(w - p)
                if (s >= threshold) swings.add(i to s)
            }
            prev = w
        }
        return swings.sortedByDescending { it.second }.take(max).map { it.first }.sorted()
    }

    /** 最大转折（胜负手）的 ply；无则 null。 */
    fun decisivePly(evals: List<Int?>, threshold: Float = 0.18f): Int? {
        var best: Int? = null
        var bestSwing = threshold
        var prev: Float? = null
        for (i in evals.indices) {
            val e = evals[i] ?: continue
            val w = winProbability(e)
            val p = prev
            if (p != null && i > 0 && abs(w - p) >= bestSwing) {
                bestSwing = abs(w - p)
                best = i
            }
            prev = w
        }
        return best
    }

    /** 曲线上 x → ply（四舍五入，夹到 [0, plies]）。 */
    fun plyAt(x: Float, width: Float, plies: Int): Int {
        if (plies <= 0 || width <= 0f) return 0
        return ((x / width) * plies).let { kotlin.math.round(it).toInt() }.coerceIn(0, plies)
    }
}
