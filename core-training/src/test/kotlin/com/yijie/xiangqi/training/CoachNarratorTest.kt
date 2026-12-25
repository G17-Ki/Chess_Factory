package com.yijie.xiangqi.training

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.analysis.Performance
import com.yijie.xiangqi.training.analysis.PlyAnalysis
import com.yijie.xiangqi.training.analysis.SideStats
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.training.explain.EngineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachNarratorTest {

    private val forbiddenSlang = listOf("老铁", "666", "绝绝子", "yyds", "家人们", "奥利给", "栓Q", "尊嘟假嘟", "泰裤辣")

    /**
     * 构造典型“先夸后骂”陷阱局面：
     * 红方若随手走炮二平五（h2e2），表面上看是“架起中炮”，实则放任黑车 a9a1 直接白吃红方九路车。
     */
    private val blunderTrapFen = "r3k4/9/9/4p4/4p4/9/9/7C1/R8/4K4 w - - 0 1"

    private fun assertNoForbiddenSlang(vararg texts: String) {
        for (t in texts) {
            for (bad in forbiddenSlang) {
                assertFalse("文本命中禁用油腻烂梗 [$bad]: $t", t.contains(bad, ignoreCase = true))
            }
        }
    }

    @Test fun blunderLeadsWithOpponentPunishmentInsteadOfPraisingSurfaceMove() {
        val before = Fen.parse(blunderTrapFen)
        val blunder = Move.parse("h2e2")
        val punish = Move.parse("a9a1")
        val best = Move.parse("a1a9")
        assertTrue(before.isLegal(blunder))
        assertTrue(before.isLegal(best))
        assertTrue(before.copy().also { it.makeMove(blunder) }.isLegal(punish))

        val ctx = EngineContext(
            evalBeforeCp = 40,
            evalAfterCp = -850,
            winBefore = 0.55,
            winAfter = 0.08,
            pvAfter = listOf(punish),
            bestMove = best,
        )

        val std = CoachNarrator.narrateMove(before, blunder, MoveBadge.BLUNDER, ctx, CoachTone.DIRECT, proMode = false)
        assertTrue(std.isAlert)
        assertFalse("大漏绝不能先夸『架起中炮』", std.headline.contains("架起中炮") || std.body.contains("架起中炮"))
        assertTrue("应直接指出白丢一车: ${std.headline}", std.headline.contains("白丢一车"))
        assertTrue("正文应直接点破对手惩罚着: ${std.body}", std.body.contains("车1进8") && std.body.contains("白吃你方大车"))
        assertTrue("正文应给出稳健正着: ${std.body}", std.body.contains("车九进八"))
        assertFalse("标准模式不应直接甩出冷冰冰的 cp 数值: ${std.body}", std.body.contains("cp"))

        val pro = CoachNarrator.narrateMove(before, blunder, MoveBadge.BLUNDER, ctx, CoachTone.DIRECT, proMode = true)
        assertTrue("Pro 模式应保留精确 cp 数值: ${pro.body}", pro.body.contains("cp"))

        val calm = CoachNarrator.narrateMove(before, blunder, MoveBadge.BLUNDER, ctx, CoachTone.CALM, proMode = false)
        assertNotEquals(std.headline, calm.headline)
        assertTrue(calm.body.contains("车1进8"))
        assertNoForbiddenSlang(std.headline, std.body, pro.headline, pro.body, calm.headline, calm.body)
    }

    @Test fun cpTranslationsMapToIntuitiveBattlefieldTerms() {
        assertEquals("细节稍有偏差", CoachNarrator.cpToBattlefield(60))
        assertEquals("白白丢了先手", CoachNarrator.cpToBattlefield(150))
        assertEquals("相当于白送马炮", CoachNarrator.cpToBattlefield(300))
        assertEquals("相当于白丢一车", CoachNarrator.cpToBattlefield(600))
        assertEquals("直接中绝杀或局势崩盘", CoachNarrator.cpToBattlefield(1400))
        assertEquals("直接中绝杀或局势崩盘", CoachNarrator.cpToBattlefield(50, isMate = true))

        assertEquals("丢先手", CoachNarrator.cpToShortLoss(120))
        assertEquals("白送大子", CoachNarrator.cpToShortLoss(280))
        assertEquals("白丢一车", CoachNarrator.cpToShortLoss(550))
        assertEquals("中绝杀/崩盘", CoachNarrator.cpToShortLoss(1500))
    }

    @Test fun blunderGuardAndTrapNarrationRespectToneAndProMode() {
        val before = Fen.parse(blunderTrapFen)
        val played = Move.parse("h2e2")
        val punish = Move.parse("a9a1")

        val directStd = CoachNarrator.narrateBlunderGuard(before, played, 850, punish, showThreat = true, CoachTone.DIRECT, proMode = false)
        val calmPro = CoachNarrator.narrateBlunderGuard(before, played, 850, punish, showThreat = true, CoachTone.CALM, proMode = true)
        val hiddenThreat = CoachNarrator.narrateBlunderGuard(before, played, 850, punish, showThreat = false, CoachTone.DIRECT, proMode = false)

        assertTrue(directStd.title.contains("白丢一车"))
        assertTrue(directStd.title.contains("撞枪口上了"))
        assertTrue(directStd.body.contains("车1进8"))
        assertTrue(calmPro.title.contains("8.5 分"))
        assertNotEquals(directStd.title, calmPro.title)
        assertFalse(hiddenThreat.body.contains("车1进8"))

        val trapDirect = CoachNarrator.narrateTrap("局势骤降 700 cp", "马8进7", "卒7进1", "车二进六", 700, safeTab = false, CoachTone.DIRECT, proMode = false, baitCaptures = false)
        val trapCalm = CoachNarrator.narrateTrap("局势骤降 700 cp", "马8进7", "卒7进1", "车二进六", 700, safeTab = false, CoachTone.CALM, proMode = false, baitCaptures = false)
        val trapCapture = CoachNarrator.narrateTrap("局势骤降 700 cp", "车8进6", "卒7进1", "车二进六", 700, safeTab = false, CoachTone.DIRECT, proMode = false, baitCaptures = true)
        assertTrue(trapDirect.hook.contains("相当于白丢一车"))
        assertTrue("非吃子诱着应使用误走而非贪走: ${trapDirect.hook}", trapDirect.hook.contains("误走") && !trapDirect.hook.contains("贪走"))
        assertTrue("沉稳派非吃子诱着不应称对手失误为诱饵: ${trapCalm.hook}", trapCalm.hook.contains("随手走") && !trapCalm.hook.contains("诱饵"))
        assertTrue("吃子诱着应使用贪吃: ${trapCapture.hook}", trapCapture.hook.contains("贪吃"))
        assertNotEquals(trapDirect.hook, trapCalm.hook)

        // 数据库自动生成的引擎分差模板在标准模式下必须翻译为大白话，Pro 模式保留原文
        val rawDbExp = "红方设伏：对方若走将6进1（看似自然的一步），即遭炮五平四 痛击，局面约损失 1974 分（惩罚着领先次选 1915 分）。引擎评估 +20.00（红方视角）。"
        val stdPreview = CoachNarrator.narrateTrapPreview(rawDbExp, 1974, CoachTone.DIRECT, proMode = false, baitCaptures = false)
        val proPreview = CoachNarrator.narrateTrapPreview(rawDbExp, 1974, CoachTone.DIRECT, proMode = true, baitCaptures = false)
        assertTrue("标准模式应提取诱着与痛击着法并标注误走: $stdPreview", stdPreview.contains("误走「将6进1」") && stdPreview.contains("炮五平四") && stdPreview.contains("绝杀"))
        assertFalse("非吃子不应强套贪走: $stdPreview", stdPreview.contains("贪走") || stdPreview.contains("贪吃"))
        assertFalse("标准模式不应保留引擎评估分差: $stdPreview", stdPreview.contains("1974") || stdPreview.contains("引擎评估"))
        assertEquals(rawDbExp, proPreview)
        assertNoForbiddenSlang(directStd.title, directStd.body, calmPro.title, calmPro.body, trapDirect.hook, trapCalm.hook, stdPreview)
    }

    @Test fun diagnoseGameAndNarratePlyExtractOpponentThreatFromNextPly() {
        val pos1 = Fen.parse(blunderTrapFen)
        val redMove = Move.parse("h2e2")
        val pos2 = pos1.copy().also { it.makeMove(redMove) }
        val blackReply = Move.parse("a9a1")

        val ply1 = PlyAnalysis(
            ply = 1,
            move = redMove,
            mover = Side.RED,
            chinese = "炮二平五",
            fenBefore = pos1.toFen(),
            evalBeforeRed = 40,
            evalAfterRed = -850,
            winBefore = 0.55,
            winAfter = 0.08,
            cpLoss = 890,
            badge = MoveBadge.BLUNDER,
            bestMove = Move.parse("a1a9"),
            bestLine = listOf(Move.parse("a1a9")),
            secondGapCp = 890,
            accuracy = 20.0,
            explanation = null,
        )
        val ply2 = PlyAnalysis(
            ply = 2,
            move = blackReply,
            mover = Side.BLACK,
            chinese = "车1进8",
            fenBefore = pos2.toFen(),
            evalBeforeRed = -850,
            evalAfterRed = -850,
            winBefore = 0.92,
            winAfter = 0.92,
            cpLoss = 0,
            badge = MoveBadge.GOOD,
            bestMove = blackReply,
            bestLine = listOf(blackReply),
            secondGapCp = 0,
            accuracy = 98.0,
            explanation = null,
        )
        val perf = Performance(Rank.L5, plus = false, reliable = false)
        val report = GameReport(
            startFen = blunderTrapFen,
            plies = listOf(ply1, ply2),
            evalCurve = listOf(40, -850, -850),
            winCurve = listOf(0.55, 0.08, 0.08),
            red = SideStats(accuracy = 35.0, acpl = 445, counts = mapOf(MoveBadge.BLUNDER to 1), performance = perf),
            black = SideStats(accuracy = 98.0, acpl = 0, counts = mapOf(MoveBadge.GOOD to 1), performance = perf),
            turningPoints = listOf(1),
        )

        val plyComment = CoachNarrator.narratePly(report, plyIndex = 0, tone = CoachTone.DIRECT, proMode = false)
        assertNotNull(plyComment)
        assertTrue(plyComment!!.isAlert)
        assertTrue("narratePly 应自动从下一步提取对手惩罚着: ${plyComment.body}", plyComment.body.contains("车1进8"))

        val diag = CoachNarrator.diagnoseGame(report, userSide = Side.RED, offBookPly = 2, offBookName = "中炮过河车", tone = CoachTone.DIRECT, proMode = false)
        assertEquals(1, diag.fatalPly)
        assertEquals(1, diag.blunderCount)
        assertTrue(diag.headline.contains("开局") && diag.headline.contains("车1进8"))
        assertTrue(diag.body.contains("车九进八") && diag.body.contains("中炮过河车"))

        // 全盘零大漏零漏着时返回正面结论
        val cleanReport = GameReport(
            startFen = Position.START_FEN,
            plies = listOf(
                PlyAnalysis(
                    ply = 1, move = Move.parse("h2e2"), mover = Side.RED, chinese = "炮二平五",
                    fenBefore = Position.START_FEN, evalBeforeRed = 20, evalAfterRed = 30,
                    winBefore = 0.52, winAfter = 0.53, cpLoss = 0,
                    badge = MoveBadge.BRILLIANT, bestMove = Move.parse("h2e2"),
                    bestLine = listOf(Move.parse("h2e2")), secondGapCp = 120, accuracy = 98.0, explanation = null,
                ),
            ),
            evalCurve = listOf(20, 30),
            winCurve = listOf(0.52, 0.53),
            red = SideStats(accuracy = 96.5, acpl = 5, counts = mapOf(MoveBadge.BRILLIANT to 1), performance = perf),
            black = SideStats(accuracy = 94.0, acpl = 10, counts = emptyMap(), performance = perf),
            turningPoints = emptyList(),
        )
        val cleanDiag = CoachNarrator.diagnoseGame(cleanReport, userSide = Side.RED, tone = CoachTone.CALM, proMode = true)
        assertNull(cleanDiag.fatalPly)
        assertEquals(0, cleanDiag.blunderCount)
        assertTrue(cleanDiag.body.contains("96.5%"))
        assertNoForbiddenSlang(diag.headline, diag.body, cleanDiag.headline, cleanDiag.body)
    }

    @Test fun systemPromptsEnforceDualPersonaAndAntiSlangBoundary() {
        val direct = CoachNarrator.systemPrompt(CoachTone.DIRECT, Rank.L5)
        val calm = CoachNarrator.systemPrompt(CoachTone.CALM, Rank.L7)
        assertTrue(direct.contains("直白实战派") && direct.contains("业5"))
        assertTrue(direct.contains("严禁使用低俗或过时网络烂梗"))
        assertTrue(direct.contains("结果优先"))
        assertTrue(calm.contains("沉稳名师派") && calm.contains("业7"))
        assertNotEquals(direct, calm)
        assertNoForbiddenSlang(direct, calm)
    }
}
