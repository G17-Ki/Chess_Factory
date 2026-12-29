package com.yijie.xiangqi.ui.share

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.screens.mastery.GrowthInsights
import com.yijie.xiangqi.ui.screens.mastery.GrowthStage
import com.yijie.xiangqi.ui.screens.spar.SurvivalRushState
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** 新中式战报分享图的两套内建美学风格（DEC-006）。 */
enum class SharePosterStyle(val label: String) {
    PAPER("宣纸古韵"),
    WALNUT("胡桃木金漆"),
}

data class PosterMetric(
    val label: String,
    val value: String,
    val emphasize: Boolean = false,
)

/**
 * 战报分享图统一渲染载荷（纯数据结构，可在 JVM 直接单测高光选步与隐私脱敏逻辑）。
 */
sealed interface SharePosterPayload {
    val kicker: String
    val title: String
    val sealTitle: String
    val sealSubtitle: String
    val coachQuote: String
    val filePrefix: String

    /** 整盘复盘战报图（含红黑胜率曲线、3 项关键指标与隐私棋手名开关）。 */
    data class ReviewReport(
        override val title: String,
        val redPlayer: String,
        val blackPlayer: String,
        val dateLabel: String,
        val resultLabel: String,
        override val sealTitle: String,
        override val sealSubtitle: String,
        val boardFen: String,
        val orientation: Side,
        val lastMove: Move?,
        val arrows: List<BoardArrow>,
        val badges: List<BoardBadge>,
        val boardCaption: String,
        val metrics: List<PosterMetric>,
        /** 红方胜率曲线（0f..1f）。 */
        val winCurve: List<Float>,
        val highlightPly: Int,
        override val coachQuote: String,
    ) : SharePosterPayload {
        override val kicker: String get() = "弈阶 · 复盘战报"
        override val filePrefix: String get() = "review"

        fun displayTitle(hidePlayerNames: Boolean): String {
            if (!hidePlayerNames) return title
            val r = redPlayer.trim()
            val b = blackPlayer.trim()
            val containsNamedPlayer = (r.isNotEmpty() && !r.startsWith("我（") && !r.startsWith("对手（") && r != "红方" && title.contains(r)) ||
                (b.isNotEmpty() && !b.startsWith("我（") && !b.startsWith("对手（") && b != "黑方" && title.contains(b))
            return if (containsNamedPlayer) "实战复盘战报" else title
        }

        fun subtitle(hidePlayerNames: Boolean): String {
            val match = if (hidePlayerNames) {
                "红方 对 黑方"
            } else {
                val r = redPlayer.ifBlank { "红方" }
                val b = blackPlayer.ifBlank { "黑方" }
                if (title.contains(r) && title.contains(b)) null else "$r 对 $b"
            }
            return listOf(match, resultLabel.takeIf { it.isNotBlank() && it != "*" }, dateLabel)
                .filterNotNull()
                .filter { it.isNotBlank() }
                .joinToString(" · ")
        }
    }

    /** 飞刀命中 / 绝杀收官 / 残局闯关 / 连杀排雷 高光纪念图（大棋盘居中 + 朱砂方印 + 战果标签）。 */
    data class StrikeMoment(
        override val title: String,
        val subtitle: String,
        override val sealTitle: String,
        override val sealSubtitle: String,
        val boardFen: String,
        val orientation: Side,
        val lastMove: Move?,
        val arrows: List<BoardArrow>,
        val badges: List<BoardBadge>,
        val boardCaption: String,
        val tags: List<String>,
        override val coachQuote: String,
        val kickerOverride: String? = null,
        val filePrefixOverride: String? = null,
    ) : SharePosterPayload {
        override val kicker: String get() = kickerOverride ?: "弈阶 · 高光时刻"
        override val filePrefix: String get() = filePrefixOverride ?: "strike"
    }

    /** 跨盘实战「阶段涨棋体检战报图」（大漏下降对比 + 准确率走势图 + 三阶段失分分布 + 弱点诊断）。 */
    data class GrowthCheckup(
        override val title: String,
        val subtitle: String,
        override val sealTitle: String,
        override val sealSubtitle: String,
        val metrics: List<PosterMetric>,
        /** 近期准确率序列（0..100，按时间升序）。 */
        val accuracySeries: List<Float>,
        val phaseOpeningPct: Int,
        val phaseMiddlePct: Int,
        val phaseEndgamePct: Int,
        val phaseTotalErrors: Int,
        val topWeaknesses: List<Pair<String, Int>>,
        val proFootnote: String?,
        override val coachQuote: String,
    ) : SharePosterPayload {
        override val kicker: String get() = "弈阶 · 阶段涨棋体检"
        override val filePrefix: String get() = "growth"
    }

    companion object {
        private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy.MM.dd")

        /**
         * 为整盘复盘自动挑选最具传播张力的“高光局面步”：
         * - 若本局存在明确头号病根 [fatalPly] 且己方准确率 < 75%（或败局且有大漏），优先定格至病根步，确保棋盘与「私教点睛」完全呼应；
         * - 否则优先级：己方妙手/飞刀（!! / ⚡）> 胜负手 > 己方头号漏着 > 终局末步。
         */
        fun pickHighlightPly(
            report: GameReport,
            userSide: Side,
            result: String = "*",
            fatalPly: Int? = null,
        ): Int {
            val stats = if (userSide == Side.RED) report.red else report.black
            val mine = report.plies.filter { it.mover == userSide }
            val userLost = (userSide == Side.RED && result == "0-1") || (userSide == Side.BLACK && result == "1-0")
            val resolvedFatal = fatalPly ?: mine
                .filter { it.badge == MoveBadge.BLUNDER || it.badge == MoveBadge.MISTAKE }
                .maxByOrNull { it.winDrop * 1000.0 + it.cpLoss }
                ?.ply
            val hasBlunder = mine.any { it.badge == MoveBadge.BLUNDER }
            if (resolvedFatal != null && resolvedFatal in 1..report.plies.size) {
                if (stats.accuracy < 75.0 || (userLost && hasBlunder)) {
                    return resolvedFatal
                }
            }
            mine.firstOrNull { it.badge == MoveBadge.BRILLIANT || it.badge == MoveBadge.STRIKE }?.let { return it.ply }
            report.turningPoints.firstOrNull()?.takeIf { it in 1..report.plies.size }?.let { return it }
            if (resolvedFatal != null && resolvedFatal in 1..report.plies.size) return resolvedFatal
            return report.plies.size.coerceAtLeast(0)
        }

        fun fromReviewReport(
            report: GameReport,
            userSide: Side,
            title: String,
            redPlayer: String?,
            blackPlayer: String?,
            result: String = "*",
            tone: CoachTone = CoachTone.DIRECT,
            proMode: Boolean = false,
            offBookPly: Int? = null,
            offBookName: String? = null,
            guardSaves: Int? = null,
        ): ReviewReport {
            val stats = if (userSide == Side.RED) report.red else report.black
            val mine = report.plies.filter { it.mover == userSide }
            val highlights = mine.count { it.badge == MoveBadge.BRILLIANT || it.badge == MoveBadge.STRIKE }
            val errors = mine.count { it.badge == MoveBadge.BLUNDER || it.badge == MoveBadge.MISTAKE }
            val diag = CoachNarrator.diagnoseGame(
                report = report,
                userSide = userSide,
                offBookPly = offBookPly,
                offBookName = offBookName,
                tone = tone,
                proMode = proMode,
            )
            val highlightPly = pickHighlightPly(report, userSide, result = result, fatalPly = diag.fatalPly)

            val pos = Fen.parse(report.startFen, strict = false)
            for (i in 0 until highlightPly.coerceAtMost(report.plies.size)) {
                val m = report.plies[i].move
                if (pos.isLegal(m)) pos.makeMove(m)
            }
            val plyInfo = report.plies.getOrNull(highlightPly - 1)
            val arrows = buildList {
                if (plyInfo != null) {
                    if (plyInfo.badge.isError && plyInfo.bestMove != null) {
                        val before = Fen.parse(plyInfo.fenBefore, strict = false)
                        if (before.isLegal(plyInfo.bestMove!!)) {
                            add(BoardArrow(plyInfo.bestMove!!, ArrowKind.PRIMARY))
                        }
                        add(BoardArrow(plyInfo.move, ArrowKind.THREAT))
                    } else {
                        add(BoardArrow(plyInfo.move, ArrowKind.PRIMARY))
                    }
                }
            }
            val badges = listOfNotNull(plyInfo?.let { BoardBadge(it.move.to, it.badge) })
            val caption = if (plyInfo != null) {
                "关键定格 · 第 ${plyInfo.ply} 手 ${plyInfo.chinese} ${plyInfo.badge.symbol}"
            } else {
                "全盘共 ${report.plies.size} 步"
            }

            val midMetric = if (guardSaves != null && guardSaves > 0) {
                PosterMetric("防漏救险", "$guardSaves 次", emphasize = true)
            } else {
                PosterMetric("亮眼好棋", "$highlights 步", emphasize = highlights > 0)
            }
            val metrics = listOf(
                PosterMetric("己方准确率", "${stats.accuracy.roundToInt()}%", emphasize = stats.accuracy >= 85.0),
                midMetric,
                PosterMetric("待补漏着", if (errors == 0) "0 漏着" else "$errors 处", emphasize = errors == 0),
            )
            val resultText = when (result) {
                "1-0" -> "红胜"
                "0-1" -> "黑胜"
                "1/2-1/2" -> "和棋"
                else -> ""
            }
            val sealTitle = when {
                stats.performance.reliable -> stats.performance.label
                errors == 0 && stats.accuracy >= 85.0 -> "全盘稳健"
                else -> "精准 ${stats.accuracy.roundToInt()}%"
            }
            return ReviewReport(
                title = title.ifBlank { "全盘复盘战报" },
                redPlayer = redPlayer?.trim().orEmpty().ifBlank { if (userSide == Side.RED) "我（执红）" else "对手（红）" },
                blackPlayer = blackPlayer?.trim().orEmpty().ifBlank { if (userSide == Side.BLACK) "我（执黑）" else "对手（黑）" },
                dateLabel = LocalDate.now().format(DATE_FMT),
                resultLabel = resultText,
                sealTitle = sealTitle,
                sealSubtitle = if (userSide == Side.RED) "执红表现" else "执黑表现",
                boardFen = Fen.format(pos),
                orientation = userSide,
                lastMove = plyInfo?.move,
                arrows = arrows,
                badges = badges,
                boardCaption = caption,
                metrics = metrics,
                winCurve = report.winCurve.map { it.toFloat().coerceIn(0f, 1f) },
                highlightPly = highlightPly,
                coachQuote = diag.headline,
            )
        }

        fun fromStrike(
            title: String,
            subtitle: String,
            sealTitle: String,
            sealSubtitle: String,
            position: Position,
            orientation: Side,
            fatalMove: Move?,
            badge: MoveBadge? = MoveBadge.STRIKE,
            tags: List<String>,
            coachQuote: String,
            beforePosition: Position? = null,
        ): StrikeMoment {
            val moveCn = if (fatalMove != null && beforePosition != null && beforePosition.isLegal(fatalMove)) {
                Notation.toChinese(beforePosition, fatalMove)
            } else null
            val caption = if (moveCn != null) "一击定音 · $moveCn" else "胜负定格"
            return StrikeMoment(
                title = title,
                subtitle = subtitle,
                sealTitle = sealTitle,
                sealSubtitle = sealSubtitle,
                boardFen = Fen.format(position),
                orientation = orientation,
                lastMove = fatalMove,
                arrows = listOfNotNull(fatalMove?.let { BoardArrow(it, ArrowKind.PRIMARY) }),
                badges = listOfNotNull(if (fatalMove != null && badge != null) BoardBadge(fatalMove.to, badge) else null),
                boardCaption = caption,
                tags = tags.take(3),
                coachQuote = coachQuote,
            )
        }

        /** 连杀排雷生存赛战报分享图：定格本局攻克最高评分一击 + 6 阶朱砂称号方印 + 清晰档位口径。 */
        fun fromSurvivalRush(
            state: SurvivalRushState,
            tone: CoachTone = CoachTone.DIRECT,
        ): StrikeMoment {
            val dateStr = LocalDate.now().format(DATE_FMT)
            val hi = state.bestHighlight
            val boardFen = hi?.afterFen ?: state.currentFen
            val orientation = hi?.item?.solverSide ?: state.currentItem?.solverSide ?: Side.RED
            val winMove = hi?.winningMove
            val moveCn = if (hi != null) {
                val before = runCatching { Fen.parse(hi.beforeFen, strict = false) }.getOrNull()
                if (before != null && before.isLegal(hi.winningMove)) Notation.toChinese(before, hi.winningMove) else null
            } else null

            val caption = when {
                hi != null && moveCn != null -> "最高难度一击 · ${hi.item.title}（${hi.item.rating}）· $moveCn"
                hi != null -> "最高难度一击 · ${hi.item.title}（${hi.item.rating}）"
                else -> "${state.preset.label} · ${state.theme.label}"
            }
            val tier = state.titleTier
            val quote = when (tone) {
                CoachTone.DIRECT -> when {
                    state.isNewRecord && state.solvedCount >= 15 ->
                        "刷新个人纪录！${state.preset.label}一口气连斩 ${state.solvedCount} 题、最高 ${state.maxStreak} 连击，这波算力直接封神！"
                    state.isNewRecord ->
                        "创下新纪录！${state.preset.label}拿下 ${state.solvedCount} 题（正确率 ${state.accuracyPct}%），手感正热趁胜再冲一局！"
                    state.misses.isNotEmpty() ->
                        "${state.preset.label}斩获 ${state.solvedCount} 题（最高 ${state.maxStreak} 连击）。把这 ${state.misses.size} 块绊脚石收进复仇错题，下回稳破纪录！"
                    else ->
                        "${tier.blurb}（${state.preset.label} · 正确率 ${state.accuracyPct}%）。"
                }
                CoachTone.CALM -> when {
                    state.isNewRecord ->
                        "${state.preset.label}刷新个人最佳，连克 ${state.solvedCount} 题、最高 ${state.maxStreak} 连击，算度与稳定性俱佳。"
                    state.misses.isNotEmpty() ->
                        "本局连克 ${state.solvedCount} 题，正确率 ${state.accuracyPct}%；将 ${state.misses.size} 处失手纳入复仇复习，下轮可再进一步。"
                    else ->
                        "${tier.blurb}，稳扎稳打持续精进。"
                }
            }
            val sealSub = if (state.isNewRecord) "破纪录·${state.preset.shortLabel}" else state.preset.shortLabel
            return StrikeMoment(
                title = "${state.preset.label} · 连杀 ${state.solvedCount} 题",
                subtitle = "${state.theme.label} · 最高 ${state.maxStreak} 连击 · 正确率 ${state.accuracyPct}% · $dateStr",
                sealTitle = tier.name,
                sealSubtitle = sealSub,
                boardFen = boardFen,
                orientation = orientation,
                lastMove = winMove,
                arrows = listOfNotNull(winMove?.let { BoardArrow(it, ArrowKind.PRIMARY) }),
                badges = listOfNotNull(winMove?.let { BoardBadge(it.to, if (hi?.item?.mate != null) MoveBadge.BRILLIANT else MoveBadge.STRIKE) }),
                boardCaption = caption,
                tags = listOf(
                    "${state.preset.shortLabel} · ${state.solvedCount}连杀",
                    "最高 ${state.maxStreak} 连击",
                    "正确率 ${state.accuracyPct}%",
                ),
                coachQuote = quote,
                kickerOverride = "弈阶 · 连杀排雷战报",
                filePrefixOverride = "survival_${state.preset.id}",
            )
        }

        fun fromGrowthInsights(
            insights: GrowthInsights,
            currentRank: Rank,
            tone: CoachTone = CoachTone.DIRECT,
            proMode: Boolean = false,
        ): GrowthCheckup {
            val dateStr = LocalDate.now().format(DATE_FMT)
            val delta = insights.blunderDeltaPct
            val sealTitle = when {
                insights.stage == GrowthStage.EARLY -> "首次体检"
                delta != null && delta <= -15 -> "大漏↓${-delta}%"
                insights.blundersRecent < 0.05 -> "零大漏"
                insights.accuracyRecent >= 85.0 -> "棋风稳健"
                else -> "稳步进阶"
            }
            val blunderValue = if (insights.blundersEarlier != null) {
                "${GrowthInsights.format1(insights.blundersEarlier)}→${GrowthInsights.format1(insights.blundersRecent)}"
            } else {
                "${GrowthInsights.format1(insights.blundersRecent)} 次/局"
            }
            val openingValue = when {
                insights.openingRoundsEarlier != null && insights.openingRoundsRecent != null -> {
                    "第${insights.openingRoundsEarlier.roundToInt()}→${insights.openingRoundsRecent.roundToInt()}回"
                }
                insights.openingRoundsRecent != null -> "第${insights.openingRoundsRecent.roundToInt()}回合"
                else -> "待积累"
            }
            val metrics = listOf(
                PosterMetric(
                    label = if (delta != null && delta < 0) "场均大漏（↓${-delta}%）" else "场均大漏",
                    value = blunderValue,
                    emphasize = (delta != null && delta <= -15) || insights.blundersRecent < 0.5,
                ),
                PosterMetric(
                    label = "近期精准度",
                    value = "${insights.accuracyRecent.roundToInt()}%",
                    emphasize = insights.accuracyRecent >= 82.0,
                ),
                PosterMetric(
                    label = "开局存活深度",
                    value = openingValue,
                    emphasize = (insights.openingRoundsRecent ?: 0.0) >= 9.0,
                ),
            )
            val phase = insights.phaseDistribution
            val proNote = if (proMode) {
                buildString {
                    append("样本 n=${insights.totalGames}")
                    if (insights.acplEarlier != null) append(" · ACPL ${insights.acplEarlier}→${insights.acplRecent}")
                    else append(" · ACPL ${insights.acplRecent}")
                    insights.topOffBookSystemName?.let { append(" · 常脱谱 $it") }
                }
            } else null

            return GrowthCheckup(
                title = "近 ${insights.totalGames} 盘实战涨棋体检",
                subtitle = "认证${currentRank.label} · 仅统计个人实战与认领导入 · $dateStr",
                sealTitle = sealTitle,
                sealSubtitle = "认证${currentRank.label}",
                metrics = metrics,
                accuracySeries = insights.accuracySeries.map { it.accuracy.toFloat().coerceIn(0f, 100f) },
                phaseOpeningPct = phase.openingPct,
                phaseMiddlePct = phase.middlegamePct,
                phaseEndgamePct = phase.endgamePct,
                phaseTotalErrors = phase.total,
                topWeaknesses = insights.topWeaknesses.map { it.bucket.title to it.sharePct },
                proFootnote = proNote,
                coachQuote = insights.coachSummary(tone, proMode),
            )
        }
    }
}
