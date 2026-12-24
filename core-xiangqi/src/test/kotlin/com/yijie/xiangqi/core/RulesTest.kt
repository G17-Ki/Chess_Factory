package com.yijie.xiangqi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private fun legal(fen: String) = Fen.parse(fen, strict = false).legalMoves().map { it.uci }.toSet()

    @Test
    fun flyingGeneralForbidden() {
        // 红帅 d0，黑将 e9，中间无子：红帅不可走到 e 列与黑将照面
        val moves = legal("4k4/9/9/9/9/9/9/9/9/3K5 w - - 0 1")
        assertFalse("d0e0 会造成照面", "d0e0" in moves)
        assertTrue("d0d1" in moves)
        // 中间棋子被牵制：e 列唯一隔子不能离开
        val pinned = legal("4k4/9/9/9/4R4/9/9/9/9/4K4 w - - 0 1")
        assertTrue(pinned.none { it.startsWith("e5") && !it.substring(2).startsWith("e") })
        // FEN 校验拒绝照面局面
        assertTrue(runCatching { Fen.parse("4k4/9/9/9/9/9/9/9/9/4K4 w - - 0 1") }.isFailure)
    }

    @Test
    fun horseLegAndElephantEye() {
        // 红马 b0，b1 被己方兵堵（蹩马腿）则不能跳 a2/c2
        val blocked = legal("4k4/9/9/9/9/9/9/9/1P7/1N1K5 w - - 0 1")
        assertFalse("b0a2" in blocked)
        assertFalse("b0c2" in blocked)
        assertTrue("b0d1" in blocked)
        // 相眼被塞
        val eye = legal("4k4/9/9/9/9/9/9/9/3P5/2BK5 w - - 0 1")
        assertFalse("c0e2" in eye)
        assertTrue("c0a2" in eye)
        // 相不能过河
        val river = legal("4k4/9/9/9/9/2B6/9/9/9/3K5 w - - 0 1")
        assertFalse("c4a6" in river || "c4e6" in river)
    }

    @Test
    fun cannonNeedsScreenToCapture() {
        val m = legal("4k4/9/9/9/r8/9/P8/C8/9/3K5 w - - 0 1")
        assertTrue("a2a5 隔兵打车", "a2a5" in m)
        assertFalse("a2a3 不能吃己方", "a2a3" in m)
        val noScreen = legal("4k4/9/9/9/r8/9/9/C8/9/3K5 w - - 0 1")
        assertFalse("无炮架不能吃", "a2a5" in noScreen)
        assertTrue("a2a4" in noScreen)
    }

    @Test
    fun pawnMovesSidewaysOnlyAfterRiver() {
        val before = legal("4k4/9/9/9/9/9/4P4/9/9/3K5 w - - 0 1")
        assertEquals(setOf("e3e4"), before.filter { it.startsWith("e3") }.toSet())
        val after = legal("4k4/9/9/9/4P4/9/9/9/9/3K5 w - - 0 1")
        assertEquals(setOf("e5e6", "e5d5", "e5f5"), after.filter { it.startsWith("e5") }.toSet())
    }

    @Test
    fun stalemateLoses() {
        val g = GameState("3k5/4P4/9/9/9/9/9/9/9/5K3 b - - 0 1")
        val r = g.result
        assertTrue(r is GameResult.Win)
        r as GameResult.Win
        assertEquals(Side.RED, r.winner)
        assertEquals(WinReason.STALEMATE, r.reason)
    }

    @Test
    fun checkmateDetected() {
        // 双车错：一车封锁卒林线，一车底线将死
        val g = GameState("4k4/1R7/9/9/9/9/9/9/9/R2K5 w - - 0 1")
        g.play("a0a9")
        val r = g.result as GameResult.Win
        assertEquals(WinReason.CHECKMATE, r.reason)
        assertEquals(Side.RED, r.winner)
    }

    @Test
    fun perpetualCheckLoses() {
        val g = GameState("9/4k4/9/9/9/9/9/9/9/R2K5 w - - 0 1")
        val seq = listOf("a0a8", "e8e9", "a8a9", "e9e8", "a9a8", "e8e9", "a8a9", "e9e8", "a9a8")
        for (s in seq) {
            if (g.result.isOver) break
            g.play(s)
        }
        val r = g.result
        assertTrue("应判长将负: $r", r is GameResult.Win)
        r as GameResult.Win
        assertEquals(Side.BLACK, r.winner)
        assertEquals(WinReason.PERPETUAL_CHECK, r.reason)
    }

    @Test
    fun perpetualChaseLoses() {
        // 红车反复捉无根黑炮
        val g = GameState("4k4/9/1c7/9/9/9/9/R8/9/3K5 w - - 0 1")
        val seq = listOf("a2b2", "b7a7", "b2a2", "a7b7", "a2b2", "b7a7", "b2a2", "a7b7")
        for (s in seq) {
            if (g.result.isOver) break
            g.play(s)
        }
        val r = g.result
        assertTrue("应判长捉负: $r", r is GameResult.Win)
        r as GameResult.Win
        assertEquals(Side.BLACK, r.winner)
        assertEquals(WinReason.PERPETUAL_CHASE, r.reason)
    }

    @Test
    fun idleRepetitionIsDraw() {
        val g = GameState("4k4/9/9/9/9/9/9/9/9/R2K5 w - - 0 1")
        val seq = listOf("a0b0", "e9f9", "b0a0", "f9e9", "a0b0", "e9f9", "b0a0", "f9e9")
        for (s in seq) {
            if (g.result.isOver) break
            g.play(s)
        }
        assertEquals(GameResult.Draw(DrawReason.REPETITION), g.result)
    }

    @Test
    fun insufficientMaterialDraw() {
        val g = GameState("3ak4/9/4b4/9/9/9/9/9/4A4/3K5 w - - 0 1")
        g.play("e1f2")
        assertEquals(GameResult.Draw(DrawReason.INSUFFICIENT_MATERIAL), g.result)
    }

    @Test
    fun undoRestoresState() {
        val g = GameState()
        val key0 = g.position.key
        g.play("h2e2")
        g.play("h9g7")
        g.undo()
        g.undo()
        assertEquals(key0, g.position.key)
        assertEquals(Position.START_FEN, g.position.toFen())
    }

    @Test
    fun mirrorCanonicalEquivalence() {
        val a = Position.startpos().apply { makeMove(Move.parse("h2e2")) } // 炮二平五
        val b = Position.startpos().apply { makeMove(Move.parse("b2e2")) } // 炮八平五
        assertTrue(a.key != b.key)
        assertEquals(a.canonicalKey, b.canonicalKey)
        assertEquals(a.mirrored().key, a.mirrorKey)
        assertEquals(b.key, a.mirrorKey)
        assertEquals(Position.startpos().key, Position.startpos().mirrorKey)
        assertNotNull(Move.parse("h2e2").mirror().let { if (it.uci == "b2e2") it else null })
    }

    @Test
    fun fenRoundTrip() {
        val fens = listOf(
            Position.START_FEN,
            "r1bakab1r/9/1cn4c1/p1p1p1p1p/9/9/P1P1P1P1P/1C2B2C1/9/RN1AKABNR w - - 0 1",
            "3k5/4P4/9/9/9/9/9/9/9/5K3 b - - 0 1",
        )
        for (f in fens) assertEquals(f, Fen.format(Fen.parse(f, strict = false)))
    }
}
