package com.yijie.xiangqi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import kotlin.random.Random

class NotationTest {
    private fun mv(fen: String, uci: String): String {
        val p = Fen.parse(fen, strict = false)
        return Notation.toChinese(p, Move.parse(uci)!!)
    }

    @Test fun basicOpeningMoves() {
        val p = Position.startpos()
        assertEquals("炮二平五", Notation.toChinese(p, Move.parse("h2e2")!!))
        assertEquals("马八进七", Notation.toChinese(p, Move.parse("b0c2")!!))
        assertEquals("相三进五", Notation.toChinese(p, Move.parse("g0e2")!!))
        assertEquals("仕四进五", Notation.toChinese(p, Move.parse("f0e1")!!))
        assertEquals("兵七进一", Notation.toChinese(p, Move.parse("c3c4")!!))
        p.makeMove(Move.parse("h2e2")!!)
        assertEquals("马8进7", Notation.toChinese(p, Move.parse("h9g7")!!))
        assertEquals("炮8平5", Notation.toChinese(p, Move.parse("h7e7")!!))
    }

    @Test fun tandemRooksAndPawns() {
        // 红方两车同列：前车/后车
        assertEquals("前车进一", mv("3k5/9/9/9/9/4R4/9/4R4/9/3K5 w", "e4e5"))
        assertEquals("后车平六", mv("3k5/9/9/9/9/4R4/9/4R4/9/3K5 w", "e2d2"))
        // 三兵同列：前中后
        val three = "3k5/9/9/4P4/4P4/4P4/9/9/9/3K5 w"
        assertEquals("前兵进一", mv(three, "e6e7"))
        assertEquals("中兵平四", mv(three, "e5f5"))
        assertEquals("后兵平六", mv(three, "e4d4"))
        // 两列各有两兵：前七/后七 形式
        val multi = "3k5/9/9/2P3P2/2P3P2/9/9/9/9/4K4 w"
        assertEquals("前七进一", mv(multi, "c6c7"))
        assertEquals("后三平二", mv(multi, "g5h5"))
    }

    @Test fun blackNotationUsesArabic() {
        val fen = "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR b"
        assertEquals("炮8平5", mv(fen, "h7e7"))
        assertEquals("马2进3", mv(fen, "b9c7"))
        assertEquals("卒7进1", mv(fen, "g6g5"))
    }

    @Test fun parseVariants() {
        val p = Position.startpos()
        assertEquals("h2e2", Notation.parseAny(p, "炮二平五")!!.uci)
        assertEquals("h2e2", Notation.parseAny(p, "炮二平五")!!.uci)
        assertEquals("h2e2", Notation.parseAny(p, "h2e2")!!.uci)
        assertEquals("h2e2", Notation.parseAny(p, "H2-E2")!!.uci)
        assertEquals("h2e2", Notation.parseAny(p, "C2.5")!!.uci)
        assertEquals("b0c2", Notation.parseAny(p, "馬八進七")!!.uci)
        p.makeMove(Move.parse("h2e2")!!)
        assertEquals("h9g7", Notation.parseAny(p, "马８进７")!!.uci)
        assertEquals("h9g7", Notation.parseAny(p, "马8进7")!!.uci)
    }

    @Test fun randomRoundTrip() {
        val rnd = Random(20261224)
        var checked = 0
        repeat(400) {
            val p = Position.startpos()
            for (ply in 0 until 120) {
                val moves = p.legalMoves()
                if (moves.isEmpty()) break
                for (m in moves) {
                    val cn = Notation.toChinese(p, m)
                    val back = Notation.parseChinese(p, cn)
                    assertNotNull("parse fail $cn @ ${Fen.format(p)}", back)
                    assertEquals("$cn @ ${Fen.format(p)}", m, back)
                    checked++
                }
                p.makeMove(moves[rnd.nextInt(moves.size)])
            }
        }
        assert(checked > 100_000)
    }
}
