package com.yijie.xiangqi.training.fsrs

import kotlin.math.min

/** 卡片类型及其目标用时。 */
enum class CardKind(val label: String, val targetMs: Long) {
    OPENING("开局", 6_000),
    TRAP("陷阱", 8_000),
    COUNTER_TRAP("反陷阱", 8_000),
    TACTIC("中局战术", 20_000),
    STRATEGY("中局策略", 25_000),
    ENDGAME("残局", 30_000),
    MISTAKE("错题", 10_000),
}

/** 一次作答的客观表现。 */
data class Attempt(
    val correct: Boolean,
    val latencyMs: Long,
    val retries: Int = 0,
    val usedHint: Boolean = false,
    val timedOut: Boolean = false,
)

/** 根据作答表现自动映射 FSRS 评分（无需自评）。 */
object AutoGrader {
    fun grade(kind: CardKind, a: Attempt): Rating {
        if (!a.correct || a.timedOut) return Rating.AGAIN
        val ratio = a.latencyMs.toDouble() / kind.targetMs
        return when {
            a.retries > 0 || a.usedHint || ratio > 2.0 -> Rating.HARD
            ratio < 0.6 -> Rating.EASY
            else -> Rating.GOOD
        }
    }
}

/**
 * 象棋化优先级：
 * priority = (1-R) × (0.25 + f_r) × (1 + min(Δcp,800)/250 + 2ΔW) × (1 + 0.5·clip((t̄-t*)/t*, 0, 2))
 */
object Priority {
    fun compute(
        retrievability: Double,
        encounterFreq: Double,
        cpDrop: Int,
        wdlDrop: Double,
        meanLatencyMs: Long,
        targetMs: Long,
    ): Double {
        val forget = (1.0 - retrievability).coerceIn(0.0, 1.0)
        val freq = 0.25 + encounterFreq.coerceIn(0.0, 1.0)
        val penalty = 1.0 + min(cpDrop.coerceAtLeast(0), 800) / 250.0 + 2.0 * wdlDrop.coerceIn(0.0, 1.0)
        val hes = if (meanLatencyMs <= 0 || targetMs <= 0) 1.0
        else 1.0 + 0.5 * ((meanLatencyMs - targetMs).toDouble() / targetMs).coerceIn(0.0, 2.0)
        return forget * freq * penalty * hes
    }
}
