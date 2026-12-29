package com.yijie.xiangqi.data.testutil

import com.yijie.xiangqi.data.user.CardDao
import com.yijie.xiangqi.data.user.CardEntity
import com.yijie.xiangqi.data.user.DailyStatDao
import com.yijie.xiangqi.data.user.DailyStatEntity
import com.yijie.xiangqi.data.user.ExamDao
import com.yijie.xiangqi.data.user.ExamEntity
import com.yijie.xiangqi.data.user.MistakeDao
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.RepertoireDao
import com.yijie.xiangqi.data.user.RepertoireEntity
import com.yijie.xiangqi.data.user.RepertoireMoveEntity
import com.yijie.xiangqi.data.user.ReviewLogDao
import com.yijie.xiangqi.data.user.ReviewLogEntity
import com.yijie.xiangqi.data.user.UserGameDao
import com.yijie.xiangqi.data.user.UserGameEntity
import com.yijie.xiangqi.data.user.WeaponDao
import com.yijie.xiangqi.data.user.WeaponEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * 内存版 DAO（语义与 Room 查询一致），用于在纯 JVM 中测试仓库逻辑。
 * 每张表一个 MutableStateFlow<Map<id, row>>，观察类查询由其派生。
 */
private class Table<T>(private val idOf: (T) -> Long, private val withId: (T, Long) -> T) {
    val rows = MutableStateFlow<Map<Long, T>>(emptyMap())
    private var next = 1L
    fun all(): List<T> = rows.value.values.toList()
    fun get(id: Long): T? = rows.value[id]
    fun insert(t: T): Long {
        val id = idOf(t).takeIf { it != 0L } ?: next++
        if (id >= next) next = id + 1
        rows.value = rows.value + (id to withId(t, id))
        return id
    }
    fun update(t: T) { val id = idOf(t); if (rows.value.containsKey(id)) rows.value = rows.value + (id to t) }
    fun delete(pred: (T) -> Boolean) { rows.value = rows.value.filterValues { !pred(it) } }
    fun clear() { rows.value = emptyMap() }
    fun replaceAll(f: (T) -> T) { rows.value = rows.value.mapValues { f(it.value) } }
}

class FakeCardDao : CardDao {
    private val t = Table<CardEntity>({ it.id }, { c, id -> c.copy(id = id) })
    fun all() = t.all()
    override suspend fun listAll() = t.all()
    override suspend fun insertAll(cards: List<CardEntity>): List<Long> = cards.map { c ->
        if (t.all().any { it.source == c.source && it.sourceId == c.sourceId && it.step == c.step && it.mirrored == c.mirrored }) -1L else t.insert(c)
    }
    override suspend fun upsertAll(cards: List<CardEntity>) { cards.forEach { t.insert(it) } }
    override suspend fun deleteAll() = t.clear()
    override suspend fun update(card: CardEntity) = t.update(card)
    override suspend fun get(id: Long) = t.get(id)
    override fun observe(id: Long): Flow<CardEntity?> = t.rows.map { it[id] }
    override suspend fun dueReviewed(now: Long, limit: Int) =
        t.all().filter { !it.suspended && it.reps > 0 && it.due <= now }.sortedBy { it.due }.take(limit)
    override suspend fun newCards(limit: Int) =
        t.all().filter { !it.suspended && it.reps == 0 }.sortedWith(compareByDescending<CardEntity> { it.encounterFreq }.thenBy { it.id }).take(limit)
    override suspend fun dueOfKinds(kinds: List<String>, now: Long, limit: Int) =
        t.all().filter { !it.suspended && it.kind in kinds && (it.reps == 0 || it.due <= now) }.sortedBy { it.due }.take(limit)
    override suspend fun dueReviewedOfKinds(kinds: List<String>, now: Long, limit: Int) =
        t.all().filter { !it.suspended && it.kind in kinds && it.reps > 0 && it.due <= now }.sortedBy { it.due }.take(limit)
    override suspend fun newCardsOfKinds(kinds: List<String>, limit: Int) =
        t.all().filter { !it.suspended && it.kind in kinds && it.reps == 0 }.sortedWith(compareByDescending<CardEntity> { it.encounterFreq }.thenBy { it.id }).take(limit)
    override suspend fun countNewOfKinds(kinds: List<String>) =
        t.all().count { !it.suspended && it.kind in kinds && it.reps == 0 }
    override fun observeDueCount(now: Long) = t.rows.map { m -> m.values.count { !it.suspended && it.reps > 0 && it.due <= now } }
    override fun observeNewCount() = t.rows.map { m -> m.values.count { !it.suspended && it.reps == 0 } }
    override suspend fun byKinds(kinds: List<String>) = t.all().filter { it.kind in kinds }
    override suspend fun bySource(source: String, sourceId: Long) =
        t.all().filter { it.source == source && it.sourceId == sourceId }.sortedWith(compareBy({ it.step }, { it.mirrored }))
    override fun observeByKind(kind: String) = t.rows.map { m -> m.values.filter { it.kind == kind }.sortedBy { it.id } }
    override suspend fun setSuspended(source: String, sourceId: Long, suspended: Boolean) =
        t.replaceAll { if (it.source == source && it.sourceId == sourceId) it.copy(suspended = suspended) else it }
    override suspend fun deleteBySource(source: String, sourceId: Long) = t.delete { it.source == source && it.sourceId == sourceId }
    override fun observeCount() = t.rows.map { it.size }
    override suspend fun countAll() = t.all().size
}

class FakeReviewLogDao : ReviewLogDao {
    private val t = Table<ReviewLogEntity>({ it.id }, { c, id -> c.copy(id = id) })
    fun all() = t.all()
    override suspend fun listAll() = t.all()
    override suspend fun insert(log: ReviewLogEntity) = t.insert(log)
    override suspend fun upsertAll(logs: List<ReviewLogEntity>) { logs.forEach { t.insert(it) } }
    override suspend fun deleteAll() = t.clear()
    override suspend fun recentOfKinds(kinds: List<String>, limit: Int) = t.all().filter { it.kind in kinds }.sortedByDescending { it.at }.take(limit)
    override suspend fun forCard(cardId: Long) = t.all().filter { it.cardId == cardId }.sortedBy { it.at }
    override suspend fun cardsEverCorrect(kind: String) = t.all().filter { it.kind == kind && it.correct }.map { it.cardId }.distinct()
    override fun observeSince(since: Long) = t.rows.map { m -> m.values.filter { it.at >= since }.sortedByDescending { it.at } }
    override fun observeCount() = t.rows.map { it.size }
    override suspend fun countNewLearnedSince(kinds: List<String>, since: Long): Int =
        t.all().filter { it.kind in kinds }.groupBy { it.cardId }.count { (_, list) -> (list.minOfOrNull { it.at } ?: 0L) >= since }
}

class FakeRepertoireDao : RepertoireDao {
    private val t = Table<RepertoireEntity>({ it.id }, { c, id -> c.copy(id = id) })
    private val mv = Table<RepertoireMoveEntity>({ it.id }, { c, id -> c.copy(id = id) })
    fun all() = t.all()
    override suspend fun listAll() = t.all()
    fun moves() = mv.all()
    override suspend fun insert(line: RepertoireEntity): Long =
        if (t.all().any { it.source == line.source && it.sourceRef == line.sourceRef }) -1L else t.insert(line)
    override suspend fun insertAll(lines: List<RepertoireEntity>) = lines.map { insert(it) }
    override suspend fun upsertAll(lines: List<RepertoireEntity>) { lines.forEach { t.insert(it) } }
    override suspend fun deleteAll() = t.clear()
    override suspend fun update(line: RepertoireEntity) = t.update(line)
    override suspend fun get(id: Long) = t.get(id)
    override suspend fun bySourceRef(source: String, ref: String) = t.all().firstOrNull { it.source == source && it.sourceRef == ref }
    override fun observeAll() = t.rows.map { m -> m.values.sortedWith(compareBy({ it.side }, { it.systemId }, { it.name })) }
    override fun observeBySide(side: String) = t.rows.map { m -> m.values.filter { it.side == side && !it.pruned } }
    override suspend fun byPreset(preset: String) = t.all().filter { it.preset == preset }
    override suspend fun active() = t.all().filter { !it.pruned }
    override suspend fun delete(id: Long) = t.delete { it.id == id }
    override suspend fun upsertMoves(moves: List<RepertoireMoveEntity>) {
        for (m in moves) {
            // 与 Room REPLACE + 唯一索引 (book, position_key, move) 一致
            mv.delete { it.book == m.book && it.positionKey == m.positionKey && it.move == m.move }
            mv.insert(m)
        }
    }
    override suspend fun movesAt(key: Long) = mv.all().filter { it.positionKey == key }.sortedByDescending { it.win + it.draw + it.loss }
    override suspend fun listAllMoves() = mv.all()
    override fun observeBooks() = mv.rows.map { m -> m.values.map { it.book }.distinct().sorted() }
    override suspend fun deleteBook(book: String) = mv.delete { it.book == book }
}

class FakeUserGameDao : UserGameDao {
    private val t = Table<UserGameEntity>({ it.id }, { c, id -> c.copy(id = id) })
    fun all() = t.all()
    override suspend fun listAll() = t.all()
    override suspend fun insert(game: UserGameEntity) = t.insert(game)
    override suspend fun insertAll(games: List<UserGameEntity>) = games.map { t.insert(it) }
    override suspend fun upsertAll(games: List<UserGameEntity>) { games.forEach { t.insert(it) } }
    override suspend fun deleteAll() = t.clear()
    override suspend fun update(game: UserGameEntity) = t.update(game)
    override suspend fun get(id: Long) = t.get(id)
    override fun observe(id: Long) = t.rows.map { it[id] }
    override fun observeAll() = t.rows.map { m -> m.values.sortedByDescending { it.playedAt } }
    override fun observeBySource(source: String) = t.rows.map { m -> m.values.filter { it.source == source }.sortedByDescending { it.playedAt } }
    override suspend fun recentAnalyzed(limit: Int) =
        t.all().filter { it.accuracy != null && it.userSide != null }.sortedByDescending { it.playedAt }.take(limit)
    override suspend fun recentPersonalWithAccuracy(sources: List<String>, limit: Int) =
        t.all().filter { it.source in sources && it.accuracy != null && it.userSide != null }
            .sortedByDescending { it.playedAt }.take(limit)
    override suspend fun recentPersonalGames(sources: List<String>, limit: Int) =
        t.all().filter { it.source in sources && it.userSide != null }
            .sortedByDescending { it.playedAt }.take(limit)
    override suspend fun recentPersonalAnalyzed(sources: List<String>, limit: Int) =
        t.all().filter { it.source in sources && it.userSide != null && it.analysisJson != null }
            .sortedByDescending { it.playedAt }.take(limit)
    override fun observePersonalAnalyzed(sources: List<String>, limit: Int) =
        t.rows.map { m ->
            m.values.filter { it.source in sources && it.userSide != null && it.analysisJson != null }
                .sortedByDescending { it.playedAt }.take(limit)
        }
    override fun observeCount() = t.rows.map { it.size }
    override suspend fun countAll() = t.all().size
    override suspend fun delete(id: Long) = t.delete { it.id == id }
}

class FakeMistakeDao : MistakeDao {
    private val t = Table<MistakeEntity>({ it.id }, { c, id -> c.copy(id = id) })
    fun all() = t.all()
    override suspend fun listAll() = t.all()
    override suspend fun insert(m: MistakeEntity): Long =
        if (t.all().any { it.positionKey == m.positionKey && it.played == m.played }) -1L else t.insert(m)
    override suspend fun upsertAll(items: List<MistakeEntity>) { items.forEach { t.insert(it) } }
    override suspend fun deleteAll() = t.clear()
    override suspend fun update(m: MistakeEntity) = t.update(m)
    override suspend fun find(key: Long, played: String) = t.all().firstOrNull { it.positionKey == key && it.played == played }
    override fun observeOpen() = t.rows.map { m -> m.values.filter { !it.resolved }.sortedByDescending { it.lastAt } }
    override fun observeAll() = t.rows.map { m -> m.values.sortedByDescending { it.lastAt } }
    override suspend fun setResolved(id: Long, resolved: Boolean) = t.replaceAll { if (it.id == id) it.copy(resolved = resolved) else it }
    override suspend fun resolveByCard(cardId: Long) = t.replaceAll { if (it.cardId == cardId) it.copy(resolved = true) else it }
    override suspend fun linkCard(id: Long, cardId: Long) = t.replaceAll { if (it.id == id) it.copy(cardId = cardId) else it }
}

class FakeDailyStatDao : DailyStatDao {
    val rows = MutableStateFlow<Map<Long, DailyStatEntity>>(emptyMap())
    override suspend fun listAll() = rows.value.values.sortedBy { it.day }
    override suspend fun get(day: Long) = rows.value[day]
    override suspend fun upsert(s: DailyStatEntity) { rows.value = rows.value + (s.day to s) }
    override suspend fun upsertAll(items: List<DailyStatEntity>) { items.forEach { upsert(it) } }
    override suspend fun deleteAll() { rows.value = emptyMap() }
    override fun observeFrom(fromDay: Long) = rows.map { m -> m.values.filter { it.day >= fromDay }.sortedBy { it.day } }
    override fun observeDay(day: Long) = rows.map { it[day] }
    override suspend fun activeDays(limit: Int) =
        rows.value.values.filter { it.reviews > 0 || it.games > 0 }.map { it.day }.sortedDescending().take(limit)
}

class FakeExamDao : ExamDao {
    private val t = Table<ExamEntity>({ it.id }, { c, id -> c.copy(id = id) })
    override suspend fun listAll() = t.all()
    override suspend fun insert(e: ExamEntity) = t.insert(e)
    override suspend fun upsertAll(items: List<ExamEntity>) { items.forEach { t.insert(it) } }
    override suspend fun deleteAll() = t.clear()
    override suspend fun update(e: ExamEntity) = t.update(e)
    override suspend fun get(id: Long) = t.get(id)
    override fun observeAll() = t.rows.map { m -> m.values.sortedByDescending { it.startedAt } }
    override suspend fun active() = t.all().filter { it.finishedAt == null }.maxByOrNull { it.startedAt }
    override suspend fun passed() = t.all().filter { it.passed == true }.sortedByDescending { it.finishedAt ?: 0 }
}

class FakeWeaponDao : WeaponDao {
    private val t = Table<WeaponEntity>({ it.id }, { c, id -> c.copy(id = id) })
    override suspend fun listAll() = t.all()
    override suspend fun upsert(w: WeaponEntity) = t.insert(w)
    override suspend fun upsertAll(items: List<WeaponEntity>) { items.forEach { t.insert(it) } }
    override suspend fun deleteAll() = t.clear()
    override fun observeAll() = t.rows.map { m -> m.values.sortedByDescending { it.createdAt } }
    override suspend fun at(key: Long) = t.all().filter { it.positionKey == key }
    override suspend fun delete(id: Long) = t.delete { it.id == id }
}
