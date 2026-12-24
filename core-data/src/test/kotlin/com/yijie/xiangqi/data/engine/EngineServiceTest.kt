package com.yijie.xiangqi.data.engine

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.cloud.ChessDbClient
import com.yijie.xiangqi.data.settings.EngineSettings
import com.yijie.xiangqi.data.testutil.FakeSearcher
import com.yijie.xiangqi.engine.EngineId
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.engine.android.EngineConfig
import com.yijie.xiangqi.engine.android.EngineState
import com.yijie.xiangqi.training.analysis.MoveBadge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

private class FakeBackend : EngineBackend {
    override val state: StateFlow<EngineState> = MutableStateFlow(EngineState.Idle)
    val configs = mutableListOf<EngineConfig>()
    val stops = AtomicInteger()
    val newGames = AtomicInteger()
    val searches = mutableListOf<Triple<String, SearchLimit, Int>>()
    var concurrent = 0
    var maxConcurrent = 0

    override fun configure(config: EngineConfig) { synchronized(configs) { configs += config } }

    override suspend fun search(fen: String, moves: List<String>, limit: SearchLimit, multiPv: Int, onInfo: ((PvInfo) -> Unit)?): SearchResult {
        synchronized(this) { concurrent++; maxConcurrent = maxOf(maxConcurrent, concurrent); searches += Triple(fen, limit, multiPv) }
        try {
            delay(20)
            val r = FakeSearcher.searcher.search(fen, limit, multiPv)
            r.lines.forEach { onInfo?.invoke(it) }
            return r
        } finally {
            synchronized(this) { concurrent-- }
        }
    }

    override suspend fun analyze(fen: String, moves: List<String>, multiPv: Int, limit: SearchLimit): Flow<List<PvInfo>> = flow {
        var depth = 1
        while (true) {
            emit(listOf(PvInfo(multipv = 1, depth = depth++, score = Score(cp = 10), pv = listOf("h2e2"))))
            delay(5)
        }
    }

    override suspend fun newGame() { newGames.incrementAndGet() }
    override fun stop() { stops.incrementAndGet() }
    override suspend fun validateNnue(file: File): Result<EngineId> =
        if (file.exists()) Result.success(EngineId("Pikafish", "x", emptyMap())) else Result.failure(IllegalArgumentException("missing"))
}

class EngineServiceTest {
    private lateinit var scope: CoroutineScope
    private val backend = FakeBackend()
    private val settings = MutableStateFlow(EngineSettings(threads = 2, hashMb = 64, depth = 9, movetimeMs = 500, multiPv = 2))

    @Before fun setUp() { scope = CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    @After fun tearDown() { scope.cancel() }

    private suspend fun awaitConfigs(n: Int) = withTimeout(5_000) { while (synchronized(backend.configs) { backend.configs.size } < n) delay(5) }

    @Test fun followsSettings() = runBlocking<Unit> {
        val svc = EngineService(backend, settings, scope)
        awaitConfigs(1)
        assertEquals(EngineConfig(threads = 2, hashMb = 64, customNnue = null), backend.configs.last())
        withTimeout(5_000) { svc.current.first { it.depth == 9 } }
        assertEquals(SearchLimit(depth = 9, movetimeMs = 500), svc.defaultLimit())

        settings.value = settings.value.copy(threads = 4, nnuePath = "/data/net.nnue")
        awaitConfigs(2)
        assertEquals(EngineConfig(threads = 4, hashMb = 64, customNnue = "/data/net.nnue"), backend.configs.last())
        svc.close()
        settings.value = settings.value.copy(threads = 1)
        delay(50)
        assertEquals(2, backend.configs.size)
    }

    @Test fun searchUsesSettingsAndIsSerialised() = runBlocking<Unit> {
        val svc = EngineService(backend, settings, scope)
        withTimeout(5_000) { svc.current.first { it.multiPv == 2 } }
        val infos = mutableListOf<PvInfo>()
        val r = svc.search(Position.START_FEN, onInfo = { infos += it })
        assertEquals(2, r.lines.size)
        assertEquals(2, infos.size)
        assertEquals(Triple(Position.START_FEN, SearchLimit(depth = 9, movetimeMs = 500), 2), backend.searches.last())

        // Searcher 接口 + 并发互斥
        val searcher = svc.searcher()
        val jobs = (1..4).map { scope.launch { searcher.search(Position.START_FEN, SearchLimit(depth = 1), 0) } }
        jobs.forEach { it.join() }
        assertEquals(1, backend.maxConcurrent)
        assertEquals(1, backend.searches.last().third) // multiPv 至少 1

        svc.newGame()
        assertEquals(1, backend.newGames.get())
        assertTrue(svc.validateNnue(File.createTempFile("net", ".nnue").apply { deleteOnExit() }).isSuccess)
        assertTrue(svc.validateNnue(File("/nonexistent/x.nnue")).isFailure)
    }

    @Test fun analysisFlowStopsEngineOnCancel() = runBlocking<Unit> {
        val svc = EngineService(backend, settings, scope)
        val before = backend.stops.get()
        val got = svc.analyze(Position.START_FEN).take(3).toList()
        assertEquals(listOf(1, 2, 3), got.map { it.first().depth })
        assertEquals(before + 1, backend.stops.get())

        val job = scope.launch { svc.analyze(Position.START_FEN).collect { } }
        delay(30)
        job.cancel(); job.join()
        assertEquals(before + 2, backend.stops.get())

        svc.onStop(object : androidx.lifecycle.LifecycleOwner {
            override val lifecycle: androidx.lifecycle.Lifecycle get() = throw UnsupportedOperationException()
        })
        assertEquals(before + 3, backend.stops.get())
    }

    @Test fun analyzeGameFindsBlunder() = runBlocking<Unit> {
        val svc = EngineService(backend, settings, scope)
        val moves = listOf("h2e2", "h9g7", "e2e6", "g7e6").map(Move::parse)
        var progress = 0
        val report = svc.analyzeGame(Position.START_FEN, moves, SearchLimit(depth = 1)) { done, _ -> progress = done }
        assertEquals(4, report.plies.size)
        assertTrue(report.plies[2].badge == MoveBadge.BLUNDER || report.plies[2].badge == MoveBadge.MISTAKE)
        assertTrue(progress > 0)
        assertEquals(1, backend.maxConcurrent)
    }
}

class MoveAdvisorTest {
    private lateinit var server: MockWebServer
    private var engineCalls = 0

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun advisor(cloudOn: Boolean) = MoveAdvisor(
        ChessDbClient(OkHttpClient(), server.url("/chessdb.php").toString(), timeoutMs = 1_000),
        engine = { fen, n -> engineCalls++; FakeSearcher.searcher.search(fen, SearchLimit(depth = 1), n) },
        cloudEnabled = { cloudOn },
    )

    @Test fun cloudFirstThenEngineFallback() = runBlocking<Unit> {
        server.enqueue(MockResponse().setBody("move:h2e2,score:45,rank:2,note:! (10-01),winrate:55.0|move:b2e2,score:40,rank:2,note:! (09-02),winrate:54.0"))
        val a = advisor(true).advise(Position.START_FEN, multiPv = 1)
        assertEquals(AdviceSource.CLOUD, a.source)
        assertEquals(listOf("h2e2"), a.moves.map { it.move.uci })
        assertEquals("炮二平五", a.best!!.chinese)
        assertEquals(0, engineCalls)

        server.enqueue(MockResponse().setBody("unknown"))
        val b = advisor(true).advise(Position.START_FEN, multiPv = 3)
        assertEquals(AdviceSource.ENGINE, b.source)
        assertEquals(3, b.moves.size)
        assertEquals(1, engineCalls)

        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(AdviceSource.ENGINE, advisor(true).advise(Position.START_FEN).source)

        val before = server.requestCount
        assertEquals(AdviceSource.ENGINE, advisor(false).advise(Position.START_FEN).source)
        assertEquals(before, server.requestCount)
    }

    @Test fun fromEngineTruncatesIllegalPv() {
        val res = SearchResult(
            Position.START_FEN, "h2e2", null,
            listOf(
                PvInfo(multipv = 1, depth = 10, score = Score(cp = 30), pv = listOf("h2e2", "h9g7", "a0a9", "h0g2")),
                PvInfo(multipv = 2, depth = 10, score = Score(cp = 20), pv = listOf("zz")),
                PvInfo(multipv = 3, depth = 10, score = Score(cp = 10), pv = listOf("h2e2")),
            ),
            com.yijie.xiangqi.core.Side.RED,
        )
        val moves = MoveAdvisor.fromEngine(Position.START_FEN, res)
        assertEquals(1, moves.size)
        assertEquals(listOf("h2e2", "h9g7"), moves[0].pv.map { it.uci })
        assertEquals(30, moves[0].scoreCp)
    }
}
