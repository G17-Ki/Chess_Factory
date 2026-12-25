package com.yijie.xiangqi.ui.share

import androidx.compose.ui.Alignment
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.analysis.Performance
import com.yijie.xiangqi.training.analysis.PlyAnalysis
import com.yijie.xiangqi.training.analysis.SideStats
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.ui.components.sealPlacementFor
import com.yijie.xiangqi.ui.screens.editor.WildTrapCounter
import com.yijie.xiangqi.ui.screens.mastery.AccuracyPoint
import com.yijie.xiangqi.ui.screens.mastery.GrowthInsights
import com.yijie.xiangqi.ui.screens.mastery.GrowthStage
import com.yijie.xiangqi.ui.screens.mastery.PhaseDistribution
import com.yijie.xiangqi.ui.screens.mastery.WeaknessBucket
import com.yijie.xiangqi.ui.screens.mastery.WeaknessSummary
import com.yijie.xiangqi.ui.screens.mastery.buildMistakeView
import com.yijie.xiangqi.ui.screens.mastery.mistakeOriginLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharePosterModelsTest {

    @Test
    fun highlightSealAvoidsUpperRightQuadrant() {
        // 红方视角：右上角（file=7, rank=8）应自动避让至左上角 TopStart (+5°)
        val (alignRed, rotRed) = sealPlacementFor(Square.of(7, 8), Side.RED)
        assertEquals(Alignment.TopStart, alignRed)
        assertEquals(5f, rotRed, 1e-4f)

        // 红方视角：左下角（file=1, rank=2）保持默认右上角 TopEnd (-5°)
        val (alignSafe, rotSafe) = sealPlacementFor(Square.of(1, 2), Side.RED)
        assertEquals(Alignment.TopEnd, alignSafe)
        assertEquals(-5f, rotSafe, 1e-4f)

        // 黑方翻转视角：视觉右上角对应棋盘 (file=1, rank=1)
        val (alignBlack, rotBlack) = sealPlacementFor(Square.of(1, 1), Side.BLACK)
        assertEquals(Alignment.TopStart, alignBlack)
        assertEquals(5f, rotBlack, 1e-4f)
    }

    @Test
    fun reviewReportPayloadPicksHighlightAndRespectsPrivacySwitch() {
        val p0 = Position.startpos()
        val m1 = Move.parse("h2e2")
        val p1 = p0.copy().also { it.makeMove(m1) }
        val m2 = Move.parse("h9g7")
        val p2 = p1.copy().also { it.makeMove(m2) }
        val m3 = Move.parse("h0g2")

        val plies = listOf(
            PlyAnalysis(
                ply = 1, move = m1, mover = Side.RED, chinese = "炮二平五",
                fenBefore = Fen.format(p0),
                evalBeforeRed = 20, evalAfterRed = 30, winBefore = 0.52, winAfter = 0.54,
                cpLoss = 0, badge = MoveBadge.GOOD, bestMove = m1, bestLine = listOf(m1),
                secondGapCp = 25, accuracy = 100.0, explanation = null,
            ),
            PlyAnalysis(
                ply = 2, move = m2, mover = Side.BLACK, chinese = "马8进7",
                fenBefore = Fen.format(p1),
                evalBeforeRed = 30, evalAfterRed = 25, winBefore = 0.46, winAfter = 0.47,
                cpLoss = 0, badge = MoveBadge.GOOD, bestMove = m2, bestLine = listOf(m2),
                secondGapCp = 15, accuracy = 100.0, explanation = null,
            ),
            PlyAnalysis(
                ply = 3, move = m3, mover = Side.RED, chinese = "马二进三",
                fenBefore = Fen.format(p2),
                evalBeforeRed = 25, evalAfterRed = 180, winBefore = 0.53, winAfter = 0.72,
                cpLoss = 0, badge = MoveBadge.BRILLIANT, bestMove = m3, bestLine = listOf(m3),
                secondGapCp = 160, accuracy = 100.0, explanation = null,
            ),
        )
        val report = GameReport(
            startFen = Position.START_FEN,
            plies = plies,
            evalCurve = listOf(20, 30, 25, 180),
            winCurve = listOf(0.52, 0.54, 0.53, 0.72),
            red = SideStats(92.0, 12, mapOf(MoveBadge.BRILLIANT to 1, MoveBadge.GOOD to 1), Performance(Rank.L8, false)),
            black = SideStats(85.0, 22, mapOf(MoveBadge.GOOD to 1), Performance(Rank.L7, false)),
            turningPoints = listOf(3),
        )

        assertEquals(3, SharePosterPayload.pickHighlightPly(report, Side.RED))

        val payload = SharePosterPayload.fromReviewReport(
            report = report,
            userSide = Side.RED,
            title = "中炮破屏风",
            redPlayer = "张三",
            blackPlayer = "李四",
            result = "1-0",
        )
        assertTrue(payload.subtitle(hidePlayerNames = false).contains("张三"))
        assertTrue(payload.subtitle(hidePlayerNames = false).contains("李四"))
        assertFalse(payload.subtitle(hidePlayerNames = true).contains("张三"))
        assertFalse(payload.subtitle(hidePlayerNames = true).contains("李四"))
        assertTrue(payload.subtitle(hidePlayerNames = true).contains("红方 对 黑方"))

        val namedTitlePayload = SharePosterPayload.fromReviewReport(
            report = report.copy(
                red = report.red.copy(performance = Performance(Rank.L8, false, reliable = false)),
            ),
            userSide = Side.RED,
            title = "张三 对 李四",
            redPlayer = "张三",
            blackPlayer = "李四",
            result = "1-0",
        )
        assertEquals("张三 对 李四", namedTitlePayload.displayTitle(hidePlayerNames = false))
        assertEquals("实战复盘战报", namedTitlePayload.displayTitle(hidePlayerNames = true))
        assertEquals("全盘稳健", namedTitlePayload.sealTitle)
        // B-P3-3: 标题已含双方棋手名时，副标题不重复输出“张三 对 李四”
        assertFalse(namedTitlePayload.subtitle(hidePlayerNames = false).contains("张三 对 李四"))
        assertTrue(namedTitlePayload.subtitle(hidePlayerNames = false).startsWith("红胜 · "))
    }

    @Test
    fun pickHighlightPlyPrioritizesFatalPlyWhenLowAccuracyOrLostWithBlunder() {
        val p0 = Position.startpos()
        val m1 = Move.parse("h2e2")
        val p1 = p0.copy().also { it.makeMove(m1) }
        val m2 = Move.parse("h9g7")
        val p2 = p1.copy().also { it.makeMove(m2) }
        val m3 = Move.parse("h0g2")

        val plies = listOf(
            PlyAnalysis(
                ply = 1, move = m1, mover = Side.RED, chinese = "炮二平五",
                fenBefore = Fen.format(p0),
                evalBeforeRed = 20, evalAfterRed = -550, winBefore = 0.52, winAfter = 0.14,
                cpLoss = 570, badge = MoveBadge.BLUNDER, bestMove = Move.parse("b2e2"), bestLine = listOf(Move.parse("b2e2")),
                secondGapCp = 40, accuracy = 30.0, explanation = null,
            ),
            PlyAnalysis(
                ply = 2, move = m2, mover = Side.BLACK, chinese = "马8进7",
                fenBefore = Fen.format(p1),
                evalBeforeRed = -550, evalAfterRed = -520, winBefore = 0.86, winAfter = 0.84,
                cpLoss = 0, badge = MoveBadge.GOOD, bestMove = m2, bestLine = listOf(m2),
                secondGapCp = 15, accuracy = 96.0, explanation = null,
            ),
            PlyAnalysis(
                ply = 3, move = m3, mover = Side.RED, chinese = "马二进三",
                fenBefore = Fen.format(p2),
                evalBeforeRed = -520, evalAfterRed = -500, winBefore = 0.16, winAfter = 0.18,
                cpLoss = 0, badge = MoveBadge.BRILLIANT, bestMove = m3, bestLine = listOf(m3),
                secondGapCp = 180, accuracy = 100.0, explanation = null,
            ),
        )
        val report = GameReport(
            startFen = Position.START_FEN,
            plies = plies,
            evalCurve = listOf(20, -550, -520, -500),
            winCurve = listOf(0.52, 0.14, 0.16, 0.18),
            red = SideStats(62.0, 210, mapOf(MoveBadge.BLUNDER to 1, MoveBadge.BRILLIANT to 1), Performance(Rank.L5, false)),
            black = SideStats(95.0, 12, mapOf(MoveBadge.GOOD to 1), Performance(Rank.L8, false)),
            turningPoints = listOf(1),
        )
        // B-P3-5: 己方准确率 < 75% 且有明确头号病根时，优先定格在病根步而非后续被动 !!
        assertEquals(1, SharePosterPayload.pickHighlightPly(report, Side.RED, result = "0-1", fatalPly = 1))
        val payload = SharePosterPayload.fromReviewReport(
            report = report,
            userSide = Side.RED,
            title = "实战复盘",
            redPlayer = "红方",
            blackPlayer = "黑方",
            result = "0-1",
        )
        assertEquals(1, payload.highlightPly)
    }

    @Test
    fun wildTrapCounterUsesGainWordingForLargeAdvantage() {
        val c = WildTrapCounter(
            fen = Position.START_FEN,
            bestMove = Move.parse("h2e2"),
            bestCn = "炮二平五",
            pvCn = "炮二平五",
            scoreCpForMover = 950,
            isMate = false,
            scoreDisplay = "+9.50",
            depth = 16,
        )
        val summary = c.plainSummary(Side.RED, CoachTone.DIRECT, proMode = false)
        assertFalse("大优不应误用丢子措辞: $summary", summary.contains("白丢"))
        assertTrue("应使用正收益大白话: $summary", summary.contains("净赚一车"))
    }

    @Test
    fun growthCheckupPosterPayloadFormatsMetricsAndSeal() {
        val insights = GrowthInsights(
            stage = GrowthStage.READY,
            totalGames = 10,
            recentWindowSize = 5,
            earlierWindowSize = 5,
            blundersEarlier = 3.2,
            blundersRecent = 1.0,
            blunderDeltaPct = -69,
            errorsEarlier = 4.5,
            errorsRecent = 1.8,
            openingRoundsEarlier = 5.0,
            openingRoundsRecent = 9.0,
            topOffBookSystemName = "中炮对屏风马",
            accuracyEarlier = 71.0,
            accuracyRecent = 86.0,
            acplEarlier = 82,
            acplRecent = 36,
            accuracySeries = listOf(
                AccuracyPoint(1, "局1", 1000L, 70.0, 85, 3, 2),
                AccuracyPoint(2, "局2", 2000L, 80.0, 50, 1, 1),
                AccuracyPoint(3, "局3", 3000L, 88.0, 32, 0, 1),
            ),
            phaseDistribution = PhaseDistribution(openingErrors = 2, middlegameErrors = 5, endgameErrors = 3),
            topWeaknesses = listOf(
                WeaknessSummary(WeaknessBucket.TACTICAL_FORK_PIN, count = 6, sharePct = 60, openMistakeIds = emptyList()),
                WeaknessSummary(WeaknessBucket.GUARD_COLLAPSE, count = 4, sharePct = 40, openMistakeIds = emptyList()),
            ),
            openMistakesByBucket = emptyMap(),
        )
        val payload = SharePosterPayload.fromGrowthInsights(insights, Rank.L6, CoachTone.DIRECT, proMode = false)
        assertEquals("大漏↓69%", payload.sealTitle)
        assertEquals(3, payload.metrics.size)
        assertTrue(payload.metrics[0].value.contains("3.2→1.0"))
        assertEquals(2, payload.topWeaknesses.size)
        assertEquals(3, payload.accuracySeries.size)
    }

    @Test
    fun ocrRevengeMistakeViewHasNoRawBlankPlaceholder() {
        val ocrMistake = MistakeEntity(
            id = 88,
            fen = Position.START_FEN,
            positionKey = Position.startpos().canonicalKey,
            played = "",
            best = "h2e2",
            cpLoss = 520,
            origin = MistakeOrigins.OCR,
            explanation = "截屏识盘反击",
            createdAt = 1_000L,
            lastAt = 1_000L,
        )
        val view = buildMistakeView(ocrMistake)
        assertEquals("截屏识盘 · 复仇", mistakeOriginLabel(ocrMistake))
        assertEquals("截屏识盘复仇局面", view.playedCn)
        assertEquals("炮二平五", view.bestCn)
        assertTrue(view.playedCn.isNotBlank())
    }
}
