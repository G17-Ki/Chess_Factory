package com.yijie.xiangqi.training

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.training.explain.Motif
import com.yijie.xiangqi.training.explain.MotifExplainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotifExplainerTest {

    private fun motifs(fen: String, move: String): List<Motif> {
        val pos = Fen.parse(fen, strict = false)
        val m = Move.parse(move)
        assertTrue("测试着法必须合法: $move @ $fen", pos.isLegal(m))
        val e = MotifExplainer.explain(pos, m)
        println("$move: ${e.headline} | ${e.text}")
        assertTrue(e.text.isNotBlank())
        return e.motifs.map { it.motif }
    }

    private fun assertMotif(expected: Motif, fen: String, move: String) {
        val got = motifs(fen, move)
        assertTrue("期望命中 ${expected.label}，实际 ${got.map { it.label }}", expected in got)
    }

    @Test fun doubleCannonMate() = assertMotif(Motif.MATE_DOUBLE_CANNON, "3aka3/9/9/9/4C4/C8/9/9/9/3K5 w - - 0 1", "a4e4")

    @Test fun horseCannonMate() = assertMotif(Motif.MATE_HORSE_CANNON, "4k4/9/9/p8/3N5/9/9/4C4/9/3K5 w - - 0 1", "d5e7")

    @Test fun smotheredMate() = assertMotif(Motif.MATE_SMOTHERED, "3aka3/3Pn4/9/9/C8/9/9/9/9/3K5 w - - 0 1", "a5a9")

    @Test fun ironBoltMate() = assertMotif(Motif.MATE_IRON_BOLT, "3k5/9/9/4P4/7R1/9/9/4C4/9/4K4 w - - 0 1", "h5d5")

    @Test fun doubleRookMate() = assertMotif(Motif.MATE_DOUBLE_ROOK, "4k4/R8/9/9/8R/9/9/9/9/3K5 w - - 0 1", "i5i9")

    @Test fun wocaoHorse() = assertMotif(Motif.WOCAO_HORSE, "3aka3/9/9/7N1/9/9/9/9/9/3K5 w - - 0 1", "h6g8")

    @Test fun emptyCannon() {
        val m = motifs("3aka3/9/9/p8/9/9/9/7C1/9/3K5 w - - 0 1", "h2e2")
        assertTrue(Motif.EMPTY_CANNON in m)
        assertTrue(Motif.CENTRAL_CANNON in m)
    }

    @Test fun discoveredCheckFork() = assertMotif(Motif.DISCOVERED_CHECK, "3aka3/9/8r/5N3/9/9/9/9/9/3K5 w - - 0 1", "f6g8")

    @Test fun pin() = assertMotif(Motif.PIN, "3aka3/9/4n4/9/9/9/R8/9/9/3K5 w - - 0 1", "a3e3")

    @Test fun blockHorseLeg() = assertMotif(Motif.BLOCK_HORSE_LEG, "3aka1n1/9/9/9/9/9/7R1/9/9/3K5 w - - 0 1", "h3h8")

    @Test fun blockElephantEye() = assertMotif(Motif.BLOCK_ELEPHANT_EYE, "2b1k4/9/3P5/9/9/9/9/9/9/5K3 w - - 0 1", "d7d8")

    @Test fun crossRiverRookAndCapture() {
        val m = motifs("3k5/9/9/9/9/2p6/9/9/9/2R1K4 w - - 0 1", "c0c4")
        assertTrue(Motif.CAPTURE in m)
        assertTrue(Motif.PATROL_ROOK in m)
        val m2 = motifs("3k5/9/9/9/9/9/9/9/9/2R1K4 w - - 0 1", "c0c6")
        assertTrue(Motif.CROSS_RIVER_ROOK in m2)
    }

    @Test fun headlinePrefersMateOverPositional() {
        val pos = Fen.parse("4k4/R8/9/9/8R/9/9/9/9/3K5 w - - 0 1", strict = false)
        val e = MotifExplainer.explain(pos, Move.parse("i5i9"))
        assertEquals(Motif.CHECKMATE, e.motifs.first().motif)
        assertTrue(e.headline.startsWith("绝杀"))
    }

    @Test fun deterministic() {
        val pos = Position.startpos()
        val a = MotifExplainer.explain(pos, Move.parse("h2e2"))
        val b = MotifExplainer.explain(pos, Move.parse("h2e2"))
        assertEquals(a, b)
        assertTrue(a.chinese == "炮二平五")
        assertTrue(Motif.CENTRAL_CANNON in a.motifs.map { it.motif })
    }
}
