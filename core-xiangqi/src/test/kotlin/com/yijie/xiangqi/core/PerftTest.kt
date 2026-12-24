package com.yijie.xiangqi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 走法生成器与本机 Pikafish perft 逐着对照（夹具由 tools/data_pipeline/scripts/gen_perft_fixtures.py 生成）。 */
class PerftTest {
    private fun perft(pos: Position, depth: Int): Long {
        if (depth == 0) return 1
        var n = 0L
        for (m in pos.legalMoves()) {
            val c = pos.makeMove(m)
            n += perft(pos, depth - 1)
            pos.unmakeMove(m, c)
        }
        return n
    }

    private data class Fixture(val fen: String, val depth: Int, val nodes: Long, val divide: Map<String, Long>)

    private fun fixtures(): List<Fixture> {
        val text = javaClass.getResource("/perft/pikafish_perft.jsonl")!!.readText()
        val fenRe = Regex("\"fen\": \"([^\"]+)\"")
        val depthRe = Regex("\"depth\": (\\d+)")
        val nodesRe = Regex("\"nodes\": (\\d+)")
        val divRe = Regex("\"([a-i]\\d[a-i]\\d)\": (\\d+)")
        return text.lines().filter { it.isNotBlank() }.map { line ->
            Fixture(
                fenRe.find(line)!!.groupValues[1],
                depthRe.find(line)!!.groupValues[1].toInt(),
                nodesRe.find(line)!!.groupValues[1].toLong(),
                divRe.findAll(line).associate { it.groupValues[1] to it.groupValues[2].toLong() },
            )
        }
    }

    @Test
    fun startPositionPerft() {
        val pos = Position.startpos()
        assertEquals(44, perft(pos, 1))
        assertEquals(1920, perft(pos, 2))
        assertEquals(79666, perft(pos, 3))
    }

    @Test
    fun matchesPikafishPerftDivide() {
        val fx = fixtures()
        assertTrue(fx.size >= 10)
        for (f in fx) {
            val pos = Fen.parse(f.fen, strict = false)
            val mine = HashMap<String, Long>()
            for (m in pos.legalMoves()) {
                val c = pos.makeMove(m)
                mine[m.uci] = perft(pos, f.depth - 1)
                pos.unmakeMove(m, c)
            }
            if (f.nodes == 0L) {
                // Pikafish 对无子可走局面（将死/困毙）输出 0
                assertTrue("应无合法着法: ${f.fen}", mine.isEmpty() || mine.values.sum() == 0L)
                continue
            }
            assertEquals("divide 着法集合不一致: ${f.fen}", f.divide.keys, mine.keys)
            for ((k, v) in f.divide) assertEquals("divide $k @ ${f.fen}", v, mine[k])
            assertEquals(f.nodes, mine.values.sum())
            // 局面经过 make/unmake 后应保持不变
            assertEquals(Fen.format(Fen.parse(f.fen, strict = false)), Fen.format(pos))
        }
    }

    @Test
    fun incrementalZobristMatchesRecompute() {
        val pos = Position.startpos()
        val rnd = java.util.Random(7)
        repeat(300) {
            val moves = pos.legalMoves()
            if (moves.isEmpty()) return
            val m = moves[rnd.nextInt(moves.size)]
            pos.makeMove(m)
            assertEquals(Zobrist.compute(pos.board, pos.sideToMove), pos.key)
        }
    }
}
