package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.engine.HostEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.sql.DriverManager

/** 校验随 APK 打包的知识库资产：终检门 0 非法着，且各表达到交付规模。 */
class ShippedKnowledgeDbTest {
    private val db = File(HostEngine.repoRoot(), "core-data/src/main/assets/xiangqi_knowledge.db")

    @Test
    fun shippedDbPassesLegalityGate() {
        assumeTrue("知识库尚未构建", db.exists())
        val r = KnowledgeGate.verify(db)
        assertEquals("非法样例：${r.samples}", 0, r.totalIllegal)
        assertTrue(r.totalChecked > 100_000)
    }

    @Test
    fun shippedDbHasDeliveryScale() {
        assumeTrue("知识库尚未构建", db.exists())
        DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}").use { c ->
            fun count(t: String) = c.createStatement().use { st -> st.executeQuery("SELECT COUNT(*) FROM $t").use { it.next(); it.getInt(1) } }
            fun meta(k: String) = c.prepareStatement("SELECT value FROM meta WHERE key=?").use { ps -> ps.setString(1, k); ps.executeQuery().use { if (it.next()) it.getString(1) else null } }
            assertEquals(KnowledgeSchema.VERSION.toString(), meta("schema_version"))
            assertEquals("false", meta("quick"))
            assertTrue(count("positions") > 10_000)
            assertTrue(count("edges") >= count("positions") - 1)
            assertTrue(count("systems") >= 7)
            assertTrue(count("traps") >= 20)
            assertTrue(count("puzzles") >= 500)
            assertTrue(count("endgames") >= 100)
            assertTrue(count("games") >= 1000)
            assertTrue(count("lines") >= 500)
        }
    }
}
