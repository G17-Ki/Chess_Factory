package com.yijie.xiangqi.training

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.training.opening.InMemoryOpeningSource
import com.yijie.xiangqi.training.opening.OpeningGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln

class OpeningGraphTest {
    private fun play(vararg uci: String): Position {
        val p = Position.startpos()
        for (u in uci) { val m = Move.parse(u); require(p.isLegal(m)); p.makeMove(m) }
        return p
    }

    @Test
    fun transpositionsShareNode() {
        val a = play("h2e2", "h9g7", "b0c2")   // 炮二平五 马8进7 马八进七
        val b = play("b0c2", "h9g7", "h2e2")   // 马八进七 马8进7 炮二平五
        assertEquals(a.key, b.key)
        assertEquals(a.canonicalKey, b.canonicalKey)
    }

    @Test
    fun mirrorCanonicalization() {
        val right = play("h2e2") // 炮二平五
        val left = play("b2e2")  // 炮八平五
        assertTrue(right.key != left.key)
        assertEquals(right.canonicalKey, left.canonicalKey)
        assertEquals(right.mirrored().key, left.key)
    }

    @Test
    fun graphMergesMirroredLinesAndMirrorsMovesBack() {
        val src = InMemoryOpeningSource()
        val start = Position.startpos()
        src.addMove(start, Move.parse("h2e2"), 600, "中炮")
        src.addMove(start, Move.parse("b2e2"), 400, "中炮")
        src.addMove(start, Move.parse("c3c4"), 300, "仙人指路")
        val afterRight = play("h2e2")
        val afterLeft = play("b2e2")
        src.addMove(afterRight, Move.parse("h9g7"), 500, "屏风马")
        src.addMove(afterLeft, Move.parse("b9c7"), 200, "屏风马")
        src.finalizeCounts()

        val g = OpeningGraph(src)
        val root = g.lookup(start)
        assertNotNull(root)
        // 起始局面左右对称：中炮左右合并为同一条规范边
        val cannon = root!!.moves.filter { it.name == "中炮" }
        assertEquals(1, cannon.size)
        assertEquals(1000, cannon[0].games)

        // 左中炮后的回应：镜像存储，实际朝向返回 b9c7 且计数合并 (500 + 200)
        val l = g.lookup(afterLeft)!!
        assertEquals(1, l.moves.size)
        assertEquals("b9c7", l.moves[0].move.uci)
        assertEquals(700, l.moves[0].games)
        val r = g.lookup(afterRight)!!
        assertEquals("h9g7", r.moves[0].move.uci)
        assertEquals(l.key, r.key)
        assertTrue(l.mirrored != r.mirrored)
    }

    @Test
    fun rankFrequenciesNormalizedAndFlatterForLowerRanks() {
        val cands = listOf(Triple("a", 600, 0), Triple("b", 250, 20), Triple("c", 100, 80), Triple("d", 50, 200))
        fun entropy(m: Map<String, Double>) = -m.values.sumOf { if (it > 0) it * ln(it) else 0.0 }
        val ent = Rank.entries.map { r ->
            val f = OpeningGraph.rankFrequencies(cands, r)
            assertEquals(1.0, f.values.sum(), 1e-9)
            entropy(f)
        }
        for (i in 1 until ent.size) assertTrue("业${i + 5} 应比低段更集中: $ent", ent[i] < ent[i - 1])
        val l5 = OpeningGraph.rankFrequencies(cands, Rank.L5)
        val l9 = OpeningGraph.rankFrequencies(cands, Rank.L9)
        assertTrue(l5.getValue("d") > l9.getValue("d")) // 低段更容易走出劣着
        assertTrue(l9.getValue("a") > l5.getValue("a"))
    }

    @Test
    fun keyPathFollowsCanonicalKeys() {
        val moves = listOf("b2e2", "b9c7").map(Move::parse)
        val path = OpeningGraph.keyPath(Position.START_FEN, moves)
        val mirrorPath = OpeningGraph.keyPath(Position.START_FEN, moves.map { it.mirror() })
        assertEquals(path, mirrorPath)
    }
}
