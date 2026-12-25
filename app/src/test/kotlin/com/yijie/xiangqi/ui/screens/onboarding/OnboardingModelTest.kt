package com.yijie.xiangqi.ui.screens.onboarding

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.ui.screens.traps.TrapFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingModelTest {

    @Test fun scriptGuidesUserThroughLureAndGentleRetryToWin() {
        val trap = TrapFixtures.trap(safe = true)
        val script = OnboardingPuzzleScript.fromTrap(OnboardingRankTier.L3_4, trap)
        assertEquals(trap.trapper, script.userSide)
        assertEquals(2, script.userMovesTotal)
        assertTrue(script.demoStartPly < script.baitEndPly)
        assertTrue(script.baitEndPly < script.targetEndPly)

        var ply = script.baitEndPly
        val firstExpected = script.expectedMoveAt(ply)
        assertNotNull(firstExpected)

        // 走错绝不判负，直接温柔提示正确着法与引导箭头
        val pos = script.record.positionAt(ply)
        val wrong = pos.legalMoves().first { it != firstExpected }
        val retry = script.evaluateMove(ply, wrong)
        assertTrue(retry is OnboardingMoveOutcome.GentleRetry)
        retry as OnboardingMoveOutcome.GentleRetry
        assertEquals(firstExpected, retry.expected)
        assertTrue(retry.tip.contains(retry.expectedCn))

        // 走出第 1 步正着 -> 推进并模拟对手应着
        val step1 = script.evaluateMove(ply, firstExpected!!)
        assertTrue(step1 is OnboardingMoveOutcome.Correct)
        step1 as OnboardingMoveOutcome.Correct
        assertFalse(step1.finished)
        ply = step1.nextPly
        assertEquals(1, script.userMovesDone(ply))

        // 推进对手自动应着直到再次轮到用户
        while (ply < script.targetEndPly && script.record.positionAt(ply).sideToMove != script.userSide) {
            ply++
        }
        val secondExpected = script.expectedMoveAt(ply)!!
        val step2 = script.evaluateMove(ply, secondExpected)
        assertTrue(step2 is OnboardingMoveOutcome.Correct)
        step2 as OnboardingMoveOutcome.Correct
        assertTrue(step2.finished)
        assertEquals(2, script.userMovesDone(step2.nextPly))
    }

    @Test fun rankTiersMatchVerifiedDatabaseIdsAndProOffer() {
        assertEquals(170L, OnboardingRankTier.L3_4.trapId)
        assertEquals(41L, OnboardingRankTier.L5_6.trapId)
        assertEquals(34L, OnboardingRankTier.L7_PLUS.trapId)
        assertFalse(OnboardingRankTier.L3_4.offerProMode)
        assertFalse(OnboardingRankTier.L5_6.offerProMode)
        assertTrue(OnboardingRankTier.L7_PLUS.offerProMode)
    }
}
