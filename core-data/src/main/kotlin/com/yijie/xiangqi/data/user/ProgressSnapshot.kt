package com.yijie.xiangqi.data.user

import android.content.Context
import kotlinx.serialization.Serializable

/**
 * 进阶实战与连杀排雷的本地进度快照（用于 SAF 学习档案全量备份与跨机恢复，向后兼容 v1 JSON）。
 */
@Serializable
data class ProgressSnapshot(
    val puzzleRating: Int = 1200,
    val puzzleAttempts: Int = 0,
    val solvedPuzzles: List<Long> = emptyList(),
    val endgameStars: Map<Long, Int> = emptyMap(),
    /** 连杀排雷各档位最高连杀题数（key 形如 `"std5m:mixed"`）。 */
    val survivalBest: Map<String, Int> = emptyMap(),
    /** 连杀排雷各档位最高连续走对步数。 */
    val survivalBestStreak: Map<String, Int> = emptyMap(),
)

/** 进度存取桥接接口（便于 JVM 纯单测与 `BackupRepository` 解耦 Android Context）。 */
interface ProgressBridge {
    fun snapshot(): ProgressSnapshot
    fun restore(snapshot: ProgressSnapshot)

    object Empty : ProgressBridge {
        override fun snapshot(): ProgressSnapshot = ProgressSnapshot()
        override fun restore(snapshot: ProgressSnapshot) = Unit
    }
}

/**
 * 进阶实战轻量本地进度仓库（直接复用原 `"spar_progress"` SharedPreferences 键名，100% 保留老用户历史战绩）。
 */
class SparProgressRepository(context: Context) : ProgressBridge {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var puzzleRating: Int
        get() = prefs.getInt(K_RATING, 1200)
        set(v) { prefs.edit().putInt(K_RATING, v.coerceIn(800, 2800)).apply() }

    var puzzleAttempts: Int
        get() = prefs.getInt(K_ATTEMPTS, 0)
        set(v) { prefs.edit().putInt(K_ATTEMPTS, v.coerceAtLeast(0)).apply() }

    val solvedPuzzles: Set<Long>
        get() = prefs.getStringSet(K_SOLVED, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    fun markSolved(id: Long) {
        val s = prefs.getStringSet(K_SOLVED, emptySet()).orEmpty().toMutableSet()
        s += id.toString()
        prefs.edit().putStringSet(K_SOLVED, s).apply()
    }

    /** 残局 id → 最佳星级（1..3）。 */
    val endgameStars: Map<Long, Int>
        get() = parseLongIntMap(prefs.getString(K_STARS, "").orEmpty())

    fun recordStars(id: Long, stars: Int) {
        val m = endgameStars.toMutableMap()
        m[id] = maxOf(m[id] ?: 0, stars.coerceIn(0, 3))
        prefs.edit().putString(K_STARS, encodeLongIntMap(m)).apply()
    }

    /** 连杀排雷各档位最高连杀题数。 */
    val survivalBest: Map<String, Int>
        get() = parseStringIntMap(prefs.getString(K_SURVIVAL_BEST, "").orEmpty())

    /** 连杀排雷各档位最高连续走对步数。 */
    val survivalBestStreak: Map<String, Int>
        get() = parseStringIntMap(prefs.getString(K_SURVIVAL_STREAK, "").orEmpty())

    fun survivalBestFor(key: String): Int = survivalBest[key] ?: 0

    fun survivalBestStreakFor(key: String): Int = survivalBestStreak[key] ?: 0

    /**
     * 记录一局连杀排雷成绩，返回是否刷新了该档位历史最高连杀题数。
     * 注意：绝不触碰 [puzzleRating]。
     */
    fun recordSurvivalResult(key: String, solved: Int, maxStreak: Int): Boolean {
        val bestMap = survivalBest.toMutableMap()
        val prevBest = bestMap[key] ?: 0
        val isNewRecord = solved > 0 && solved > prevBest
        if (isNewRecord) bestMap[key] = solved

        val streakMap = survivalBestStreak.toMutableMap()
        val prevStreak = streakMap[key] ?: 0
        if (maxStreak > prevStreak) streakMap[key] = maxStreak

        if (isNewRecord || maxStreak > prevStreak) {
            prefs.edit()
                .putString(K_SURVIVAL_BEST, encodeStringIntMap(bestMap))
                .putString(K_SURVIVAL_STREAK, encodeStringIntMap(streakMap))
                .apply()
        }
        return isNewRecord
    }

    override fun snapshot(): ProgressSnapshot = ProgressSnapshot(
        puzzleRating = puzzleRating,
        puzzleAttempts = puzzleAttempts,
        solvedPuzzles = solvedPuzzles.sorted(),
        endgameStars = endgameStars,
        survivalBest = survivalBest,
        survivalBestStreak = survivalBestStreak,
    )

    override fun restore(snapshot: ProgressSnapshot) {
        prefs.edit()
            .putInt(K_RATING, snapshot.puzzleRating.coerceIn(800, 2800))
            .putInt(K_ATTEMPTS, snapshot.puzzleAttempts.coerceAtLeast(0))
            .putStringSet(K_SOLVED, snapshot.solvedPuzzles.map { it.toString() }.toSet())
            .putString(K_STARS, encodeLongIntMap(snapshot.endgameStars))
            .putString(K_SURVIVAL_BEST, encodeStringIntMap(snapshot.survivalBest))
            .putString(K_SURVIVAL_STREAK, encodeStringIntMap(snapshot.survivalBestStreak))
            .commit()
    }

    fun clearAll() {
        prefs.edit().clear().commit()
    }

    companion object {
        const val PREFS_NAME = "spar_progress"
        private const val K_RATING = "puzzle_rating"
        private const val K_ATTEMPTS = "puzzle_attempts"
        private const val K_SOLVED = "puzzle_solved"
        private const val K_STARS = "endgame_stars"
        private const val K_SURVIVAL_BEST = "survival_best"
        private const val K_SURVIVAL_STREAK = "survival_best_streak"

        internal fun parseLongIntMap(raw: String): Map<Long, Int> =
            raw.split(',').mapNotNull { entry ->
                val parts = entry.split(':')
                if (parts.size != 2) return@mapNotNull null
                val k = parts[0].toLongOrNull() ?: return@mapNotNull null
                val v = parts[1].toIntOrNull() ?: return@mapNotNull null
                k to v
            }.toMap()

        internal fun encodeLongIntMap(map: Map<Long, Int>): String =
            map.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }

        internal fun parseStringIntMap(raw: String): Map<String, Int> =
            raw.split(',').mapNotNull { entry ->
                val idx = entry.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val k = entry.substring(0, idx).trim()
                val v = entry.substring(idx + 1).trim().toIntOrNull() ?: return@mapNotNull null
                if (k.isEmpty()) null else k to v
            }.toMap()

        internal fun encodeStringIntMap(map: Map<String, Int>): String =
            map.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
    }
}
