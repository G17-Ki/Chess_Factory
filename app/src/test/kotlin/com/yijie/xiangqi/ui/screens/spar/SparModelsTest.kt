package com.yijie.xiangqi.ui.screens.spar

import com.yijie.xiangqi.core.GameResult
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.WinReason
import com.yijie.xiangqi.data.knowledge.Endgame
import com.yijie.xiangqi.training.Rank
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
}
