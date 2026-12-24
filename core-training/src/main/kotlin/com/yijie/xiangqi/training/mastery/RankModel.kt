package com.yijie.xiangqi.training.mastery

import com.yijie.xiangqi.training.Rank
import kotlin.math.pow
import kotlin.math.roundToInt

/** 五维能力。 */
enum class Dimension(val label: String) {
    OPENING("开局深度"),
    TRAPS("飞刀攻防"),
    MIDDLEGAME("中局算力"),
    ENDGAME("残局功底"),
    REVIEW("复盘精准"),
}

/** 0..100 的五维雷达。 */
data class Radar(val scores: Map<Dimension, Double>) {
    operator fun get(d: Dimension): Double = scores[d] ?: 0.0
    val mean: Double get() = Dimension.entries.map { get(it) }.average()
}

/** 段位晋级要求。 */
data class Requirement(
    val target: Rank,
    val minScores: Map<Dimension, Double>,
    val examGames: Int,
    val examPoints: Double,
)

/** 用于计算雷达的原始统计（来自 Room）。 */
data class MasteryInputs(
    /** 已掌握开局结点的业 r 加权覆盖率 0..1。 */
    val openingCoverage: Double = 0.0,
    /** 陷阱卡片平均保持率 0..1 与限时正确率 0..1。 */
    val trapRetention: Double = 0.0,
    val trapTimedAccuracy: Double = 0.0,
    /** 近 30 道战术题的 Elo 式表现分（以题目 rating 计）。 */
    val tacticPerformance: Double = 0.0,
    val tacticAttempts: Int = 0,
    /** 残局关卡通关数 / 总数。 */
    val endgamePassed: Int = 0,
    val endgameTotal: Int = 0,
    /** 近 10 盘对局准确率。 */
    val recentAccuracies: List<Double> = emptyList(),
)

/** 模型二的段位部分：五维雷达、当前段位估计、晋级要求与考试判定。 */
object RankModel {

    val REQUIREMENTS: List<Requirement> = listOf(
        req(Rank.L6, 35, 30, 35, 25, 60, 3.0),
        req(Rank.L7, 50, 45, 50, 40, 68, 3.0),
        req(Rank.L8, 65, 60, 62, 55, 75, 3.0),
        req(Rank.L9, 80, 75, 75, 70, 82, 3.5),
    )

    private fun req(r: Rank, o: Int, t: Int, m: Int, e: Int, rv: Int, pts: Double) = Requirement(
        r,
        mapOf(
            Dimension.OPENING to o.toDouble(), Dimension.TRAPS to t.toDouble(), Dimension.MIDDLEGAME to m.toDouble(),
            Dimension.ENDGAME to e.toDouble(), Dimension.REVIEW to rv.toDouble(),
        ),
        5, pts,
    )

    fun requirementFor(target: Rank): Requirement? = REQUIREMENTS.firstOrNull { it.target == target }

    fun radar(i: MasteryInputs): Radar {
        val opening = 100 * i.openingCoverage.coerceIn(0.0, 1.0).pow(0.8)
        val traps = 100 * (0.6 * i.trapRetention + 0.4 * i.trapTimedAccuracy).coerceIn(0.0, 1.0)
        // 战术表现分 1000 → 0 分，2200 → 100 分；样本少时向 0 收缩
        val shrink = (i.tacticAttempts / 30.0).coerceIn(0.0, 1.0)
        val middle = ((i.tacticPerformance - 1000) / 12.0).coerceIn(0.0, 100.0) * shrink
        val endgame = if (i.endgameTotal == 0) 0.0 else 100.0 * i.endgamePassed / i.endgameTotal
        val acc = i.recentAccuracies.takeLast(10)
        // 对局样本不足 10 盘时按置信度 0.5 + n/20 收缩
        val review = if (acc.isEmpty()) 0.0 else acc.average() * (0.5 + acc.size / 20.0).coerceAtMost(1.0)
        return Radar(
            mapOf(
                Dimension.OPENING to opening, Dimension.TRAPS to traps, Dimension.MIDDLEGAME to middle,
                Dimension.ENDGAME to endgame, Dimension.REVIEW to review.coerceIn(0.0, 100.0),
            ),
        )
    }

    /** 雷达已达到的最高段位（考试另计）。 */
    fun radarRank(r: Radar): Rank {
        var cur = Rank.L5
        for (q in REQUIREMENTS) {
            if (q.minScores.all { (d, v) -> r[d] >= v }) cur = q.target else break
        }
        return cur
    }

    /** 距离下一段位的差距（维度 → 还差多少分）。 */
    fun gaps(r: Radar, current: Rank): Map<Dimension, Double> {
        val q = current.next?.let(::requirementFor) ?: return emptyMap()
        return q.minScores.mapValues { (d, v) -> (v - r[d]).coerceAtLeast(0.0) }.filterValues { it > 0 }
    }

    /** 是否可报名晋级考试。 */
    fun eligibleForExam(r: Radar, current: Rank): Boolean {
        val target = current.next ?: return false
        val q = requirementFor(target) ?: return false
        return q.minScores.all { (d, v) -> r[d] >= v }
    }

    /** 考试结果：results 中 1.0 胜 / 0.5 和 / 0.0 负。 */
    fun examPassed(target: Rank, results: List<Double>): Boolean {
        val q = requirementFor(target) ?: return false
        return results.size >= q.examGames && results.take(q.examGames).sum() >= q.examPoints
    }

    /** Elo 式战术表现分：每题以题目 rating 计，答对 +400、答错 -400 的平均。 */
    fun tacticPerformance(results: List<Pair<Int, Boolean>>): Double {
        if (results.isEmpty()) return 0.0
        return results.takeLast(30).map { (rating, ok) -> rating + if (ok) 400 else -400 }.average()
    }

    fun describe(r: Radar): String = Dimension.entries.joinToString("，") { "${it.label}${r[it].roundToInt()}" }
}
