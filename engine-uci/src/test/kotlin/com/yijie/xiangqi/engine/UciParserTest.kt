package com.yijie.xiangqi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UciParserTest {
    @Test fun parsesInfoWithWdlAndMultiPv() {
        val i = UciParser.parseInfo("info depth 12 seldepth 18 multipv 2 score cp -35 wdl 120 700 180 nodes 123456 nps 999 hashfull 3 time 88 pv h9g7 h0g2 i9h9")!!
        assertEquals(12, i.depth); assertEquals(2, i.multipv); assertEquals(-35, i.score.cp)
        assertEquals(Wdl(120, 700, 180), i.wdl); assertEquals(listOf("h9g7", "h0g2", "i9h9"), i.pv)
        assertEquals(88, i.timeMs)
    }

    @Test fun parsesMateAndBounds() {
        val i = UciParser.parseInfo("info depth 5 score mate -3 upperbound pv a0a9")!!
        assertEquals(-3, i.score.mate); assertEquals(Score.Bound.UPPER, i.score.bound)
        assertEquals(-Score.MATE_CP + 3, i.score.toCp())
        assertNull(UciParser.parseInfo("info string NNUE evaluation using pikafish.nnue"))
    }

    @Test fun parsesBestMove() {
        assertEquals("h2e2" to "h9g7", UciParser.parseBestMove("bestmove h2e2 ponder h9g7"))
        assertEquals(null to null, UciParser.parseBestMove("bestmove (none)"))
        assertEquals("Threads" to "1", UciParser.parseOption("option name Threads type spin default 1 min 1 max 1024"))
        assertEquals("Clear Hash" to "", UciParser.parseOption("option name Clear Hash type button"))
    }
}
