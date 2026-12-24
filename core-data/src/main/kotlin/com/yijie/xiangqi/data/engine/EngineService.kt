package com.yijie.xiangqi.data.engine

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.data.cloud.ChessDbClient
import com.yijie.xiangqi.data.cloud.CloudResult
import com.yijie.xiangqi.data.settings.EngineSettings
import com.yijie.xiangqi.engine.EngineId
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.engine.android.EngineConfig
import com.yijie.xiangqi.engine.android.EngineState
import com.yijie.xiangqi.engine.android.PikafishManager
import com.yijie.xiangqi.training.Searcher
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.analysis.GameReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * 引擎后端抽象：生产环境为 [PikafishManager]，测试中可替换为假实现。
 */
interface EngineBackend {
    val state: StateFlow<EngineState>
    fun configure(config: EngineConfig)
    suspend fun search(fen: String, moves: List<String>, limit: SearchLimit, multiPv: Int, onInfo: ((PvInfo) -> Unit)?): SearchResult
    suspend fun analyze(fen: String, moves: List<String>, multiPv: Int, limit: SearchLimit): Flow<List<PvInfo>>
    suspend fun newGame()
    fun stop()
    suspend fun validateNnue(file: File): Result<EngineId>

    companion object {
        fun of(m: PikafishManager): EngineBackend = object : EngineBackend {
            override val state: StateFlow<EngineState> get() = m.state
            override fun configure(config: EngineConfig) = m.configure(config)
            override suspend fun search(fen: String, moves: List<String>, limit: SearchLimit, multiPv: Int, onInfo: ((PvInfo) -> Unit)?) =
                m.search(fen, moves, limit, multiPv, onInfo)
            override suspend fun analyze(fen: String, moves: List<String>, multiPv: Int, limit: SearchLimit) = m.analyze(fen, moves, multiPv, limit)
            override suspend fun newGame() { m.newGame() }
            override fun stop() = m.stop()
            override suspend fun validateNnue(file: File) = m.validateNnue(file)
        }
    }
}

/**
 * 引擎服务：把 [EngineBackend]（Pikafish）包装为 core-training 的 [Searcher] 与分析 Flow，
 * 跟随设置自动重配（线程 / Hash / NNUE），并在进程转入后台时停止当前搜索。
 *
 * - 所有搜索在调用方协程中挂起执行（PikafishManager 内部在 IO 线程与引擎通信），不会阻塞主线程；
 * - 同一时刻只允许一个“有限搜索”（对弈 / 复盘互斥），无限分析由 [analyze] 的 Flow 生命周期管理，
 *   取消收集即发送 stop。
 */
class EngineService(
    private val backend: EngineBackend,
    settings: Flow<EngineSettings>,
    scope: CoroutineScope,
) : DefaultLifecycleObserver {

    private val _current = MutableStateFlow(EngineSettings())
    /** 当前生效的引擎设置。 */
    val current: StateFlow<EngineSettings> = _current.asStateFlow()
    val state: StateFlow<EngineState> get() = backend.state

    private val searchLock = Mutex()
    private val settingsJob: Job = scope.launch {
        settings.distinctUntilChanged().collect { s ->
            _current.value = s
            backend.configure(s.toEngineConfig())
        }
    }

    /** 按当前设置的深度 / 时间上限。 */
    fun defaultLimit(): SearchLimit = _current.value.searchLimit()

    /** 有限搜索。limit / multiPv 缺省取设置值。 */
    suspend fun search(
        fen: String,
        moves: List<String> = emptyList(),
        limit: SearchLimit = defaultLimit(),
        multiPv: Int = _current.value.multiPv,
        onInfo: ((PvInfo) -> Unit)? = null,
    ): SearchResult = searchLock.withLock { backend.search(fen, moves, limit, multiPv.coerceAtLeast(1), onInfo) }

    /** 作为 core-training 的 [Searcher]（GameAnalyzer / HumanLikePlayer / TrapMiner 使用）。 */
    fun searcher(): Searcher = Searcher { fen, limit, multiPv -> search(fen, emptyList(), limit, multiPv) }

    /**
     * 实时分析 Flow：每次引擎输出刷新一组 multi-PV。收集方取消（离开页面）时自动 stop。
     * 默认无限分析；也可传入有限 limit。
     */
    fun analyze(
        fen: String,
        moves: List<String> = emptyList(),
        multiPv: Int = _current.value.multiPv,
        limit: SearchLimit = SearchLimit(infinite = true),
    ): Flow<List<PvInfo>> = flow {
        emitAll(backend.analyze(fen, moves, multiPv.coerceAtLeast(1), limit))
    }.onCompletion { backend.stop() }

    /** 整盘复盘（逐步搜索），返回 core-training 的 [GameReport]。 */
    suspend fun analyzeGame(
        startFen: String,
        moves: List<Move>,
        limit: SearchLimit = SearchLimit(depth = _current.value.depth.coerceAtMost(16), movetimeMs = _current.value.movetimeMs),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): GameReport = GameAnalyzer(searcher()).analyze(startFen, moves, limit, explain = true, onProgress = onProgress)

    suspend fun newGame() = backend.newGame()

    /** 立即停止当前搜索（悬浮窗 / 页面暂停时调用）。 */
    fun stop() = backend.stop()

    suspend fun validateNnue(file: File): Result<EngineId> = backend.validateNnue(file)

    /** 进程转后台：停止搜索（PikafishManager 另会在 30 秒后关闭引擎进程释放内存）。 */
    override fun onStop(owner: LifecycleOwner) { backend.stop() }

    /** 停止跟随设置（测试 / 进程销毁时）。 */
    fun close() { settingsJob.cancel(); backend.stop() }
}

/** 着法建议来源。 */
enum class AdviceSource { CLOUD, ENGINE }

/** 一个建议着法。scoreCp 为走子方视角。 */
data class AdvisedMove(val move: Move, val chinese: String, val scoreCp: Int?, val pv: List<Move>)

data class Advice(val fen: String, val source: AdviceSource, val moves: List<AdvisedMove>) {
    val best: AdvisedMove? get() = moves.firstOrNull()
}

/**
 * 着法建议：云库开启且有结果时优先使用云库（毫秒级、覆盖深开局），否则回退本地引擎。
 * 云库失败（超时 / 无网 / 未收录）永远不会抛出，只是切换到本地。
 */
class MoveAdvisor(
    private val cloud: ChessDbClient,
    private val engine: suspend (fen: String, multiPv: Int) -> SearchResult,
    private val cloudEnabled: suspend () -> Boolean,
) {
    constructor(cloud: ChessDbClient, service: EngineService, cloudEnabled: suspend () -> Boolean) :
        this(cloud, { fen, n -> service.search(fen, multiPv = n) }, cloudEnabled)

    suspend fun advise(fen: String, multiPv: Int = 3): Advice {
        if (cloudEnabled()) {
            val r = cloud.queryAll(fen)
            if (r is CloudResult.Ok && r.value.moves.isNotEmpty()) {
                return Advice(fen, AdviceSource.CLOUD, r.value.moves.take(multiPv).map {
                    AdvisedMove(it.move, it.chinese, it.score, listOf(it.move))
                })
            }
        }
        val res = engine(fen, multiPv)
        return Advice(fen, AdviceSource.ENGINE, fromEngine(fen, res))
    }

    companion object {
        /** 把引擎结果转换为合法着法列表（逐步校验 PV，遇非法即截断）。 */
        fun fromEngine(fen: String, res: SearchResult): List<AdvisedMove> {
            val root = Fen.parse(fen, strict = false)
            return res.lines.mapNotNull { line ->
                val pos = root.copy()
                val pv = ArrayList<Move>()
                for (s in line.pv) {
                    val m = Move.parseOrNull(s) ?: break
                    if (!pos.isLegal(m)) break
                    pv += m
                    pos.makeMove(m)
                }
                val first = pv.firstOrNull() ?: return@mapNotNull null
                AdvisedMove(first, Notation.toChinese(root, first), line.score.toCp(), pv)
            }.distinctBy { it.move }
        }
    }
}
