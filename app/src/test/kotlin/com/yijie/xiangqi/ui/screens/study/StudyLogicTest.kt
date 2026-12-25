package com.yijie.xiangqi.ui.screens.study

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.data.user.GameAnalysisJson
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Searcher
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.ui.board.ArrowKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyLogicTest {

    private val m = { s: String -> Move.parse(s) }

    private fun outcome(
        user: String, master: String, best: String?, userCp: Int?, masterCp: Int?, bestCp: Int?,
        revealed: Boolean = false, ply: Int = 1,
    ) = GuessOutcome(
        ply = ply, mover = Side.RED, user = m(user), userChinese = "U", master = m(master), masterChinese = "M",
        engineBest = best?.let(m), engineChinese = best?.let { "E" }, userCp = userCp, masterCp = masterCp, bestCp = bestCp,
        revealed = revealed,
    )

    @Test
    fun guessScoringMatchAndDecay() {
        val hit = outcome("h2e2", "h2e2", "h2e2", 20, 20, 20)
        assertEquals(100, hit.similarity)
        assertTrue(hit.comment.startsWith("与大师不谋而合"))
        assertTrue(hit.comment.contains("引擎一选"))

        val equal = outcome("b2e2", "h2e2", "h2e2", 15, 20, 20)
        assertEquals(5, equal.diffVsMaster)
        assertTrue(equal.similarity in 80..90)

        val bad = outcome("a3a4", "h2e2", "h2e2", -300, 20, 20)
        assertTrue(bad.similarity < 10)
        assertTrue(bad.comment.contains("严重失误"))
        assertEquals(320, bad.userLoss)

        val better = outcome("b2e2", "h2e2", "b2e2", 80, 20, 80)
        assertEquals(90, better.similarity)
        assertTrue(better.comment.startsWith("妙"))
        assertTrue(better.comment.contains("少 60 分")) // 大师着法较引擎一选少 60 分

        val revealed = outcome("h2e2", "h2e2", "h2e2", null, 20, 20, revealed = true)
        assertEquals(0, revealed.similarity)
        assertFalse(revealed.matchedMaster)
        assertTrue(revealed.comment.startsWith("已揭晓"))

        val noEngine = outcome("b2e2", "h2e2", null, null, null, null)
        assertEquals(40, noEngine.similarity)
        assertTrue(noEngine.comment.contains("引擎不可用"))
    }

    @Test
    fun similarityIsMonotoneInDiff() {
        val sims = listOf(10, 40, 100, 250, 500).map { d -> outcome("b2e2", "h2e2", "h2e2", 100 - d, 100, 100).similarity }
        assertEquals(sims.sortedDescending(), sims)
    }

    @Test
    fun tallyReplacesSamePlyAndAverages() {
        var t = GuessTally()
        t = t.plus(outcome("h2e2", "h2e2", "h2e2", 0, 0, 0, ply = 1))
        t = t.plus(outcome("a3a4", "h2e2", "h2e2", -300, 0, 0, ply = 3))
        t = t.plus(outcome("h2e2", "h2e2", "h2e2", 0, 0, 0, ply = 3)) // 同一步重猜覆盖
        t = t.plus(outcome("h2e2", "h2e2", "h2e2", null, 0, 0, revealed = true, ply = 5))
        assertEquals(3, t.attempts)
        assertEquals(2, t.hits)
        assertEquals(2, t.engineHits)
        assertEquals(67, t.matchRate) // (100+100+0)/3
        assertEquals(200, t.points)
        assertEquals(0, t.avgLoss)
    }

    @Test
    fun turningPointNavigationWraps() {
        val pts = TurningPoints.of(null, null, presetTurningPly = 7, maxPly = 20)
        assertEquals(listOf(7), pts)
        val list = listOf(5, 12, 30)
        assertEquals(12, TurningPoints.next(list, 5))
        assertEquals(5, TurningPoints.next(list, 30))
        assertEquals(30, TurningPoints.previous(list, 5))
        assertEquals(5, TurningPoints.previous(list, 6))
        assertNull(TurningPoints.next(emptyList(), 0))
        assertTrue(TurningPoints.of(null, null, presetTurningPly = 99, maxPly = 20).isEmpty())
    }

    @Test
    fun fromLineTruncatesAtIllegalMove() {
        val g = StudyGame.fromLine(Position.START_FEN, listOf("h2e2", "h9g7", "e2e9", "h0g2"), "")
        assertEquals(listOf("h2e2", "h9g7"), g.uciMoves)
        assertEquals("着法序列", g.title)
        val free = StudyGame.fromLine(Position.START_FEN, emptyList(), "")
        assertEquals("自由摆谱", free.title)
    }

    @Test
    fun treeVariationsAndComments() {
        val t = GameTree()
        t.headers["Red"] = "甲"
        t.headers["Black"] = "乙"
        t.root.comment = "总评"
        val n1 = t.addMove(t.root, m("h2e2"))
        val n2 = t.addMove(n1, m("h9g7"))
        n2.comment = "跳马应"
        t.addMove(n2, m("h0g2"))
        val v1 = t.addMove(n1, m("b9c7")) // 第 2 步的变着
        t.addMove(v1, m("h0g2"))
        val g = StudyGame.fromTree(t, null, "x")
        assertEquals("甲 对 乙", g.title)
        assertEquals(listOf("h2e2", "h9g7", "h0g2"), g.uciMoves)
        assertEquals("总评", g.comments[0])
        assertEquals("跳马应", g.comments[2])
        val vars = g.variations[1]
        assertNotNull(vars)
        assertEquals(1, vars!!.size)
        assertEquals(listOf("b9c7", "h0g2"), vars[0].moves.map { it.uci })
        assertTrue(vars[0].label.isNotBlank())
    }

    @Test
    fun safeRecordStopsAtIllegal() {
        val r = StudyViewModel.safeRecord(Position.startpos(), listOf(m("h2e2"), m("h2e2"), m("h9g7")))
        assertEquals(1, r.size)
    }

    @Test
    fun pvArrowsPrimaryThenSecondaryAndSkipsIllegal() {
        val pos = Position.startpos()
        val lines = listOf(
            PvInfo(multipv = 2, pv = listOf("b2e2")),
            PvInfo(multipv = 1, pv = listOf("h2e2")),
            PvInfo(multipv = 3, pv = listOf("e2e9")), // 非法
        )
        val arrows = pvArrows(pos, lines)
        assertEquals(2, arrows.size)
        assertEquals(m("h2e2"), arrows[0].move)
        assertEquals(ArrowKind.PRIMARY, arrows[0].kind)
        assertEquals(ArrowKind.SECONDARY, arrows[1].kind)
    }

    @Test
    fun parsePerformanceLabels() {
        val r = Rank.entries[2]
        val p = parsePerformance(r.label + "+")
        assertEquals(r, p.rank)
        assertTrue(p.plus)
        assertFalse(parsePerformance(r.label).plus)
    }

    private class FakeSearcher : Searcher {
        override suspend fun search(fen: String, limit: SearchLimit, multiPv: Int): SearchResult {
            val p = Fen.parse(fen, strict = false)
            val legal = p.legalMoves().take(multiPv)
            val stm = p.sideToMove
            val base = p.material(stm) - p.material(stm.opponent)
            val lines = legal.mapIndexed { i, mv -> PvInfo(multipv = i + 1, depth = 8, score = Score(cp = base - i * 30), pv = listOf(mv.uci)) }
            return SearchResult(fen, lines.firstOrNull()?.move, null, lines, stm)
        }
    }

    @Test
    fun storedAnalysisRoundTrip() = runBlocking {
        val moves = listOf("h2e2", "h9g7", "h0g2", "i9h9", "e2e6", "g7e6").map(Move::parse)
        val report = GameAnalyzer(FakeSearcher()).analyze(Position.START_FEN, moves, SearchLimit(depth = 8), explain = false)
        val stored = GameAnalysisJson.decode(GameAnalysisJson.encode(report))!!
        val back = stored.toReport(Position.START_FEN, moves)
        assertNotNull(back)
        back!!
        assertEquals(report.evalCurve, back.evalCurve)
        assertEquals(report.turningPoints, back.turningPoints)
        assertEquals(report.plies.map { it.badge }, back.plies.map { it.badge })
        assertEquals(report.red.accuracy, back.red.accuracy, 1e-6)
        assertEquals(report.black.performance.label, back.black.performance.label)
        // 着法不一致时不还原
        assertNull(stored.toReport(Position.START_FEN, moves.dropLast(1)))
    }
}
