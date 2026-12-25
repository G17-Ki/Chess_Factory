package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.fsrs.Fsrs
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.training.mastery.RankModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject

/**
 * 五维掌握度与段位：从 Room 中的卡片、复习日志、对局与考试计算 [MasteryInputs] → [RankModel]。
 */
class MasteryRepository(
    private val cards: CardDao,
    private val logs: ReviewLogDao,
    private val games: UserGameDao,
    private val exams: ExamDao,
    private val knowledge: suspend () -> KnowledgeBase,
    private val clock: DayClock = DayClock(),
    private val fsrs: Fsrs = Fsrs(),
) {
    constructor(db: UserDatabase, knowledge: suspend () -> KnowledgeBase, clock: DayClock = DayClock()) :
        this(db.cards(), db.reviewLogs(), db.games(), db.exams(), knowledge, clock)

    private val openingTargetCache = java.util.concurrent.ConcurrentHashMap<Rank, Double>()

    /** 当前段位推荐套餐（先后手）若全部建卡后的遭遇率权重和，作为开局覆盖率的分母下限。 */
    private suspend fun openingTarget(rank: Rank): Double = openingTargetCache[rank] ?: run {
        val kb = knowledge()
        val f = CardFactory(rank, kb.graph)
        var w = 0.0
        for (side in Side.entries) {
            for (l in kb.presetLines(rank, side)) w += f.fromLine(l, side, false, 0L).sumOf { it.encounterFreq }
        }
        w.also { openingTargetCache[rank] = it }
    }

    suspend fun passedRanks(): List<Rank> =
        exams.passed().mapNotNull { e -> Rank.entries.firstOrNull { it.name == e.targetRank } }

    /** 计算当前掌握度快照。[targetRank] 默认取“已认证段位的下一段”，决定开局覆盖率的目标套餐。 */
    suspend fun snapshot(targetRank: Rank? = null): MasterySnapshot {
        val now = clock.now()
        val passed = passedRanks()
        val current = passed.maxByOrNull { it.ordinal } ?: Rank.L5
        val target = targetRank ?: current.next ?: current
        val opening = cards.byKinds(listOf(CardKind.OPENING.name)).filter { !it.suspended }
        val trapKinds = listOf(CardKind.TRAP.name, CardKind.COUNTER_TRAP.name)
        val trapCards = cards.byKinds(trapKinds).filter { !it.suspended }
        val trapLogs = logs.recentOfKinds(trapKinds, 50)
        val tacticLogs = logs.recentOfKinds(listOf(CardKind.TACTIC.name), 30)
        val endgamePassed = logs.cardsEverCorrect(CardKind.ENDGAME.name).size
        val kb = knowledge()
        val inputs = MasteryCalculator.inputs(
            openingCards = opening,
            trapCards = trapCards,
            trapLogs = trapLogs,
            tacticLogs = tacticLogs,
            endgamePassed = endgamePassed,
            endgameTotal = kb.endgameCount(),
            recentAccuracies = games.recentPersonalWithAccuracy(PersonalGameSources.LIST, 10).mapNotNull { it.accuracy },
            openingTarget = openingTarget(target),
            now = now,
            fsrs = fsrs,
        )
        return MasteryCalculator.snapshot(inputs, passed)
    }

    /** 复习或对局数变化时重新计算。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<MasterySnapshot> =
        combine(logs.observeCount(), games.observeCount(), exams.observeAll()) { a, b, c -> Triple(a, b, c.size) }
            .mapLatest { snapshot() }

    /** 观察最近已复盘且明确归属己方的个人实战/导入对局（严禁混入名局库、课程与纯打谱）。 */
    fun observePersonalAnalyzedGames(limit: Int = 20): Flow<List<UserGameEntity>> =
        games.observePersonalAnalyzed(PersonalGameSources.LIST, limit)

    suspend fun personalAnalyzedGames(limit: Int = 20): List<UserGameEntity> =
        games.recentPersonalAnalyzed(PersonalGameSources.LIST, limit)

    // ------------------------------------------------------------ 晋级考试

    /** 报名晋级考试（需满足雷达门槛）。返回考试 id；不满足资格返回 null。 */
    suspend fun startExam(): Long? {
        val s = snapshot()
        if (!s.eligibleForExam) return null
        val target = s.currentRank.next ?: return null
        exams.active()?.let { return it.id }
        val radarJson = JsonObject(Dimension.entries.associate { it.name to JsonPrimitive(s.radar[it]) }).toString()
        return exams.insert(ExamEntity(targetRank = target.name, startedAt = clock.now(), radarJson = radarJson))
    }

    /** 记录一盘考试对局结果（1 / 0.5 / 0）；达到局数后判定是否通过。 */
    suspend fun recordExamGame(examId: Long, gameId: Long, score: Double): ExamEntity? {
        val e = exams.get(examId) ?: return null
        if (e.finishedAt != null) return e
        val results = e.resultList + score
        val target = Rank.entries.first { it.name == e.targetRank }
        val need = RankModel.requirementFor(target)?.examGames ?: 5
        val ids = (e.gameIds.split(',').filter { it.isNotBlank() } + gameId.toString()).joinToString(",")
        val done = results.size >= need
        val updated = e.copy(
            results = results.joinToString(",") { if (it == 0.5) "0.5" else it.toInt().toString() },
            gameIds = ids,
            finishedAt = if (done) clock.now() else null,
            passed = if (done) RankModel.examPassed(target, results) else null,
        )
        exams.update(updated)
        return updated
    }

    fun observeExams(): Flow<List<ExamEntity>> = exams.observeAll()

    /** 进行中的考试（未结束）。 */
    suspend fun activeExam(): ExamEntity? = exams.active()

    /**
     * 放弃考试：尚未下完的局按负局（0 分）计入并立即结束考试。
     * 已下局数仍按 [RankModel.examPassed] 判定（理论上补 0 后仍可能达标，例如前几局已拿满分）。
     */
    suspend fun forfeitExam(examId: Long): ExamEntity? {
        val e = exams.get(examId) ?: return null
        if (e.finishedAt != null) return e
        val target = Rank.entries.first { it.name == e.targetRank }
        val need = RankModel.requirementFor(target)?.examGames ?: 5
        val results = e.resultList + List((need - e.resultList.size).coerceAtLeast(0)) { 0.0 }
        val updated = e.copy(
            results = results.joinToString(",") { if (it == 0.5) "0.5" else it.toInt().toString() },
            finishedAt = clock.now(),
            passed = RankModel.examPassed(target, results),
        )
        exams.update(updated)
        return updated
    }

    companion object {
        /** 解析考试报名时保存的雷达 JSON。 */
        fun parseRadar(json: String): Map<Dimension, Double> = runCatching {
            val o = Json.parseToJsonElement(json) as JsonObject
            Dimension.entries.mapNotNull { d -> (o[d.name] as? JsonPrimitive)?.content?.toDoubleOrNull()?.let { d to it } }.toMap()
        }.getOrDefault(emptyMap())
    }
}
