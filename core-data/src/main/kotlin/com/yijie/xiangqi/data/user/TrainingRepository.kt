package com.yijie.xiangqi.data.user

import androidx.room.withTransaction
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.Endgame
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.data.knowledge.Puzzle
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.analysis.Performance
import com.yijie.xiangqi.training.fsrs.CardKind
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId

/** 事务执行器：生产环境为 Room 事务，测试中可直接执行。 */
interface Transactor {
    suspend fun <R> run(block: suspend () -> R): R

    companion object {
        fun of(db: UserDatabase): Transactor = object : Transactor {
            override suspend fun <R> run(block: suspend () -> R): R = db.withTransaction { block() }
        }

        val DIRECT: Transactor = object : Transactor {
            override suspend fun <R> run(block: suspend () -> R): R = block()
        }
    }
}

/** 本地时区“日”换算（热力图按本地日期归档）。 */
class DayClock(private val zone: ZoneId = ZoneId.systemDefault(), private val nowMs: () -> Long = System::currentTimeMillis) {
    fun now(): Long = nowMs()
    fun epochDay(ms: Long = nowMs()): Long = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()
    fun dayStartMs(ms: Long = nowMs()): Long =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
}

/**
 * 训练数据仓库：从知识库条目建卡、组装复习队列、记录作答（FSRS + 优先级），
 * 并维护每日统计与错题本。所有方法为 suspend；Room DAO 自身在 IO 线程执行。
 */
class TrainingRepository(
    private val cards: CardDao,
    private val logs: ReviewLogDao,
    private val repertoire: RepertoireDao,
    private val games: UserGameDao,
    private val mistakes: MistakeDao,
    private val daily: DailyStatDao,
    private val tx: Transactor,
    private val knowledge: suspend () -> KnowledgeBase,
    private val scheduler: ReviewScheduler = ReviewScheduler(),
    private val clock: DayClock = DayClock(),
) {
    constructor(db: UserDatabase, knowledge: suspend () -> KnowledgeBase, clock: DayClock = DayClock()) : this(
        db.cards(), db.reviewLogs(), db.repertoire(), db.games(), db.mistakes(), db.dailyStats(), Transactor.of(db), knowledge,
        ReviewScheduler(), clock,
    )

    private suspend fun factory(rank: Rank) = CardFactory(rank, knowledge().graph)

    // ------------------------------------------------------------ 建卡

    /** 启用业 r 推荐套餐：写入开局库并为用户一方每步建卡。返回新增卡片数。 */
    suspend fun enablePreset(rank: Rank, side: Side, withMirror: Boolean = false): Int {
        val lines = knowledge().presetLines(rank, side)
        var n = 0
        for (l in lines) n += addLine(l, side, rank, withMirror)
        return n
    }

    /**
     * 首次 30 秒破冰完成后自动勾选的轻量骨架包：从知识库挑出 [count] 条主流骨架线（尽量覆盖不同开局体系），
     * 避免新手一上来就被几十条谱线淹没。返回新增卡片数。
     */
    suspend fun enableStarterSkeletons(rank: Rank, count: Int = 3): Int {
        val all = knowledge().lines(kind = LineKinds.SKELETON, limit = 500)
            .filter { it.moves.size in 6..18 }
        if (all.isEmpty()) return 0
        val picked = ArrayList<BookLine>(count)
        val usedSystems = HashSet<String>()
        for (l in all) {
            if (picked.size >= count) break
            val sys = l.systemId
            if (sys == null || usedSystems.add(sys)) picked += l
        }
        if (picked.size < count) {
            for (l in all) {
                if (picked.size >= count) break
                if (picked.none { it.id == l.id }) picked += l
            }
        }
        var n = 0
        for (l in picked) n += addLine(l, l.userSide, rank, withMirror = false)
        return n
    }

    /** 冷启动破冰引导展示判定：老用户（任一历史资产存在或已引导）100% 静默免打扰。 */
    suspend fun shouldShowOnboarding(settings: Settings): Boolean =
        !OnboardingPolicy.shouldSkip(settings, cards.countAll(), games.countAll())

    /** 把知识库开局线加入开局库并建卡（已存在则跳过）。 */
    suspend fun addLine(line: BookLine, side: Side = line.userSide, rank: Rank, withMirror: Boolean = false): Int {
        val now = clock.now()
        val f = factory(rank)
        val newCards = f.fromLine(line, side, false, now) + if (withMirror) f.fromLine(line, side, true, now) else emptyList()
        return tx.run {
            repertoire.insert(
                RepertoireEntity(
                    name = line.name, side = sideValue(side), startFen = line.startFen, moves = line.moves.joinToString(" ") { it.uci },
                    chinese = line.chinese.joinToString(" "), systemId = line.systemId, preset = line.preset?.dbValue,
                    source = "knowledge", sourceRef = "line:${line.id}:${sideValue(side)}", createdAt = now, updatedAt = now,
                ),
            )
            cards.insertAll(newCards).count { it > 0 }
        }
    }

    /** 用户自建 / 导入的开局线建卡（卡片来源 repertoire）。 */
    suspend fun addRepertoireLine(line: RepertoireEntity, rank: Rank, withMirror: Boolean = false): Pair<Long, Int> {
        val now = clock.now()
        val moves = line.moves.split(' ').filter { it.isNotEmpty() }.map { Move.parse(it) }
        val side = sideOf(line.side) ?: Side.RED
        val chinese = line.chinese.ifBlank { Notation.lineToChinese(Fen.parse(line.startFen, strict = false), moves).joinToString(" ") }
        return tx.run {
            val existing = repertoire.bySourceRef(line.source, line.sourceRef)
            val id = existing?.id ?: repertoire.insert(line.copy(chinese = chinese, createdAt = now, updatedAt = now))
            val f = factory(rank)
            val cs = f.fromMoves(line.name, line.startFen, moves, side, false, now, CardSources.REPERTOIRE, id) +
                if (withMirror) f.fromMoves(line.name, line.startFen, moves, side, true, now, CardSources.REPERTOIRE, id) else emptyList()
            id to cards.insertAll(cs).count { it > 0 }
        }
    }

    /**
     * 一键补进武器库（供 Pro 开局盲区扫描仪调用，自动去重与延伸前缀）：
     * 1. 若盲区命中《布局一点通》课程变例且该变例实际覆盖此盲区，优先收录（或恢复已剪枝的）官方课程线；
     * 2. 否则复用/延伸已有 `gap_fix`/`user` 前缀线避免产生碎片重线；
     * 3. 全链路自动派生 FSRS 复习卡，补齐后盲区扫描仪重算即消失。
     */
    suspend fun addGapFix(gap: RepertoireGap, rank: Rank, withMirror: Boolean = false): GapFixResult {
        val sideStr = sideValue(gap.side)
        val kb = knowledge()
        // 1. 优先复用命中的官方 48 讲课程变例
        gap.courseHit?.let { hit ->
            val courseLine = kb.line(hit.lineId)
            if (courseLine != null && lineCoversGap(courseLine, gap.side, gap.posKey)) {
                val ref = "line:${courseLine.id}:$sideStr"
                val existing = repertoire.bySourceRef("knowledge", ref)
                if (existing != null) {
                    if (existing.pruned) setPruned(existing.id, false)
                    val added = addLine(courseLine, gap.side, rank, withMirror)
                    return GapFixResult(courseLine.name, added, usedCourseLine = true, alreadyCovered = !existing.pruned && added == 0)
                }
                val added = addLine(courseLine, gap.side, rank, withMirror)
                return GapFixResult(courseLine.name, added, usedCourseLine = true, alreadyCovered = false)
            }
        }

        val fixMoves = gap.pathMoves + listOfNotNull(gap.recommendedMove)
        if (fixMoves.isEmpty()) return GapFixResult("开局补漏", 0, usedCourseLine = false, alreadyCovered = true)
        val fixUci = fixMoves.map { it.uci }
        val fixChinese = runCatching { Notation.lineToChinese(com.yijie.xiangqi.core.Position.startpos(), fixMoves) }.getOrDefault(emptyList())
        val lineName = buildGapFixName(gap)

        // 2. 与现存活动谱线做前缀去重或原地延伸
        val activeForSide = repertoire.active().filter { it.side == sideStr && it.startFen == com.yijie.xiangqi.core.Position.START_FEN }
        for (ex in activeForSide) {
            val exUci = ex.moves.split(' ').filter { it.isNotBlank() }
            if (exUci.size >= fixUci.size && exUci.take(fixUci.size) == fixUci) {
                return GapFixResult(ex.name, 0, usedCourseLine = false, alreadyCovered = true)
            }
        }
        val extendable = activeForSide
            .filter { it.source == "gap_fix" || it.source == "user" }
            .mapNotNull { ex ->
                val exUci = ex.moves.split(' ').filter { it.isNotBlank() }
                if (exUci.isNotEmpty() && fixUci.size > exUci.size && fixUci.take(exUci.size) == exUci) ex to exUci.size else null
            }
            .maxByOrNull { it.second }
            ?.first

        if (extendable != null) {
            val now = clock.now()
            val updated = extendable.copy(
                moves = fixUci.joinToString(" "),
                chinese = fixChinese.joinToString(" "),
                updatedAt = now,
            )
            val added = tx.run {
                repertoire.update(updated)
                val f = factory(rank)
                val cs = f.fromMoves(updated.name, updated.startFen, fixMoves, gap.side, false, now, CardSources.REPERTOIRE, updated.id) +
                    if (withMirror) f.fromMoves(updated.name, updated.startFen, fixMoves, gap.side, true, now, CardSources.REPERTOIRE, updated.id) else emptyList()
                cards.insertAll(cs).count { it > 0 }
            }
            return GapFixResult(updated.name, added, usedCourseLine = false, alreadyCovered = false)
        }

        // 3. 新建干净的 gap_fix 谱线并建卡
        val ref = "gap:$sideStr:${gap.posKey}:${gap.recommendedMove?.uci.orEmpty()}"
        val existingByRef = repertoire.bySourceRef("gap_fix", ref)
        if (existingByRef != null && existingByRef.pruned) setPruned(existingByRef.id, false)
        val entity = RepertoireEntity(
            name = lineName,
            side = sideStr,
            startFen = com.yijie.xiangqi.core.Position.START_FEN,
            moves = fixUci.joinToString(" "),
            chinese = fixChinese.joinToString(" "),
            source = "gap_fix",
            sourceRef = ref,
        )
        val (_, added) = addRepertoireLine(entity, rank, withMirror)
        return GapFixResult(lineName, added, usedCourseLine = false, alreadyCovered = false)
    }

    private fun lineCoversGap(line: BookLine, side: Side, targetPosKey: Long): Boolean {
        val pos = runCatching { Fen.parse(line.startFen, strict = false) }.getOrNull() ?: return false
        for (m in line.moves) {
            if (!pos.isLegal(m)) break
            if (pos.sideToMove == side && pos.canonicalKey == targetPosKey) return true
            pos.makeMove(m)
        }
        return false
    }

    private fun buildGapFixName(gap: RepertoireGap): String {
        val base = gap.openingLabel?.takeIf { it.isNotBlank() } ?: "开局补漏"
        val trig = gap.opponentTriggerChinese?.let { "应$it" }.orEmpty()
        val rec = gap.recommendedChinese?.let { "→$it" }.orEmpty()
        return "$base · $trig$rec".trimEnd(' ', '·')
    }

    /** 剪枝 / 恢复开局库中的一条线（同时暂停 / 恢复其卡片）。 */
    suspend fun setPruned(lineId: Long, pruned: Boolean) = tx.run {
        val l = repertoire.get(lineId) ?: return@run
        repertoire.update(l.copy(pruned = pruned, updatedAt = clock.now()))
        if (l.source == "knowledge") {
            val ref = l.sourceRef.split(':').getOrNull(1)?.toLongOrNull()
            if (ref != null) cards.setSuspended(CardSources.LINE, ref, pruned)
        } else {
            cards.setSuspended(CardSources.REPERTOIRE, lineId, pruned)
        }
    }

    suspend fun addTrap(trap: Trap, rank: Rank, withMirror: Boolean = false): Int {
        val now = clock.now()
        val f = factory(rank)
        val cs = f.fromTrap(trap, false, now) + if (withMirror) f.fromTrap(trap, true, now) else emptyList()
        return cards.insertAll(cs).count { it > 0 }
    }

    suspend fun addPuzzles(puzzles: List<Puzzle>, rank: Rank): Int {
        val now = clock.now()
        val f = factory(rank)
        return cards.insertAll(puzzles.map { f.fromPuzzle(it, false, now) }).count { it > 0 }
    }

    suspend fun addEndgames(endgames: List<Endgame>, rank: Rank): Int {
        val now = clock.now()
        val f = factory(rank)
        return cards.insertAll(endgames.filter { it.pv.isNotEmpty() }.map { f.fromEndgame(it, now) }).count { it > 0 }
    }

    // ------------------------------------------------------------ 队列与作答

    /** 今日复习队列（到期卡按优先级 + 新卡穿插）。 */
    suspend fun dueQueue(limit: Int = 50, newLimit: Int = 10, mirrorRandom: Boolean = false): List<ReviewItem> {
        val now = clock.now()
        val due = cards.dueReviewed(now, limit * 4)
        val fresh = if (newLimit > 0) cards.newCards(newLimit * 4) else emptyList()
        return scheduler.queue(due, fresh, now, limit, newLimit, mirrorRandom)
    }

    /**
     * 全项今日复习队列（与 Tab 1 共用每日新卡限流与今日已学扣减）：
     * 到期复习卡全数优先放行，新卡受 `(dailyNewLimit - 今日全项已学新卡).coerceAtLeast(0) + extraNew` 约束。
     */
    suspend fun dueQueueWithQuota(
        dailyNewLimit: Int,
        limit: Int = 50,
        mirrorRandom: Boolean = false,
        extraNew: Int = 0,
    ): DrillBatch = drillWithQuota(
        kinds = CardKind.entries.toSet(),
        dailyNewLimit = dailyNewLimit,
        limit = limit,
        mirrorRandom = mirrorRandom,
        extraNew = extraNew,
    )

    /** 专项训练（如飞刀快反、错题、残局）：到期复习卡优先，新卡受 [newLimit] 控制（默认不单独限流）。 */
    suspend fun drill(
        kinds: Set<CardKind>,
        limit: Int = 20,
        mirrorRandom: Boolean = false,
        newLimit: Int? = null,
    ): List<ReviewItem> {
        val now = clock.now()
        val ks = kinds.map { it.name }
        val effectiveNew = (newLimit ?: limit).coerceAtLeast(0)
        val reviewed = cards.dueReviewedOfKinds(ks, now, limit * 4)
        val fresh = if (effectiveNew > 0) cards.newCardsOfKinds(ks, effectiveNew * 4) else emptyList()
        return scheduler.queue(reviewed, fresh, now, limit, effectiveNew, mirrorRandom)
    }

    /** 今日已首次学习的新卡数量（按指定卡片类型统计，跨本地午夜自动归零）。 */
    suspend fun learnedNewToday(kinds: Set<CardKind>): Int =
        logs.countNewLearnedSince(kinds.map { it.name }, clock.dayStartMs())

    /**
     * 按每日新卡配额组装盲背队列：到期复习卡全部优先放行，新卡受 `(dailyNewLimit - 今日已学新卡).coerceAtLeast(0) + extraNew` 约束。
     * @param extraNew 用户显式点击「手动加练 N 张新卡」时传入正数
     */
    suspend fun drillWithQuota(
        kinds: Set<CardKind>,
        dailyNewLimit: Int,
        limit: Int = 20,
        mirrorRandom: Boolean = false,
        extraNew: Int = 0,
    ): DrillBatch {
        val now = clock.now()
        val ks = kinds.map { it.name }
        val learned = logs.countNewLearnedSince(ks, clock.dayStartMs())
        val remainingQuota = (dailyNewLimit - learned).coerceAtLeast(0)
        val allowedNew = (remainingQuota + extraNew.coerceAtLeast(0)).coerceAtMost(limit)
        val reviewed = cards.dueReviewedOfKinds(ks, now, limit * 4)
        val fresh = if (allowedNew > 0) cards.newCardsOfKinds(ks, allowedNew * 4) else emptyList()
        val items = scheduler.queue(reviewed, fresh, now, limit, allowedNew, mirrorRandom)
        val totalNewAvail = cards.countNewOfKinds(ks)
        return DrillBatch(
            items = items,
            dueCount = items.count { !it.card.memory.isNew },
            newCount = items.count { it.card.memory.isNew },
            learnedNewToday = learned,
            dailyNewLimit = dailyNewLimit,
            totalNewAvailable = totalNewAvail,
        )
    }

    /**
     * 记录一次作答：FSRS 更新、写日志、累加当日统计；答错时写入错题本，错题卡答对时标记已解决。
     */
    suspend fun submit(
        item: ReviewItem,
        playedMove: String?,
        latencyMs: Long,
        retries: Int = 0,
        usedHint: Boolean = false,
        timedOut: Boolean = false,
        cpLoss: Int? = null,
        engineAccepted: Boolean = false,
    ): ReviewOutcome {
        val now = clock.now()
        val o = scheduler.review(item, playedMove, latencyMs, now, retries, usedHint, timedOut, cpLoss, engineAccepted)
        tx.run {
            cards.update(o.card)
            logs.insert(o.log)
            val day = clock.epochDay(now)
            daily.upsert(scheduler.accumulate(day, daily.get(day), o))
            if (!o.correct && playedMove != null) {
                val pos = Fen.parse(item.fen, strict = false)
                val played = Move.parseOrNull(playedMove)
                if (played != null && pos.isLegal(played)) {
                    recordMistake(
                        MistakeEntity(
                            fen = item.fen, positionKey = pos.canonicalKey, played = playedMove, best = item.expectedMove.uci,
                            cpLoss = cpLoss ?: o.card.cpDrop, origin = "review", cardId = o.card.id,
                            createdAt = now, lastAt = now,
                        ),
                    )
                }
            }
            if (o.correct && o.card.cardKind == CardKind.MISTAKE) {
                mistakes.resolveByCard(o.card.id)
                if (o.card.source == CardSources.MISTAKE && o.card.sourceId > 0) mistakes.setResolved(o.card.sourceId, true)
            }
        }
        return o
    }

    private suspend fun recordMistake(m: MistakeEntity): Long {
        val existing = mistakes.find(m.positionKey, m.played)
        if (existing != null) {
            val nextBest = m.best?.takeIf { it.isNotBlank() } ?: existing.best
            mistakes.update(
                existing.copy(
                    count = existing.count + 1,
                    lastAt = m.lastAt,
                    resolved = false,
                    cpLoss = maxOf(existing.cpLoss, m.cpLoss),
                    winDrop = maxOf(existing.winDrop, m.winDrop),
                    best = nextBest,
                    explanation = m.explanation.ifBlank { existing.explanation },
                ),
            )
            // 3A-P1-1: 重犯刷新 MistakeEntity.best 时同步刷新已关联 MISTAKE 卡的 expectedMove，防止旧卡与新正解脱节
            syncMistakeCardExpectedMove(existing, nextBest)
            return existing.id
        }
        return mistakes.insert(m)
    }

    private suspend fun syncMistakeCardExpectedMove(existing: MistakeEntity, bestUci: String?) {
        val bestMv = bestUci?.takeIf { it.isNotBlank() }?.let(Move::parseOrNull) ?: return
        val linked = (existing.cardId?.let { cards.get(it) }
            ?: cards.bySource(CardSources.MISTAKE, existing.id).firstOrNull())
            ?.takeIf { it.cardKind == CardKind.MISTAKE }
            ?: return
        val cardPos = runCatching { Fen.parse(linked.fen, strict = false) }.getOrNull() ?: return
        val mistakePos = runCatching { Fen.parse(existing.fen, strict = false) }.getOrNull() ?: return
        val syncedExpected = when {
            Fen.format(cardPos) == Fen.format(mistakePos) && cardPos.isLegal(bestMv) -> bestMv.uci
            Fen.format(cardPos.mirrored()) == Fen.format(mistakePos) && cardPos.isLegal(bestMv.mirror()) -> bestMv.mirror().uci
            else -> null
        } ?: return
        if (syncedExpected != linked.expectedMove) {
            val mergedAlt = (linked.altMoves.split(' ').filter { it.isNotBlank() } + linked.expectedMove)
                .filter { it != syncedExpected }
                .distinct()
                .joinToString(" ")
            cards.update(linked.copy(expectedMove = syncedExpected, altMoves = mergedAlt))
        }
    }

    // ------------------------------------------------------------ 对局

    /**
     * 保存一盘对局（及复盘），累加当日对局数；用户一方的漏着 / 大漏写入错题本并生成错题卡。
     * @return 对局 id
     */
    suspend fun recordGame(game: UserGameEntity, report: GameReport? = null): Long {
        val now = clock.now()
        val isPersonal = PersonalGameSources.isPersonal(game.source)
        val userSide = if (isPersonal) sideOf(game.userSide) else null
        val withAnalysis = if (report != null) applyReport(game, report, userSide) else game
        return tx.run {
            val id = games.insert(withAnalysis)
            val day = clock.epochDay(game.playedAt)
            val s = daily.get(day) ?: DailyStatEntity(day)
            daily.upsert(s.copy(games = s.games + 1))
            if (isPersonal && report != null && userSide != null) mistakesFromReport(id, report, userSide, now)
            id
        }
    }

    /** 为已保存的对局补充复盘结果（仅个人/导入且明确归属方的对局写入准确率与实战错题，防污染）。 */
    suspend fun attachAnalysis(gameId: Long, report: GameReport) = tx.run {
        val g = games.get(gameId) ?: return@run
        val isPersonal = PersonalGameSources.isPersonal(g.source)
        val side = if (isPersonal) sideOf(g.userSide) else null
        games.update(applyReport(g, report, side))
        if (isPersonal && side != null) mistakesFromReport(gameId, report, side, clock.now())
    }

    /**
     * 显性将导入/个人对局认领为“我的对局（执红/执黑）”：
     * - 持久化 `user_side`，按该方重算并写入 `accuracy / acpl / performance`；
     * - 自动将该方 `?`/`??` 漏着写入错题本与 FSRS，直通首页「昨日大漏复仇战」；
     * - 严禁认领非个人来源（如 `"study"` / `"master"` / `"pack:*"`），返回 false 彻底防污染。
     */
    suspend fun claimGameSide(gameId: Long, userSide: Side, report: GameReport? = null): Boolean = tx.run {
        val g = games.get(gameId) ?: return@run false
        if (!PersonalGameSources.isPersonal(g.source)) return@run false
        val sideStr = if (userSide == Side.RED) "red" else "black"
        val base = g.copy(userSide = sideStr)
        if (report != null) {
            games.update(applyReport(base, report, userSide))
            mistakesFromReport(gameId, report, userSide, clock.now())
            return@run true
        }
        val stored = g.analysisJson?.let { GameAnalysisJson.decode(it) }
        if (stored != null) {
            val sideStats = if (userSide == Side.RED) stored.red else stored.black
            val sidePlies = stored.plies.count { it.mover == sideStr }
            val reliable = sideStats.performance != Performance.UNRELIABLE_LABEL && sidePlies >= Performance.MIN_MOVES
            games.update(
                base.copy(
                    accuracy = if (reliable) sideStats.accuracy else null,
                    acpl = sideStats.acpl,
                    performance = sideStats.performance,
                ),
            )
            mistakesFromStored(gameId, stored, userSide, clock.now())
        } else {
            games.update(base)
        }
        true
    }

    /**
     * 识盘 / 摆盘 1 键收入复仇错题：写入 `mistakes` 并建 FSRS 错题卡，直接冒泡到首页「昨日大漏复仇战」。
     * @return 写入/更新后的错题 id；局面或着法不合法时返回 null。
     */
    suspend fun recordRevengeMistake(
        fen: String,
        bestMove: Move,
        playedMove: Move? = null,
        cpLoss: Int = 450,
        winDrop: Double = 0.22,
        origin: String = MistakeOrigins.OCR,
        explanation: String = "",
    ): Long? = tx.run {
        val pos = runCatching { Fen.parse(fen, strict = false) }.getOrNull() ?: return@run null
        if (!pos.isLegal(bestMove)) return@run null
        val playedUci = playedMove?.takeIf { pos.isLegal(it) }?.uci.orEmpty()
        val now = clock.now()
        val normalizedFen = Fen.format(pos)
        val m = MistakeEntity(
            fen = normalizedFen,
            positionKey = pos.canonicalKey,
            played = playedUci,
            best = bestMove.uci,
            cpLoss = cpLoss.coerceAtLeast(250),
            winDrop = winDrop.coerceIn(0.0, 1.0),
            origin = origin,
            explanation = explanation,
            createdAt = now,
            lastAt = now,
        )
        val id = recordMistake(m)
        val card = CardFactory(Rank.L5).fromMistake(m.copy(id = id), now)
        if (card != null) {
            val cardId = cards.insertAll(listOf(card)).firstOrNull() ?: -1L
            if (cardId > 0) mistakes.linkCard(id, cardId)
        }
        id
    }

    private fun applyReport(g: UserGameEntity, r: GameReport, side: Side?): UserGameEntity {
        val stats = when (side) { Side.RED -> r.red; Side.BLACK -> r.black; null -> null }
        return g.copy(
            analysisJson = GameAnalysisJson.encode(r),
            // 己方着法过少（如开局即认输）不计入准确率，避免抬高“复盘精准”维度
            accuracy = stats?.takeIf { it.performance.reliable }?.accuracy,
            acpl = stats?.acpl,
            performance = stats?.performance?.label,
        )
    }

    private suspend fun mistakesFromReport(gameId: Long, r: GameReport, side: Side, now: Long) {
        val f = CardFactory(Rank.L5)
        for (p in r.plies) {
            if (p.mover != side || (p.badge != MoveBadge.MISTAKE && p.badge != MoveBadge.BLUNDER)) continue
            val pos = Fen.parse(p.fenBefore, strict = false)
            val m = MistakeEntity(
                fen = p.fenBefore, positionKey = pos.canonicalKey, played = p.move.uci, best = p.bestMove?.uci,
                cpLoss = p.cpLoss, winDrop = p.winDrop, origin = "game", gameId = gameId, ply = p.ply,
                explanation = p.explanation?.text.orEmpty(), createdAt = now, lastAt = now,
            )
            val id = recordMistake(m)
            val card = f.fromMistake(m.copy(id = id), now) ?: continue
            val cardId = cards.insertAll(listOf(card)).firstOrNull() ?: -1L
            // 关联错题与错题卡（卡片已存在时 insert 返回 -1，保留原关联）
            if (cardId > 0) mistakes.linkCard(id, cardId)
        }
        val day = clock.epochDay(now)
        val s = daily.get(day) ?: DailyStatEntity(day)
        val n = r.plies.count { it.mover == side && (it.badge == MoveBadge.MISTAKE || it.badge == MoveBadge.BLUNDER) }
        if (n > 0) daily.upsert(s.copy(mistakes = s.mistakes + n))
    }

    private suspend fun mistakesFromStored(gameId: Long, stored: StoredAnalysis, side: Side, now: Long) {
        val pos = runCatching { Fen.parse(stored.startFen, strict = false) }.getOrNull() ?: return
        val sideStr = sideValue(side)
        val f = CardFactory(Rank.L5)
        var added = 0
        for (p in stored.plies) {
            val fenBefore = Fen.format(pos)
            val move = runCatching { Move.parse(p.move) }.getOrNull()
            if (p.mover == sideStr && (p.badge == MoveBadge.MISTAKE.name || p.badge == MoveBadge.BLUNDER.name)) {
                val m = MistakeEntity(
                    fen = fenBefore,
                    positionKey = pos.canonicalKey,
                    played = p.move,
                    best = p.best,
                    cpLoss = p.cpLoss,
                    winDrop = (p.winBefore - p.winAfter).coerceIn(0.0, 1.0),
                    origin = MistakeOrigins.GAME,
                    gameId = gameId,
                    ply = p.ply,
                    explanation = p.explanation.orEmpty(),
                    createdAt = now,
                    lastAt = now,
                )
                val id = recordMistake(m)
                val card = f.fromMistake(m.copy(id = id), now)
                if (card != null) {
                    val cardId = cards.insertAll(listOf(card)).firstOrNull() ?: -1L
                    if (cardId > 0) mistakes.linkCard(id, cardId)
                }
                added++
            }
            if (move != null && pos.isLegal(move)) pos.makeMove(move) else break
        }
        if (added > 0) {
            val day = clock.epochDay(now)
            val s = daily.get(day) ?: DailyStatEntity(day)
            daily.upsert(s.copy(mistakes = s.mistakes + added))
        }
    }

    // ------------------------------------------------------------ 观察

    fun observeDueCount(now: Long = clock.now()): Flow<Int> = cards.observeDueCount(now)
    fun observeNewCount(): Flow<Int> = cards.observeNewCount()
    fun observeHeatmap(days: Int = 365): Flow<List<DailyStatEntity>> = daily.observeFrom(clock.epochDay() - days + 1)
    fun observeToday(): Flow<DailyStatEntity?> = daily.observeDay(clock.epochDay())
    fun observeOpenMistakes(): Flow<List<MistakeEntity>> = mistakes.observeOpen()
    fun observeCardsOfKind(kind: CardKind): Flow<List<CardEntity>> = cards.observeByKind(kind.name)

    // ------------------------------------------------------------ 错题本

    /** 手动标记错题已掌握 / 重新打开。 */
    suspend fun setMistakeResolved(id: Long, resolved: Boolean) = mistakes.setResolved(id, resolved)

    /**
     * 把一条错题变成可作答、可提交 FSRS 的复习项：
     * 已关联卡片（实战错题卡 / 练习原卡）时直接取用，局面与错题一致（或为镜像）；
     * 否则用最佳着为该局面新建一张错题卡并关联。没有最佳着或局面不一致时返回 null。
     */
    suspend fun mistakeReviewItem(m: MistakeEntity): ReviewItem? {
        val target = Fen.parse(m.fen, strict = false)
        m.cardId?.let { cards.get(it) }?.let { card ->
            val cardPos = Fen.parse(card.fen, strict = false)
            if (Fen.format(cardPos) == Fen.format(target)) return withMistakeBest(scheduler.item(card, 0.0, false), m)
            if (Fen.format(cardPos.mirrored()) == Fen.format(target)) return withMistakeBest(scheduler.item(card, 0.0, true), m)
        }
        val existing = cards.bySource(CardSources.MISTAKE, m.id).firstOrNull()
        if (existing != null) {
            val cardPos = Fen.parse(existing.fen, strict = false)
            val flipped = Fen.format(cardPos) != Fen.format(target) && Fen.format(cardPos.mirrored()) == Fen.format(target)
            return withMistakeBest(scheduler.item(existing, 0.0, flipped), m)
        }
        val card = CardFactory(Rank.L5).fromMistake(m, clock.now()) ?: return null
        val id = cards.insertAll(listOf(card)).firstOrNull()?.takeIf { it > 0 } ?: return null
        mistakes.linkCard(m.id, id)
        return withMistakeBest(scheduler.item(card.copy(id = id), 0.0, false), m)
    }

    /** 3A-P1-1: 兼容旧数据中 CardEntity.expectedMove 与 MistakeEntity.best 脱节，将最新合法正解合并进 accepted。 */
    private fun withMistakeBest(item: ReviewItem, m: MistakeEntity): ReviewItem {
        val best = m.best?.takeIf { it.isNotBlank() }?.let(Move::parseOrNull) ?: return item
        val pos = runCatching { Fen.parse(item.fen, strict = false) }.getOrNull() ?: return item
        if (!pos.isLegal(best) || best.uci in item.accepted) return item
        return item.copy(accepted = item.accepted + best.uci)
    }

    /** 连续打卡天数（今天或昨天起算）。 */
    suspend fun streak(): Int {
        val days = daily.activeDays(400)
        if (days.isEmpty()) return 0
        val today = clock.epochDay()
        var expect = if (days.first() == today) today else today - 1
        var n = 0
        for (d in days) {
            if (d == expect) { n++; expect-- } else if (d < expect) break
        }
        return n
    }

    // ------------------------------------------------------------ 飞刀卡（飞刀实验室）

    /** 某飞刀已建的卡片：TRAP 痛击卡（step 0）与 COUNTER_TRAP 安全着卡（step 1），含镜像版本。 */
    suspend fun trapCards(trapId: Long): List<CardEntity> = cards.bySource(CardSources.TRAP, trapId)

    /** 确保飞刀已建卡（首次练习即自动加入 FSRS），返回其全部卡片。幂等。 */
    suspend fun ensureTrapCards(trap: Trap, rank: Rank): List<CardEntity> {
        val existing = trapCards(trap.id)
        val expected = if (trap.safeMove != null) 2 else 1
        if (existing.count { !it.mirrored } < expected) addTrap(trap, rank)
        return trapCards(trap.id)
    }

    /** 把卡片包装为待作答题目（不镜像，优先级按当前时间计算）。 */
    fun reviewItemOf(card: CardEntity): ReviewItem = scheduler.item(card, scheduler.priority(card, clock.now()), false)

    // ------------------------------------------------------------ 专项训练（进阶实战）

    /**
     * 取某来源条目（题目 / 残局）的正向卡片作答项，供专项闯关把结果写回 FSRS；
     * 条目尚未建卡时返回 null（调用方先 [addPuzzles] / [addEndgames]）。
     */
    suspend fun reviewItemFor(source: String, sourceId: Long): ReviewItem? =
        cards.bySource(source, sourceId).firstOrNull { !it.mirrored }?.let { scheduler.item(it, 0.0, false) }

    /**
     * 一键收入错题：把对局关键着（脱谱点 / 致命转折点等）写入错题本并生成错题卡进入 FSRS 队列。
     * 同一局面同一错着只记一条（累加次数）；卡片已存在时不重复建卡。
     */
    suspend fun addMistakeCards(items: List<MistakeEntity>): MistakeCardsResult = tx.run {
        val now = clock.now()
        val f = CardFactory(Rank.L5)
        var created = 0
        var existing = 0
        var skipped = 0
        for (m in items) {
            val id = recordMistake(m)
            val card = f.fromMistake(m.copy(id = id), now)
            if (card == null) { skipped++; continue }
            val cardId = cards.insertAll(listOf(card)).firstOrNull() ?: -1L
            if (cardId > 0) {
                mistakes.linkCard(id, cardId)
                created++
            } else {
                existing++
            }
        }
        MistakeCardsResult(created, existing, skipped)
    }
}

/** [TrainingRepository.addMistakeCards] 的结果：新建卡数 / 已在队列中的卡数 / 无最佳着法而跳过的条数。 */
data class MistakeCardsResult(val created: Int, val existing: Int, val skipped: Int) {
    val total: Int get() = created + existing
}

/** [TrainingRepository.addGapFix] 的一键补漏结果。 */
data class GapFixResult(
    val lineName: String,
    val addedCards: Int,
    val usedCourseLine: Boolean,
    val alreadyCovered: Boolean,
)

/** [TrainingRepository.drillWithQuota] 的结果，附带当日新卡配额与剩余可学新卡信息。 */
data class DrillBatch(
    val items: List<ReviewItem>,
    val dueCount: Int,
    val newCount: Int,
    val learnedNewToday: Int,
    val dailyNewLimit: Int,
    val totalNewAvailable: Int,
) {
    val remainingNewQuota: Int get() = (dailyNewLimit - learnedNewToday).coerceAtLeast(0)
    val newQuotaExhausted: Boolean get() = remainingNewQuota == 0 && totalNewAvailable > 0
}

/**
 * 冷启动 30 秒破冰引导的老用户静默豁免规则（纯函数，可单测）。
 * 只要满足以下任一条件即跳过引导并静默置位 `onboarded = true`：
 * 1. 已完成过引导（`settings.onboarded == true`）
 * 2. 已有学习卡片（`cardCount > 0`）
 * 3. 已有对局/复盘记录（`gameCount > 0`）
 * 4. 已看过至少一讲课程（`watchedLessons.isNotEmpty()`）
 * 5. 已授权本地视频目录（`!courseFolderUri.isNullOrBlank()`）
 */
object OnboardingPolicy {
    fun shouldSkip(settings: Settings, cardCount: Int, gameCount: Int): Boolean =
        settings.onboarded ||
            cardCount > 0 ||
            gameCount > 0 ||
            settings.watchedLessons.isNotEmpty() ||
            !settings.courseFolderUri.isNullOrBlank()
}
