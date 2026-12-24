package com.yijie.xiangqi.data.download

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest

/** [PackDownloader.importLocal]：本地文件（SAF）导入的校验、试加载与登记。 */
class PackImportTest {
    private lateinit var dir: File
    private var nnueOk = true
    private val nnue = ByteArray(200_000) { (it * 17 % 253).toByte() }
    private val pgn = "[Event \"测试\"]\n\n1. 炮二平五 马8进7 2. 马二进三 车9平8 *\n"

    @Before fun setUp() { dir = Files.createTempDirectory("packs-import").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun downloader() = PackDownloader(
        OkHttpClient(), dir,
        nnueValidator = { f -> if (nnueOk && f.length() == nnue.size.toLong()) Result.success("Pikafish ok") else Result.failure(IllegalStateException("bad net")) },
        now = { 7L },
    )

    private fun temps() = File(dir, ".tmp").listFiles().orEmpty().toList()

    @Test fun importsNnueWithShaAndRegisters() = runBlocking<Unit> {
        val d = downloader()
        val events = d.importLocal("local-net", PackType.NNUE, "我的网络", "my.NNUE") { ByteArrayInputStream(nnue) }.toList()
        val last = events.last()
        assertTrue("$events", last is DownloadProgress.Installed)
        assertTrue(events.any { it is DownloadProgress.Verifying })
        assertTrue(events.any { it is DownloadProgress.TrialLoading })
        val p = (last as DownloadProgress.Installed).pack
        assertEquals(sha(nnue), p.sha256)
        assertEquals(nnue.size.toLong(), p.sizeBytes)
        assertEquals(File(dir, "local-net.nnue").absolutePath, p.path)
        assertEquals("Pikafish ok", p.info)
        assertEquals(7L, p.installedAt)
        assertEquals(listOf(p), downloader().installed(PackType.NNUE))
        assertTrue(temps().isEmpty())
    }

    @Test fun expectedShaMismatchAndTrialFailureRejected() = runBlocking<Unit> {
        val d = downloader()
        val bad = d.importLocal("n", PackType.NNUE, "n", "n.nnue", expectedSha256 = "00ff") { ByteArrayInputStream(nnue) }.toList().last()
        assertTrue(bad is DownloadProgress.Failed && bad.reason.contains("SHA-256"))
        nnueOk = false
        val trial = d.importLocal("n", PackType.NNUE, "n", "n.nnue", expectedSha256 = sha(nnue).uppercase()) { ByteArrayInputStream(nnue) }.toList().last()
        assertTrue(trial is DownloadProgress.Failed && trial.reason.contains("bad net"))
        assertTrue(d.installed().isEmpty())
        assertTrue(temps().isEmpty())
        assertTrue(dir.listFiles().orEmpty().none { it.isFile && it.name.startsWith("n.") })
    }

    @Test fun gamesPackAndIoErrors() = runBlocking<Unit> {
        val d = downloader()
        val ok = d.importLocal("g", PackType.GAMES, "棋谱", "games.pgn") { ByteArrayInputStream(pgn.toByteArray()) }.toList().last()
        assertTrue("$ok", ok is DownloadProgress.Installed)
        assertTrue((ok as DownloadProgress.Installed).pack.info.contains("1"))

        val empty = d.importLocal("e", PackType.GAMES, "e", "e.pgn") { ByteArrayInputStream(ByteArray(0)) }.toList().last()
        assertTrue(empty is DownloadProgress.Failed)
        val broken = d.importLocal("x", PackType.NNUE, "x", "x.nnue") {
            object : InputStream() { override fun read(): Int = throw IOException("boom") }
        }.toList().last()
        assertTrue(broken is DownloadProgress.Failed && broken.reason.contains("boom"))
        assertEquals(1, d.installed().size)
        assertTrue(temps().isEmpty())
    }
}
