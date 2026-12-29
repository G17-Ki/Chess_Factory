package com.yijie.xiangqi.data.user

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CardDao {
    /** 已存在（同来源/步/镜像）的卡片被忽略，返回 -1。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(cards: List<CardEntity>): List<Long>

    @Update
    suspend fun update(card: CardEntity)

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun get(id: Long): CardEntity?

    @Query("SELECT * FROM cards WHERE id = :id")
    fun observe(id: Long): Flow<CardEntity?>

    /** 到期（含新卡）候选：due <= now 或从未复习。 */
    @Query("SELECT * FROM cards WHERE suspended = 0 AND reps > 0 AND due <= :now ORDER BY due LIMIT :limit")
    suspend fun dueReviewed(now: Long, limit: Int): List<CardEntity>

    @Query("SELECT * FROM cards WHERE suspended = 0 AND reps = 0 ORDER BY encounter_freq DESC, id LIMIT :limit")
    suspend fun newCards(limit: Int): List<CardEntity>

    @Query("SELECT * FROM cards WHERE suspended = 0 AND kind IN (:kinds) AND (reps = 0 OR due <= :now) ORDER BY due LIMIT :limit")
    suspend fun dueOfKinds(kinds: List<String>, now: Long, limit: Int): List<CardEntity>

    @Query("SELECT * FROM cards WHERE suspended = 0 AND kind IN (:kinds) AND reps > 0 AND due <= :now ORDER BY due LIMIT :limit")
    suspend fun dueReviewedOfKinds(kinds: List<String>, now: Long, limit: Int): List<CardEntity>

    @Query("SELECT * FROM cards WHERE suspended = 0 AND kind IN (:kinds) AND reps = 0 ORDER BY encounter_freq DESC, id LIMIT :limit")
    suspend fun newCardsOfKinds(kinds: List<String>, limit: Int): List<CardEntity>

    @Query("SELECT COUNT(*) FROM cards WHERE suspended = 0 AND kind IN (:kinds) AND reps = 0")
    suspend fun countNewOfKinds(kinds: List<String>): Int

    @Query("SELECT * FROM cards ORDER BY id")
    suspend fun listAll(): List<CardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(cards: List<CardEntity>)

    @Query("DELETE FROM cards")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM cards WHERE suspended = 0 AND reps > 0 AND due <= :now")
    fun observeDueCount(now: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM cards WHERE suspended = 0 AND reps = 0")
    fun observeNewCount(): Flow<Int>

    @Query("SELECT * FROM cards WHERE kind IN (:kinds)")
    suspend fun byKinds(kinds: List<String>): List<CardEntity>

    @Query("SELECT * FROM cards WHERE source = :source AND source_id = :sourceId ORDER BY step, mirrored")
    suspend fun bySource(source: String, sourceId: Long): List<CardEntity>

    @Query("SELECT * FROM cards WHERE kind = :kind ORDER BY id")
    fun observeByKind(kind: String): Flow<List<CardEntity>>

    @Query("UPDATE cards SET suspended = :suspended WHERE source = :source AND source_id = :sourceId")
    suspend fun setSuspended(source: String, sourceId: Long, suspended: Boolean)

    @Query("DELETE FROM cards WHERE source = :source AND source_id = :sourceId")
    suspend fun deleteBySource(source: String, sourceId: Long)

    @Query("SELECT COUNT(*) FROM cards")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM cards")
    suspend fun countAll(): Int
}

@Dao
interface ReviewLogDao {
    @Insert
    suspend fun insert(log: ReviewLogEntity): Long

    @Query("SELECT * FROM review_logs WHERE kind IN (:kinds) ORDER BY at DESC LIMIT :limit")
    suspend fun recentOfKinds(kinds: List<String>, limit: Int): List<ReviewLogEntity>

    @Query("SELECT * FROM review_logs WHERE card_id = :cardId ORDER BY at")
    suspend fun forCard(cardId: Long): List<ReviewLogEntity>

    @Query("SELECT DISTINCT card_id FROM review_logs WHERE kind = :kind AND correct = 1")
    suspend fun cardsEverCorrect(kind: String): List<Long>

    @Query("SELECT * FROM review_logs WHERE at >= :since ORDER BY at DESC")
    fun observeSince(since: Long): Flow<List<ReviewLogEntity>>

    @Query("SELECT COUNT(*) FROM review_logs")
    fun observeCount(): Flow<Int>

    /** 统计自 [since] 起首次学习的卡片张数（按卡片最早作答时间去重，不受同日反复重练影响）。 */
    @Query("SELECT COUNT(*) FROM (SELECT card_id FROM review_logs WHERE kind IN (:kinds) GROUP BY card_id HAVING MIN(at) >= :since)")
    suspend fun countNewLearnedSince(kinds: List<String>, since: Long): Int

    @Query("SELECT * FROM review_logs ORDER BY id")
    suspend fun listAll(): List<ReviewLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(logs: List<ReviewLogEntity>)

    @Query("DELETE FROM review_logs")
    suspend fun deleteAll()
}

@Dao
interface RepertoireDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(line: RepertoireEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(lines: List<RepertoireEntity>): List<Long>

    @Update
    suspend fun update(line: RepertoireEntity)

    @Query("SELECT * FROM repertoire WHERE id = :id")
    suspend fun get(id: Long): RepertoireEntity?

    @Query("SELECT * FROM repertoire WHERE source = :source AND source_ref = :ref")
    suspend fun bySourceRef(source: String, ref: String): RepertoireEntity?

    @Query("SELECT * FROM repertoire ORDER BY side, system_id, name")
    fun observeAll(): Flow<List<RepertoireEntity>>

    @Query("SELECT * FROM repertoire WHERE side = :side AND pruned = 0 ORDER BY system_id, name")
    fun observeBySide(side: String): Flow<List<RepertoireEntity>>

    @Query("SELECT * FROM repertoire WHERE preset = :preset")
    suspend fun byPreset(preset: String): List<RepertoireEntity>

    @Query("SELECT * FROM repertoire WHERE pruned = 0")
    suspend fun active(): List<RepertoireEntity>

    @Query("DELETE FROM repertoire WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMoves(moves: List<RepertoireMoveEntity>)

    @Query("SELECT * FROM repertoire_moves WHERE position_key = :key ORDER BY (win + draw + loss) DESC")
    suspend fun movesAt(key: Long): List<RepertoireMoveEntity>

    @Query("SELECT * FROM repertoire_moves")
    suspend fun listAllMoves(): List<RepertoireMoveEntity>

    @Query("SELECT DISTINCT book FROM repertoire_moves ORDER BY book")
    fun observeBooks(): Flow<List<String>>

    @Query("DELETE FROM repertoire_moves WHERE book = :book")
    suspend fun deleteBook(book: String)

    @Query("SELECT * FROM repertoire ORDER BY id")
    suspend fun listAll(): List<RepertoireEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(lines: List<RepertoireEntity>)

    @Query("DELETE FROM repertoire")
    suspend fun deleteAll()
}

@Dao
interface UserGameDao {
    @Insert
    suspend fun insert(game: UserGameEntity): Long

    @Insert
    suspend fun insertAll(games: List<UserGameEntity>): List<Long>

    @Update
    suspend fun update(game: UserGameEntity)

    @Query("SELECT * FROM user_games WHERE id = :id")
    suspend fun get(id: Long): UserGameEntity?

    @Query("SELECT * FROM user_games WHERE id = :id")
    fun observe(id: Long): Flow<UserGameEntity?>

    @Query("SELECT * FROM user_games ORDER BY played_at DESC")
    fun observeAll(): Flow<List<UserGameEntity>>

    @Query("SELECT * FROM user_games WHERE source = :source ORDER BY played_at DESC")
    fun observeBySource(source: String): Flow<List<UserGameEntity>>

    @Query("SELECT * FROM user_games WHERE accuracy IS NOT NULL AND user_side IS NOT NULL ORDER BY played_at DESC LIMIT :limit")
    suspend fun recentAnalyzed(limit: Int): List<UserGameEntity>

    /** 仅限个人实战/认领导入且有可靠准确率的对局（隔离名局/打谱/扩展包）。 */
    @Query(
        "SELECT * FROM user_games WHERE source IN (:sources) AND accuracy IS NOT NULL AND user_side IS NOT NULL " +
            "ORDER BY played_at DESC LIMIT :limit",
    )
    suspend fun recentPersonalWithAccuracy(sources: List<String>, limit: Int): List<UserGameEntity>

    /** 仅限个人实战/认领导入且含完整复盘 JSON 的对局（供跨盘涨棋体检）。 */
    @Query(
        "SELECT * FROM user_games WHERE source IN (:sources) AND user_side IS NOT NULL AND analysis_json IS NOT NULL " +
            "ORDER BY played_at DESC LIMIT :limit",
    )
    suspend fun recentPersonalAnalyzed(sources: List<String>, limit: Int): List<UserGameEntity>

    /** 仅限个人实战/认领导入的对局（无论是否已复盘，供武器库开局盲区扫描仪实战 ×3 加权）。 */
    @Query(
        "SELECT * FROM user_games WHERE source IN (:sources) AND user_side IS NOT NULL " +
            "ORDER BY played_at DESC LIMIT :limit",
    )
    suspend fun recentPersonalGames(sources: List<String>, limit: Int): List<UserGameEntity>

    @Query(
        "SELECT * FROM user_games WHERE source IN (:sources) AND user_side IS NOT NULL AND analysis_json IS NOT NULL " +
            "ORDER BY played_at DESC LIMIT :limit",
    )
    fun observePersonalAnalyzed(sources: List<String>, limit: Int = 20): Flow<List<UserGameEntity>>

    @Query("SELECT COUNT(*) FROM user_games")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM user_games")
    suspend fun countAll(): Int

    @Query("DELETE FROM user_games WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM user_games ORDER BY id")
    suspend fun listAll(): List<UserGameEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(games: List<UserGameEntity>)

    @Query("DELETE FROM user_games")
    suspend fun deleteAll()
}

@Dao
interface MistakeDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(m: MistakeEntity): Long

    @Update
    suspend fun update(m: MistakeEntity)

    @Query("SELECT * FROM mistakes WHERE position_key = :key AND played = :played")
    suspend fun find(key: Long, played: String): MistakeEntity?

    @Query("SELECT * FROM mistakes WHERE resolved = 0 ORDER BY last_at DESC")
    fun observeOpen(): Flow<List<MistakeEntity>>

    @Query("SELECT * FROM mistakes ORDER BY last_at DESC")
    fun observeAll(): Flow<List<MistakeEntity>>

    @Query("UPDATE mistakes SET resolved = :resolved WHERE id = :id")
    suspend fun setResolved(id: Long, resolved: Boolean)

    @Query("UPDATE mistakes SET resolved = 1 WHERE card_id = :cardId")
    suspend fun resolveByCard(cardId: Long)

    @Query("UPDATE mistakes SET card_id = :cardId WHERE id = :id")
    suspend fun linkCard(id: Long, cardId: Long)

    @Query("SELECT * FROM mistakes ORDER BY id")
    suspend fun listAll(): List<MistakeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MistakeEntity>)

    @Query("DELETE FROM mistakes")
    suspend fun deleteAll()
}

@Dao
interface DailyStatDao {
    @Query("SELECT * FROM daily_stats WHERE day = :day")
    suspend fun get(day: Long): DailyStatEntity?

    @Upsert
    suspend fun upsert(s: DailyStatEntity)

    @Query("SELECT * FROM daily_stats WHERE day >= :fromDay ORDER BY day")
    fun observeFrom(fromDay: Long): Flow<List<DailyStatEntity>>

    @Query("SELECT * FROM daily_stats WHERE day = :day")
    fun observeDay(day: Long): Flow<DailyStatEntity?>

    @Query("SELECT day FROM daily_stats WHERE reviews > 0 OR games > 0 ORDER BY day DESC LIMIT :limit")
    suspend fun activeDays(limit: Int): List<Long>

    @Query("SELECT * FROM daily_stats ORDER BY day")
    suspend fun listAll(): List<DailyStatEntity>

    @Upsert
    suspend fun upsertAll(items: List<DailyStatEntity>)

    @Query("DELETE FROM daily_stats")
    suspend fun deleteAll()
}

@Dao
interface ExamDao {
    @Insert
    suspend fun insert(e: ExamEntity): Long

    @Update
    suspend fun update(e: ExamEntity)

    @Query("SELECT * FROM exams WHERE id = :id")
    suspend fun get(id: Long): ExamEntity?

    @Query("SELECT * FROM exams ORDER BY started_at DESC")
    fun observeAll(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams WHERE finished_at IS NULL ORDER BY started_at DESC LIMIT 1")
    suspend fun active(): ExamEntity?

    @Query("SELECT * FROM exams WHERE passed = 1 ORDER BY finished_at DESC")
    suspend fun passed(): List<ExamEntity>

    @Query("SELECT * FROM exams ORDER BY id")
    suspend fun listAll(): List<ExamEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ExamEntity>)

    @Query("DELETE FROM exams")
    suspend fun deleteAll()
}

@Dao
interface WeaponDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(w: WeaponEntity): Long

    @Query("SELECT * FROM weapons ORDER BY created_at DESC")
    fun observeAll(): Flow<List<WeaponEntity>>

    @Query("SELECT * FROM weapons WHERE position_key = :key")
    suspend fun at(key: Long): List<WeaponEntity>

    @Query("DELETE FROM weapons WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM weapons ORDER BY id")
    suspend fun listAll(): List<WeaponEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<WeaponEntity>)

    @Query("DELETE FROM weapons")
    suspend fun deleteAll()
}
