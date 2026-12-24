package com.yijie.xiangqi.data.cloud

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ChessDbClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: ChessDbClient

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        client = ChessDbClient(OkHttpClient(), server.url("/chessdb.php").toString(), cacheSize = 16, timeoutMs = 1_000)
    }

    @After fun tearDown() { server.shutdown() }

    private val start = Position.START_FEN

    @Test fun parsesQueryAllAndValidatesMoves() = runBlocking<Unit> {
        server.enqueue(
            MockResponse().setBody(
                "move:h2e2,score:2,rank:2,note:! (12-34),winrate:50.27|" +
                    "move:a0a5,score:999,rank:2,note:bogus,winrate:99|" +   // 非法着：丢弃
                    "move:b2e2,score:1,rank:2,note:! (10-30),winrate:50.13|" +
                    "move:g3g4,score:-5,rank:1,note:*,winrate:49.6\n",
            ),
        )
        val r = client.queryAll(start)
        assertTrue(r is CloudResult.Ok)
        val q = r.getOrNull()!!
        assertEquals(CloudStatus.OK, q.status)
        assertEquals(listOf("h2e2", "b2e2", "g3g4"), q.moves.map { it.move.uci })
        assertEquals("炮二平五", q.best!!.chinese)
        assertEquals(2, q.best!!.score)
        assertEquals(50.27, q.best!!.winrate!!, 1e-9)
        assertEquals("! (12-34)", q.best!!.note)
        assertEquals(1, q.moves[2].rank)

        val req = server.takeRequest()
        assertEquals("queryall", req.requestUrl!!.queryParameter("action"))
        assertEquals(start, req.requestUrl!!.queryParameter("board"))

        // 第二次命中缓存，不再请求
        assertTrue(client.queryAll(start) is CloudResult.Ok)
        assertEquals(1, server.requestCount)
    }

    @Test fun statusWords() = runBlocking<Unit> {
        server.enqueue(MockResponse().setBody("unknown"))
        assertEquals(CloudStatus.UNKNOWN, client.queryAll(start).getOrNull()!!.status)
        val mated = "4k4/4R4/4R4/9/9/9/9/9/9/4K4 b - - 0 1"
        server.enqueue(MockResponse().setBody("checkmate"))
        assertEquals(CloudStatus.CHECKMATE, client.queryAll(mated).getOrNull()!!.status)
        assertEquals(CloudStatus.INVALID, ChessDbClient.parseQueryAll(Position.startpos(), "invalid board").status)
        assertEquals(CloudStatus.UNKNOWN, ChessDbClient.parseQueryAll(Position.startpos(), "move:zz99").status)
    }

    @Test fun httpErrorAndTimeoutAreUnavailable() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(500))
        val a = client.queryAll(start)
        assertTrue(a is CloudResult.Unavailable)
        assertNull(a.getOrNull())

        server.enqueue(MockResponse().setBody("move:h2e2,score:1").setHeadersDelay(3, TimeUnit.SECONDS))
        val t0 = System.nanoTime()
        val b = client.queryAll("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR b - - 1 1")
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(b is CloudResult.Unavailable)
        assertTrue("超时应在约 1 秒内返回，实际 $ms ms", ms < 2_500)

        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertTrue(client.queryPv(start) is CloudResult.Unavailable)

        assertTrue(client.queryAll("garbage fen") is CloudResult.Unavailable)
        val bad = ChessDbClient(OkHttpClient(), "not a url")
        assertTrue(bad.queryAll(start) is CloudResult.Unavailable)
    }

    @Test fun parsesQueryPvTruncatingAtIllegal() = runBlocking<Unit> {
        server.enqueue(MockResponse().setBody("score:23,depth:31,pv:h2e2|h9g7|h0g2|i9h9|a0a9|b0c2"))
        val pv = client.queryPv(start).getOrNull()!!
        assertEquals(CloudStatus.OK, pv.status)
        assertEquals(23, pv.score)
        assertEquals(31, pv.depth)
        assertEquals(listOf("h2e2", "h9g7", "h0g2", "i9h9"), pv.pv.map(Move::uci))
        assertEquals(listOf("炮二平五", "马8进7", "马二进三", "车9平8"), pv.chinese)
        assertEquals("querypv", server.takeRequest().requestUrl!!.queryParameter("action"))
    }
}
