package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

class KnowledgeFileInstallerTest {
    private lateinit var dir: File
    private lateinit var assetV1: ByteArray
    private lateinit var assetV2: ByteArray

    private fun makeDb(builtAt: String, pad: Int): ByteArray {
        val f = Files.createTempFile("asset", ".db").toFile()
        JdbcSqlDb.exec(
            f, "CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT)",
            "INSERT INTO meta VALUES('built_at','$builtAt')",
            "CREATE TABLE pad(x BLOB)", "INSERT INTO pad VALUES(zeroblob($pad))",
        )
        return f.readBytes().also { f.delete() }
    }

    @Before fun setUp() {
        dir = Files.createTempDirectory("kb").toFile()
        assetV1 = makeDb("2026-01-01T00:00:00Z", 1000)
        assetV2 = makeDb("2026-02-01T00:00:00Z", 50_000)
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private var opens = 0

    private fun installer(asset: ByteArray, stamp: Long, truncate: Boolean = false) = KnowledgeFileInstaller(
        dir = dir,
        assetSize = { asset.size.toLong() },
        openAsset = { opens++; ByteArrayInputStream(if (truncate) asset.copyOf(asset.size / 2) else asset) },
        stamp = stamp,
        readBuiltAt = KnowledgeFileInstaller.builtAtReader(JdbcSqlDb::open),
    )

    @Test fun copyThenUpToDateThenReplace() {
        val i1 = installer(assetV1, stamp = 1)
        assertEquals(KnowledgeFileInstaller.Outcome.COPIED, i1.ensureInstalled())
        assertTrue(i1.target.readBytes().contentEquals(assetV1))
        assertEquals(KnowledgeFileInstaller.Outcome.UP_TO_DATE, i1.ensureInstalled())
        assertEquals(1, opens) // 未变化时不再读取资产

        // App 更新但资产相同 → 校验后保留
        assertEquals(KnowledgeFileInstaller.Outcome.VERIFIED_SAME, installer(assetV1, stamp = 2).ensureInstalled())
        assertEquals(KnowledgeFileInstaller.Outcome.UP_TO_DATE, installer(assetV1, stamp = 2).ensureInstalled())

        // 新资产 → 替换并清理旧旁路文件
        File(dir, "${KnowledgeFileInstaller.ASSET_NAME}-journal").writeText("stale")
        File(dir, "${KnowledgeFileInstaller.ASSET_NAME}-wal").writeText("stale")
        val i2 = installer(assetV2, stamp = 3)
        assertEquals(KnowledgeFileInstaller.Outcome.REPLACED, i2.ensureInstalled())
        assertTrue(i2.target.readBytes().contentEquals(assetV2))
        assertFalse(File(dir, "${KnowledgeFileInstaller.ASSET_NAME}-journal").exists())
        assertFalse(File(dir, "${KnowledgeFileInstaller.ASSET_NAME}-wal").exists())
        assertEquals("2026-02-01T00:00:00Z", KnowledgeFileInstaller.builtAtReader(JdbcSqlDb::open)(i2.target))
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test fun damagedTargetIsRepaired() {
        val i = installer(assetV1, stamp = 1)
        i.ensureInstalled()
        i.target.writeBytes(ByteArray(10)) // 文件被截断 / 损坏
        assertEquals(KnowledgeFileInstaller.Outcome.REPLACED, i.ensureInstalled())
        assertTrue(i.target.readBytes().contentEquals(assetV1))
    }

    @Test fun truncatedCopyFailsWithoutTouchingInstalledFile() {
        installer(assetV1, stamp = 1).ensureInstalled()
        assertThrows(IOException::class.java) { installer(assetV2, stamp = 2, truncate = true).ensureInstalled() }
        val i = installer(assetV1, stamp = 1)
        assertTrue(i.target.readBytes().contentEquals(assetV1))
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test fun unreadableAssetIsRejected() {
        val garbage = ByteArray(4096) { 7 }
        assertThrows(IOException::class.java) { installer(garbage, stamp = 1).ensureInstalled() }
        assertFalse(File(dir, KnowledgeFileInstaller.ASSET_NAME).exists())
    }

    @Test fun markerCodec() {
        val m = KnowledgeFileInstaller.Marker(123, "2026-01-01", 9)
        assertEquals(m, KnowledgeFileInstaller.Marker.decode(m.encode()))
        assertEquals(null, KnowledgeFileInstaller.Marker.decode("garbage"))
        assertEquals(null, KnowledgeFileInstaller.Marker.decode("x|y|z"))
    }
}
