package com.yijie.xiangqi.training

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.game.Cbr
import com.yijie.xiangqi.engine.HostEngine
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.sparring.ChoiceReason
import com.yijie.xiangqi.training.sparring.HumanLikePlayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * 拟人化陪练：在真实大师对局抽取的中局局面上，用真实 Pikafish 搜索，
 * 统计业5~业9 的期望损失与“与深度参考首选一致率”，要求随段位单调。
 */
class HumanLikePlayerTest {

    private fun samplePositions(): List<Position> {
        val f = File(HostEngine.repoRoot(), "core-xiangqi/src/test/resources/formats/1956年全国象棋锦标赛93局.CBL")
        val lib = Cbr.parseLibrary(f.readBytes())
        val out = ArrayList<Position>()
        for (g in lib.games.take(24)) {
            val ml = g.mainline()
            for (ply in listOf(12, 18, 24, 30)) {
                if (ml.size > ply + 4) {
                    val p = ml[ply].position()
                    if (p.legalMoves().size >= 12) out += p
                }
            }
        }
        return out
    }

    @Test
    fun rankDistributionsAreMonotonic() = runBlocking {
        val positions = samplePositions()
        assertTrue("局面数: ${positions.size}", positions.size >= 40)
        val searcher = TestEngine.searcher
        // 深度参考：每局面 depth 14 的 MultiPV 8，用于给任意候选打统一的损失
        val reference = positions.map { p -> searcher.search(Fen.format(p), SearchLimit(depth = 14), 8) }

        data class Stat(val meanLoss: Double, val agree: Double)
        val stats = Rank.entries.map { rank ->
            val rnd = Random(20260 + rank.ordinal)
            var lossSum = 0.0
            var agree = 0
            var n = 0
            for ((i, p) in positions.withIndex()) {
                val ref = reference[i]
                val refBest = ref.best!!.score.toCp().coerceIn(-2000, 2000)
                val refMap = ref.lines.associate { Move.parse(it.move!!) to it.score.toCp().coerceIn(-2000, 2000) }
                val res = searcher.search(Fen.format(p), SearchLimit(nodes = rank.nodes), minOf(rank.multiPv, p.legalMoves().size))
                repeat(30) {
                    val c = HumanLikePlayer.decide(p, res, HumanLikePlayer.Params(rank), rnd)
                    assertTrue(p.isLegal(c.move))
                    // 参考中没有的着法按参考最差线再减 50cp 计（保守）
                    val cp = refMap[c.move] ?: (refMap.values.min() - 50)
                    lossSum += (refBest - cp).coerceAtLeast(0)
                    if (c.move == Move.parse(ref.best!!.move!!)) agree++
                    n++
                }
            }
            Stat(lossSum / n, agree.toDouble() / n)
        }
        stats.forEachIndexed { i, s -> println("${Rank.entries[i].label}: 平均损失 ${"%.1f".format(s.meanLoss)}cp, 首选一致率 ${"%.1f".format(s.agree * 100)}%") }
        for (i in 1 until stats.size) {
            assertTrue("平均损失应随段位下降: $stats", stats[i].meanLoss < stats[i - 1].meanLoss)
            assertTrue("首选一致率应随段位上升: $stats", stats[i].agree > stats[i - 1].agree - 0.01)
        }
        assertTrue(stats.first().meanLoss > 2 * stats.last().meanLoss)
    }

    @Test
    fun neverMissesMateInOne() = runBlocking {
        // 双车错一步杀：任何段位都必须走出 i5i9
        val p = Fen.parse("4k4/R8/9/9/8R/9/9/9/9/3K5 w - - 0 1", strict = false)
        for (rank in Rank.entries) {
            val res = TestEngine.searcher.search(Fen.format(p), SearchLimit(nodes = rank.nodes), minOf(rank.multiPv, p.legalMoves().size))
            repeat(20) {
                val c = HumanLikePlayer.decide(p, res, HumanLikePlayer.Params(rank), Random(it))
                assertEquals(ChoiceReason.MATE, c.reason)
                val after = p.copy().also { q -> q.makeMove(c.move) }
                assertTrue(!after.hasLegalMove())
            }
        }
    }

    @Test
    fun chooseUsesBookThenEngine() = runBlocking {
        val src = com.yijie.xiangqi.training.opening.InMemoryOpeningSource()
        val start = Position.startpos()
        src.addMove(start, Move.parse("h2e2"), 900)
        src.addMove(start, Move.parse("c3c4"), 100)
        src.finalizeCounts()
        val player = HumanLikePlayer(TestEngine.searcher, com.yijie.xiangqi.training.opening.OpeningGraph(src), Random(7))
        val c = player.choose(start, HumanLikePlayer.Params(Rank.L7))
        assertEquals(ChoiceReason.BOOK, c.reason)
        assertTrue(c.move.uci in setOf("h2e2", "b2e2", "c3c4", "g3g4"))
        val p2 = Position.startpos().also { it.makeMove(Move.parse("a3a4")) }
        val c2 = player.choose(p2, HumanLikePlayer.Params(Rank.L6))
        assertTrue(c2.reason != ChoiceReason.BOOK)
        assertTrue(p2.isLegal(c2.move))
    }
}
