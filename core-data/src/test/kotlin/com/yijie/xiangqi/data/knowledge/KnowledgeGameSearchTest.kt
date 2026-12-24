package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** 打谱台棋库的名局分页检索（findGames / countGames）。 */
class KnowledgeGameSearchTest {
    private lateinit var kb: KnowledgeBase

    @Before fun open() { kb = KnowledgeBase(JdbcSqlDb.openResourceCopy("knowledge_fixture.db")) }
    @After fun close() { kb.close() }

    @Test fun pagingWithoutQuery() {
        assertEquals(8, kb.countGames())
        val p1 = kb.findGames(limit = 5, offset = 0)
        val p2 = kb.findGames(limit = 5, offset = 5)
        assertEquals(5, p1.size)
        assertEquals(3, p2.size)
        assertTrue((p1.map { it.id } intersect p2.map { it.id }.toSet()).isEmpty())
        assertEquals(kb.games(limit = 100).map { it.id }, (p1 + p2).map { it.id })
    }

    @Test fun keywordsMatchPlayersEventAndOpening() {
        val yang = kb.findGames("杨官璘")
        assertTrue(yang.isNotEmpty())
        assertTrue(yang.all { "杨官璘" in it.red || "杨官璘" in it.black || "杨官璘" in it.title })
        assertEquals(yang.size, kb.countGames("杨官璘"))
        // 多关键词须同时命中
        val both = kb.findGames("杨官璘 赵震寰")
        assertTrue(both.isNotEmpty())
        assertTrue(both.all { ("杨官璘" in it.title) && ("赵震寰" in it.title) })
        assertTrue(both.size < yang.size)
        // 按开局体系名检索
        assertEquals(8, kb.countGames("中炮"))
        assertEquals(0, kb.countGames("飞相局"))
        // 赛事
        assertEquals(8, kb.countGames("1956"))
        // 通配符被转义
        assertEquals(0, kb.countGames("100%_"))
    }

    @Test fun systemFilter() {
        assertEquals(8, kb.countGames(systemId = "zhongpao"))
        assertEquals(0, kb.countGames(systemId = "feixiang"))
        assertEquals(0, kb.findGames("杨官璘", systemId = "feixiang").size)
        assertEquals(kb.countGames("杨官璘"), kb.countGames("杨官璘", systemId = "zhongpao"))
    }

    @Test fun realDatabaseCounts() {
        val f = listOf(File("src/main/assets/xiangqi_knowledge.db"), File("core-data/src/main/assets/xiangqi_knowledge.db"))
            .firstOrNull { it.isFile && it.length() > 0 }
        assumeTrue("正式知识库不存在，跳过", f != null)
        KnowledgeBase(JdbcSqlDb.openReadOnly(f!!)).use { real ->
            val total = real.countGames()
            assertEquals(real.stats().games, total)
            val bySystem = real.systems().sumOf { real.countGames(systemId = it.id) }
            assertTrue(bySystem in 1..total)
            val hu = real.findGames("胡荣华", limit = 20)
            assertTrue(hu.isNotEmpty())
            assertTrue(hu.all { g -> listOf(g.title, g.event, g.red, g.black, g.source).any { "胡荣华" in it } })
            val xr = real.countGames("仙人指路")
            assertTrue(xr >= real.countGames(systemId = "xianren"))
        }
    }
}
