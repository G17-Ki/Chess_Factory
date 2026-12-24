package com.yijie.xiangqi.data.download

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class PackDownloaderTest {
    private lateinit var server: MockWebServer
    private lateinit var dir: File
    private var nnueOk = true

    private val pgn = "[Event \"测试\"]\n[Red \"甲\"]\n[Black \"乙\"]\n\n1. 炮二平五 马8进7 2. 马二进三 车9平8 *\n"
    private val nnue = ByteArray(300_000) { (it * 31 % 251).toByte() }

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        dir = Files.createTempDirectory("packs").toFile()
    }

    @After fun tearDown() { server.shutdown(); dir.deleteRecursively() }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun downloader() = PackDownloader(
        OkHttpClient(), dir,
        nnueValidator = { f -> if (nnueOk && f.length() == nnue.size.toLong()) Result.success("Pikafish ok") else Result.failure(IllegalStateException("bad net")) },
        now = { 42L },
    )

    private fun leftovers() = dir.listFiles().orEmpty().filter { it.name.endsWith(".part") }

    @Test fun nnueDownloadVerifiedAndRegistered() = runBlocking<Unit> {
        server.enqueue(MockResponse().setBody(Buffer().write(nnue)))
        val d = downloader()
        val events = d.download(PackSpec("net1", PackType.NNUE, server.url("/nets/pikafish.nnue").toString(), sha(nnue).uppercase())).toList()
        val last = events.last()
        assertTrue("$events", last is DownloadProgress.Installed)
        assertTrue(events.any { it is DownloadProgress.Verifying })
        assertTrue(events.any { it is DownloadProgress.TrialLoading })
        val progress = events.filterIsInstance<DownloadProgress.Downloading>()
        assertEquals(nnue.size.toLong(), progress.last().bytes)
        assertTrue(progress.zipWithNext().all { (a, b) -> a.bytes <= b.bytes })

        val p = (last as DownloadProgress.Installed).pack
        assertEquals(File(dir, "net1.nnue").absolutePath, p.path)
        assertTrue(File(p.path).readBytes().contentEquals(nnue))
        assertEquals("Pikafish ok", p.info)
        assertEquals(42L, p.installedAt)
        assertEquals(listOf(p), d.installed())
        assertEquals(listOf(p), downloader().installed(PackType.NNUE)) // 注册表持久化
        assertTrue(leftovers().isEmpty())

        assertTrue(d.remove("net1"))
        assertFalse(File(p.path).exists())
        assertTrue(d.installed().isEmpty())
        assertFalse(d.remove("net1"))
    }

    @Test fun shaMismatchKeepsOldVersion() = runBlocking<Unit> {
        val d = downloader()
        server.enqueue(MockResponse().setBody(pgn))
        val ok = d.download(PackSpec("games", PackType.GAMES, server.url("/g.pgn").toString(), sha(pgn.toByteArray()))).toList().last()
        assertTrue("$ok", ok is DownloadProgress.Installed)
        val installed = (ok as DownloadProgress.Installed).pack
        assertTrue(installed.info.contains("1"))

        server.enqueue(MockResponse().setBody("tampered"))
        val bad = d.download(PackSpec("games", PackType.GAMES, server.url("/g.pgn").toString(), sha(pgn.toByteArray()))).toList().last()
        assertTrue(bad is DownloadProgress.Failed)
        assertTrue((bad as DownloadProgress.Failed).reason.contains("SHA-256"))
        assertEquals(pgn, File(installed.path).readText())
        assertEquals(listOf(installed), d.installed())
        assertTrue(leftovers().isEmpty())
    }

    @Test fun trialLoadFailureIsRejected() = runBlocking<Unit> {
        nnueOk = false
        server.enqueue(MockResponse().setBody(Buffer().write(nnue)))
        val r = downloader().download(PackSpec("net", PackType.NNUE, server.url("/n.nnue").toString(), sha(nnue))).toList().last()
        assertTrue(r is DownloadProgress.Failed)
        assertTrue((r as DownloadProgress.Failed).reason.contains("bad net"))
        assertTrue(downloader().installed().isEmpty())
        assertTrue(dir.listFiles().orEmpty().none { it.name.startsWith("net") })

        // 棋谱包内容无法解析
        val junk = "这不是棋谱".toByteArray()
        server.enqueue(MockResponse().setBody(Buffer().write(junk)))
        val g = downloader().download(PackSpec("g", PackType.GAMES, server.url("/x.pgn").toString(), sha(junk))).toList().last()
        assertTrue(g is DownloadProgress.Failed)
    }

    @Test fun httpAndNetworkErrors() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(404))
        val a = downloader().download(PackSpec("a", PackType.GAMES, server.url("/missing").toString(), "00")).toList().last()
        assertTrue(a is DownloadProgress.Failed && a.reason.contains("404"))
        val b = downloader().download(PackSpec("b", PackType.GAMES, "not a url", "00")).toList().last()
        assertTrue(b is DownloadProgress.Failed)
        val port = server.port
        server.shutdown()
        val c = downloader().download(PackSpec("c", PackType.GAMES, "http://127.0.0.1:$port/x", "00")).toList().last()
        assertTrue(c is DownloadProgress.Failed)
        // 大小不符
        server = MockWebServer().apply { start() }
        server.enqueue(MockResponse().setBody(pgn))
        val d = downloader().download(PackSpec("d", PackType.GAMES, server.url("/g.pgn").toString(), sha(pgn.toByteArray()), sizeBytes = 5)).toList().last()
        assertTrue(d is DownloadProgress.Failed)
        assertTrue(leftovers().isEmpty())
    }
}
