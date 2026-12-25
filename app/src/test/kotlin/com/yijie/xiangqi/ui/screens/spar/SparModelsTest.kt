package com.yijie.xiangqi.ui.screens.spar

import com.yijie.xiangqi.core.GameResult
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.WinReason
import com.yijie.xiangqi.data.knowledge.Endgame
import com.yijie.xiangqi.data.settings.ClockPreset
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.EvalMath
import com.yijie.xiangqi.ui.nav.NavRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 陪练 / 残局状态机（不依赖引擎的部分）。 */
class SparModelsTest {
    private fun mv(s: String) = Move.parse(s)

    @Test fun navRequestReplaysLegalPrefixAndKeepsMeta() {
        val req = NavRequest.Spar(
            moves = listOf("h2e2", "h9g7", "e2e9", "b0c2"), // 第三手非法 → 截断
            title = "中炮对屏风马", rank = Rank.L7, source = "开局", referenceLine = listOf("h2e2", "h9g7", "h0g2"), examId = 9,
        )
        val s = setupFrom(req, SparSetup(rank = Rank.L5))
        assertEquals(Position.START_FEN, s.startFen)
        assertEquals(listOf(mv("h2e2"), mv("h9g7")), s.prefix)
        assertEquals(Rank.L7, s.rank)
        assertEquals(3, s.referenceLine.size)
        assertTrue(s.isExam)
        assertTrue(s.fromPosition)
        // userSide = null → 轮走方执子
        assertEquals(Side.RED, s.resolvedUserSide())
    }

    @Test fun sparringPlayUndoResign() {
        val m = SparringModel()
        m.start(SparSetup(userSide = Side.RED))
        assertEquals(SparringModel.Phase.PLAYING, m.phase)
        assertTrue(m.userToMove)
        assertTrue(m.play(mv("h2e2")))
        assertFalse(m.userToMove)
        assertFalse("非走子方的着法不可走", m.play(mv("h0g2")))
        assertTrue(m.play(mv("h9g7")))
        assertEquals(2, m.record.size)
        m.undo()
        assertEquals(0, m.record.size)
        assertEquals(1, m.undos)
        m.resign()
        assertEquals(SparringModel.Phase.FINISHED, m.phase)
        assertEquals(GameResult.Win(Side.BLACK, WinReason.RESIGN), m.result)
        assertEquals("0-1", m.gameEntity().result)
    }

    @Test fun examGamesCannotUndo() {
        val m = SparringModel()
        m.start(SparSetup(userSide = Side.RED, examId = 3))
        m.play(mv("h2e2")); m.play(mv("h9g7"))
        m.undo()
        assertEquals(2, m.record.size)
        assertEquals("exam", m.gameEntity().source)
    }

    @Test fun drawOfferNeedsTwentyPlies() {
        val m = SparringModel()
        m.start(SparSetup(userSide = Side.RED))
        m.offerDraw()
        assertEquals(SparringModel.Phase.PLAYING, m.phase)
        assertTrue(m.message!!.contains("20"))
    }

    private val rookVsKing = Endgame(
        id = 7, fen = "3k5/9/9/9/9/9/9/9/9/4K3R w - - 0 1", title = "单车胜光将", category = "车对将", goal = "win",
        difficulty = 1, evalCp = 2000, mate = 4, pv = listOf(Move.parse("i0i9")), source = "车类（共1局）",
    )

    @Test fun endgameLevelFlowAndUndo() {
        val em = EndgameModel()
        em.open(rookVsKing)
        assertEquals(Side.RED, em.userSide)
        assertEquals(EndgameRules.moveBudget(rookVsKing), em.limit)
        assertTrue(em.userToMove)
        assertTrue(em.userMove(mv("i0i1")))
        assertFalse(em.userToMove)
        assertFalse(em.userMove(mv("i1i9")))
        em.undo()
        assertEquals(0, em.record.size)
        assertEquals(1, em.undos)
        assertEquals(EndgameStatus.ONGOING, em.verdict.status)
        // 车占八路 + 帅控中路 → 黑将无着可走：困毙即通关
        assertTrue(em.userMove(mv("i0i8")))
        assertEquals(EndgameStatus.PASSED, em.verdict.status)
        assertFalse(em.ongoing)
        em.close()
        assertNull(em.current)
    }

    @Test fun blunderGuardRetractThreatAndInsist() {
        val m = SparringModel()
        m.start(SparSetup(userSide = Side.RED, blunderGuard = true, clock = ClockPreset.RAPID_10_10))
        val before = m.position.copy()
        assertTrue(m.play(mv("h2e2")))
        m.triggerBlunderAlert(before, mv("h2e2"), cpLoss = 320, threatMove = mv("h9g7"))
        assertFalse(m.userToMove)
        assertFalse(m.clockActive)
        assertEquals(320, m.blunderAlert!!.cpLoss)
        assertFalse(m.blunderAlert!!.showThreat)

        // 查看对手威胁箭头：只显示红色 THREAT 箭头，不剧透正着
        m.revealBlunderThreat()
        assertTrue(m.blunderAlert!!.showThreat)
        assertEquals(1, m.hintArrows.size)
        assertEquals(ArrowKind.THREAT, m.hintArrows.first().kind)

        // 撤回重想：不记入普通悔棋次数，增加防漏自查计数
        m.retractBlunder()
        assertNull(m.blunderAlert)
        assertEquals(0, m.record.size)
        assertEquals(0, m.undos)
        assertEquals(1, m.guardSaves)
        assertTrue(m.userToMove)

        // 坚持这样走：清空拦截，轮到陪练应着
        val before2 = m.position.copy()
        assertTrue(m.play(mv("h2e2")))
        m.triggerBlunderAlert(before2, mv("h2e2"), cpLoss = 280, threatMove = mv("h9g7"))
        m.insistBlunder()
        assertNull(m.blunderAlert)
        assertEquals(1, m.record.size)
        assertEquals(Side.BLACK, m.position.sideToMove)

        // 考核局强制关闭防漏自查
        assertFalse(SparSetup(examId = 5, blunderGuard = true).effectiveBlunderGuard)
    }

    @Test fun blunderGuardSyncsWdlOnInterceptAndRestoresOnRetract() {
        val m = SparringModel()
        m.start(SparSetup(userSide = Side.RED, blunderGuard = true))
        val before = m.position.copy()
        val okPv = PvInfo(multipv = 1, depth = 12, score = Score(cp = 20), pv = listOf("h2e2"))
        val badPv = PvInfo(multipv = 1, depth = 12, score = Score(cp = 500), pv = listOf("g7e6")) // 黑方视角 +500 → 红方大亏
        val beforeEval = LiveEval(Position.START_FEN, EvalMath.humanRedWdl(okPv, Side.RED), Side.RED, SearchResult(Position.START_FEN, "h2e2", null, listOf(okPv), Side.RED))
        assertTrue(beforeEval.redWdl!!.redPercent() in 50..55)
        assertEquals(0, beforeEval.redWdl!!.draw)

        assertTrue(m.play(mv("h2e2")))
        val afterEval = LiveEval("after", EvalMath.humanRedWdl(badPv, Side.BLACK), Side.BLACK, SearchResult("after", "g7e6", null, listOf(badPv), Side.BLACK))
        assertTrue("大漏后红方直觉胜率应明显掉崖: ${afterEval.redWdl!!.redPercent()}", afterEval.redWdl!!.redPercent() < 20)

        // 先模拟走前已有评估，再触发大漏拦截：eval 应同步掉崖
        m.triggerBlunderAlert(before, mv("h2e2"), cpLoss = 450, threatMove = mv("h9g7"), afterEval = beforeEval)
        m.insistBlunder()
        assertEquals(beforeEval.fen, m.eval?.fen)

        // 真正触发拦截并撤回重想
        val before2 = m.position.copy()
        assertTrue(m.play(mv("h9g7")))
        val before3 = m.position.copy()
        assertTrue(m.play(mv("h0g2")))
        m.triggerBlunderAlert(before3, mv("h0g2"), cpLoss = 480, threatMove = mv("i9h9"), afterEval = afterEval)
        assertEquals("拦截时右侧胜率条应同步切换到掉崖评估", afterEval.fen, m.eval?.fen)
        assertTrue(m.eval!!.redWdl!!.redPercent() < 20)

        m.retractBlunder()
        assertEquals("撤回重想后应还原走前胜率条", beforeEval.fen, m.eval?.fen)
        assertTrue(m.eval!!.redWdl!!.redPercent() in 50..55)
    }

    @Test fun humanRedWdlAvoidsStartposDrawWhiteBar() {
        // 即使原始 Pikafish WDL 是 91% 和棋（红 8% / 和 91% / 黑 1%），统一口径也应映射为直觉五五开（无和棋白段）
        val raw = PvInfo(multipv = 1, depth = 16, score = Score(cp = 18), wdl = Wdl(80, 910, 10), pv = listOf("h2e2"))
        val wdl = EvalMath.humanRedWdl(raw, Side.RED)
        assertEquals(0, wdl.draw)
        assertTrue("初始局面红方胜率应接近 50% 而非 8%: ${wdl.redPercent()}", wdl.redPercent() in 48..56)
        assertEquals(1000, wdl.win + wdl.loss)
    }

    @Test fun chessClockCountdownIncrementByoyomiAndTimeout() {
        // 10+10 加秒制
        val rapid = SparringModel()
        rapid.start(SparSetup(userSide = Side.RED, clock = ClockPreset.RAPID_10_10))
        assertTrue(rapid.clockEnabled)
        assertEquals(600_000L, rapid.redClockMs)
        assertFalse(rapid.tickClock(5_000L))
        assertEquals(595_000L, rapid.redClockMs)
        assertTrue(rapid.play(mv("h2e2")))
        assertEquals(605_000L, rapid.redClockMs) // 走子后加 10 秒

        // 步时 30 秒：每步重置为 30 秒
        val byo = SparringModel()
        byo.start(SparSetup(userSide = Side.RED, clock = ClockPreset.BYOYOMI_30))
        assertFalse(byo.tickClock(12_000L))
        assertEquals(18_000L, byo.redClockMs)
        assertTrue(byo.play(mv("h2e2")))
        assertEquals(30_000L, byo.redClockMs)

        // 5+0 快棋超时判负
        val blitz = SparringModel()
        blitz.start(SparSetup(userSide = Side.RED, clock = ClockPreset.BLITZ_5_0))
        assertEquals("5:00", SparringModel.formatClock(blitz.redClockMs))
        assertEquals("0:08.5", SparringModel.formatClock(8_500L))
        assertTrue(blitz.tickClock(300_000L))
        assertEquals(SparringModel.Phase.FINISHED, blitz.phase)
        assertEquals(GameResult.Win(Side.BLACK, WinReason.TIMEOUT), blitz.result)
    }
}
