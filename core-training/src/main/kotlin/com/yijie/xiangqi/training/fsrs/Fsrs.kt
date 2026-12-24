package com.yijie.xiangqi.training.fsrs

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** 复习评分。 */
enum class Rating(val value: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }

/** 卡片状态（与 Room 实体一一映射）。 */
data class MemoryState(
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    /** 上次复习时间（epoch millis），0 表示新卡。 */
    val lastReview: Long = 0L,
    /** 到期时间（epoch millis）。 */
    val due: Long = 0L,
) {
    val isNew: Boolean get() = reps == 0
}

/**
 * FSRS-5 调度器（默认 19 维权重）。
 * R(t,S) = (1 + F·t/S)^C，F = 19/81，C = -0.5，因此 R(S,S) = 0.9。
 */
class Fsrs(
    val w: DoubleArray = DEFAULT_W,
    val requestRetention: Double = 0.9,
    val maximumIntervalDays: Double = 365.0,
) {
    init { require(w.size == 19) }

    fun retrievability(elapsedDays: Double, stability: Double): Double {
        if (stability <= 0) return 0.0
        return (1.0 + FACTOR * max(0.0, elapsedDays) / stability).pow(DECAY)
    }

    fun retrievability(state: MemoryState, now: Long): Double =
        if (state.isNew) 0.0 else retrievability(days(now - state.lastReview), state.stability)

    fun intervalDays(stability: Double, retention: Double = requestRetention): Double {
        val i = stability / FACTOR * (retention.pow(1.0 / DECAY) - 1.0)
        return i.coerceIn(MIN_INTERVAL_DAYS, maximumIntervalDays)
    }

    fun initStability(r: Rating): Double = max(w[r.value - 1], 0.1)

    fun initDifficulty(r: Rating): Double = clampD(w[4] - exp(w[5] * (r.value - 1)) + 1.0)

    private fun clampD(d: Double) = d.coerceIn(1.0, 10.0)

    fun nextDifficulty(d: Double, r: Rating): Double {
        val delta = -w[6] * (r.value - 3)
        val dp = d + delta * (10.0 - d) / 9.0 // 线性阻尼
        return clampD(w[7] * initDifficulty(Rating.EASY) + (1.0 - w[7]) * dp)
    }

    fun recallStability(d: Double, s: Double, rr: Double, r: Rating): Double {
        val hardPenalty = if (r == Rating.HARD) w[15] else 1.0
        val easyBonus = if (r == Rating.EASY) w[16] else 1.0
        return s * (exp(w[8]) * (11.0 - d) * s.pow(-w[9]) * (exp(w[10] * (1.0 - rr)) - 1.0) * hardPenalty * easyBonus + 1.0)
    }

    fun forgetStability(d: Double, s: Double, rr: Double): Double {
        val sf = w[11] * d.pow(-w[12]) * ((s + 1.0).pow(w[13]) - 1.0) * exp(w[14] * (1.0 - rr))
        return min(sf, s) // 遗忘后稳定性不应超过遗忘前
    }

    fun shortTermStability(s: Double, r: Rating): Double = s * exp(w[17] * (r.value - 3 + w[18]))

    /** 复习一次，返回新的状态。 */
    fun review(state: MemoryState, rating: Rating, now: Long): MemoryState {
        val s: Double
        val d: Double
        if (state.isNew) {
            s = initStability(rating)
            d = initDifficulty(rating)
        } else {
            val elapsed = days(now - state.lastReview)
            val rr = retrievability(elapsed, state.stability)
            d = nextDifficulty(state.difficulty, rating)
            s = when {
                elapsed < 1.0 -> shortTermStability(state.stability, rating)
                rating == Rating.AGAIN -> forgetStability(state.difficulty, state.stability, rr)
                else -> recallStability(state.difficulty, state.stability, rr, rating)
            }.coerceAtLeast(0.1)
        }
        val intervalMs = if (rating == Rating.AGAIN) AGAIN_RELEARN_MS
        else (intervalDays(s) * DAY_MS).roundToInt().toLong().coerceAtLeast(10 * 60_000L)
        return MemoryState(
            stability = s,
            difficulty = d,
            reps = state.reps + 1,
            lapses = state.lapses + if (rating == Rating.AGAIN && !state.isNew) 1 else 0,
            lastReview = now,
            due = now + intervalMs,
        )
    }

    companion object {
        const val FACTOR = 19.0 / 81.0
        const val DECAY = -0.5
        const val DAY_MS = 86_400_000.0
        const val MIN_INTERVAL_DAYS = 0.01
        const val AGAIN_RELEARN_MS = 5 * 60_000L

        /** FSRS-5 官方默认参数。 */
        val DEFAULT_W = doubleArrayOf(
            0.40255, 1.18385, 3.173, 15.69105, 7.1949, 0.5345, 1.4604, 0.0046, 1.54575, 0.1192,
            1.01925, 1.9395, 0.11, 0.29605, 2.2698, 0.2315, 2.9898, 0.51655, 0.6621,
        )

        fun days(ms: Long): Double = ms / DAY_MS
    }
}
