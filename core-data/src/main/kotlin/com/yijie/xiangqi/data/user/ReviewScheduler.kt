package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.training.fsrs.Attempt
import com.yijie.xiangqi.training.fsrs.AutoGrader
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.fsrs.Fsrs
import com.yijie.xiangqi.training.fsrs.Priority
import com.yijie.xiangqi.training.fsrs.Rating
import kotlin.random.Random

/**
 * 一道待作答的题：可能是卡片本身，也可能是“镜像随机”开关下临时镜像出的版本。
 * 作答判定以 [fen]/[accepted] 为准（与界面显示一致）。
 */
data class ReviewItem(
    val card: CardEntity,
    val fen: String,
    val accepted: Set<String>,
    /** 是否为临时镜像（相对卡片本身）。 */
    val flipped: Boolean,
    val priority: Double,
) {
    val kind: CardKind get() = card.cardKind
    val expectedMove: Move get() = Move.parse(card.expectedMove).let { if (flipped) it.mirror() else it }
}

/** 一次作答的结果。 */
data class ReviewOutcome(
    val card: CardEntity,
    val log: ReviewLogEntity,
    val rating: Rating,
    val correct: Boolean,
    val wasNew: Boolean,
)

/** FSRS + 象棋化优先级调度（纯逻辑，便于单元测试）。 */
class ReviewScheduler(val fsrs: Fsrs = Fsrs()) {

    fun priority(card: CardEntity, now: Long): Double {
        val r = fsrs.retrievability(card.memory, now)
        return Priority.compute(
            retrievability = r,
            encounterFreq = card.encounterFreq,
            cpDrop = card.cpDrop,
            wdlDrop = card.wdlDrop,
            meanLatencyMs = card.meanLatencyMs,
            targetMs = card.cardKind.targetMs,
        )
    }

    /**
     * 组装今日队列：到期卡按优先级降序，其后穿插至多 [newLimit] 张新卡（按遭遇率）。
     * @param mirrorRandom 每题以 50% 概率临时左右镜像，防止“背棋盘位置”
     */
    fun queue(
        due: List<CardEntity>,
        fresh: List<CardEntity>,
        now: Long,
        limit: Int,
        newLimit: Int,
        mirrorRandom: Boolean = false,
        random: Random = Random.Default,
    ): List<ReviewItem> {
        val reviewed = due.filter { !it.suspended && !it.memory.isNew && it.due <= now }
            .map { it to priority(it, now) }
            .sortedByDescending { it.second }
        val news = fresh.filter { !it.suspended && it.memory.isNew }
            .sortedByDescending { it.encounterFreq }
            .take(newLimit.coerceAtLeast(0))
            .map { it to priority(it, now) }
        // 每 4 张复习卡插 1 张新卡，避免新卡全部堆在末尾
        val merged = ArrayList<Pair<CardEntity, Double>>(reviewed.size + news.size)
        var ni = 0
        for ((i, r) in reviewed.withIndex()) {
            merged += r
            if ((i + 1) % 4 == 0 && ni < news.size) merged += news[ni++]
        }
        while (ni < news.size) merged += news[ni++]
        return merged.take(limit).map { (c, p) -> item(c, p, mirrorRandom && random.nextBoolean()) }
    }

    fun item(card: CardEntity, priority: Double, flip: Boolean): ReviewItem {
        if (!flip) return ReviewItem(card, card.fen, card.acceptedMoves, false, priority)
        val pos = Fen.parse(card.fen, strict = false).mirrored()
        val acc = card.acceptedMoves.mapNotNull { Move.parseOrNull(it)?.mirror()?.uci }.toSet()
        return ReviewItem(card, Fen.format(pos), acc, true, priority)
    }

    /**
     * 判分并更新卡片。正确性：着法在可接受集合中，或调用方经引擎判定为同等好着（[engineAccepted]）。
     */
    fun review(
        item: ReviewItem,
        playedMove: String?,
        latencyMs: Long,
        now: Long,
        retries: Int = 0,
        usedHint: Boolean = false,
        timedOut: Boolean = false,
        cpLoss: Int? = null,
        engineAccepted: Boolean = false,
    ): ReviewOutcome {
        val card = item.card
        val correct = !timedOut && playedMove != null && (playedMove in item.accepted || engineAccepted)
        val rating = AutoGrader.grade(card.cardKind, Attempt(correct, latencyMs, retries, usedHint, timedOut))
        val wasNew = card.memory.isNew
        val mem = fsrs.review(card.memory, rating, now)
        val lat = latencyMs.coerceAtLeast(0)
        val mean = if (card.meanLatencyMs <= 0) lat else (card.meanLatencyMs * 0.7 + lat * 0.3).toLong()
        val updated = card.withMemory(mem).copy(meanLatencyMs = mean)
        val log = ReviewLogEntity(
            cardId = card.id,
            kind = card.kind,
            at = now,
            rating = rating.value,
            correct = correct,
            latencyMs = lat,
            cpLoss = cpLoss,
            playedMove = playedMove,
            itemRating = card.itemRating,
            timedOut = timedOut,
            stabilityAfter = mem.stability,
            dueAfter = mem.due,
        )
        return ReviewOutcome(updated, log, rating, correct, wasNew)
    }

    /** 将一次作答累加进当日统计。 */
    fun accumulate(day: Long, prev: DailyStatEntity?, o: ReviewOutcome): DailyStatEntity {
        val s = prev ?: DailyStatEntity(day)
        return s.copy(
            reviews = s.reviews + 1,
            correct = s.correct + if (o.correct) 1 else 0,
            newCards = s.newCards + if (o.wasNew) 1 else 0,
            studyMs = s.studyMs + o.log.latencyMs,
            puzzles = s.puzzles + if (o.card.cardKind == CardKind.TACTIC && o.correct) 1 else 0,
            mistakes = s.mistakes + if (o.correct) 0 else 1,
        )
    }
}
