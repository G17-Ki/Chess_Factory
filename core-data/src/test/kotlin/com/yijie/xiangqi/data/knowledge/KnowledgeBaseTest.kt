package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import com.yijie.xiangqi.pipeline.KnowledgeSchema
import com.yijie.xiangqi.training.Rank
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import kotlin.random.Random

class KnowledgeBaseTest {
    private lateinit var kb: KnowledgeBase

    @Before fun open() { kb = KnowledgeBase(JdbcSqlDb.openResourceCopy("knowledge_fixture.db")) }
    @After fun close() { kb.close() }

    @Test fun metaAndStats() {
        assertEquals(1, kb.meta.schemaVersion)
        assertNotNull(kb.meta.builtAt)
        assertTrue(kb.meta.isQuickBuild)
        val s = kb.stats()
        assertEquals(11, s.traps)
        assertEquals(15, s.puzzles)
        assertEquals(10, s.endgames)
        assertEquals(8, s.games)
        assertTrue(s.positions > 0 && s.edges > 0 && s.lines > 0)
    }

    @Test fun fixtureMatchesPipelineSchema() {
        // 用数据管线的 DDL 建一个空库：读取端的必需列必须全部存在（DDL 是唯一来源）
        val f = Files.createTempFile("schema", ".db").toFile().apply { deleteOnExit() }
        JdbcSqlDb.exec(f, *KnowledgeSchema.DDL.toTypedArray(), "INSERT INTO meta VALUES('schema_version','${KnowledgeSchema.VERSION}')")
        JdbcSqlDb.open(f).use { KnowledgeBase.validate(it) }
        assertEquals(KnowledgeSchema.VERSION, KnowledgeBase.SUPPORTED_SCHEMA)
    }

    @Test fun schemaMismatchIsRejected() {
        val f = Files.createTempFile("schema", ".db").toFile().apply { deleteOnExit() }
        JdbcSqlDb.exec(f, *KnowledgeSchema.DDL.toTypedArray(), "INSERT INTO meta VALUES('schema_version','99')")
        assertThrows(KnowledgeSchemaException::class.java) { JdbcSqlDb.open(f).use { KnowledgeBase(it) } }
        val g = Files.createTempFile("schema", ".db").toFile().apply { deleteOnExit() }
        JdbcSqlDb.exec(g, "CREATE TABLE meta(key TEXT, value TEXT)", "INSERT INTO meta VALUES('schema_version','1')")
        assertThrows(KnowledgeSchemaException::class.java) { JdbcSqlDb.open(g).use { KnowledgeBase(it) } }
    }

    @Test fun systemsAndLines() {
        val systems = kb.systems()
        assertEquals(8, systems.size)
        assertEquals("zhongpao", systems.first().id)
        assertEquals("中炮开局体系", kb.system("zhongpao")!!.name)
        assertNull(kb.system("nope"))

        assertEquals(8, kb.skeletons().size)
        val preset = kb.presetLines(Rank.L5, Side.RED)
        assertEquals(1, preset.size)
        assertEquals(LinePreset(Rank.L5, Side.RED), preset[0].preset)
        assertEquals(Side.RED, preset[0].userSide)
        assertEquals(2, kb.presetLines(Rank.L5, Side.BLACK).size)
        assertEquals(27, kb.lines(kind = LineKinds.PRESET).size)

        // 所有线的着法都应在规则内核下合法，且中文记谱长度一致
        for (l in kb.lines()) {
            val ps = l.positions()
            assertEquals(l.moves.size + 1, ps.size)
            assertEquals(l.moves.size, l.comments.size)
            if (l.chinese.isNotEmpty()) assertEquals(l.moves.size, l.chinese.size)
        }
        val course = kb.lines(kind = LineKinds.COURSE).first()
        assertEquals(course, kb.line(course.id))
    }

    @Test fun trapsFilters() {
        val all = kb.traps()
        assertEquals(11, all.size)
        assertTrue(all.zipWithNext().all { (a, b) -> a.cpDrop >= b.cpDrop })
        assertEquals(8, kb.traps(trapper = Side.RED).size)
        assertTrue(kb.traps(trapper = Side.BLACK).all { it.trapper == Side.BLACK })
        val strong = kb.traps(minStars = 4)
        assertTrue(strong.all { it.stars >= 4 })
        assertTrue(strong.size < all.size)
        for (t in all) {
            val p = Fen.parse(t.setupFen, strict = false)
            assertTrue("bait legal ${t.id}", p.isLegal(t.bait))
            assertEquals(t.trapper.opponent, p.sideToMove)
            val after = Fen.parse(t.baitFen, strict = false)
            assertTrue("refutation legal ${t.id}", after.isLegal(t.refutation))
            t.safeMove?.let { assertTrue(p.isLegal(it)) }
            assertEquals(5, t.frequencies.size)
        }
        assertEquals(all.first(), kb.trap(all.first().id))
        assertEquals(11, kb.traps(rank = Rank.L7).size)
    }

    @Test fun starsMapping() {
        for (s in 1..5) assertTrue(Trap.starsFor(Trap.minCpDropForStars(s)) >= s)
        assertEquals(1, Trap.starsFor(0))
    }

    @Test fun puzzles() {
        assertEquals(6, kb.puzzles(PuzzleKinds.MATE).size)
        assertEquals(3, kb.puzzleCount(PuzzleKinds.PUNISH))
        val range = kb.puzzles(minRating = 1200, maxRating = 1300)
        assertTrue(range.all { it.rating in 1200..1300 })
        assertTrue(kb.puzzles().zipWithNext().all { (a, b) -> a.rating <= b.rating })
        for (p in kb.puzzles()) {
            val pos = Fen.parse(p.fen, strict = false)
            for (m in p.solution) { assertTrue(pos.isLegal(m)); pos.makeMove(m) }
            assertEquals(Fen.parse(p.fen, strict = false).sideToMove, p.solverSide)
        }
        val r = kb.randomPuzzle(PuzzleKinds.TACTIC, random = Random(7))!!
        assertEquals(PuzzleKinds.TACTIC, r.kind)
        val ids = kb.puzzles(PuzzleKinds.TACTIC).map { it.id }.toSet()
        assertNull(kb.randomPuzzle(PuzzleKinds.TACTIC, exclude = ids))
        val first = kb.puzzles().first()
        val next = kb.nextPuzzle(rating = first.rating, afterId = first.id)!!
        assertEquals(kb.puzzles()[1].id, next.id)
        assertNull(kb.randomPuzzle(minRating = 5000))
    }

    @Test fun endgames() {
        assertEquals(10, kb.endgameCount())
        val cats = kb.endgameCategories()
        assertEquals(8, cats.size)
        assertEquals(3, kb.endgames(category = "车对马双士").size)
        assertTrue(kb.endgames(difficulty = 4).all { it.difficulty == 4 })
        assertEquals(10, kb.endgames(goal = "win").size)
        val e = kb.endgames().first()
        assertTrue(e.isWinGoal)
        assertEquals(e, kb.endgame(e.id))
        val pos = Fen.parse(e.fen, strict = false)
        for (m in e.pv) { assertTrue(pos.isLegal(m)); pos.makeMove(m) }
    }

    @Test fun games() {
        val list = kb.games()
        assertEquals(8, list.size)
        assertEquals(8, kb.games(systemId = "zhongpao").size)
        assertEquals(1, kb.searchGames("杨官璘").size.coerceAtMost(1))
        assertTrue(kb.searchGames("杨官璘").all { "杨官璘" in it.red || "杨官璘" in it.black || "杨官璘" in it.title })
        assertTrue(kb.searchGames("100%_不存在").isEmpty())
        val g = kb.game(list.first().id)!!
        assertEquals(g.summary.plies, g.moves.size)
        val pos = Fen.parse(g.startFen, strict = false)
        for (m in g.moves) { assertTrue(pos.isLegal(m)); pos.makeMove(m) }
    }

    @Test fun openingSourceWithCache() {
        val start = Position.startpos()
        val row = kb.position(start.canonicalKey)
        assertNotNull(row)
        val edges = kb.edges(start.canonicalKey)
        assertEquals(9, edges.size)
        assertEquals(edges.size, kb.edgesDetailed(start.canonicalKey).size)
        val missesBefore = kb.cacheMisses
        kb.position(start.canonicalKey); kb.edges(start.canonicalKey)
        assertEquals(missesBefore, kb.cacheMisses)
        assertTrue(kb.cacheHits >= 2)
        assertNull(kb.position(12345L))
        val before = kb.cacheMisses
        assertNull(kb.position(12345L))
        assertEquals(before, kb.cacheMisses)

        val lookup = kb.graph.lookup(start)
        assertNotNull(lookup)
        val freq = kb.graph.rankFrequencies(lookup!!, Rank.L5)
        assertFalse(freq.isEmpty())
        assertEquals(1.0, freq.values.sum(), 1e-6)
        for (m in freq.keys) assertTrue(start.isLegal(m))
    }

    @Test fun commentsParsing() {
        assertEquals(listOf("a", null, null), KnowledgeBase.parseComments("[\"a\", null]", 3))
        assertEquals(listOf(null, null), KnowledgeBase.parseComments("not json", 2))
        assertEquals(listOf<String?>(null), KnowledgeBase.parseComments(null, 1))
    }
}
