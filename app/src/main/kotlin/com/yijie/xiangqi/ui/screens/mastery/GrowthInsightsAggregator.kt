package com.yijie.xiangqi.ui.screens.mastery

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.GameAnalysisJson
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.data.user.PersonalGameSources
import com.yijie.xiangqi.data.user.StoredAnalysis
import com.yijie.xiangqi.data.user.StoredPly
import com.yijie.xiangqi.data.user.UserGameEntity
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.analysis.PlyAnalysis
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.training.explain.Motif
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.training.opening.BookLookup
import com.yijie.xiangqi.ui.screens.spar.PuzzleTheme
import kotlin.math.roundToInt

/** 跨盘体检冷启动三档状态。 */
enum class GrowthStage {
    /** 0 盘个人已复盘实战/导入对局。 */
    EMPTY,
    /** 1~2 盘：展示首次体检摘要与弱点，提示再复盘 N 盘解锁走势曲线。 */
    EARLY,
    /** >= 3 盘：展示完整跨盘对比、准确率走势折线与阶段失分分布。 */
    READY,
}

/**
 * 6 大棋友听得懂的大白话弱点桶（由 31 个棋理母题 + 阶段脱谱归并）：
 * 每桶直接映射到题库 [PuzzleTheme] 与个人实战错题，实现「3 分钟专治此弱点（6 题）」。
 */
enum class WeaknessBucket(
    val title: String,
    val shortLabel: String,
    val primaryTheme: PuzzleTheme,
    val secondaryTheme: PuzzleTheme?,
    val directAdvice: String,
    val calmAdvice: String,
) {
    TACTICAL_FORK_PIN(
        title = "防不住抽将 / 一子双捉",
        shortLabel = "防抽将双捉",
        primaryTheme = PuzzleTheme.TRANSITION,
        secondaryTheme = PuzzleTheme.MATERIAL,
        directAdvice = "对手一步抽将或双捉你就顾此失彼，落子前先扫一眼老将和无根大子。",
        calmAdvice = "面对抽将、牵制与一子双捉时应对偏急，建议先核查将帅与大子的联动关系。",
    ),
    BACK_RANK_SACRIFICE(
        title = "底线杀 / 弃子攻杀警觉弱",
        shortLabel = "底线防杀",
        primaryTheme = PuzzleTheme.MATING,
        secondaryTheme = PuzzleTheme.SACRIFICE,
        directAdvice = "底线和肋道常被偷袭闷杀，对手车马炮一靠九宫，先护底线再想吃子。",
        calmAdvice = "在底线防守与识破弃子攻杀方面尚可巩固，对手重子临宫时宜优先加固防线。",
    ),
    ROOK_HORSE_INVASION(
        title = "车马入侵压制失守",
        shortLabel = "防车马入侵",
        primaryTheme = PuzzleTheme.COORDINATION,
        secondaryTheme = PuzzleTheme.TRANSITION,
        directAdvice = "老让对手车占肋道或马跳卧槽挂角，关键过河口和九宫前沿要提前卡死。",
        calmAdvice = "对敌方巡河车、肋道车与卧槽挂角马的提前遏制不足，宜加强车马炮协同防守。",
    ),
    GUARD_COLLAPSE(
        title = "士象防线过早崩塌",
        shortLabel = "固守士象",
        primaryTheme = PuzzleTheme.WEAKNESS,
        secondaryTheme = PuzzleTheme.MATING,
        directAdvice = "动不动就被破士破象拆掉中路屏障，补士飞象前先看有没有被塞象眼或架空头炮。",
        calmAdvice = "士象结构易遭击穿并牵动中路安危，建议通过阵型弱点专题强化护卫意识。",
    ),
    HANGING_PIECE(
        title = "随手丢子 / 疏于避捉",
        shortLabel = "防随手丢子",
        primaryTheme = PuzzleTheme.MATERIAL,
        secondaryTheme = PuzzleTheme.TRANSITION,
        directAdvice = "最亏的就是白送大子！每次撒手前多看 2 秒：我这步走完，哪个子没根了？",
        calmAdvice = "对局中偶有疏于避捉或遗漏简单吃子的失误，落子前养成全局扫视习惯即可迅速减漏。",
    ),
    OPENING_TRAP_OFFBOOK(
        title = "布局脱谱踩飞刀",
        shortLabel = "布局防飞刀",
        primaryTheme = PuzzleTheme.TRANSITION,
        secondaryTheme = PuzzleTheme.MATERIAL,
        directAdvice = "前 10 回合就容易走出随手棋踩陷阱，先把常用开局主干和常见飞刀练熟。",
        calmAdvice = "开局阶段脱离谱线偏早，容易在前 10 回合埋下隐患，建议结合开局谱与飞刀复核。",
    );

    fun advice(tone: CoachTone): String = if (tone == CoachTone.DIRECT) directAdvice else calmAdvice
}

data class AccuracyPoint(
    val gameId: Long,
    val title: String,
    val playedAt: Long,
    val accuracy: Double,
    val acpl: Int,
    val blunders: Int,
    val mistakes: Int,
)

data class PhaseDistribution(
    val openingErrors: Int,
    val middlegameErrors: Int,
    val endgameErrors: Int,
) {
    val total: Int get() = openingErrors + middlegameErrors + endgameErrors
    val openingPct: Int get() = if (total == 0) 0 else (openingErrors * 100.0 / total).roundToInt()
    val middlegamePct: Int get() = if (total == 0) 0 else (middlegameErrors * 100.0 / total).roundToInt()
    val endgamePct: Int get() = if (total == 0) 0 else (100 - openingPct - middlegamePct).coerceAtLeast(0)
}

data class WeaknessSummary(
    val bucket: WeaknessBucket,
    val count: Int,
    val sharePct: Int,
    val openMistakeIds: List<Long>,
)

/** 跨盘实战涨棋体检聚合结果（零引擎、纯 Kotlin、<30ms）。 */
data class GrowthInsights(
    val stage: GrowthStage,
    val totalGames: Int,
    val recentWindowSize: Int,
    val earlierWindowSize: Int,
    /** 场均大漏（??）对比；若前/后窗大漏均极低，仍忠实输出真实浮点均值。 */
    val blundersEarlier: Double?,
    val blundersRecent: Double,
    /** 大漏变化百分比（负数表示下降，如 -68 代表 ↓68%）。 */
    val blunderDeltaPct: Int?,
    /** 场均漏着+大漏（?+??）对比（供 Pro 详细展示或零大漏局面的细致参考）。 */
    val errorsEarlier: Double?,
    val errorsRecent: Double,
    /** 开局存活回合数对比（基于标准开局与 OpeningGraph；无标准开局对局时为 null）。 */
    val openingRoundsEarlier: Double?,
    val openingRoundsRecent: Double?,
    /** 最常脱谱的开局体系名（Pro 视角补充）。 */
    val topOffBookSystemName: String?,
    /** 准确率与 ACPL 均值对比。 */
    val accuracyEarlier: Double?,
    val accuracyRecent: Double,
    val acplEarlier: Int?,
    val acplRecent: Int,
    /** 近期最多 12 盘按时间升序的准确率点位。 */
    val accuracySeries: List<AccuracyPoint>,
    /** 开局 / 中局 / 残局失分分布。 */
    val phaseDistribution: PhaseDistribution,
    /** Top 2 高频弱点桶。 */
    val topWeaknesses: List<WeaknessSummary>,
    /** 每桶归属的未解个人错题 id 列表（供「3 分钟专治此弱点」优先抽取）。 */
    val openMistakesByBucket: Map<WeaknessBucket, List<Long>>,
) {
    val primaryWeakness: WeaknessSummary? get() = topWeaknesses.firstOrNull()

    fun coachSummary(tone: CoachTone, proMode: Boolean = false): String {
        if (stage == GrowthStage.EMPTY) {
            return when (tone) {
                CoachTone.DIRECT -> "还没有你的实战体检档案！打一局陪练或导一盘外部棋谱认领执方，立刻帮你揪出失分病根。"
                CoachTone.CALM -> "尚未收录您的个人复盘对局。完成陪练对局或认领导入对局后，将自动生成专属涨棋体检。"
            }
        }
        val top = primaryWeakness
        val delta = blunderDeltaPct
        val base = when {
            stage == GrowthStage.EARLY -> {
                val acc = accuracyRecent.roundToInt()
                if (top != null) {
                    if (tone == CoachTone.DIRECT) {
                        "首检准确率 $acc%，当前头号失分点是「${top.bucket.title}」——先做 6 题专治把最痛的洞堵上！"
                    } else {
                        "初步体检平均准确率 $acc%，失误主要集中在「${top.bucket.title}」，建议先针对该弱点开展专项巩固。"
                    }
                } else {
                    if (tone == CoachTone.DIRECT) "首检准确率 $acc%，开局稳扎稳打，再复盘 ${3 - totalGames} 盘解锁完整涨棋走势！"
                    else "初步体检表现稳健（准确率 $acc%），继续积累至 3 盘复盘即可呈现完整趋势。"
                }
            }
            delta != null && delta <= -20 -> {
                if (tone == CoachTone.DIRECT) {
                    "进步肉眼可见！近期场均大漏直降 ${-delta}%（${format1(blundersEarlier!!)} → ${format1(blundersRecent)} 次/局）" +
                        (top?.let { "，下一步死磕「${it.bucket.shortLabel}」还能再涨一档！" } ?: "，继续保持这股稳劲！")
                } else {
                    "近 $recentWindowSize 盘稳定性显著提升，场均大漏下降 ${-delta}%（${format1(blundersEarlier!!)} → ${format1(blundersRecent)} 次/局）" +
                        (top?.let { "；若进一步补强「${it.bucket.shortLabel}」，涨棋节奏会更顺。" } ?: "。")
                }
            }
            blundersRecent < 0.35 -> {
                if (tone == CoachTone.DIRECT) {
                    "近期稳得像块铁板，场均仅 ${format1(blundersRecent)} 次大漏！" +
                        (top?.let { "把「${it.bucket.shortLabel}」这最后一点毛刺磨平就能冲段。" } ?: "可以向更高段位发起冲击了。")
                } else {
                    "近期行棋相当扎实，场均大漏控制在 ${format1(blundersRecent)} 次以内" +
                        (top?.let { "，当前主要可提升项为「${it.bucket.shortLabel}」。" } ?: "。")
                }
            }
            else -> {
                if (top != null) {
                    if (tone == CoachTone.DIRECT) {
                        "近 $recentWindowSize 盘场均仍有 ${format1(blundersRecent)} 次大漏，${top.sharePct}% 栽在「${top.bucket.title}」，花 3 分钟专治立刻见效！"
                    } else {
                        "近 $recentWindowSize 盘场均大漏 ${format1(blundersRecent)} 次，其中「${top.bucket.title}」占比 ${top.sharePct}%，建议优先专治该短板。"
                    }
                } else {
                    "近 $totalGames 盘平均准确率 ${accuracyRecent.roundToInt()}%，保持复盘节奏就能稳步减漏。"
                }
            }
        }
        return if (proMode && acplEarlier != null) {
            "$base（ACPL $acplEarlier → $acplRecent，n=$totalGames）"
        } else base
    }

    companion object {
        fun format1(v: Double): String = String.format("%.1f", v)

        val EMPTY = GrowthInsights(
            stage = GrowthStage.EMPTY,
            totalGames = 0,
            recentWindowSize = 0,
            earlierWindowSize = 0,
            blundersEarlier = null,
            blundersRecent = 0.0,
            blunderDeltaPct = null,
            errorsEarlier = null,
            errorsRecent = 0.0,
            openingRoundsEarlier = null,
            openingRoundsRecent = null,
            topOffBookSystemName = null,
            accuracyEarlier = null,
            accuracyRecent = 0.0,
            acplEarlier = null,
            acplRecent = 0,
            accuracySeries = emptyList(),
            phaseDistribution = PhaseDistribution(0, 0, 0),
            topWeaknesses = emptyList(),
            openMistakesByBucket = emptyMap(),
        )
    }
}

/**
 * 零引擎跨盘实战涨棋体检聚合器（纯 Kotlin、确定性、20 盘实测 < 15ms）：
 * - 防污染硬隔离：仅统计 `source in PersonalGameSources.ALL` 且 `userSide != null` 且 `analysisJson != null` 的对局；
 * - 绝不触碰名局库（master）、课程（course）、打谱研究（study）、扩展包（pack:*）或未认领外部导入。
 */
object GrowthInsightsAggregator {

    private const val MAX_GAMES = 20
    private const val MAX_BOOK_PLY = 30
    private const val OPENING_PLY_MAX = 20
    private const val MIDDLEGAME_PLY_MAX = 60

    private data class AnalyzedGame(
        val entity: UserGameEntity,
        val userSide: Side,
        val blunders: Int,
        val mistakes: Int,
        val accuracy: Double,
        val acpl: Int,
        val openingRounds: Int?,
        val offBookSystemId: String?,
    )

    fun aggregate(
        games: List<UserGameEntity>,
        openMistakes: List<MistakeEntity> = emptyList(),
        openingLookup: ((Position) -> BookLookup?)? = null,
        systemNameResolver: ((String) -> String?)? = null,
    ): GrowthInsights {
        // 防污染二次硬过滤：即使调用方传入全量对局，也绝不混入名局/打谱/未认领导入
        val personal = games
            .asSequence()
            .filter { PersonalGameSources.isPersonal(it.source) }
            .filter { !it.userSide.isNullOrBlank() && !it.analysisJson.isNullOrBlank() }
            .sortedByDescending { it.playedAt }
            .take(MAX_GAMES)
            .toList()
            .reversed() // 按时间从早到晚排列

        val parsed = ArrayList<AnalyzedGame>(personal.size)
        val bucketCounts = HashMap<WeaknessBucket, Int>()
        var openingErr = 0
        var middleErr = 0
        var endErr = 0
        val offBookSystems = HashMap<String, Int>()

        for (g in personal) {
            val sideStr = g.userSide?.lowercase()
            val side = when (sideStr) {
                "red" -> Side.RED
                "black" -> Side.BLACK
                else -> continue
            }
            val stored = g.analysisJson?.let { runCatching { GameAnalysisJson.decode(it) }.getOrNull() } ?: continue
            val stats = if (side == Side.RED) stored.red else stored.black
            val mine = stored.plies.filter { it.mover == sideStr }
            // 剔除 0~1 手即退出/认输的无效短局，避免 0% 空局或 1 步背谱 100% 扭曲实战走势与场均大漏
            if (mine.size < 2) continue
            val blunders = mine.count { it.badge == MoveBadge.BLUNDER.name }
            val mistakes = mine.count { it.badge == MoveBadge.MISTAKE.name }

            // 开局存活回合数（仅统计从标准起始局面开局的对局）
            val (survivalRounds, offBookSys) = if (openingLookup != null) {
                measureOpeningSurvival(g, side, stored, openingLookup)
            } else {
                null to null
            }
            if (offBookSys != null) offBookSystems[offBookSys] = (offBookSystems[offBookSys] ?: 0) + 1

            // 阶段失分分布 & 6 桶弱点归因（单次快进推演局面，仅在己方 ?/?? 步调用 MotifExplainer）
            val replayPos = runCatching { Fen.parse(stored.startFen, strict = false) }.getOrNull()
            for (idx in stored.plies.indices) {
                val p = stored.plies[idx]
                val playedMove = Move.parseOrNull(p.move)
                val isUserError = p.mover == sideStr &&
                    (p.badge == MoveBadge.MISTAKE.name || p.badge == MoveBadge.BLUNDER.name)
                if (isUserError) {
                    when {
                        p.ply <= OPENING_PLY_MAX -> openingErr++
                        p.ply <= MIDDLEGAME_PLY_MAX -> middleErr++
                        else -> endErr++
                    }
                    val nextPly = stored.plies.getOrNull(idx + 1)
                    val bucket = classifyStoredPly(replayPos, p, playedMove, nextPly)
                    bucketCounts[bucket] = (bucketCounts[bucket] ?: 0) + if (p.badge == MoveBadge.BLUNDER.name) 2 else 1
                }
                if (replayPos != null && playedMove != null && replayPos.isLegal(playedMove)) {
                    replayPos.makeMove(playedMove)
                }
            }

            parsed += AnalyzedGame(
                entity = g,
                userSide = side,
                blunders = blunders,
                mistakes = mistakes,
                accuracy = stats.accuracy,
                acpl = stats.acpl,
                openingRounds = survivalRounds,
                offBookSystemId = offBookSys,
            )
        }

        if (parsed.isEmpty()) return GrowthInsights.EMPTY

        // 归类未解个人错题（供 3 分钟专治优先抽题）
        val openByBucket = HashMap<WeaknessBucket, MutableList<Long>>()
        for (m in openMistakes) {
            if (m.resolved || !MistakeOrigins.isCombatRevenge(m.origin)) continue
            val bucket = classifyMistake(m)
            openByBucket.getOrPut(bucket) { ArrayList() } += m.id
        }

        val total = parsed.size
        val stage = when {
            total >= 3 -> GrowthStage.READY
            else -> GrowthStage.EARLY
        }

        // 前后窗口切分：>= 4 盘拆成最近 5~7 盘 vs 更早 5~7 盘；3 盘拆成近 2 盘 vs 首 1 盘
        val (earlier, recent) = when {
            total < 3 -> emptyList<AnalyzedGame>() to parsed
            total == 3 -> parsed.take(1) to parsed.takeLast(2)
            else -> {
                val recentSize = minOf(7, (total + 1) / 2)
                val earlierSlice = parsed.dropLast(recentSize).takeLast(7)
                earlierSlice to parsed.takeLast(recentSize)
            }
        }

        val blundersRecent = recent.map { it.blunders }.average()
        val blundersEarlier = earlier.takeIf { it.isNotEmpty() }?.map { it.blunders }?.average()
        val blunderDeltaPct = if (blundersEarlier != null && blundersEarlier > 0.05) {
            (((blundersRecent - blundersEarlier) / blundersEarlier) * 100.0).roundToInt()
        } else null

        val errorsRecent = recent.map { it.blunders + it.mistakes }.average()
        val errorsEarlier = earlier.takeIf { it.isNotEmpty() }?.map { it.blunders + it.mistakes }?.average()

        val recentOpenings = recent.mapNotNull { it.openingRounds }
        val earlierOpenings = earlier.mapNotNull { it.openingRounds }
        val openingRecent = recentOpenings.takeIf { it.isNotEmpty() }?.average()
        val openingEarlier = earlierOpenings.takeIf { it.isNotEmpty() }?.average()

        val accuracyRecent = recent.map { it.accuracy }.average()
        val accuracyEarlier = earlier.takeIf { it.isNotEmpty() }?.map { it.accuracy }?.average()
        val acplRecent = recent.map { it.acpl }.average().roundToInt()
        val acplEarlier = earlier.takeIf { it.isNotEmpty() }?.map { it.acpl }?.average()?.roundToInt()

        val series = parsed.takeLast(12).map {
            AccuracyPoint(
                gameId = it.entity.id,
                title = it.entity.title,
                playedAt = it.entity.playedAt,
                accuracy = it.accuracy,
                acpl = it.acpl,
                blunders = it.blunders,
                mistakes = it.mistakes,
            )
        }

        val totalWeight = bucketCounts.values.sum()
        val topWeaknesses = if (totalWeight > 0) {
            bucketCounts.entries
                .sortedWith(compareByDescending<Map.Entry<WeaknessBucket, Int>> { it.value }.thenBy { it.key.ordinal })
                .take(2)
                .map { (bucket, count) ->
                    WeaknessSummary(
                        bucket = bucket,
                        count = count,
                        sharePct = (count * 100.0 / totalWeight).roundToInt().coerceIn(1, 100),
                        openMistakeIds = openByBucket[bucket].orEmpty(),
                    )
                }
        } else {
            emptyList()
        }

        val topSysId = offBookSystems.entries.maxByOrNull { it.value }?.key
        val topSysName = topSysId?.let { id -> systemNameResolver?.invoke(id) ?: id }

        return GrowthInsights(
            stage = stage,
            totalGames = total,
            recentWindowSize = recent.size,
            earlierWindowSize = earlier.size,
            blundersEarlier = blundersEarlier,
            blundersRecent = blundersRecent,
            blunderDeltaPct = blunderDeltaPct,
            errorsEarlier = errorsEarlier,
            errorsRecent = errorsRecent,
            openingRoundsEarlier = openingEarlier,
            openingRoundsRecent = openingRecent,
            topOffBookSystemName = topSysName,
            accuracyEarlier = accuracyEarlier,
            accuracyRecent = accuracyRecent,
            acplEarlier = acplEarlier,
            acplRecent = acplRecent,
            accuracySeries = series,
            phaseDistribution = PhaseDistribution(openingErr, middleErr, endErr),
            topWeaknesses = topWeaknesses,
            openMistakesByBucket = openByBucket,
        )
    }

    private fun classifyStoredPly(
        before: Position?,
        ply: StoredPly,
        playedMove: Move?,
        nextPly: StoredPly?,
    ): WeaknessBucket {
        val motifs = LinkedHashSet<Motif>()
        if (before != null && playedMove != null && before.isLegal(playedMove)) {
            val after = before.copy().also { it.makeMove(playedMove) }
            val threat = nextPly?.best?.let(Move::parseOrNull)?.takeIf { after.isLegal(it) }
                ?: nextPly?.move?.let(Move::parseOrNull)?.takeIf { after.isLegal(it) }
            if (threat != null) {
                runCatching { MotifExplainer.explain(after, threat).motifs.forEach { motifs += it.motif } }
            }
            ply.best?.let(Move::parseOrNull)?.takeIf { before.isLegal(it) }?.let { best ->
                runCatching { MotifExplainer.explain(before, best).motifs.forEach { motifs += it.motif } }
            }
        }
        return mapMotifsToBucket(motifs, ply.ply)
    }

    /** 将单步漏着/大漏归入 6 大棋友弱点桶（分析对手反击母题优先，其次看己方失着与开局阶段）。 */
    fun classifyPly(ply: PlyAnalysis, nextPly: PlyAnalysis?): WeaknessBucket {
        val before = runCatching { Fen.parse(ply.fenBefore, strict = false) }.getOrNull()
        val motifs = LinkedHashSet<Motif>()
        if (before != null && before.isLegal(ply.move)) {
            val after = before.copy().also { it.makeMove(ply.move) }
            val threat = nextPly?.bestMove?.takeIf { after.isLegal(it) }
                ?: nextPly?.move?.takeIf { after.isLegal(it) }
            if (threat != null) {
                runCatching { MotifExplainer.explain(after, threat).motifs.forEach { motifs += it.motif } }
            }
            ply.bestMove?.takeIf { before.isLegal(it) }?.let { best ->
                runCatching { MotifExplainer.explain(before, best).motifs.forEach { motifs += it.motif } }
            }
        }
        return mapMotifsToBucket(motifs, ply.ply)
    }

    /** 将错题本条目归入 6 大棋友弱点桶（供 3 分钟专治精准匹配未解错题）。 */
    fun classifyMistake(m: MistakeEntity): WeaknessBucket {
        val before = runCatching { Fen.parse(m.fen, strict = false) }.getOrNull()
        val motifs = LinkedHashSet<Motif>()
        if (before != null) {
            val best = m.best?.let(Move::parseOrNull)?.takeIf { before.isLegal(it) }
            if (best != null) {
                runCatching { MotifExplainer.explain(before, best).motifs.forEach { motifs += it.motif } }
            }
            val played = Move.parseOrNull(m.played)?.takeIf { before.isLegal(it) }
            if (played != null) {
                runCatching { MotifExplainer.explain(before, played).motifs.forEach { motifs += it.motif } }
            }
        }
        val plyHint = if (m.ply > 0) m.ply else 25
        return mapMotifsToBucket(motifs, plyHint)
    }

    internal fun mapMotifsToBucket(motifs: Set<Motif>, ply: Int): WeaknessBucket {
        if (motifs.any { it in FORK_PIN_MOTIFS }) return WeaknessBucket.TACTICAL_FORK_PIN
        if (motifs.any { it in BACK_RANK_MOTIFS }) return WeaknessBucket.BACK_RANK_SACRIFICE
        if (motifs.any { it in INVASION_MOTIFS }) return WeaknessBucket.ROOK_HORSE_INVASION
        if (motifs.any { it in GUARD_MOTIFS }) return WeaknessBucket.GUARD_COLLAPSE
        if (ply in 1..OPENING_PLY_MAX) return WeaknessBucket.OPENING_TRAP_OFFBOOK
        return WeaknessBucket.HANGING_PIECE
    }

    private fun measureOpeningSurvival(
        g: UserGameEntity,
        userSide: Side,
        stored: StoredAnalysis,
        lookup: (Position) -> BookLookup?,
    ): Pair<Int?, String?> {
        val start = runCatching { Fen.parse(g.startFen, strict = false) }.getOrNull() ?: return null to null
        if (Fen.format(start) != Position.START_FEN) return null to null
        val moves = stored.plies.mapNotNull { Move.parseOrNull(it.move) }.ifEmpty {
            g.moves.split(' ').filter { it.isNotBlank() }.mapNotNull(Move::parseOrNull)
        }
        if (moves.isEmpty()) return null to null

        val pos = start.copy()
        var survivedPly = 0
        var lastSys: String? = null
        var offBookSys: String? = null
        val limit = minOf(moves.size, MAX_BOOK_PLY)
        for (i in 0 until limit) {
            val m = moves[i]
            if (!pos.isLegal(m)) break
            val lk = lookup(pos)
            if (lk == null || lk.moves.isEmpty()) {
                survivedPly = i
                break
            }
            val matched = lk.moves.firstOrNull { it.move == m || it.move == m.mirror() }
            if (matched != null) {
                matched.systemId?.let { lastSys = it }
                pos.makeMove(m)
                survivedPly = i + 1
            } else {
                if (pos.sideToMove == userSide) {
                    offBookSys = lastSys ?: lk.moves.firstOrNull()?.systemId
                }
                survivedPly = i
                break
            }
        }
        val rounds = if (survivedPly == 0) 0 else (survivedPly + 1) / 2
        return rounds to offBookSys
    }

    private val FORK_PIN_MOTIFS = setOf(
        Motif.DISCOVERED_CHECK,
        Motif.FORK,
        Motif.PIN,
    )

    private val BACK_RANK_MOTIFS = setOf(
        Motif.CHECKMATE,
        Motif.MATE_DOUBLE_ROOK,
        Motif.MATE_SMOTHERED,
        Motif.MATE_HORSE_CANNON,
        Motif.MATE_IRON_BOLT,
        Motif.MATE_DOUBLE_CANNON,
        Motif.SACRIFICE,
        Motif.EMPTY_CANNON,
        Motif.BOTTOM_CANNON,
        Motif.HEAVEN_EARTH_CANNON,
    )

    private val INVASION_MOTIFS = setOf(
        Motif.WOCAO_HORSE,
        Motif.GUAJIAO_HORSE,
        Motif.PANHE_HORSE,
        Motif.CROSS_RIVER_ROOK,
        Motif.RIB_ROOK,
        Motif.PATROL_ROOK,
        Motif.TYRANT_ROOK,
    )

    private val GUARD_MOTIFS = setOf(
        Motif.BREAK_ADVISOR,
        Motif.BREAK_ELEPHANT,
        Motif.WEAK_DEFENSE,
    )
}
