package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class TrapLinesTest {

    private fun check(kb: KnowledgeBase, requireFromStart: Boolean) {
        val traps = kb.traps(limit = 100_000)
        assertTrue(traps.isNotEmpty())
        for (t in traps) {
            val l = t.lines()
            if (requireFromStart) assertTrue("trap ${t.id} 应从开局回放", l.fromStart)
            // 主线：回放到 setup 结束必须等于 setupFen，且诱着 / 痛击完整保留
            val p = Fen.parse(l.startFen, strict = false)
            for (m in l.setup) p.makeMove(m)
            assertEquals("trap ${t.id}", Fen.boardKey(Fen.parse(t.setupFen, strict = false)), Fen.boardKey(p))
            assertTrue("trap ${t.id}", l.main.size >= l.setup.size + 2)
            assertEquals(t.bait, l.main[l.baitIndex])
            assertEquals(t.refutation, l.main[l.baitIndex + 1])
            if (t.safeMove != null) assertEquals(t.safeMove, l.safe[l.baitIndex]) else assertEquals(l.setup, l.safe)
        }
    }

    @Test fun fixtureTrapsReplay() {
        KnowledgeBase(JdbcSqlDb.openResourceCopy("knowledge_fixture.db")).use { check(it, requireFromStart = false) }
    }

    @Test fun shippedTrapsReplayFromStartAndClassicTagged() {
        val f = listOf(File("src/main/assets/xiangqi_knowledge.db"), File("core-data/src/main/assets/xiangqi_knowledge.db"))
            .firstOrNull { it.isFile && it.length() > 0 }
        assumeTrue("正式知识库不存在，跳过", f != null)
        KnowledgeBase(JdbcSqlDb.openReadOnly(f!!)).use { kb ->
            check(kb, requireFromStart = true)
            val all = kb.traps(limit = 100_000)
            assertTrue(all.count { it.isClassic } >= 20)
            assertTrue(all.filter { !it.isClassic }.all { it.minedGames != null && it.minedGames!! > 0 })
            assertTrue(all.filter { it.isClassic }.all { it.minedGames == null })
        }
    }

    @Test fun legalPrefixStopsAtIllegal() {
        val moves = listOf("h2e2", "h9g7", "e2e9").map { com.yijie.xiangqi.core.Move.parse(it) }
        assertEquals(2, legalPrefix(Position.START_FEN, moves).size)
    }
}
