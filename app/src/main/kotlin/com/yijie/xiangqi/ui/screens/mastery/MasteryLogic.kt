package com.yijie.xiangqi.ui.screens.mastery

import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.DailyStatEntity
import com.yijie.xiangqi.data.user.ExamEntity
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.training.mastery.Radar
import com.yijie.xiangqi.training.mastery.RankModel
import java.time.LocalDate

/** 段位成长页的纯逻辑（无 Android 依赖，便于单元测试）。 */
object MasteryLogic {

    private val CN_DIGITS = charArrayOf('零', '一', '二', '三', '四', '五', '六', '七', '八', '九')

    /** 印章用中文段位名：业5 → 业五。 */
    fun sealLabel(rank: Rank): String = "业" + CN_DIGITS[rank.level]

    // ------------------------------------------------------------------ 段位进度

    data class DimStatus(val dim: Dimension, val score: Double, val need: Double) {
        val met: Boolean get() = score >= need
        val gap: Double get() = (need - score).coerceAtLeast(0.0)
        /** 0..1：达成比例。 */
        val ratio: Double get() = if (need <= 0) 1.0 else (score / need).coerceIn(0.0, 1.0)
    }

    /** 某段位的五维达成情况（业5 无要求返回空）。 */
    fun dimStatus(radar: Radar, target: Rank): List<DimStatus> {
        val q = RankModel.requirementFor(target) ?: return emptyList()
        return Dimension.entries.map { d -> DimStatus(d, radar[d], q.minScores[d] ?: 0.0) }
    }

    /** 晋级进度 0..1：五维达成比例的平均（全部达标 = 1）。 */
    fun progressTo(radar: Radar, target: Rank?): Double {
        if (target == null) return 1.0
        val s = dimStatus(radar, target)
        if (s.isEmpty()) return 1.0
        return s.sumOf { it.ratio } / s.size
    }

    /** 段位阶梯上每一级的状态。 */
    enum class StepState { CERTIFIED, CURRENT_TARGET, RADAR_REACHED, LOCKED }

    fun stepState(step: Rank, certified: Rank, radarRank: Rank): StepState = when {
        step.ordinal <= certified.ordinal -> StepState.CERTIFIED
        step.ordinal == certified.ordinal + 1 -> StepState.CURRENT_TARGET
        step.ordinal <= radarRank.ordinal -> StepState.RADAR_REACHED
        else -> StepState.LOCKED
    }

    // ------------------------------------------------------------------ 热力日历

    data class HeatCell(val day: Long, val activity: Int, val reviews: Int, val games: Int, val level: Int, val future: Boolean)

    /** 一天的活跃量：复习题数 + 对局数（一盘对局约等于一次完整训练，按 5 题计）。 */
    fun activity(s: DailyStatEntity?): Int = if (s == null) 0 else s.reviews + s.games * 5

    /** 0..4 色阶：以每日目标为满格。 */
    fun heatLevel(activity: Int, goal: Int): Int {
        if (activity <= 0) return 0
        val g = goal.coerceAtLeast(1).toDouble()
        val r = activity / g
        return when {
            r < 0.25 -> 1
            r < 0.6 -> 2
            r < 1.0 -> 3
            else -> 4
        }
    }

    /**
     * GitHub 式日历：[weeks] 列，每列 7 格（周一 → 周日），最后一列包含 [today]。
     * 今天之后的格子标记为 future。
     */
    fun heatmap(stats: List<DailyStatEntity>, today: Long, goal: Int, weeks: Int = 20): List<List<HeatCell>> {
        val byDay = stats.associateBy { it.day }
        val dow = LocalDate.ofEpochDay(today).dayOfWeek.value // 1 = 周一
        val lastMonday = today - (dow - 1)
        val firstMonday = lastMonday - 7L * (weeks - 1)
        return (0 until weeks).map { w ->
            (0 until 7).map { d ->
                val day = firstMonday + 7L * w + d
                val s = byDay[day]
                val a = activity(s)
                HeatCell(day, a, s?.reviews ?: 0, s?.games ?: 0, heatLevel(a, goal), day > today)
            }
        }
    }

    /** 每列的月份标签（该列首次出现新月份时给出“N月”）。 */
    fun monthLabels(grid: List<List<HeatCell>>): List<String?> {
        var last = -1
        return grid.map { col ->
            val m = LocalDate.ofEpochDay(col.first().day).monthValue
            if (m != last) { last = m; "${m}月" } else null
        }
    }

    // ------------------------------------------------------------------ 考试

    data class ExamProgress(
        val target: Rank,
        val played: Int,
        val need: Int,
        val points: Double,
        val pointsNeeded: Double,
        val finished: Boolean,
        val passed: Boolean?,
    ) {
        val remaining: Int get() = (need - played).coerceAtLeast(0)
        /** 剩余局全胜也无法达标。 */
        val hopeless: Boolean get() = !finished && points + remaining < pointsNeeded
        /** 已锁定通过（剩余局全负也达标）。 */
        val secured: Boolean get() = points >= pointsNeeded
    }

    fun examProgress(e: ExamEntity): ExamProgress {
        val target = Rank.entries.firstOrNull { it.name == e.targetRank } ?: Rank.L6
        val q = RankModel.requirementFor(target)
        val need = q?.examGames ?: 5
        val r = e.resultList
        return ExamProgress(
            target = target,
            played = r.size,
            need = need,
            points = r.take(need).sum(),
            pointsNeeded = q?.examPoints ?: 3.0,
            finished = e.finishedAt != null,
            passed = e.passed,
        )
    }

    /** 考核第 n 局（0 起）用户执的一方：红黑交替，首局执红。 */
    fun examSide(gameIndex: Int): Side = if (gameIndex % 2 == 0) Side.RED else Side.BLACK

    fun formatPoints(p: Double): String = if (p == p.toInt().toDouble()) p.toInt().toString() else String.format("%.1f", p)

    fun resultGlyph(score: Double): String = when {
        score >= 1.0 -> "胜"
        score >= 0.5 -> "和"
        else -> "负"
    }

    // ------------------------------------------------------------------ 错题本

    enum class OriginFilter(val label: String) { ALL("全部来源"), GAME("实战漏招"), REVIEW("练习错题") }

    enum class Severity(val label: String, val minCp: Int, val maxCp: Int) {
        ALL("全部", Int.MIN_VALUE, Int.MAX_VALUE),
        BLUNDER("大漏 ≥3.0", 300, Int.MAX_VALUE),
        MISTAKE("漏着 1.0~3.0", 100, 299),
        MINOR("缓着 <1.0", Int.MIN_VALUE, 99),
    }

    enum class SortBy(val label: String) { RECENT("最近"), LOSS("失分"), COUNT("重犯") }

    data class MistakeFilter(
        val origin: OriginFilter = OriginFilter.ALL,
        val severity: Severity = Severity.ALL,
        val motif: String? = null,
        val sort: SortBy = SortBy.RECENT,
    )

    fun <T> filterMistakes(items: List<T>, f: MistakeFilter, entity: (T) -> MistakeEntity, motifs: (T) -> List<String>): List<T> {
        val kept = items.filter { t ->
            val m = entity(t)
            val originOk = when (f.origin) {
                OriginFilter.ALL -> true
                OriginFilter.GAME -> MistakeOrigins.isCombatRevenge(m.origin)
                OriginFilter.REVIEW -> !MistakeOrigins.isCombatRevenge(m.origin)
            }
            originOk && m.cpLoss in f.severity.minCp..f.severity.maxCp && (f.motif == null || f.motif in motifs(t))
        }
        return when (f.sort) {
            SortBy.RECENT -> kept.sortedByDescending { entity(it).lastAt }
            SortBy.LOSS -> kept.sortedByDescending { entity(it).cpLoss }
            SortBy.COUNT -> kept.sortedWith(compareByDescending<T> { entity(it).count }.thenByDescending { entity(it).lastAt })
        }
    }

    /** 出现最多的母题标签（用于筛选胶囊）。 */
    fun topMotifs(all: List<List<String>>, n: Int = 6): List<String> =
        all.flatten().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(n).map { it.key }

    fun formatLoss(cp: Int): String = if (cp >= 20_000) "失杀" else String.format("-%.1f", cp / 100.0)

    // ------------------------------------------------------------------ 设置

    val HASH_STEPS = listOf(16, 32, 64, 128, 256, 512, 1024)
    val MOVETIME_STEPS = listOf(500L, 1_000L, 2_000L, 3_000L, 5_000L, 8_000L, 10_000L, 15_000L, 20_000L, 30_000L)

    val GOAL_STEPS = listOf(5, 10, 15, 20, 30, 40, 50, 60, 80, 100, 150, 200)
    val NEW_CARD_STEPS = listOf(5, 10, 15, 20, 30)
    const val DEPTH_MIN = 8
    const val DEPTH_MAX = 40
    const val REFLEX_MIN = 3
    const val REFLEX_MAX = 20

    /** 500 → "0.5 秒"，3000 → "3 秒"。 */
    fun formatSeconds(ms: Long): String =
        if (ms % 1000 == 0L) "${ms / 1000} 秒" else String.format("%.1f 秒", ms / 1000.0)

    fun nearestIndex(steps: List<Long>, v: Long): Int = steps.indices.minByOrNull { kotlin.math.abs(steps[it] - v) } ?: 0
    fun nearestIndexInt(steps: List<Int>, v: Int): Int = steps.indices.minByOrNull { kotlin.math.abs(steps[it] - v) } ?: 0

    /** 掩码显示 API Key：保留前缀 3 位与末 4 位。 */
    fun maskKey(key: String): String {
        val k = key.trim()
        if (k.isEmpty()) return ""
        if (k.length <= 8) return "•".repeat(k.length)
        return k.take(3) + "••••••" + k.takeLast(4)
    }

    private val SHA_RE = Regex("^[0-9a-fA-F]{64}$")
    fun isSha256(s: String): Boolean = SHA_RE.matches(s.trim())

    fun isHttpUrl(s: String): Boolean {
        val t = s.trim()
        return (t.startsWith("https://") || t.startsWith("http://")) && t.length > 10 && !t.contains(' ')
    }

    /** 由名称生成安全的数据包 id。 */
    fun packId(prefix: String, name: String, now: Long): String {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(24)
        return if (slug.isEmpty()) "$prefix-$now" else "$prefix-$slug-${now % 100_000}"
    }

    fun formatBytes(b: Long): String = when {
        b >= 1L shl 20 -> String.format("%.1f MB", b / 1048576.0)
        b >= 1L shl 10 -> String.format("%.0f KB", b / 1024.0)
        else -> "$b B"
    }

    fun shortSha(s: String?): String = s?.takeIf { it.length >= 16 }?.let { it.take(8) + "…" + it.takeLast(8) } ?: (s ?: "—")
}
