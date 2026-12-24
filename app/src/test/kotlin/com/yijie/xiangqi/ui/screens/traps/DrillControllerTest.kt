package com.yijie.xiangqi.ui.screens.traps

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.training.Rank
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrillControllerTest {

    private var clock = 0L

    private fun controller(role: TrapRole, branch: DrillBranch = DrillBranch.BAIT, safe: Boolean = true) =
        DrillController(TrapFixtures.trap(safe), role, Rank.L7, branch, timeLimitMs = 8_000, now = { clock })

    /** 推进所有非用户阶段，直到等待用户或结束。 */
    private suspend fun DrillController.settle(engine: DrillEngine) {
        while (true) {
            when (phase) {
                DrillPhase.AUTO -> runAuto(stepDelayMs = 1)
                DrillPhase.OPPONENT -> runOpponent(engine, thinkMs = 1)
                DrillPhase.CHECKING -> runCheck(engine)
                else -> return
            }
        }
    }

    private suspend fun DrillController.play(engine: DrillEngine, uci: String): Boolean {
        assertEquals(DrillPhase.AWAIT_USER, phase)
        clock += 1_000
        val ok = onUserMove(Move.parse(uci))
        settle(engine)
        return ok
    }

    @Test fun activeBaitSuccess() = runTest {
        val e = FakeDrillEngine()
        val c = controller(TrapRole.ACTIVE)
        c.settle(e)
        assertEquals(2, c.record.size)
        c.play(e, "h0g2")
        c.play(e, "i0h0")
        assertTrue(c.atKey)
        assertEquals(TrapFixtures.BAIT, c.lastOpponentMove)
        assertEquals(StepKind.BAIT, c.lastOpponentKind)
        c.play(e, "b0c2")
        c.play(e, "a0b0")
        c.play(e, "c3c4")
        assertEquals(DrillPhase.SUCCESS, c.phase)
        val r = c.result()
        assertTrue(r.success)
        assertTrue(r.reachedKey)
        assertEquals(TrapFixtures.REFUTATION, r.keyPlayed)
        assertEquals(1_000, r.keyLatencyMs)
        assertFalse(r.keyEngineAccepted)
        assertEquals(0, e.replies)
    }

    @Test fun wrongSetupFailsBeforeKey() = runTest {
        val e = FakeDrillEngine()
        val c = controller(TrapRole.ACTIVE)
        c.settle(e)
        assertFalse(c.play(e, "b0c2"))
        assertEquals(DrillPhase.FAILED, c.phase)
        val f = c.failure!!
        assertEquals(FailReason.WRONG_SETUP, f.reason)
        assertEquals(Move.parse("h0g2"), f.correct)
        assertEquals(2, f.beforePly)
        assertFalse(c.result().reachedKey)
    }

    @Test fun counterTakingBaitFails() = runTest {
        val e = FakeDrillEngine()
        val c = controller(TrapRole.COUNTER)
        c.settle(e)
        assertEquals(5, c.record.size)
        assertTrue(c.atKey)
        assertFalse(c.play(e, TrapFixtures.BAIT.uci))
        val f = c.failure!!
        assertEquals(FailReason.TOOK_BAIT, f.reason)
        assertEquals(TrapFixtures.SAFE, f.correct)
        assertEquals(TrapFixtures.REFUTATION, f.punish)
        assertTrue(f.atKey)
        val r = c.result()
        assertTrue(r.reachedKey)
        assertEquals(TrapFixtures.BAIT, r.keyPlayed)
        assertEquals(5, c.record.size) // 诱饵着未落到棋盘
    }

    @Test fun counterSuccess() = runTest {
        val e = FakeDrillEngine()
        val c = controller(TrapRole.COUNTER)
        c.settle(e)
        c.play(e, "c6c5")
        c.play(e, "b9c7")
        c.play(e, "a9b9")
        assertEquals(DrillPhase.SUCCESS, c.phase)
    }

    @Test fun timeoutAtKey() = runTest {
        val e = FakeDrillEngine()
        val c = controller(TrapRole.COUNTER)
        c.settle(e)
        clock += 9_000
        assertEquals(0, c.remainingMs())
        c.onTimeout(e)
        val f = c.failure!!
        assertEquals(FailReason.TIMEOUT, f.reason)
        assertEquals(TrapFixtures.SAFE, f.correct)
        val r = c.result()
        assertTrue(r.timedOut)
        assertNull(r.keyPlayed)
    }

    @Test fun offScriptAcceptedThenEngineReplies() = runTest {
        val e = FakeDrillEngine { _, _ -> EngineVerdict(lossCp = 20, best = null, moverCp = 300) }
        val c = controller(TrapRole.ACTIVE)
        c.settle(e)
        c.play(e, "h0g2")
        c.play(e, "i0h0")
        assertTrue(c.play(e, "e2e6")) // 非谱着：引擎认可
        assertTrue(c.offScript)
        assertEquals(1, e.replies)
        assertEquals(DrillPhase.AWAIT_USER, c.phase)
        // 继续两步任意合法着（引擎验算通过）
        c.play(e, c.position.legalMoves().first().uci)
        c.play(e, c.position.legalMoves().first().uci)
        assertEquals(DrillPhase.SUCCESS, c.phase)
        val r = c.result()
        assertTrue(r.keyEngineAccepted)
        assertEquals(Move.parse("e2e6"), r.keyPlayed)
    }

    @Test fun offScriptRejectedRewinds() = runTest {
        val e = FakeDrillEngine { _, _ -> EngineVerdict(lossCp = 300, best = null, moverCp = 0, reply = null) }
        val c = controller(TrapRole.ACTIVE)
        c.settle(e)
        c.play(e, "h0g2")
        c.play(e, "i0h0")
        val keyPly = c.record.size
        c.play(e, "e2e6")
        val f = c.failure!!
        assertEquals(FailReason.WRONG_MOVE, f.reason)
        assertEquals(TrapFixtures.REFUTATION, f.correct)
        assertEquals(300, f.lossCp)
        assertEquals(keyPly, c.record.size)
        assertTrue(f.atKey)
    }

    @Test fun engineUnavailable() = runTest {
        val e = FakeDrillEngine { _, _ -> null }
        val c = controller(TrapRole.COUNTER)
        c.settle(e)
        c.play(e, "a6a5")
        assertEquals(FailReason.ENGINE_UNAVAILABLE, c.failure!!.reason)
    }

    @Test fun hintEscalates() = runTest {
        val e = FakeDrillEngine()
        val c = controller(TrapRole.COUNTER)
        c.settle(e)
        c.hint(e)
        assertEquals(1, c.hintLevel)
        assertEquals(TrapFixtures.SAFE, c.hintMove)
        c.hint(e)
        assertEquals(2, c.hintLevel)
        c.play(e, "c6c5")
        assertEquals(0, c.hintLevel)
        c.play(e, "b9c7")
        c.play(e, "a9b9")
        assertTrue(c.result().usedHint)
    }
}
