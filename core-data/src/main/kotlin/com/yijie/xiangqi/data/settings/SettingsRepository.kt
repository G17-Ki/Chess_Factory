package com.yijie.xiangqi.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.android.EngineConfig
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.explain.CoachTone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** 棋盘主题。 */
enum class BoardTheme(val label: String) { WALNUT("胡桃木"), PAPER("宣纸"), JADE_NIGHT("墨玉夜") }

/** 实战陪练棋钟预设。 */
enum class ClockPreset(val label: String, val initialMs: Long, val incrementMs: Long, val perMoveOnly: Boolean) {
    UNLIMITED("不限时", 0L, 0L, false),
    BLITZ_5_0("5+0", 5 * 60_000L, 0L, false),
    RAPID_10_10("10+10", 10 * 60_000L, 10_000L, false),
    BYOYOMI_30("30秒/步", 30_000L, 0L, true),
}

/** 首页「今日一刀」独立 3 段位档（不动用现有业5~业9认证段位枚举）。 */
enum class DailyTrapTier(val label: String, val subtitle: String) {
    L3_4("业3~4", "常见贪吃飞刀"),
    L5_6("业5~6", "高频中局陷阱"),
    L7_PLUS("业7+", "深水精准反杀");

    companion object {
        fun defaultFor(rank: Rank): DailyTrapTier = when (rank) {
            Rank.L5, Rank.L6 -> L5_6
            Rank.L7, Rank.L8, Rank.L9 -> L7_PLUS
        }
    }
}

/** 引擎设置（来自设置页）。depth / movetime 为“分析”默认上限，二者都给时先到先停。 */
data class EngineSettings(
    val threads: Int = EngineConfig.defaultThreads(),
    val hashMb: Int = 128,
    val depth: Int = 18,
    val movetimeMs: Long = 3_000,
    val multiPv: Int = 3,
    /** 自定义 NNUE 绝对路径；null 用内置网络。 */
    val nnuePath: String? = null,
) {
    fun toEngineConfig(): EngineConfig = EngineConfig(threads = threads, hashMb = hashMb, customNnue = nnuePath)
    fun searchLimit(): SearchLimit = SearchLimit(depth = depth, movetimeMs = movetimeMs)
}

/** BYOK（自带 OpenAI 兼容 API）配置。apiKey 为解密后的明文，仅驻留内存。 */
data class ByokConfig(val baseUrl: String = "", val model: String = "", val apiKey: String = "") {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank()
    override fun toString(): String = "ByokConfig(baseUrl=$baseUrl, model=$model, apiKey=${if (apiKey.isEmpty()) "" else "***"})"
}

data class Settings(
    val engine: EngineSettings = EngineSettings(),
    val cloudEnabled: Boolean = true,
    val byok: ByokConfig = ByokConfig(),
    val theme: BoardTheme = BoardTheme.WALNUT,
    val soundOn: Boolean = true,
    /** 音量 0..1。 */
    val soundVolume: Float = 0.8f,
    val haptics: Boolean = true,
    val volumeKeyStepping: Boolean = true,
    val showCoordinates: Boolean = true,
    val animateMoves: Boolean = true,
    /** 棋子字形：true 繁体传统（帥仕相俥傌炮兵），false 简体。 */
    val traditionalGlyphs: Boolean = true,
    val sparringRank: Rank = Rank.L5,
    val sparringStyle: Style = Style.SOLID,
    /** 陪练大漏防漏自查默认开关（考核局强制关闭）。 */
    val sparringBlunderGuard: Boolean = true,
    /** 陪练实战棋钟默认预设。 */
    val sparringClock: ClockPreset = ClockPreset.UNLIMITED,
    /** Pro 竞技专注：陪练对局中隐藏实时胜率条。 */
    val sparringHideWdl: Boolean = false,
    /** 用户自评 / 当前训练段位（决定遭遇率与套餐）。 */
    val trainingRank: Rank = Rank.L5,
    /** 每日目标复习卡数。 */
    val dailyGoal: Int = 30,
    /** FSRS 每日新卡限流（防止收全章后次日爆仓）。 */
    val dailyNewCardLimit: Int = 15,
    val mirrorRandom: Boolean = false,
    /** 飞刀快反限时（秒）。 */
    val reflexTimeLimitSec: Int = 8,
    /** 专业棋手模式（DEC-002：一套代码双视角，默认 false 为标准私教大白话模式）。 */
    val proMode: Boolean = false,
    /** 私教口吻风格（默认直白实战派，离线讲解与 BYOK 共用）。 */
    val coachTone: CoachTone = CoachTone.DIRECT,
    /** 首次运行引导已完成。 */
    val onboarded: Boolean = false,
    /** 视频课程所在文件夹（SAF 树 URI，已取得持久读权限）；null 表示未选择。 */
    val courseFolderUri: String? = null,
    /** 已学完的课程讲次 id（如 "C05"）。 */
    val watchedLessons: Set<String> = emptySet(),
    /** 已学完的课程变例 id（如 "C08-V1"），用于单讲全变招逐条进度与断点续学。 */
    val learnedCourseVars: Set<String> = emptySet(),
    /** 最近打开的课程讲次 id。 */
    val lastLessonId: String? = null,
    /** 最近学习的课程变例 id。 */
    val lastCourseVarId: String? = null,
    /** 最近一次标记“已学完”课程的本地自然日（LocalDate.toEpochDay()，0 表示未记录）。 */
    val lastLessonWatchedDay: Long = 0L,
    /** 首页「今日一刀」手动选择的 3 档段位（null 时跟随 trainingRank 映射）。 */
    val dailyTrapTier: DailyTrapTier? = null,
    /** 最近一次攻破「今日一刀」的本地自然日（epochDay，0 表示未攻破）。 */
    val dailyTrapSolvedDay: Long = 0L,
    /** 最近一次攻破「今日一刀」的飞刀 id。 */
    val dailyTrapSolvedId: Long = 0L,
    /** 「今日一刀」连续攻破天数。 */
    val dailyTrapStreak: Int = 0,
    /** 近 30 天已练过的「今日一刀」记录，每项格式为 `"epochDay:trapId"`。 */
    val recentDailyTraps: Set<String> = emptySet(),
    /** Cycle 4C：大讲全讲全局默写未完断点 JSON（最多 10 条，零 Room 迁移）。 */
    val courseTreeQuizCheckpoints: String = "",
) {
    val effectiveDailyTrapTier: DailyTrapTier get() = dailyTrapTier ?: DailyTrapTier.defaultFor(trainingRank)
}

/**
 * DataStore 设置仓库。BYOK 的 API Key 以 [SecretCipher] 加密后存储，读取时解密。
 * 所有写操作为 suspend；[settings] 在 IO 线程映射。
 */
class SettingsRepository(
    private val store: DataStore<Preferences>,
    private val cipher: SecretCipher,
) {
    val settings: Flow<Settings> = store.data.map { decode(it) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    val engine: Flow<EngineSettings> = settings.map { it.engine }.distinctUntilChanged()
    val byok: Flow<ByokConfig> = settings.map { it.byok }.distinctUntilChanged()
    val cloudEnabled: Flow<Boolean> = settings.map { it.cloudEnabled }.distinctUntilChanged()

    suspend fun current(): Settings = settings.first()

    internal fun decode(p: Preferences): Settings {
        val d = Settings()
        val enc = p[K.BYOK_KEY]
        val key = if (enc.isNullOrEmpty()) "" else cipher.decrypt(enc).orEmpty()
        return Settings(
            engine = EngineSettings(
                threads = p[K.THREADS] ?: d.engine.threads,
                hashMb = p[K.HASH] ?: d.engine.hashMb,
                depth = p[K.DEPTH] ?: d.engine.depth,
                movetimeMs = p[K.MOVETIME] ?: d.engine.movetimeMs,
                multiPv = p[K.MULTIPV] ?: d.engine.multiPv,
                nnuePath = p[K.NNUE]?.takeIf { it.isNotBlank() },
            ),
            cloudEnabled = p[K.CLOUD] ?: d.cloudEnabled,
            byok = ByokConfig(p[K.BYOK_URL].orEmpty(), p[K.BYOK_MODEL].orEmpty(), key),
            theme = enumOr(p[K.THEME], d.theme),
            soundOn = p[K.SOUND] ?: d.soundOn,
            soundVolume = p[K.VOLUME] ?: d.soundVolume,
            haptics = p[K.HAPTICS] ?: d.haptics,
            volumeKeyStepping = p[K.VOLUME_KEYS] ?: d.volumeKeyStepping,
            showCoordinates = p[K.COORDS] ?: d.showCoordinates,
            animateMoves = p[K.ANIMATE] ?: d.animateMoves,
            traditionalGlyphs = p[K.GLYPHS] ?: d.traditionalGlyphs,
            sparringRank = enumOr(p[K.SPAR_RANK], d.sparringRank),
            sparringStyle = enumOr(p[K.SPAR_STYLE], d.sparringStyle),
            sparringBlunderGuard = p[K.SPAR_GUARD] ?: d.sparringBlunderGuard,
            sparringClock = enumOr(p[K.SPAR_CLOCK], d.sparringClock),
            sparringHideWdl = p[K.SPAR_HIDE_WDL] ?: d.sparringHideWdl,
            trainingRank = enumOr(p[K.TRAIN_RANK], d.trainingRank),
            dailyGoal = p[K.DAILY_GOAL] ?: d.dailyGoal,
            dailyNewCardLimit = p[K.DAILY_NEW_LIMIT] ?: d.dailyNewCardLimit,
            mirrorRandom = p[K.MIRROR] ?: d.mirrorRandom,
            reflexTimeLimitSec = p[K.REFLEX] ?: d.reflexTimeLimitSec,
            proMode = p[K.PRO_MODE] ?: d.proMode,
            coachTone = enumOr(p[K.COACH_TONE], d.coachTone),
            onboarded = p[K.ONBOARDED] ?: d.onboarded,
            courseFolderUri = p[K.COURSE_DIR]?.takeIf { it.isNotBlank() },
            watchedLessons = p[K.WATCHED] ?: d.watchedLessons,
            learnedCourseVars = p[K.LEARNED_COURSE_VARS] ?: d.learnedCourseVars,
            lastLessonId = p[K.LAST_LESSON]?.takeIf { it.isNotBlank() },
            lastCourseVarId = p[K.LAST_COURSE_VAR]?.takeIf { it.isNotBlank() },
            lastLessonWatchedDay = p[K.LAST_LESSON_WATCHED_DAY] ?: d.lastLessonWatchedDay,
            dailyTrapTier = p[K.DAILY_TRAP_TIER]?.let { n -> DailyTrapTier.entries.firstOrNull { it.name == n } },
            dailyTrapSolvedDay = p[K.DAILY_TRAP_SOLVED_DAY] ?: d.dailyTrapSolvedDay,
            dailyTrapSolvedId = p[K.DAILY_TRAP_SOLVED_ID] ?: d.dailyTrapSolvedId,
            dailyTrapStreak = p[K.DAILY_TRAP_STREAK] ?: d.dailyTrapStreak,
            recentDailyTraps = p[K.RECENT_DAILY_TRAPS] ?: d.recentDailyTraps,
            courseTreeQuizCheckpoints = p[K.TREE_QUIZ_CHECKPOINTS] ?: d.courseTreeQuizCheckpoints,
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, d: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: d

    /** 以函数式方式更新任意字段（BYOK Key 变化时重新加密）。 */
    suspend fun update(transform: (Settings) -> Settings) {
        withContext(Dispatchers.IO) {
            store.edit { p ->
                val old = decode(p)
                val new = transform(old)
                write(p, new, keyChanged = new.byok.apiKey != old.byok.apiKey)
            }
        }
    }

    private fun write(p: MutablePreferences, s: Settings, keyChanged: Boolean) {
        val e = s.engine
        p[K.THREADS] = e.threads.coerceIn(1, 64)
        p[K.HASH] = e.hashMb.coerceIn(16, 4096)
        p[K.DEPTH] = e.depth.coerceIn(1, 60)
        p[K.MOVETIME] = e.movetimeMs.coerceIn(100, 600_000)
        p[K.MULTIPV] = e.multiPv.coerceIn(1, 8)
        if (e.nnuePath.isNullOrBlank()) p.remove(K.NNUE) else p[K.NNUE] = e.nnuePath
        p[K.CLOUD] = s.cloudEnabled
        p[K.BYOK_URL] = s.byok.baseUrl.trim()
        p[K.BYOK_MODEL] = s.byok.model.trim()
        if (keyChanged) {
            val k = s.byok.apiKey.trim()
            if (k.isEmpty()) p.remove(K.BYOK_KEY) else p[K.BYOK_KEY] = cipher.encrypt(k)
        }
        p[K.THEME] = s.theme.name
        p[K.SOUND] = s.soundOn
        p[K.VOLUME] = s.soundVolume.coerceIn(0f, 1f)
        p[K.HAPTICS] = s.haptics
        p[K.VOLUME_KEYS] = s.volumeKeyStepping
        p[K.COORDS] = s.showCoordinates
        p[K.ANIMATE] = s.animateMoves
        p[K.GLYPHS] = s.traditionalGlyphs
        p[K.SPAR_RANK] = s.sparringRank.name
        p[K.SPAR_STYLE] = s.sparringStyle.name
        p[K.SPAR_GUARD] = s.sparringBlunderGuard
        p[K.SPAR_CLOCK] = s.sparringClock.name
        p[K.SPAR_HIDE_WDL] = s.sparringHideWdl
        p[K.TRAIN_RANK] = s.trainingRank.name
        p[K.DAILY_GOAL] = s.dailyGoal.coerceIn(1, 1000)
        p[K.DAILY_NEW_LIMIT] = s.dailyNewCardLimit.coerceIn(0, 200)
        p[K.MIRROR] = s.mirrorRandom
        p[K.REFLEX] = s.reflexTimeLimitSec.coerceIn(2, 120)
        p[K.PRO_MODE] = s.proMode
        p[K.COACH_TONE] = s.coachTone.name
        p[K.ONBOARDED] = s.onboarded
        if (s.courseFolderUri.isNullOrBlank()) p.remove(K.COURSE_DIR) else p[K.COURSE_DIR] = s.courseFolderUri
        p[K.WATCHED] = s.watchedLessons
        p[K.LEARNED_COURSE_VARS] = s.learnedCourseVars
        if (s.lastLessonId.isNullOrBlank()) p.remove(K.LAST_LESSON) else p[K.LAST_LESSON] = s.lastLessonId
        if (s.lastCourseVarId.isNullOrBlank()) p.remove(K.LAST_COURSE_VAR) else p[K.LAST_COURSE_VAR] = s.lastCourseVarId
        if (s.lastLessonWatchedDay <= 0L) p.remove(K.LAST_LESSON_WATCHED_DAY) else p[K.LAST_LESSON_WATCHED_DAY] = s.lastLessonWatchedDay
        if (s.dailyTrapTier == null) p.remove(K.DAILY_TRAP_TIER) else p[K.DAILY_TRAP_TIER] = s.dailyTrapTier.name
        if (s.dailyTrapSolvedDay <= 0L) p.remove(K.DAILY_TRAP_SOLVED_DAY) else p[K.DAILY_TRAP_SOLVED_DAY] = s.dailyTrapSolvedDay
        if (s.dailyTrapSolvedId <= 0L) p.remove(K.DAILY_TRAP_SOLVED_ID) else p[K.DAILY_TRAP_SOLVED_ID] = s.dailyTrapSolvedId
        if (s.dailyTrapStreak <= 0) p.remove(K.DAILY_TRAP_STREAK) else p[K.DAILY_TRAP_STREAK] = s.dailyTrapStreak
        if (s.recentDailyTraps.isEmpty()) p.remove(K.RECENT_DAILY_TRAPS) else p[K.RECENT_DAILY_TRAPS] = s.recentDailyTraps
        if (s.courseTreeQuizCheckpoints.isBlank()) p.remove(K.TREE_QUIZ_CHECKPOINTS) else p[K.TREE_QUIZ_CHECKPOINTS] = s.courseTreeQuizCheckpoints
    }

    // 便捷方法
    suspend fun setEngine(e: EngineSettings) = update { it.copy(engine = e) }
    suspend fun setCloudEnabled(on: Boolean) = update { it.copy(cloudEnabled = on) }
    suspend fun setByok(c: ByokConfig) = update { it.copy(byok = c) }
    suspend fun clearByokKey() = update { it.copy(byok = it.byok.copy(apiKey = "")) }
    suspend fun setTheme(t: BoardTheme) = update { it.copy(theme = t) }
    suspend fun setSparring(rank: Rank, style: Style) = update { it.copy(sparringRank = rank, sparringStyle = style) }

    /** 原始存储中是否以密文保存了 Key（用于测试与设置页显示“已保存”）。 */
    suspend fun hasStoredKey(): Boolean = !store.data.first()[K.BYOK_KEY].isNullOrEmpty()

    internal object K {
        val THREADS = intPreferencesKey("engine_threads")
        val HASH = intPreferencesKey("engine_hash_mb")
        val DEPTH = intPreferencesKey("engine_depth")
        val MOVETIME = longPreferencesKey("engine_movetime_ms")
        val MULTIPV = intPreferencesKey("engine_multipv")
        val NNUE = stringPreferencesKey("engine_nnue_path")
        val CLOUD = booleanPreferencesKey("cloud_enabled")
        val BYOK_URL = stringPreferencesKey("byok_base_url")
        val BYOK_MODEL = stringPreferencesKey("byok_model")
        val BYOK_KEY = stringPreferencesKey("byok_api_key_enc")
        val THEME = stringPreferencesKey("theme")
        val SOUND = booleanPreferencesKey("sound_on")
        val VOLUME = floatPreferencesKey("sound_volume")
        val HAPTICS = booleanPreferencesKey("haptics")
        val VOLUME_KEYS = booleanPreferencesKey("volume_key_stepping")
        val COORDS = booleanPreferencesKey("board_coordinates")
        val ANIMATE = booleanPreferencesKey("move_animation")
        val GLYPHS = booleanPreferencesKey("traditional_glyphs")
        val SPAR_RANK = stringPreferencesKey("sparring_rank")
        val SPAR_STYLE = stringPreferencesKey("sparring_style")
        val SPAR_GUARD = booleanPreferencesKey("sparring_blunder_guard")
        val SPAR_CLOCK = stringPreferencesKey("sparring_clock")
        val SPAR_HIDE_WDL = booleanPreferencesKey("sparring_hide_wdl")
        val TRAIN_RANK = stringPreferencesKey("training_rank")
        val DAILY_GOAL = intPreferencesKey("daily_goal")
        val DAILY_NEW_LIMIT = intPreferencesKey("daily_new_card_limit")
        val MIRROR = booleanPreferencesKey("mirror_random")
        val REFLEX = intPreferencesKey("reflex_time_limit_sec")
        val PRO_MODE = booleanPreferencesKey("pro_mode")
        val COACH_TONE = stringPreferencesKey("coach_tone")
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val COURSE_DIR = stringPreferencesKey("course_folder_uri")
        val WATCHED = stringSetPreferencesKey("course_watched")
        val LEARNED_COURSE_VARS = stringSetPreferencesKey("course_learned_vars")
        val LAST_LESSON = stringPreferencesKey("course_last_lesson")
        val LAST_COURSE_VAR = stringPreferencesKey("course_last_var")
        val LAST_LESSON_WATCHED_DAY = longPreferencesKey("course_last_lesson_watched_day")
        val DAILY_TRAP_TIER = stringPreferencesKey("daily_trap_tier")
        val DAILY_TRAP_SOLVED_DAY = longPreferencesKey("daily_trap_solved_day")
        val DAILY_TRAP_SOLVED_ID = longPreferencesKey("daily_trap_solved_id")
        val DAILY_TRAP_STREAK = intPreferencesKey("daily_trap_streak")
        val RECENT_DAILY_TRAPS = stringSetPreferencesKey("recent_daily_traps")
        val TREE_QUIZ_CHECKPOINTS = stringPreferencesKey("course_tree_quiz_checkpoints")
    }

    companion object {
        const val FILE = "yijie_settings"

        fun create(context: Context, cipher: SecretCipher = AndroidKeystoreCipher()): SettingsRepository {
            val app = context.applicationContext
            val store = PreferenceDataStoreFactory.create(
                scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
                produceFile = { app.preferencesDataStoreFile(FILE) },
            )
            return SettingsRepository(store, cipher)
        }
    }
}
