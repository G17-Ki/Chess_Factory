package com.yijie.xiangqi.ui.share

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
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
    val boardFen: String
    val orientation: Side
    val lastMove: Move?
    val arrows: List<BoardArrow>
    val badges: List<BoardBadge>
    val boardCaption: String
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
        override val boardFen: String,
        override val orientation: Side,
        override val lastMove: Move?,
        override val arrows: List<BoardArrow>,
        override val badges: List<BoardBadge>,
        override val boardCaption: String,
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

    /** 飞刀命中 / 绝杀收官 / 残局闯关 高光纪念图（大棋盘居中 + 朱砂方印 + 战果标签）。 */
    data class StrikeMoment(
        override val title: String,
        val subtitle: String,
        override val sealTitle: String,
        override val sealSubtitle: String,
        override val boardFen: String,
        override val orientation: Side,
        override val lastMove: Move?,
        override val arrows: List<BoardArrow>,
        override val badges: List<BoardBadge>,
        override val boardCaption: String,
        val tags: List<String>,
        override val coachQuote: String,
    ) : SharePosterPayload {
        override val kicker: String get() = "弈阶 · 高光时刻"
        override val filePrefix: String get() = "strike"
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
    }
}
