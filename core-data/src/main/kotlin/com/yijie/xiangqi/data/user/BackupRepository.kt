package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.data.settings.BoardTheme
import com.yijie.xiangqi.data.settings.ClockPreset
import com.yijie.xiangqi.data.settings.DailyTrapTier
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.data.settings.SettingsRepository
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.explain.CoachTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 学习档案本地备份与恢复（JSON，明文仅含学习数据与外观/训练偏好，绝不包含 BYOK API Key）。
 */
class BackupRepository(
    private val cards: CardDao,
    private val logs: ReviewLogDao,
    private val repertoire: RepertoireDao,
    private val games: UserGameDao,
    private val mistakes: MistakeDao,
    private val daily: DailyStatDao,
    private val exams: ExamDao,
    private val weapons: WeaponDao,
    private val tx: Transactor,
    private val settings: SettingsRepository,
    private val progress: ProgressBridge = ProgressBridge.Empty,
) {
    constructor(
        db: UserDatabase,
        settings: SettingsRepository,
        progress: ProgressBridge = ProgressBridge.Empty,
    ) : this(
        db.cards(), db.reviewLogs(), db.repertoire(), db.games(), db.mistakes(),
        db.dailyStats(), db.exams(), db.weapons(), Transactor.of(db), settings, progress,
    )

    data class BackupSummary(
        val cards: Int,
        val repertoire: Int,
        val mistakes: Int,
        val games: Int,
        val dailyStats: Int,
        val exams: Int,
        val weapons: Int,
        val watchedLessons: Int,
        val puzzleRating: Int? = null,
        val solvedPuzzles: Int = 0,
        val endgameCleared: Int = 0,
        val survivalRecords: Int = 0,
    )

    suspend fun exportJson(nowMs: Long = System.currentTimeMillis()): Pair<String, BackupSummary> = withContext(Dispatchers.IO) {
        val s = settings.current()
        val prog = progress.snapshot()
        val cs = cards.listAll()
        val ls = logs.listAll()
        val reps = repertoire.listAll()
        val gs = games.listAll()
        val ms = mistakes.listAll()
        val ds = daily.listAll()
        val ex = exams.listAll()
        val ws = weapons.listAll()
        val doc = BackupDocument(
            version = BACKUP_VERSION,
            exportedAt = nowMs,
            settings = SettingsDto.from(s),
            progress = prog,
            cards = cs.map(CardDto::from),
            reviewLogs = ls.map(ReviewLogDto::from),
            repertoire = reps.map(RepertoireDto::from),
            userGames = gs.map(UserGameDto::from),
            mistakes = ms.map(MistakeDto::from),
            dailyStats = ds.map(DailyStatDto::from),
            exams = ex.map(ExamDto::from),
            weapons = ws.map(WeaponDto::from),
        )
        val summary = BackupSummary(
            cards = cs.size,
            repertoire = reps.size,
            mistakes = ms.size,
            games = gs.size,
            dailyStats = ds.size,
            exams = ex.size,
            weapons = ws.size,
            watchedLessons = s.watchedLessons.size,
            puzzleRating = prog.puzzleRating,
            solvedPuzzles = prog.solvedPuzzles.size,
            endgameCleared = prog.endgameStars.count { it.value > 0 },
            survivalRecords = prog.survivalBest.size,
        )
        json.encodeToString(doc) to summary
    }

    /**
     * 事务恢复学习档案：覆盖用户数据库各表，合并还原训练、外观设置与实战/连杀进度，
     * 刻意保留本机已加密存储的 BYOK API Key 与本地视频文件夹授权 URI；
     * 100% 向后兼容不含 `progress` 字段的旧 v1 备份文件。
     */
    suspend fun restoreJson(raw: String): BackupSummary = withContext(Dispatchers.IO) {
        val doc = json.decodeFromString<BackupDocument>(raw)
        require(doc.version in 1..BACKUP_VERSION) { "不支持的备份格式版本：v${doc.version}" }
        tx.run {
            cards.deleteAll()
            logs.deleteAll()
            repertoire.deleteAll()
            games.deleteAll()
            mistakes.deleteAll()
            daily.deleteAll()
            exams.deleteAll()
            weapons.deleteAll()
            if (doc.cards.isNotEmpty()) cards.upsertAll(doc.cards.map(CardDto::toEntity))
            if (doc.reviewLogs.isNotEmpty()) logs.upsertAll(doc.reviewLogs.map(ReviewLogDto::toEntity))
            if (doc.repertoire.isNotEmpty()) repertoire.upsertAll(doc.repertoire.map(RepertoireDto::toEntity))
            if (doc.userGames.isNotEmpty()) games.upsertAll(doc.userGames.map(UserGameDto::toEntity))
            if (doc.mistakes.isNotEmpty()) mistakes.upsertAll(doc.mistakes.map(MistakeDto::toEntity))
            if (doc.dailyStats.isNotEmpty()) daily.upsertAll(doc.dailyStats.map(DailyStatDto::toEntity))
            if (doc.exams.isNotEmpty()) exams.upsertAll(doc.exams.map(ExamDto::toEntity))
            if (doc.weapons.isNotEmpty()) weapons.upsertAll(doc.weapons.map(WeaponDto::toEntity))
        }
        val hasRestoredData = doc.cards.isNotEmpty() || doc.userGames.isNotEmpty() ||
            doc.repertoire.isNotEmpty() || doc.mistakes.isNotEmpty() || doc.progress != null
        doc.settings?.let { dto ->
            settings.update { cur -> dto.applyOnto(cur, forceOnboarded = true) }
        } ?: if (hasRestoredData) {
            settings.update { cur -> cur.copy(onboarded = true) }
        } else Unit
        doc.progress?.let { prog -> progress.restore(prog) }
        BackupSummary(
            cards = doc.cards.size,
            repertoire = doc.repertoire.size,
            mistakes = doc.mistakes.size,
            games = doc.userGames.size,
            dailyStats = doc.dailyStats.size,
            exams = doc.exams.size,
            weapons = doc.weapons.size,
            watchedLessons = doc.settings?.watchedLessons?.size ?: 0,
            puzzleRating = doc.progress?.puzzleRating,
            solvedPuzzles = doc.progress?.solvedPuzzles?.size ?: 0,
            endgameCleared = doc.progress?.endgameStars?.count { it.value > 0 } ?: 0,
            survivalRecords = doc.progress?.survivalBest?.size ?: 0,
        )
    }

    companion object {
        const val BACKUP_VERSION = 1
        private val json = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }
    }
}

@Serializable
private data class BackupDocument(
    val version: Int = 1,
    val exportedAt: Long = 0,
    val settings: SettingsDto? = null,
    val progress: ProgressSnapshot? = null,
    val cards: List<CardDto> = emptyList(),
    val reviewLogs: List<ReviewLogDto> = emptyList(),
    val repertoire: List<RepertoireDto> = emptyList(),
    val userGames: List<UserGameDto> = emptyList(),
    val mistakes: List<MistakeDto> = emptyList(),
    val dailyStats: List<DailyStatDto> = emptyList(),
    val exams: List<ExamDto> = emptyList(),
    val weapons: List<WeaponDto> = emptyList(),
)

/** 安全设置快照：严禁包含 BYOK API Key、本机 SAF URI 或本机 NNUE 绝对路径。 */
@Serializable
private data class SettingsDto(
    val cloudEnabled: Boolean = true,
    val byokBaseUrl: String = "",
    val byokModel: String = "",
    val theme: String = BoardTheme.WALNUT.name,
    val soundOn: Boolean = true,
    val soundVolume: Float = 0.8f,
    val haptics: Boolean = true,
    val volumeKeyStepping: Boolean = true,
    val showCoordinates: Boolean = true,
    val animateMoves: Boolean = true,
    val traditionalGlyphs: Boolean = true,
    val sparringRank: String = Rank.L5.name,
    val sparringStyle: String = Style.SOLID.name,
    val sparringBlunderGuard: Boolean = true,
    val sparringClock: String = ClockPreset.UNLIMITED.name,
    val sparringHideWdl: Boolean = false,
    val trainingRank: String = Rank.L5.name,
    val dailyGoal: Int = 30,
    val dailyNewCardLimit: Int = 15,
    val mirrorRandom: Boolean = false,
    val reflexTimeLimitSec: Int = 8,
    val proMode: Boolean = false,
    val coachTone: String = CoachTone.DIRECT.name,
    val onboarded: Boolean = false,
    val watchedLessons: List<String> = emptyList(),
    val learnedCourseVars: List<String> = emptyList(),
    val lastLessonId: String? = null,
    val lastCourseVarId: String? = null,
    val lastLessonWatchedDay: Long = 0L,
    val dailyTrapTier: String? = null,
    val dailyTrapSolvedDay: Long = 0L,
    val dailyTrapSolvedId: Long = 0L,
    val dailyTrapStreak: Int = 0,
    val recentDailyTraps: List<String> = emptyList(),
    val courseTreeQuizCheckpoints: String = "",
) {
    fun applyOnto(cur: Settings, forceOnboarded: Boolean = false): Settings = cur.copy(
        cloudEnabled = cloudEnabled,
        byok = cur.byok.copy(
            baseUrl = byokBaseUrl.ifBlank { cur.byok.baseUrl },
            model = byokModel.ifBlank { cur.byok.model },
            // 始终保留本机已加密存储的 apiKey，绝不从明文备份覆盖或清空
            apiKey = cur.byok.apiKey,
        ),
        theme = enumValues<BoardTheme>().firstOrNull { it.name == theme } ?: cur.theme,
        soundOn = soundOn,
        soundVolume = soundVolume,
        haptics = haptics,
        volumeKeyStepping = volumeKeyStepping,
        showCoordinates = showCoordinates,
        animateMoves = animateMoves,
        traditionalGlyphs = traditionalGlyphs,
        sparringRank = enumValues<Rank>().firstOrNull { it.name == sparringRank } ?: cur.sparringRank,
        sparringStyle = enumValues<Style>().firstOrNull { it.name == sparringStyle } ?: cur.sparringStyle,
        sparringBlunderGuard = sparringBlunderGuard,
        sparringClock = enumValues<ClockPreset>().firstOrNull { it.name == sparringClock } ?: cur.sparringClock,
        sparringHideWdl = sparringHideWdl,
        trainingRank = enumValues<Rank>().firstOrNull { it.name == trainingRank } ?: cur.trainingRank,
        dailyGoal = dailyGoal,
        dailyNewCardLimit = dailyNewCardLimit,
        mirrorRandom = mirrorRandom,
        reflexTimeLimitSec = reflexTimeLimitSec,
        proMode = proMode,
        coachTone = enumValues<CoachTone>().firstOrNull { it.name == coachTone } ?: cur.coachTone,
        onboarded = if (forceOnboarded) true else onboarded,
        watchedLessons = watchedLessons.toSet(),
        learnedCourseVars = learnedCourseVars.toSet(),
        lastLessonId = lastLessonId,
        lastCourseVarId = lastCourseVarId,
        lastLessonWatchedDay = lastLessonWatchedDay,
        dailyTrapTier = dailyTrapTier?.let { n -> DailyTrapTier.entries.firstOrNull { it.name == n } },
        dailyTrapSolvedDay = dailyTrapSolvedDay,
        dailyTrapSolvedId = dailyTrapSolvedId,
        dailyTrapStreak = dailyTrapStreak,
        recentDailyTraps = recentDailyTraps.toSet(),
        courseTreeQuizCheckpoints = courseTreeQuizCheckpoints,
    )

    companion object {
        fun from(s: Settings) = SettingsDto(
            cloudEnabled = s.cloudEnabled,
            byokBaseUrl = s.byok.baseUrl,
            byokModel = s.byok.model,
            theme = s.theme.name,
            soundOn = s.soundOn,
            soundVolume = s.soundVolume,
            haptics = s.haptics,
            volumeKeyStepping = s.volumeKeyStepping,
            showCoordinates = s.showCoordinates,
            animateMoves = s.animateMoves,
            traditionalGlyphs = s.traditionalGlyphs,
            sparringRank = s.sparringRank.name,
            sparringStyle = s.sparringStyle.name,
            sparringBlunderGuard = s.sparringBlunderGuard,
            sparringClock = s.sparringClock.name,
            sparringHideWdl = s.sparringHideWdl,
            trainingRank = s.trainingRank.name,
            dailyGoal = s.dailyGoal,
            dailyNewCardLimit = s.dailyNewCardLimit,
            mirrorRandom = s.mirrorRandom,
            reflexTimeLimitSec = s.reflexTimeLimitSec,
            proMode = s.proMode,
            coachTone = s.coachTone.name,
            onboarded = s.onboarded,
            watchedLessons = s.watchedLessons.sorted(),
            learnedCourseVars = s.learnedCourseVars.sorted(),
            lastLessonId = s.lastLessonId,
            lastCourseVarId = s.lastCourseVarId,
            lastLessonWatchedDay = s.lastLessonWatchedDay,
            dailyTrapTier = s.dailyTrapTier?.name,
            dailyTrapSolvedDay = s.dailyTrapSolvedDay,
            dailyTrapSolvedId = s.dailyTrapSolvedId,
            dailyTrapStreak = s.dailyTrapStreak,
            recentDailyTraps = s.recentDailyTraps.sorted(),
            courseTreeQuizCheckpoints = s.courseTreeQuizCheckpoints,
        )
    }
}

@Serializable
private data class CardDto(
    val id: Long, val kind: String, val source: String, val sourceId: Long, val step: Int,
    val title: String, val fen: String, val positionKey: Long, val expectedMove: String,
    val altMoves: String = "", val mirrored: Boolean = false, val userSide: String,
    val encounterFreq: Double = 0.5, val cpDrop: Int = 0, val wdlDrop: Double = 0.0,
    val itemRating: Int = 0, val stability: Double = 0.0, val difficulty: Double = 0.0,
    val reps: Int = 0, val lapses: Int = 0, val lastReview: Long = 0, val due: Long = 0,
    val meanLatencyMs: Long = 0, val suspended: Boolean = false, val createdAt: Long = 0,
) {
    fun toEntity() = CardEntity(
        id, kind, source, sourceId, step, title, fen, positionKey, expectedMove, altMoves,
        mirrored, userSide, encounterFreq, cpDrop, wdlDrop, itemRating, stability, difficulty,
        reps, lapses, lastReview, due, meanLatencyMs, suspended, createdAt,
    )
    companion object {
        fun from(c: CardEntity) = CardDto(
            c.id, c.kind, c.source, c.sourceId, c.step, c.title, c.fen, c.positionKey, c.expectedMove,
            c.altMoves, c.mirrored, c.userSide, c.encounterFreq, c.cpDrop, c.wdlDrop, c.itemRating,
            c.stability, c.difficulty, c.reps, c.lapses, c.lastReview, c.due, c.meanLatencyMs,
            c.suspended, c.createdAt,
        )
    }
}

@Serializable
private data class ReviewLogDto(
    val id: Long, val cardId: Long, val kind: String, val at: Long, val rating: Int,
    val correct: Boolean, val latencyMs: Long, val cpLoss: Int? = null, val playedMove: String? = null,
    val itemRating: Int = 0, val timedOut: Boolean = false, val stabilityAfter: Double, val dueAfter: Long,
) {
    fun toEntity() = ReviewLogEntity(id, cardId, kind, at, rating, correct, latencyMs, cpLoss, playedMove, itemRating, timedOut, stabilityAfter, dueAfter)
    companion object {
        fun from(l: ReviewLogEntity) = ReviewLogDto(l.id, l.cardId, l.kind, l.at, l.rating, l.correct, l.latencyMs, l.cpLoss, l.playedMove, l.itemRating, l.timedOut, l.stabilityAfter, l.dueAfter)
    }
}

@Serializable
private data class RepertoireDto(
    val id: Long, val name: String, val side: String, val startFen: String, val moves: String,
    val chinese: String = "", val notes: String = "", val systemId: String? = null, val preset: String? = null,
    val source: String, val sourceRef: String, val pruned: Boolean = false, val createdAt: Long = 0, val updatedAt: Long = 0,
) {
    fun toEntity() = RepertoireEntity(id, name, side, startFen, moves, chinese, notes, systemId, preset, source, sourceRef, pruned, createdAt, updatedAt)
    companion object {
        fun from(r: RepertoireEntity) = RepertoireDto(r.id, r.name, r.side, r.startFen, r.moves, r.chinese, r.notes, r.systemId, r.preset, r.source, r.sourceRef, r.pruned, r.createdAt, r.updatedAt)
    }
}

@Serializable
private data class UserGameDto(
    val id: Long, val title: String, val red: String, val black: String, val result: String,
    val startFen: String, val moves: String, val pgn: String? = null, val source: String,
    val userSide: String? = null, val rank: String? = null, val style: String? = null,
    val playedAt: Long, val analysisJson: String? = null, val accuracy: Double? = null,
    val acpl: Int? = null, val performance: String? = null,
) {
    fun toEntity() = UserGameEntity(id, title, red, black, result, startFen, moves, pgn, source, userSide, rank, style, playedAt, analysisJson, accuracy, acpl, performance)
    companion object {
        fun from(g: UserGameEntity) = UserGameDto(g.id, g.title, g.red, g.black, g.result, g.startFen, g.moves, g.pgn, g.source, g.userSide, g.rank, g.style, g.playedAt, g.analysisJson, g.accuracy, g.acpl, g.performance)
    }
}

@Serializable
private data class MistakeDto(
    val id: Long, val fen: String, val positionKey: Long, val played: String, val best: String? = null,
    val cpLoss: Int, val winDrop: Double = 0.0, val origin: String, val gameId: Long? = null,
    val cardId: Long? = null, val ply: Int = 0, val explanation: String = "", val count: Int = 1,
    val resolved: Boolean = false, val createdAt: Long, val lastAt: Long,
) {
    fun toEntity() = MistakeEntity(id, fen, positionKey, played, best, cpLoss, winDrop, origin, gameId, cardId, ply, explanation, count, resolved, createdAt, lastAt)
    companion object {
        fun from(m: MistakeEntity) = MistakeDto(m.id, m.fen, m.positionKey, m.played, m.best, m.cpLoss, m.winDrop, m.origin, m.gameId, m.cardId, m.ply, m.explanation, m.count, m.resolved, m.createdAt, m.lastAt)
    }
}

@Serializable
private data class DailyStatDto(
    val day: Long, val reviews: Int = 0, val correct: Int = 0, val newCards: Int = 0,
    val studyMs: Long = 0, val games: Int = 0, val puzzles: Int = 0, val mistakes: Int = 0,
) {
    fun toEntity() = DailyStatEntity(day, reviews, correct, newCards, studyMs, games, puzzles, mistakes)
    companion object {
        fun from(d: DailyStatEntity) = DailyStatDto(d.day, d.reviews, d.correct, d.newCards, d.studyMs, d.games, d.puzzles, d.mistakes)
    }
}

@Serializable
private data class ExamDto(
    val id: Long, val targetRank: String, val startedAt: Long, val finishedAt: Long? = null,
    val results: String = "", val gameIds: String = "", val passed: Boolean? = null, val radarJson: String = "{}",
) {
    fun toEntity() = ExamEntity(id, targetRank, startedAt, finishedAt, results, gameIds, passed, radarJson)
    companion object {
        fun from(e: ExamEntity) = ExamDto(e.id, e.targetRank, e.startedAt, e.finishedAt, e.results, e.gameIds, e.passed, e.radarJson)
    }
}

@Serializable
private data class WeaponDto(
    val id: Long, val fen: String, val positionKey: Long, val move: String, val chinese: String,
    val note: String = "", val score: Int? = null, val cloudRank: Int? = null, val winrate: Double? = null,
    val source: String, val createdAt: Long,
) {
    fun toEntity() = WeaponEntity(id, fen, positionKey, move, chinese, note, score, cloudRank, winrate, source, createdAt)
    companion object {
        fun from(w: WeaponEntity) = WeaponDto(w.id, w.fen, w.positionKey, w.move, w.chinese, w.note, w.score, w.cloudRank, w.winrate, w.source, w.createdAt)
    }
}
