package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import com.yijie.xiangqi.training.Rank
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 针对正式知识库（src/main/assets/xiangqi_knowledge.db）的查询层冒烟测试。
 * 资产不存在时（例如分支尚未合入正式库）自动跳过；也可用环境变量 YIJIE_KNOWLEDGE_DB 指定路径。
 */
class RealKnowledgeDbTest {
    private var kb: KnowledgeBase? = null

    private fun locate(): File? = listOfNotNull(
        System.getenv("YIJIE_KNOWLEDGE_DB")?.let(::File),
        File("src/main/assets/xiangqi_knowledge.db"),
        File("core-data/src/main/assets/xiangqi_knowledge.db"),
    ).firstOrNull { it.isFile && it.length() > 0 }

    @Before fun open() {
        val f = locate()
        assumeTrue("正式知识库不存在，跳过", f != null)
        // 只读打开，不改动资产
        kb = KnowledgeBase(JdbcSqlDb.openReadOnly(f!!))
    }

    @After fun close() { kb?.close() }

    @Test fun metaAndCounts() {
        val kb = kb!!
        assertEquals(KnowledgeBase.SUPPORTED_SCHEMA, kb.meta.schemaVersion)
        assertNotNull(kb.meta.builtAt)
        assertFalse(kb.meta.isQuickBuild)
        val s = kb.stats()
        assertTrue(s.positions > 1000 && s.edges > 1000)
        assertTrue(s.traps > 0 && s.puzzles > 0 && s.endgames > 0 && s.games > 0 && s.lines > 0)
        assertTrue(kb.systems().isNotEmpty())
        assertEquals(s.puzzles, kb.puzzleCount())
        assertEquals(s.endgames, kb.endgameCount())
    }

    @Test fun openingGraphAtStart() {
        val kb = kb!!
        val start = Position.startpos()
        val edges = kb.edges(start.canonicalKey)
        assertTrue(edges.size >= 5)
        val lookup = kb.graph.lookup(start)!!
        for (r in Rank.entries) {
            val freq = kb.graph.rankFrequencies(lookup, r)
            if (freq.isEmpty()) continue
            assertEquals(1.0, freq.values.sum(), 1e-6)
            for (m in freq.keys) assertTrue(start.isLegal(m))
        }
    }

    @Test fun presetsExistForEveryRankAndSide() {
        val kb = kb!!
        for (r in listOf(Rank.L5, Rank.L6, Rank.L7, Rank.L8, Rank.L9)) for (side in Side.entries) {
            val lines = kb.presetLines(r, side)
            assertTrue("preset $r $side", lines.isNotEmpty())
            assertTrue(lines.all { it.userSide == side })
        }
    }

    @Test fun allContentLegalUnderRules() {
        val kb = kb!!
        for (l in kb.lines(limit = 100_000)) assertEquals(l.moves.size + 1, l.positions().size)
        for (t in kb.traps(limit = 100_000)) {
            val p = Fen.parse(t.setupFen, strict = false)
            assertTrue("trap ${t.id}", p.isLegal(t.bait))
            assertTrue("trap ${t.id}", Fen.parse(t.baitFen, strict = false).isLegal(t.refutation))
        }
        var offset = 0
        while (true) {
            val page = kb.puzzles(limit = 500, offset = offset)
            if (page.isEmpty()) break
            for (pz in page) {
                val pos = Fen.parse(pz.fen, strict = false)
                for (m in pz.solution) { assertTrue("puzzle ${pz.id}", pos.isLegal(m)); pos.makeMove(m) }
            }
            offset += page.size
        }
        assertEquals(kb.puzzleCount(), offset)
        for (e in kb.endgames()) {
            val pos = Fen.parse(e.fen, strict = false)
            for (m in e.pv) { assertTrue("endgame ${e.id}", pos.isLegal(m)); pos.makeMove(m) }
        }
        assertTrue(kb.endgameCategories().isNotEmpty())
        val games = kb.games(limit = 50)
        assertEquals(50, games.size)
        for (g in games) {
            val full = kb.game(g.id)!!
            val pos = Fen.parse(full.startFen, strict = false)
            for (m in full.moves) { assertTrue("game ${g.id}", pos.isLegal(m)); pos.makeMove(m) }
        }
    }

    @Test fun videoCourseLessons() {
        val kb = kb!!
        assertTrue(kb.hasCourses)
        val lessons = kb.courseLessons()
        assertEquals(48, lessons.size)
        assertEquals(lessons.sortedBy { it.seq }.map { it.id }, lessons.map { it.id })
        assertTrue(lessons.all { it.notes.isNotBlank() && it.chapter.isNotBlank() })
        assertEquals(setOf("22", "22.2", "22.3"), lessons.filter { it.videoKey.startsWith("22") }.map { it.videoKey }.toSet())
        val c05 = kb.courseLesson("C05")!!
        val vars = kb.courseVariations("C05")
        assertEquals(c05.variationCount, vars.size)
        assertTrue(vars.isNotEmpty() && vars.all { it.startSec != null && it.line.moves.isNotEmpty() })
        for (v in vars) {
            val pos = Fen.parse(v.line.startFen, strict = false)
            for (m in v.line.moves) { assertTrue(v.id, pos.isLegal(m)); pos.makeMove(m) }
        }
        assertEquals(228, lessons.sumOf { it.variationCount })
        assertEquals(null, kb.courseLesson("C99"))
    }
}
