package com.yijie.xiangqi.ui.screens.openings

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.settings.DailyTrapTier
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.data.user.DailyStatEntity
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.ui.screens.traps.TrapRole

/** 首页「今日一刀」选中结果（纯数据，可单测）。 */
data class DailyTrapPick(
    val trap: Trap,
    val role: TrapRole,
    val tier: DailyTrapTier,
    val epochDay: Long,
) {
    /** 挑战开始时展示给用户的关键局面与期望正解。 */
    val challengeFen: String
        get() = if (role == TrapRole.ACTIVE) trap.baitFen else trap.setupFen

    val userSide: Side
        get() = role.userSide(trap)

    val expectedMove: Move
        get() = if (role == TrapRole.ACTIVE) trap.refutation else (trap.safeMove ?: trap.refutation)
}

/**
 * 首页「今日一刀」确定性轮换选择器：
 * - 从 3~5 星高杀伤飞刀（cp_drop >= 450）中按 3 段位档（业3~4 / 业5~6 / 业7+）分池；
 * - 同一自然日 × 同一段位档确定性稳定，不同段位档立即可切出不同难度的飞刀；
 * - 过滤近 30 天已练过的飞刀（不重复，池空时优雅回退）；
 * - 按日期奇偶在「设伏痛击（TRAP）」与「排雷反飞刀（COUNTER_TRAP）」间交替。
 */
object DailyTrapSelector {

    const val MIN_HIGH_DAMAGE_CP = 450
    const val RECENT_WINDOW_DAYS = 30L

    fun pick(
        traps: List<Trap>,
        epochDay: Long,
        tier: DailyTrapTier,
        recentEntries: Set<String> = emptySet(),
        solvedTodayId: Long? = null,
    ): DailyTrapPick? {
        if (traps.isEmpty()) return null
        val highDamage = traps.filter { it.cpDrop >= MIN_HIGH_DAMAGE_CP }.ifEmpty { traps }
        val tierPool = partitionForTier(highDamage, tier).ifEmpty { highDamage }

        val wantCounter = ((epochDay + tier.ordinal) and 1L) != 0L
        // 若用户今日已破当前段位档的飞刀，保持该刀稳态显示，方便直接晒破刀图
        if (solvedTodayId != null) {
            val solved = tierPool.firstOrNull { it.id == solvedTodayId }
            if (solved != null) {
                val role = if (wantCounter && solved.safeMove != null) TrapRole.COUNTER else TrapRole.ACTIVE
                return DailyTrapPick(solved, role, tier, epochDay)
            }
        }

        val recentIds = parseRecentIds(recentEntries, epochDay)
        val freshPool = tierPool.filter { it.id !in recentIds }.ifEmpty { tierPool }
        val roleFiltered = if (wantCounter) {
            freshPool.filter { it.safeMove != null }.ifEmpty { freshPool }
        } else {
            freshPool
        }
        val ordered = roleFiltered.sortedBy { it.id }
        val hash = mix64(epochDay * 31_337L + tier.ordinal * 997L + 17L)
        val idx = ((hash ushr 1) % ordered.size.toLong()).toInt()
        val chosen = ordered[idx]
        val actualRole = if (wantCounter && chosen.safeMove != null) TrapRole.COUNTER else TrapRole.ACTIVE
        return DailyTrapPick(chosen, actualRole, tier, epochDay)
    }

    /** 按难度与实战遭遇分布将高杀伤飞刀划分至 业3~4 / 业5~6 / 业7+ 三档（池较小时回退全池）。 */
    internal fun partitionForTier(highDamage: List<Trap>, tier: DailyTrapTier): List<Trap> {
        if (highDamage.size < 9) return highDamage
        val sorted = highDamage.sortedWith(compareBy<Trap> { difficultyScore(it) }.thenBy { it.id })
        val n = sorted.size
        val cut1 = n / 3
        val cut2 = (2 * n) / 3
        return when (tier) {
            DailyTrapTier.L3_4 -> sorted.subList(0, cut1)
            DailyTrapTier.L5_6 -> sorted.subList(cut1, cut2)
            DailyTrapTier.L7_PLUS -> sorted.subList(cut2, n)
        }
    }

    private fun difficultyScore(t: Trap): Double {
        val lowFreq = t.frequency(Rank.L5) + t.frequency(Rank.L6)
        val highFreq = t.frequency(Rank.L7) + t.frequency(Rank.L8) + t.frequency(Rank.L9)
        val captureEase = if (runCatching { t.baitCaptures }.getOrDefault(false)) -2.2 else 1.4
        val safeBonus = if (t.safeMove != null) 0.5 else 0.0
        return t.setup.size * 0.55 + captureEase + (highFreq - lowFreq) * 8.0 + safeBonus
    }

    /** 解析近 30 天（不含今日）已练过的飞刀 id 集合。 */
    internal fun parseRecentIds(entries: Set<String>, epochDay: Long): Set<Long> {
        if (entries.isEmpty()) return emptySet()
        val out = HashSet<Long>(entries.size)
        for (raw in entries) {
            val sep = raw.indexOf(':')
            if (sep <= 0) continue
            val day = raw.substring(0, sep).toLongOrNull() ?: continue
            val id = raw.substring(sep + 1).toLongOrNull() ?: continue
            val age = epochDay - day
            if (age in 1L..RECENT_WINDOW_DAYS) out += id
        }
        return out
    }

    private fun mix64(seed: Long): Long {
        var z = seed + -7046029254386353131L
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return z xor (z ushr 31)
    }
}

/**
 * 首页「昨日大漏复仇战」头号错题选择器：
 * - 仅筛选未解、有合法正解且失分 >= 250cp 的错题；
 * - 优先近 14 天实战/识盘/摆盘复仇错题，按 `(winDrop * 1000 + cpLoss) * repeatBoost` 排序；
 * - 重犯（count > 1）加权 1.35×，确保反复吃亏的毛病第一时间被拖出来报仇。
 */
object RevengeMistakePicker {

    const val MIN_CP_LOSS = 250
    const val RECENT_COMBAT_WINDOW_MS = 14L * 86_400_000L

    fun pickOrdered(mistakes: List<MistakeEntity>, nowMs: Long): List<MistakeEntity> {
        val eligible = mistakes.filter(::isEligible)
        if (eligible.isEmpty()) return emptyList()
        return eligible.sortedWith(
            compareBy<MistakeEntity> { priorityTier(it, nowMs) }
                .thenByDescending { weightScore(it) }
                .thenByDescending { it.lastAt }
                .thenByDescending { it.id },
        )
    }

    fun pickTop(mistakes: List<MistakeEntity>, nowMs: Long): MistakeEntity? =
        pickOrdered(mistakes, nowMs).firstOrNull()

    fun isEligible(m: MistakeEntity): Boolean {
        if (m.resolved || m.cpLoss < MIN_CP_LOSS) return false
        val best = m.best?.takeIf { it.isNotBlank() }?.let(Move::parseOrNull) ?: return false
        val pos = runCatching { Fen.parse(m.fen, strict = false) }.getOrNull() ?: return false
        return pos.isLegal(best)
    }

    private fun priorityTier(m: MistakeEntity, nowMs: Long): Int = when {
        MistakeOrigins.isCombatRevenge(m.origin) && (nowMs - m.lastAt) <= RECENT_COMBAT_WINDOW_MS -> 0
        MistakeOrigins.isCombatRevenge(m.origin) -> 1
        else -> 2
    }

    internal fun weightScore(m: MistakeEntity): Double {
        val severity = m.winDrop * 1000.0 + m.cpLoss
        val repeatBoost = if (m.count > 1) 1.35 else 1.0
        return severity * repeatBoost
    }
}

/** 首页开战台连胜护火与「今日一刀」结算纯逻辑。 */
object DailyDuelLogic {

    /**
     * 首页复仇卡失分标签：
     * - `cpLoss >= 1200`（含连杀排雷绝杀错题的哨兵值 `9999`）在 Pro 与标准模式下均显示绝杀语义，绝不暴露 `亏 9999 cp`；
     * - 常规大漏在 Pro 模式下显示精确 `亏 X cp`，标准模式下走大白话分档。
     */
    fun revengeLossLabel(cpLoss: Int, proMode: Boolean): String = when {
        cpLoss >= 1200 -> if (proMode) "中绝杀" else com.yijie.xiangqi.training.explain.CoachNarrator.cpToShortLoss(cpLoss, true)
        proMode -> "亏 $cpLoss cp"
        else -> com.yijie.xiangqi.training.explain.CoachNarrator.cpToShortLoss(cpLoss, false)
    }

    /** 连续打卡 >= 3 天且今日尚未有任意练棋活跃时，亮起温润琥珀「10 秒保火种」提醒。 */
    fun isStreakAtRisk(streak: Int, today: DailyStatEntity?): Boolean =
        streak >= 3 && (today == null || (today.reviews == 0 && today.games == 0 && today.puzzles == 0))

    /** 攻破「今日一刀」后更新设置状态与近 30 天去重历史。 */
    fun markDailyTrapSolved(settings: Settings, trapId: Long, epochDay: Long): Settings {
        val nextStreak = when {
            settings.dailyTrapSolvedDay == epochDay -> settings.dailyTrapStreak.coerceAtLeast(1)
            settings.dailyTrapSolvedDay == epochDay - 1L -> settings.dailyTrapStreak + 1
            else -> 1
        }
        val pruned = settings.recentDailyTraps.filterTo(LinkedHashSet()) { raw ->
            val sep = raw.indexOf(':')
            val d = if (sep > 0) raw.substring(0, sep).toLongOrNull() else null
            d != null && (epochDay - d) in 0L..DailyTrapSelector.RECENT_WINDOW_DAYS
        }
        pruned += "$epochDay:$trapId"
        return settings.copy(
            dailyTrapSolvedDay = epochDay,
            dailyTrapSolvedId = trapId,
            dailyTrapStreak = nextStreak,
            recentDailyTraps = pruned,
        )
    }

    /** 根据当前焦点局面，提取最应放大的关键格子集合（前两格为主招落点与起点，供局部放大棋盘锚定）。 */
    fun focusSquaresForMistake(m: MistakeEntity): List<Int> {
        val played = Move.parseOrNull(m.played)
        val best = m.best?.let(Move::parseOrNull)
        return buildList {
            if (played != null) { add(played.to); add(played.from) }
            if (best != null) { add(best.to); add(best.from) }
        }
    }

    fun focusSquaresForTrap(pick: DailyTrapPick): List<Int> = buildList {
        if (pick.role == TrapRole.ACTIVE) {
            add(pick.trap.bait.to)
            add(pick.trap.bait.from)
            add(pick.trap.refutation.from)
            add(pick.trap.refutation.to)
        } else {
            add(pick.trap.bait.to)
            add(pick.trap.bait.from)
            pick.trap.safeMove?.let { add(it.to); add(it.from) }
        }
    }
}
