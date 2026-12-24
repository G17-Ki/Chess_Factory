package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.fsrs.Fsrs
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.training.mastery.MasteryInputs
import com.yijie.xiangqi.training.mastery.Radar
import com.yijie.xiangqi.training.mastery.RankModel
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 掌握度快照：雷达、当前段位、雷达段位、差距与考试资格。 */
data class MasterySnapshot(
    val inputs: MasteryInputs,
    val radar: Radar,
    /** 已通过考试认证的段位（未考过为 业5）。 */
    val currentRank: Rank,
    /** 仅按雷达能达到的段位。 */
    val radarRank: Rank,
    val gaps: Map<Dimension, Double>,
    val eligibleForExam: Boolean,
)

/** 由用户数据计算 [MasteryInputs]（纯函数）。 */
object MasteryCalculator {

    /** 视为“已掌握”的保持率阈值。 */
    const val MASTERED_R = 0.85

    fun inputs(
        openingCards: List<CardEntity>,
        trapCards: List<CardEntity>,
        trapLogs: List<ReviewLogEntity>,
        tacticLogs: List<ReviewLogEntity>,
        endgamePassed: Int,
        endgameTotal: Int,
        recentAccuracies: List<Double>,
        /** 当前段位推荐套餐的遭遇率权重和（覆盖率分母下限）。 */
        openingTarget: Double,
        now: Long,
        fsrs: Fsrs = Fsrs(),
    ): MasteryInputs {
        val totalW = openingCards.sumOf { it.encounterFreq }
        val knownW = openingCards.filter { !it.memory.isNew }.sumOf { fsrs.retrievability(it.memory, now) * it.encounterFreq }
        val denom = maxOf(totalW, openingTarget)
        val coverage = if (denom <= 0) 0.0 else (knownW / denom).coerceIn(0.0, 1.0)

        val retention = if (trapCards.isEmpty()) 0.0 else trapCards.map { fsrs.retrievability(it.memory, now) }.average()
        val recentTrap = trapLogs.sortedByDescending { it.at }.take(50)
        val timed = if (recentTrap.isEmpty()) 0.0 else recentTrap.count {
            it.correct && !it.timedOut && it.latencyMs <= CardKind.valueOf(it.kind).targetMs
        }.toDouble() / recentTrap.size

        val tactic = tacticLogs.sortedBy { it.at }.map { it.itemRating to it.correct }
        return MasteryInputs(
            openingCoverage = coverage,
            trapRetention = retention.coerceIn(0.0, 1.0),
            trapTimedAccuracy = timed,
            tacticPerformance = RankModel.tacticPerformance(tactic),
            tacticAttempts = tactic.size,
            endgamePassed = endgamePassed,
            endgameTotal = endgameTotal,
            recentAccuracies = recentAccuracies.take(10),
        )
    }

    fun snapshot(inputs: MasteryInputs, passedRanks: List<Rank>): MasterySnapshot {
        val radar = RankModel.radar(inputs)
        val current = passedRanks.maxByOrNull { it.ordinal } ?: Rank.L5
        return MasterySnapshot(
            inputs = inputs,
            radar = radar,
            currentRank = current,
            radarRank = RankModel.radarRank(radar),
            gaps = RankModel.gaps(radar, current),
            eligibleForExam = RankModel.eligibleForExam(radar, current),
        )
    }
}

// -------------------------------------------------------------------- 复盘结果持久化

@Serializable
data class StoredPly(
    val ply: Int,
    val move: String,
    val chinese: String,
    val mover: String,
    val evalBeforeRed: Int,
    val evalAfterRed: Int,
    val winBefore: Double,
    val winAfter: Double,
    val cpLoss: Int,
    val badge: String,
    val best: String? = null,
    val bestLine: List<String> = emptyList(),
    val accuracy: Double,
    val headline: String? = null,
    val explanation: String? = null,
)

@Serializable
data class StoredSide(val accuracy: Double, val acpl: Int, val counts: Map<String, Int>, val performance: String)

/** user_games.analysis_json 的结构。 */
@Serializable
data class StoredAnalysis(
    val version: Int = 1,
    val startFen: String,
    val plies: List<StoredPly>,
    val evalCurve: List<Int>,
    val winCurve: List<Double>,
    val red: StoredSide,
    val black: StoredSide,
    val turningPoints: List<Int>,
)

object GameAnalysisJson {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun from(r: GameReport): StoredAnalysis = StoredAnalysis(
        startFen = r.startFen,
        plies = r.plies.map { p ->
            StoredPly(
                ply = p.ply, move = p.move.uci, chinese = p.chinese, mover = sideValue(p.mover),
                evalBeforeRed = p.evalBeforeRed, evalAfterRed = p.evalAfterRed, winBefore = p.winBefore, winAfter = p.winAfter,
                cpLoss = p.cpLoss, badge = p.badge.name, best = p.bestMove?.uci, bestLine = p.bestLine.map { it.uci },
                accuracy = p.accuracy, headline = p.explanation?.headline, explanation = p.explanation?.text,
            )
        },
        evalCurve = r.evalCurve,
        winCurve = r.winCurve,
        red = StoredSide(r.red.accuracy, r.red.acpl, r.red.counts.mapKeys { it.key.name }, r.red.performance.label),
        black = StoredSide(r.black.accuracy, r.black.acpl, r.black.counts.mapKeys { it.key.name }, r.black.performance.label),
        turningPoints = r.turningPoints,
    )

    fun encode(r: GameReport): String = json.encodeToString(from(r))
    fun encode(a: StoredAnalysis): String = json.encodeToString(a)
    fun decode(s: String): StoredAnalysis? = runCatching { json.decodeFromString<StoredAnalysis>(s) }.getOrNull()
}
