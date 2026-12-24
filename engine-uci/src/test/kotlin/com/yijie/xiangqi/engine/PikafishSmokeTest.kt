package com.yijie.xiangqi.engine

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/** 宿主机真实 Pikafish 集成测试（零 mock）：uci → isready → position startpos → go depth 12。 */
class PikafishSmokeTest {
    private fun sha256(f: java.io.File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    @Test fun nnueMatchesPinnedRelease() {
        assertEquals(NNUE_SHA256, sha256(HostEngine.nnue()))
    }

    @Test fun uciSmokeDepth12() = runBlocking {
        assertTrue("host engine missing: run tools/engine/build_host.sh", HostEngine.binary().canExecute())
        HostEngine.create().use { eng ->
            val id = eng.start(HostEngine.defaultOptions())
            assertTrue(id.name, id.name.startsWith("Pikafish"))
            assertTrue("UCI_ShowWDL" in id.options)
            val r = withTimeout(60_000) { eng.search(Position.START_FEN, emptyList(), SearchLimit.depth(12)) }
            val bm = requireNotNull(r.bestMove)
            val pos = Position.startpos()
            assertTrue("illegal bestmove $bm", pos.isLegal(Move.parse(bm)!!))
            val best = r.best!!
            assertTrue(best.depth >= 12)
            val wdl = requireNotNull(best.wdl)
            assertEquals(1000, wdl.total)
            assertTrue(kotlin.math.abs(best.score.cp!!) < 120)
        }
    }

    @Test fun multiPvAndStopAndMate() = runBlocking {
        HostEngine.create().use { eng ->
            eng.start(HostEngine.defaultOptions(threads = 2))
            val r = eng.search(Position.START_FEN, listOf("h2e2"), SearchLimit.depth(10), multiPv = 3)
            assertEquals(3, r.lines.size)
            val pos = Fen.parse(Position.START_FEN).also { it.makeMove(Move.parse("h2e2")!!) }
            r.lines.forEach { assertTrue(pos.isLegal(Move.parse(it.move!!)!!)) }
            assertTrue(r.lines[0].score.toCp() >= r.lines[2].score.toCp())
            // 无限分析 + 取消即停止
            val snaps = withTimeout(20_000) { eng.analyze(Position.START_FEN, multiPv = 2).take(3).toList() }
            assertTrue(snaps.isNotEmpty())
            // 一步杀：b8 车封线 + 对脸笑，黑将已无路可走（象棋困毙即负），任何安全等着都是 mate 1
            val mate = eng.search("3k5/1R7/9/9/9/9/9/9/9/R3K4 w - - 0 1", emptyList(), SearchLimit.depth(10))
            assertTrue(Fen.parse("3k5/1R7/9/9/9/9/9/9/9/R3K4 w - - 0 1").isLegal(Move.parse(mate.bestMove!!)!!))
            assertTrue(mate.best!!.score.isMate)
            assertEquals(1, mate.best!!.score.mate)
            // 被将死局面：无着法
            val none = eng.search("R3k4/R8/9/9/9/9/9/9/9/3K5 b - - 0 1", emptyList(), SearchLimit.depth(4))
            assertEquals(null, none.bestMove)
        }
    }

    companion object {
        const val NNUE_SHA256 = "7d13d73569a9b571ba0eb20cf1596247bc2a42738967e61afef6482b231e900e"
    }
}
