package com.yijie.xiangqi.data.coach

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.settings.ByokConfig
import com.yijie.xiangqi.data.testutil.FakeSearcher
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.explain.CoachTone
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ByokCoachTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun analysis(): SearchResult = SearchResult(
        fen = Position.START_FEN, bestMove = "h2e2", ponder = "h9g7",
        lines = listOf(
            PvInfo(multipv = 1, depth = 20, score = Score(cp = 30), pv = listOf("h2e2", "h9g7", "h0g2")),
            PvInfo(multipv = 2, depth = 20, score = Score(cp = 20), pv = listOf("c3c4", "g6g5")),
            PvInfo(multipv = 3, depth = 20, score = Score(cp = 10), pv = listOf("b0c2", "zz", "b9c7")),
        ),
        sideToMove = Side.RED,
    )

    private fun request() = CoachRequest(fen = Position.START_FEN, move = Move.parse("h2e2"), analysis = analysis())

    private fun coach(cfg: ByokConfig) = ByokCoach(OkHttpClient(), config = { cfg }, connectTimeoutMs = 1_000, readTimeoutMs = 1_000)

    @Test fun endpointNormalisation() {
        assertEquals("https://api.x.com/v1/chat/completions", ByokCoach.endpoint("https://api.x.com"))
        assertEquals("https://api.x.com/v1/chat/completions", ByokCoach.endpoint("https://api.x.com/"))
        assertEquals("https://api.x.com/v1/chat/completions", ByokCoach.endpoint("https://api.x.com/v1"))
        assertEquals("https://api.x.com/v1/chat/completions", ByokCoach.endpoint(" https://api.x.com/v1/ "))
        assertEquals("https://h/openai/v1/chat/completions", ByokCoach.endpoint("https://h/openai/v1/chat/completions"))
    }

    @Test fun remoteSuccess() = runBlocking<Unit> {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json")
                .setBody("""{"id":"x","choices":[{"index":0,"message":{"role":"assistant","content":"  中炮控制中路。 "},"finish_reason":"stop"}],"usage":{}}"""),
        )
        val base = server.url("/v1").toString()
        val reply = coach(ByokConfig(base, "qwen-max", "sk-abc")).explain(request())
        assertEquals(CoachSource.REMOTE, reply.source)
        assertEquals("中炮控制中路。", reply.text)
        assertNotNull(reply.local)

        val req = server.takeRequest()
        assertEquals("/v1/chat/completions", req.path)
        assertEquals("POST", req.method)
        assertEquals("Bearer sk-abc", req.getHeader("Authorization"))
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("qwen-max", body["model"]!!.jsonPrimitive.content)
        val msgs = body["messages"]!!.jsonArray
        assertEquals("system", msgs[0].jsonObject["role"]!!.jsonPrimitive.content)
        val user = msgs[1].jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(user.contains(Position.START_FEN))
        assertTrue(user.contains("炮二平五"))
        assertTrue(user.contains("马8进7"))          // 多 PV 主变转为中文
        assertTrue(user.contains("本地战术分析"))
        assertTrue(user.contains("兵七进一"))
    }

    @Test fun baseUrlWithoutV1() = runBlocking<Unit> {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"ok"}}]}"""))
        val reply = coach(ByokConfig(server.url("/").toString(), "m", "k")).explain(request())
        assertEquals(CoachSource.REMOTE, reply.source)
        assertEquals("/v1/chat/completions", server.takeRequest().path)
    }

    @Test fun failuresFallBackToLocal() = runBlocking<Unit> {
        val cfg = ByokConfig(server.url("/").toString(), "m", "k")
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"bad key"}"""))
        val a = coach(cfg).explain(request())
        assertEquals(CoachSource.LOCAL, a.source)
        assertTrue(a.error!!.contains("401"))
        assertTrue(a.text.isNotBlank())

        server.enqueue(MockResponse().setBody("not json"))
        assertEquals(CoachSource.LOCAL, coach(cfg).explain(request()).source)

        server.enqueue(MockResponse().setBody("""{"choices":[]}"""))
        assertEquals(CoachSource.LOCAL, coach(cfg).explain(request()).source)

        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val t = coach(cfg).explain(request())
        assertEquals(CoachSource.LOCAL, t.source)
        assertNotNull(t.error)
    }

    @Test fun unconfiguredIsLocalAndDeterministic() = runBlocking<Unit> {
        val c = coach(ByokConfig())
        val a = c.explain(request())
        val b = c.explain(request())
        assertEquals(CoachSource.LOCAL, a.source)
        assertEquals(a.text, b.text)
        assertTrue(a.text.contains("引擎主变"))
        assertEquals(0, server.requestCount)
        // 配置读取失败也回退
        val broken = ByokCoach(OkHttpClient(), config = { error("datastore down") })
        assertEquals(CoachSource.LOCAL, broken.explain(request()).source)
        // 非法着法：不抛异常
        val bad = c.explain(CoachRequest(Position.START_FEN, Move.parse("a0a5")))
        assertEquals(CoachSource.LOCAL, bad.source)
        assertNotNull(bad.error)
    }

    @Test fun promptIncludesReportSummary() = runBlocking<Unit> {
        val moves = listOf("h2e2", "h9g7", "e2e6", "g7e6").map(Move::parse)
        val report = GameAnalyzer(FakeSearcher.searcher).analyze(Position.START_FEN, moves, SearchLimit(depth = 1))
        val p = PromptBuilder.build(CoachRequest(Position.START_FEN, report = report, question = "这盘棋输在哪？"))
        assertTrue(p.user.contains("整盘复盘"))
        assertTrue(p.user.contains("红方准确率"))
        assertTrue(p.user.endsWith("这盘棋输在哪？"))
        assertTrue(p.localText.contains("复盘"))
        // 无着法、无分析：给出子力概况
        val bare = PromptBuilder.build(CoachRequest("4k4/9/9/9/9/9/9/9/4R4/4K4 w - - 0 1"))
        assertTrue(bare.localText.contains("红方走棋"))
        assertFalse(bare.user.contains("讲解着法"))
    }

    @Test fun toneAndRankFlowIntoRemoteSystemPromptAndLocalFallback() = runBlocking<Unit> {
        val base = server.url("/v1").toString()
        val cfg = ByokConfig(base, "qwen-max", "sk-tone")

        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"ok direct"}}]}"""))
        val directCoach = ByokCoach(
            OkHttpClient(),
            config = { cfg },
            tone = { CoachTone.DIRECT },
            rank = { Rank.L5 },
            proMode = { false },
            connectTimeoutMs = 1_000,
            readTimeoutMs = 1_000,
        )
        assertEquals("ok direct", directCoach.explain(request()).text)
        val directSys = Json.parseToJsonElement(server.takeRequest().body.readUtf8())
            .jsonObject["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(directSys.contains("直白实战派") && directSys.contains("业5"))
        assertTrue(directSys.contains("严禁使用低俗或过时网络烂梗"))

        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"ok calm"}}]}"""))
        val calmCoach = ByokCoach(
            OkHttpClient(),
            config = { cfg },
            tone = { CoachTone.CALM },
            rank = { Rank.L7 },
            proMode = { true },
            connectTimeoutMs = 1_000,
            readTimeoutMs = 1_000,
        )
        assertEquals("ok calm", calmCoach.explain(request()).text)
        val calmSys = Json.parseToJsonElement(server.takeRequest().body.readUtf8())
            .jsonObject["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(calmSys.contains("沉稳名师派") && calmSys.contains("业7"))
    }
}
