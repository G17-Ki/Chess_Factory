package com.yijie.xiangqi.ui.screens.traps

import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.lines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrillScriptTest {

    private fun assertLegal(s: DrillScript) {
        val p = com.yijie.xiangqi.core.Fen.parse(s.startFen, strict = false)
        for (st in s.steps) {
            assertTrue("illegal ${st.move.uci}", p.isLegal(st.move))
            val actorSide = if (st.actor == Actor.USER) s.userSide else s.userSide.opponent
            assertEquals(actorSide, p.sideToMove)
            p.makeMove(st.move)
        }
    }

    @Test fun activeBaitBranch() {
        val t = TrapFixtures.trap()
        assertTrue(t.lines().fromStart)
        val s = DrillScript.build(t, TrapRole.ACTIVE, DrillBranch.BAIT)
        assertEquals(Side.RED, s.userSide)
        assertEquals(Position.START_FEN, s.startFen)
        assertEquals(2, s.firstInteractive) // 用户亲手走最后两步设伏着
        assertEquals(6, s.keyIndex)
        assertEquals(TrapFixtures.REFUTATION, s.keyStep.move)
        assertEquals(StepKind.REFUTATION, s.keyStep.kind)
        assertEquals(StepKind.BAIT, s.steps[5].kind)
        assertEquals(Actor.OPPONENT, s.steps[5].actor)
        assertEquals(11, s.steps.size)
        assertEquals(Actor.USER, s.steps.last().actor)
        assertEquals(5, s.userMovesRequired)
        assertEquals(0, s.animateFrom)
        assertTrue(s.recordsCard)
        assertLegal(s)
    }

    @Test fun activeSafeBranchFollowsPlan() {
        val s = DrillScript.build(TrapFixtures.trap(), TrapRole.ACTIVE, DrillBranch.SAFE)
        assertEquals(DrillBranch.SAFE, s.branch)
        assertEquals(TrapFixtures.SAFE, s.steps[5].move)
        assertEquals(StepKind.SAFE, s.steps[5].kind)
        assertEquals(6, s.keyIndex)
        assertEquals(StepKind.SAFE_PLAN, s.keyStep.kind)
        assertEquals(Actor.USER, s.steps.last().actor)
        assertFalse(s.recordsCard)
        assertLegal(s)
    }

    @Test fun counterStartsAtLure() {
        val s = DrillScript.build(TrapFixtures.trap(), TrapRole.COUNTER, DrillBranch.BAIT)
        assertEquals(Side.BLACK, s.userSide)
        assertEquals(4, s.firstInteractive)
        assertEquals(StepKind.LURE, s.steps[4].kind)
        assertEquals(Actor.OPPONENT, s.steps[4].actor)
        assertEquals(5, s.keyIndex)
        assertEquals(TrapFixtures.SAFE, s.keyStep.move)
        assertEquals(3, s.userMovesRequired)
        assertEquals(10, s.steps.size)
        assertEquals(Actor.USER, s.steps.last().actor)
        assertTrue(s.recordsCard)
        assertLegal(s)
    }

    @Test fun noSafeMoveFallsBackToBait() {
        val t = TrapFixtures.trap(safe = false)
        assertFalse(TrapRole.COUNTER.supports(t))
        assertTrue(TrapRole.ACTIVE.supports(t))
        val s = DrillScript.build(t, TrapRole.ACTIVE, DrillBranch.SAFE)
        assertEquals(DrillBranch.BAIT, s.branch)
        assertEquals(TrapFixtures.REFUTATION, s.keyStep.move)
    }

    @Test fun roleSides() {
        val t = TrapFixtures.trap()
        assertEquals(Side.RED, TrapRole.ACTIVE.userSide(t))
        assertEquals(Side.BLACK, TrapRole.COUNTER.userSide(t))
        assertEquals(Side.BLACK, TrapRole.COUNTER.trapperFor(Side.RED))
        assertEquals(Side.RED, TrapRole.ACTIVE.trapperFor(Side.RED))
    }

    @Test fun toleranceAndScoring() {
        assertTrue(DrillTolerance.accepts(EngineVerdict(80, null, 0), isKey = true))
        assertFalse(DrillTolerance.accepts(EngineVerdict(81, null, 0), isKey = true))
        assertFalse(DrillTolerance.accepts(EngineVerdict(61, null, 0), isKey = false))
        assertTrue(DrillTolerance.accepts(EngineVerdict(400, null, 1600), isKey = false))
        assertTrue(DrillScoring.points(5, 1f, false, 3) > DrillScoring.points(5, 0f, false, 1))
        assertEquals(30, DrillScoring.points(3, 1f, true, 5))
        assertTrue(baitProbability(com.yijie.xiangqi.training.Rank.L6) > baitProbability(com.yijie.xiangqi.training.Rank.L8))
    }

    @Test
    fun cleanTrapTitleStripsOnlyLeadingIndexDigits() {
        assertEquals("集中兵力", cleanTrapTitle("15集中兵力"))
        assertEquals("巧夺中兵", cleanTrapTitle("14巧夺中兵"))
        assertEquals("6步杀", cleanTrapTitle("6步杀"))
        assertEquals("15步杀", cleanTrapTitle("15步杀"))
        assertEquals("1985年全国赛", cleanTrapTitle("1985年全国赛"))
        assertEquals("屏风马破当头炮", cleanTrapTitle("屏风马破当头炮"))
    }
}
