package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PipelineUnitTest {
    private fun tmp(): File = Files.createTempDirectory("yijie-pipe").toFile().also { it.deleteOnExit() }
    private fun mv(s: String) = Move.parse(s)

    @Test
    fun iccsPgnReaderStreamsAndTruncatesAtIllegalMove() {
        val f = File(tmp(), "t.pgns")
        f.writeText(
            """
            [Event "测试赛"]
            [Red "甲"]
            [Black "乙"]
            [Result "1-0"]
            1. H2-E2 H9-G7 2. H0-G2 I9-H9 3. I0-H0 1-0

            [Event "-"]
            [Result "0-1"]
            1. H2-E2 H7-E7 2. E2-E9 B9-C7 0-1
            """.trimIndent(),
        )
        val st = ImportStats()
        val games = ArrayList<CorpusGame>()
        IccsPgnReader.read(f, "t", st) { games += it }
        assertEquals(2, st.games)
        assertEquals(2, games.size)
        assertEquals(5, games[0].moves.size)
        assertEquals("1-0", games[0].result)
        assertEquals("测试赛", games[0].event)
        // 第二局 E2-E9 炮打将不合法（中间无炮架）→ 截断，只保留前两步
        assertEquals(2, games[1].moves.size)
        assertEquals(1, st.truncated)
        assertTrue(games.all { it.isStandardStart })
    }

    @Test
    fun qpPositionDecodesCcf0Layout() {
        // 绝对精妙杀局 A002.QP 原始字节
        val hex = "6363663020 0a 080300 070400 040600 0a0700 050800 080401 090402 0d0208 0a0408 000309"
        val bytes = hex.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val fen = QpPosition.toFen(bytes)
        assertNotNull(fen)
        val p = Fen.parse(fen!!, strict = false)
        // 红：帅 e0、仕 d0/e1、相 e2、车 h0/e8、兵 c8；黑：将 d9、马 g0、炮 i0
        assertEquals("3k5/2P1R4/9/9/9/9/9/4B4/4A4/3AK1nRc w - - 0 1", Fen.format(p))
        assertTrue(p.legalMoves().isNotEmpty())
        assertNull(QpPosition.toFen(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun bookMergesMirrorAndTransposition() {
        val b = BookBuilder(maxPly = 8, minGames = 2)
        fun game(vararg m: String, r: String = "1-0") =
            CorpusGame("t", "", "", "", "", "", "", r, Position.START_FEN, m.map(::mv))
        // 炮二平五 与 炮八平五 互为左右镜像（入库要求每局 ≥ 6 步）
        b.addGame(game("h2e2", "h9g7", "b0c2", "i9h9", "h0g2", "b9c7"))
        b.addGame(game("b2e2", "b9c7", "h0g2", "a9b9", "b0c2", "h9g7", r = "0-1"))
        // 转置：马先跳与炮先平到达同一局面
        b.addGame(game("b0c2", "h9g7", "h2e2", "i9h9", "h0g2", "b9c7"))
        b.addGame(game("b0c2", "h9g7", "h2e2", "i9h9", "h0g2", "b9c7"))
        val (nodes, edges) = b.build()
        val root = Position.startpos().canonicalKey
        val first = edges.filter { it.fromKey == root }
        val cannon = first.single { it.acc.games == 2 && it.acc.redWins == 1 && it.acc.blackWins == 1 }
        assertEquals(50.0, cannon.pct, 0.01)
        // 中炮 + 屏风马 + 左马 的局面经两条路径到达，只存一个结点
        val p = Position.startpos().also { q -> listOf("h2e2", "h9g7", "b0c2").forEach { q.makeMove(mv(it)) } }
        val q = Position.startpos().also { q -> listOf("b0c2", "h9g7", "h2e2").forEach { q.makeMove(mv(it)) } }
        assertEquals(p.canonicalKey, q.canonicalKey)
        assertTrue(p.canonicalKey in nodes)
        assertEquals(2, edges.count { it.toKey == p.canonicalKey })
        assertEquals("zhongpao", nodes.getValue(cannon.toKey).systemId)
    }

    @Test
    fun writerAndGateRoundTrip() {
        val f = File(tmp(), "k.db")
        val start = Fen.parse("3k5/2P1R4/9/9/9/9/9/4B4/4A4/3AK1nRc w - - 0 1", strict = false)
        KnowledgeDbWriter(f).use { w ->
            w.meta(mapOf("schema_version" to KnowledgeSchema.VERSION.toString()))
            w.puzzles(listOf(PuzzleRow(Fen.format(start), listOf(mv("e8e9")), "tactic", listOf("测试"), 1200, 300, "t", "t", "t", null)))
            w.commitAndVacuum()
        }
        val ok = KnowledgeGate.verify(f)
        assertEquals(0, ok.totalIllegal)
        assertTrue(ok.totalChecked >= 1)

        val bad = File(tmp(), "bad.db")
        KnowledgeDbWriter(bad).use { w ->
            w.puzzles(listOf(PuzzleRow(Fen.format(start), listOf(mv("e8a8"), mv("d9d8")), "tactic", emptyList(), 1200, 300, "t", "t", "t", null)))
            w.commitAndVacuum()
        }
        assertTrue(KnowledgeGate.verify(bad).totalIllegal > 0)
    }
}
