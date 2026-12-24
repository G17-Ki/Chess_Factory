package com.yijie.xiangqi.ui.screens.spar

import com.yijie.xiangqi.core.DrawReason
import com.yijie.xiangqi.core.GameResult
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.WinReason
import com.yijie.xiangqi.data.knowledge.Endgame
import com.yijie.xiangqi.data.knowledge.Puzzle
import com.yijie.xiangqi.engine.Score
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SparLogicTest {
    private fun mv(s: String) = Move.parse(s)
    private fun line(s: String) = s.split(' ').map(::mv)

    @Test fun scoreFromUserPerspective() {
        assertEquals(1.0, SparLogic.scoreFor(GameResult.Win(Side.RED, WinReason.CHECKMATE), Side.RED)!!, 0.0)
        assertEquals(0.0, SparLogic.scoreFor(GameResult.Win(Side.RED, WinReason.STALEMATE), Side.BLACK)!!, 0.0)
        assertEquals(0.5, SparLogic.scoreFor(GameResult.Draw(DrawReason.REPETITION), Side.BLACK)!!, 0.0)
        assertNull(SparLogic.scoreFor(GameResult.Ongoing, Side.RED))
    }

    @Test fun deviationAgainstReferenceLine() {
        val start = Position.startpos()
        val ref = line("h2e2 h9g7 h0g2 i9h9")
        val game = line("h2e2 h9g7 b0c2 i9h9")
        val d = SparLogic.firstDeviation(start, game, ref, lookup = { null })
        assertNotNull(d)
        assertEquals(3, d!!.ply)
        assertEquals(Side.RED, d.mover)
        assertEquals(mv("h0g2"), d.expected)
        assertTrue(d.againstReference)
    }

    @Test fun deviationAgainstBookAfterReferenceEnds() {
        val start = Position.startpos()
        val ref = line("h2e2")
        val after1 = start.copy().also { it.makeMove(mv("h2e2")) }
        val book = mapOf(after1.key to BookInfo(line("h9g7 b9c7"), mv("h9g7")))
        val d = SparLogic.firstDeviation(start, line("h2e2 c6c5 h0g2"), ref, lookup = { book[it.key] })
        assertEquals(2, d!!.ply)
        assertEquals(Side.BLACK, d.mover)
        assertEquals(mv("h9g7"), d.expected)
        assertFalse(d.againstReference)
        assertEquals(2, d.bookMoves.size)
    }

    @Test fun bookRunningOutIsNotADeviation() {
        val start = Position.startpos()
        val book = mapOf(start.key to BookInfo(line("h2e2"), null))
        assertNull(SparLogic.firstDeviation(start, line("h2e2 h9g7 h0g2"), emptyList(), lookup = { book[it.key] }))
    }

    @Test fun drawOfferAndThinkTime() {
        assertFalse(SparLogic.acceptsDraw(0, 10))
        assertTrue(SparLogic.acceptsDraw(10, 30))
        assertFalse(SparLogic.acceptsDraw(120, 30))
        assertFalse(SparLogic.acceptsDraw(null, 30))
        val r = Random(1)
        repeat(50) {
            assertEquals(350L, SparLogic.thinkDelayMs(0.9, 1, false, r))
            assertTrue(SparLogic.thinkDelayMs(0.0, 30, true, r) in 450L..1100L)
            assertTrue(SparLogic.thinkDelayMs(1.0, 30, false, r) <= 3_200L)
        }
        assertEquals(-50, SparLogic.cpFor(Side.BLACK, Side.RED, Score(cp = 50)))
    }

    @Test fun undoReturnsToUserTurnAboveFloor() {
        // 位置 i 的走子方：偶数红、奇数黑
        val side = { i: Int -> if (i % 2 == 0) Side.RED else Side.BLACK }
        assertEquals(4, SparLogic.undoTarget(side, 6, Side.RED, 0))
        assertEquals(5, SparLogic.undoTarget(side, 6, Side.BLACK, 0))
        assertEquals(2, SparLogic.undoTarget(side, 3, Side.RED, 2))
        assertEquals(2, SparLogic.undoTarget(side, 2, Side.BLACK, 2))
    }
}

class PuzzleLogicTest {
    private val mate3 = Puzzle(
        id = 1, fen = "3ak4/3naP1r1/9/5N3/p8/6R2/P8/5A3/4A4/4K4 w - - 0 1",
        solution = "g4g9 e8f9 g9f9 d8f9 f6d7".split(' ').map(Move::parse), kind = "mate",
        themes = listOf("抽将", "将军", "过河车", "绝杀"), rating = 1500, gapCp = 0, mate = 3, title = "3步杀", source = "", explanation = "",
    )

    @Test fun themesDerivedFromTagsAndSolution() {
        val t = PuzzleLogic.themesOf(mate3)
        assertTrue(PuzzleTheme.MATING in t)
        assertTrue(PuzzleTheme.TRANSITION in t)
        assertTrue("车被马吃 = 弃车", PuzzleTheme.SACRIFICE in t)
        assertTrue("车 + 马", PuzzleTheme.COORDINATION in t)
        assertFalse(PuzzleTheme.WEAKNESS in t)
    }

    @Test fun eloMovesTowardsResult() {
        assertTrue(PuzzleLogic.updateRating(1500, 1500, true) > 1500)
        assertTrue(PuzzleLogic.updateRating(1500, 1500, false) < 1500)
        assertEquals(1516, PuzzleLogic.updateRating(1500, 1500, true))
        assertEquals(800, PuzzleLogic.updateRating(800, 2000, false))
    }

    @Test fun pickPrefersUnsolvedNearRating() {
        val pool = listOf(1200, 1300, 1500, 1520, 1900).mapIndexed { i, r -> mate3.copy(id = i.toLong() + 1, rating = r) }
        repeat(20) {
            val p = PuzzleLogic.pick(pool, 1510, solved = setOf(3), recent = emptyList(), random = Random(it))!!
            assertEquals(4L, p.id)
        }
        assertNull(PuzzleLogic.pick(emptyList(), 1500, emptySet(), emptyList()))
        // 全部做过时仍能出题
        assertNotNull(PuzzleLogic.pick(pool, 1500, pool.map { it.id }.toSet(), emptyList()))
    }

    @Test fun stepCheckAndEngineAlternatives() {
        assertEquals(PuzzleLogic.StepVerdict.MATCH, PuzzleLogic.checkStep(mate3, 0, Move.parse("g4g9")))
        assertEquals(PuzzleLogic.StepVerdict.NEEDS_ENGINE, PuzzleLogic.checkStep(mate3, 0, Move.parse("g4g8")))
        // 杀法题：走后对方被杀才算
        assertTrue(PuzzleLogic.acceptAlternative(true, Score(mate = -2), null))
        assertFalse(PuzzleLogic.acceptAlternative(true, Score(cp = -900), null))
        // 战术题：同等占优
        assertTrue(PuzzleLogic.acceptAlternative(false, Score(cp = -480), Score(cp = -500)))
        assertFalse(PuzzleLogic.acceptAlternative(false, Score(cp = -200), Score(cp = -600)))
        assertFalse(PuzzleLogic.acceptAlternative(false, Score(cp = -100), Score(cp = -120)))
    }
}

class EndgameRulesTest {
    private fun eg(title: String, goal: String, mate: Int? = null, difficulty: Int = 3, source: String = "兵类（共28局）") = Endgame(
        id = 1, fen = "4k4/4a4/4P4/9/9/9/9/9/9/5K3 w - - 0 1", title = title, category = "单士对兵", goal = goal,
        difficulty = difficulty, evalCp = 0, mate = mate, pv = emptyList(), source = source,
    )

    @Test fun familiesFromSource() {
        assertEquals(EndgameFamily.PAWN, EndgameFamily.of(eg("", "win", source = "兵类（共16局）")))
        assertEquals(EndgameFamily.HORSE_PAWN, EndgameFamily.of(eg("", "win", source = "马兵类（共31局）")))
        assertEquals(EndgameFamily.ROOK_PAWN_CANNON, EndgameFamily.of(eg("", "win", source = "车炮兵类（共20局）")))
        assertEquals(EndgameFamily.HORSE_CANNON, EndgameFamily.of(eg("", "win", source = "马炮兵类（共5局）")))
        assertEquals(EndgameFamily.DOUBLE_ROOK, EndgameFamily.of(eg("", "win", source = "双车类（共9局）")))
        assertEquals(EndgameFamily.OTHER, EndgameFamily.of(eg("", "win", source = "双炮类（共10局）")))
    }

    @Test fun userSideAndBudgets() {
        assertEquals(Side.RED, EndgameRules.userSide(eg("第11局 双兵巧胜单士象", "win")))
        assertEquals(Side.BLACK, EndgameRules.userSide(eg("第1局 一兵难胜士", "draw")))
        assertEquals(Side.RED, EndgameRules.userSide(eg("第3局 一兵巧和炮士", "draw")))
        assertEquals(16, EndgameRules.moveBudget(eg("", "win", mate = 10)))
        assertEquals(30, EndgameRules.moveBudget(eg("", "win", difficulty = 2)))
        assertEquals(45, EndgameRules.moveBudget(eg("", "win", difficulty = 5)))
        assertEquals(40, EndgameRules.holdMoves(eg("", "draw")))
    }

    @Test fun judgeWinAndDrawGoals() {
        val r = Side.RED
        assertEquals(EndgameStatus.PASSED, EndgameRules.judge(true, r, GameResult.Win(r, WinReason.CHECKMATE), 5, 30).status)
        assertEquals(EndgameStatus.PASSED, EndgameRules.judge(true, r, GameResult.Win(r, WinReason.STALEMATE), 5, 30).status)
        assertEquals(EndgameStatus.FAILED, EndgameRules.judge(true, r, GameResult.Draw(DrawReason.INSUFFICIENT_MATERIAL), 5, 30).status)
        assertEquals(EndgameStatus.FAILED, EndgameRules.judge(true, r, GameResult.Ongoing, 30, 30).status)
        assertEquals(EndgameStatus.ONGOING, EndgameRules.judge(true, r, GameResult.Ongoing, 29, 30).status)
        assertEquals(EndgameStatus.FAILED, EndgameRules.judge(true, r, GameResult.Win(Side.BLACK, WinReason.PERPETUAL_CHECK), 9, 30).status)

        assertEquals(EndgameStatus.PASSED, EndgameRules.judge(false, r, GameResult.Draw(DrawReason.REPETITION), 9, 40).status)
        assertEquals(EndgameStatus.PASSED, EndgameRules.judge(false, r, GameResult.Ongoing, 40, 40).status)
        assertEquals(EndgameStatus.ONGOING, EndgameRules.judge(false, r, GameResult.Ongoing, 39, 40).status)
        assertEquals(EndgameStatus.FAILED, EndgameRules.judge(false, r, GameResult.Win(Side.BLACK, WinReason.CHECKMATE), 12, 40).status)
    }

    @Test fun starsCostHintsAndUndos() {
        assertEquals(3, EndgameRules.stars(0, 0))
        assertEquals(2, EndgameRules.stars(1, 0))
        assertEquals(1, EndgameRules.stars(1, 1))
        assertEquals(1, EndgameRules.stars(4, 2))
    }
}
