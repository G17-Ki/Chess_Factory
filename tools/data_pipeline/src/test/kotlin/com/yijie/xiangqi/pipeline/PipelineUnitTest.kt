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

    private fun uci(s: String) = s.split(' ').map { Move.parse(it) }

    @Test
    fun conventionalOrientationPrefersSeedSideThenHabit() {
        // 无种子：中炮走右翼（炮二平五），仙人指路走七路兵
        assertEquals(uci("h2e2 h9g7"), conventionalOrientation(uci("b2e2 b9c7"), emptySet()))
        assertEquals(uci("h2e2 h9g7"), conventionalOrientation(uci("h2e2 h9g7"), emptySet()))
        assertEquals(uci("c3c4 c9e7"), conventionalOrientation(uci("g3g4 g9e7"), emptySet()))
        assertEquals(uci("e3e4 h9g7"), conventionalOrientation(uci("e3e4 b9c7"), emptySet()))
        // 种子树朝向优先于习惯
        val p = Position.startpos().also { it.makeMove(Move.parse("g3g4")) }
        assertEquals(uci("g3g4 h9g7"), conventionalOrientation(uci("c3c4 b9c7"), setOf(p.key)))
    }

    @Test
    fun cleanTitleStripsFilePrefixesOnly() {
        assertEquals("钟 珍 先胜 董文渊", Miners.cleanTitle("第01局 钟  珍 先胜 董文渊"))
        assertEquals("上海万春林 (和) 广东吕钦", Miners.cleanTitle("- 上海万春林 (和) 广东吕钦"))
        assertEquals("万春林先负胡荣华", Miners.cleanTitle("2局万春林先负胡荣华"))
        assertEquals("万春林先负胡荣华", Miners.cleanTitle("09-局万春林先负胡荣华"))
        assertEquals("中炮 对 屏风马", Miners.cleanTitle("12_中炮_对_屏风马"))
        assertEquals("集中兵力", Miners.cleanTitle("15集中兵力"))
        assertEquals("巧夺中兵", Miners.cleanTitle("14巧夺中兵"))
        assertEquals("6步杀", Miners.cleanTitle("6步杀"))
        assertEquals("15步杀", Miners.cleanTitle("15步杀"))
        assertEquals("第1轮 胡荣华 先和 王斌", Miners.cleanTitle("第1轮 胡荣华 先和 王斌"))
        assertEquals("1985年全国赛", Miners.cleanTitle("1985年全国赛"))
    }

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
    @Test
    fun courseTagsAndNotes() {
        assertEquals(setOf("C05", "C07"), Courses.parseTags("4.1 ZP-PFM-ORDER：三种布阵次序〔C05、C07〕"))
        assertEquals(setOf("C08", "C09", "C10", "C11", "C12"), Courses.parseTags("4.3 平炮兑车〔C08–C12〕"))
        assertEquals(setOf("C22.2", "C22.3"), Courses.parseTags("5.2 x〔C22.2、C22.3〕"))
        assertEquals("进七兵过河车的结构逻辑", Courses.cleanHeader("4.2 ZP-PFM-JQB：进七兵过河车的结构逻辑〔C05、C06〕"))
        assertEquals(330, Courses.parseTime("05:30"))
        val md = """
            ## 4. ZP-PFM：中炮对屏风马
            ### 4.1 ZP-PFM-ORDER：三种布阵次序〔C05、C07〕
            正文一
            #### 子节
            子节正文
            ### 4.2 ZP-PFM-JQB：结构〔C05〕
            | 甲 | 乙 |
            | --- | --- |
            | 1 | 2 |
            ## 5. 其他
            无关
        """.trimIndent()
        val notes = Courses.extractNotes(md)
        assertEquals(setOf("C05", "C07"), notes.keys)
        val c05 = notes["C05"]!!
        assertTrue(c05.startsWith("## 三种布阵次序"))
        assertTrue("### 子节" in c05 && "子节正文" in c05 && "## 结构" in c05 && "- 1｜2" in c05)
        assertTrue("无关" !in c05 && "---" !in c05)
        assertTrue("## 结构" !in notes["C07"]!!)
    }

    @Test
    fun bookRetainsDeepCourseMovesAndSeedReconstructsAllCourses() {
        val b = BookBuilder(maxPly = 8, minGames = 5, seedMaxPly = 40)
        val p = Position.startpos()
        val line = uci("h2e2 h9g7 h0g2 i9h9 i0h0 b9c7 c3c4 c6c5 b0c2 a9b9")
        for (m in line) {
            b.addCourse(p, m, "课程深谱")
            p.makeMove(m)
        }
        val (nodes, edges) = b.build()
        assertEquals(line.size + 1, nodes.size)
        assertEquals(line.size, edges.size)
        assertTrue(edges.all { it.acc.fromCourse && it.acc.games == 0 })

        // 验证仓库中黄丹青 47 讲 655 条视频逐帧核验变化全部自初始局面合法还原
        val contentDir = File(com.yijie.xiangqi.engine.HostEngine.repoRoot(), "content")
        val seed = SeedContent(contentDir, Stats())
        val lines = seed.lines()
        assertEquals(655, seed.courseVars.size)
        assertEquals(47, seed.courseVars.map { it.lessonId }.distinct().size)
        assertTrue(seed.courseVars.all { it.verification == "video" })
        assertTrue(seed.courseVars.all { lines[it.seedIndex].startFen == Position.START_FEN })
        assertTrue(seed.courseVars.maxOf { lines[it.seedIndex].moves.size } >= 42)
        assertTrue(seed.coursePositions.size > 10000)
    }
}
