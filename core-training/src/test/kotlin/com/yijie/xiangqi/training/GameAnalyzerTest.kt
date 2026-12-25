package com.yijie.xiangqi.training

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.traps.HumanMove
import com.yijie.xiangqi.training.traps.TrapMiner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameAnalyzerTest {

    @Test
    fun classifyThresholds() {
        assertEquals(MoveBadge.BLUNDER, GameAnalyzer.classify(350, 0.1, 0, false, false, false))
        assertEquals(MoveBadge.BLUNDER, GameAnalyzer.classify(90, 0.25, 0, false, false, false))
        assertEquals(MoveBadge.MISTAKE, GameAnalyzer.classify(150, 0.06, 0, false, false, false))
        assertEquals(MoveBadge.INACCURACY, GameAnalyzer.classify(60, 0.02, 0, false, false, false))
        assertEquals(MoveBadge.GOOD, GameAnalyzer.classify(10, 0.0, 30, true, false, false))
        assertEquals(MoveBadge.STRIKE, GameAnalyzer.classify(0, 0.0, 200, true, false, false))
        assertEquals(MoveBadge.STRIKE, GameAnalyzer.classify(0, 0.0, 90, true, false, true))
        assertEquals(MoveBadge.BRILLIANT, GameAnalyzer.classify(0, 0.0, 0, true, true, false))
        // 胜势已定时 cp 波动不算大漏
        assertEquals(MoveBadge.GOOD, GameAnalyzer.classify(500, 0.01, 0, false, false, false, winBefore = 0.995))
    }

    @Test
    fun accuracyFormula() {
        assertEquals(100.0, GameAnalyzer.moveAccuracy(50.0, 50.0), 0.01)
        assertTrue(GameAnalyzer.moveAccuracy(50.0, 40.0) in 60.0..70.0)
        assertTrue(GameAnalyzer.moveAccuracy(60.0, 20.0) < 20.0)
        assertTrue(GameAnalyzer.gameAccuracy(listOf(100.0, 100.0, 10.0)) < listOf(100.0, 100.0, 10.0).average())
        assertTrue(GameAnalyzer.performance(96.0, 10).label.startsWith("业9"))
        assertTrue(GameAnalyzer.performance(55.0, 120).label.startsWith("业5"))
        val p = GameAnalyzer.performance(84.0, 40)
        assertEquals("业7+", p.label)
        assertEquals("样本不足", p.copy(reliable = false).label)
    }

    @Test
    fun analyzesRealGameWithEngine() = runBlocking {
        // 炮二平五 马8进7 马二进三 车9平8 炮五进四?? 马7进5（红白丢一炮）
        val moves = listOf("h2e2", "h9g7", "h0g2", "i9h9", "e2e6", "g7e6").map(Move::parse)
        val report = GameAnalyzer(TestEngine.searcher).analyze(Position.START_FEN, moves, SearchLimit(depth = 12))
        report.plies.forEach { println("${it.ply} ${it.chinese} ${it.badge.symbol} loss=${it.cpLoss} acc=${"%.1f".format(it.accuracy)} ${it.explanation?.headline}") }
        assertEquals(6, report.plies.size)
        assertEquals(7, report.evalCurve.size)
        val blunder = report.plies[4]
        assertEquals("炮五进四", blunder.chinese)
        assertTrue("炮五进四 应为漏着/大漏: ${blunder.badge}", blunder.badge == MoveBadge.BLUNDER || blunder.badge == MoveBadge.MISTAKE)
        assertTrue(blunder.cpLoss >= 200)
        assertTrue(report.plies[5].badge !in setOf(MoveBadge.MISTAKE, MoveBadge.BLUNDER))
        assertTrue(report.evalCurve.last() < -200) // 红方视角明显落后
        assertTrue(report.red.accuracy < report.black.accuracy)
        // 每方仅 3 手：不给等效段位
        assertTrue(!report.red.performance.reliable && report.red.performance.label == "样本不足")
        assertTrue(5 in report.turningPoints)
        assertNotNull(blunder.explanation)
    }

    @Test
    fun trapMinerFindsHangingPieceAndSafeAlternative() = runBlocking {
        // 黑车捉红马：退马为正着，随手挺兵则被白吃一马
        val v = Position.startpos()
        for (u in listOf("h2e2", "h9g7", "h0g2", "i9h9", "i0h0", "b9c7", "c3c4", "g6g5", "h0h6", "h7i7")) {
            val m = Move.parse(u); assertTrue(v.isLegal(m)); v.makeMove(m)
        }
        val cands = listOf(
            HumanMove(Move.parse("h6g6"), 500, 50.0),
            HumanMove(Move.parse("h6h9"), 350, 35.0),
            HumanMove(Move.parse("g3g4"), 150, 15.0),
        )
        val traps = TrapMiner(TestEngine.searcher, SearchLimit(depth = 12)).examine(v, cands)
        traps.forEach { println("bait=${it.bait} ref=${it.refutation} drop=${it.cpDrop} gap=${it.uniquenessGap} safe=${it.safeMove}") }
        val t = traps.firstOrNull { it.bait.uci == "g3g4" }
        assertNotNull("应挖出 g3g4 陷阱", t)
        assertEquals("h9h6", t!!.refutation.uci)
        assertEquals(Side.BLACK, t.trapper)
        assertTrue(t.cpDrop >= 250)
        assertNotNull(t.safeMove)
        assertTrue(t.safeMove!!.uci != "g3g4")
        assertTrue(traps.none { it.bait.uci == "h6g6" })
        // 后续变化全部合法
        val p = v.copy(); p.makeMove(t.bait); p.makeMove(t.refutation)
        for (m in t.followup) { assertTrue(p.isLegal(m)); p.makeMove(m) }
    }
}
