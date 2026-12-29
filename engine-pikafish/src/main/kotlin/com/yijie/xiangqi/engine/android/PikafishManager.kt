package com.yijie.xiangqi.engine.android

import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.yijie.xiangqi.engine.EngineException
import com.yijie.xiangqi.engine.EngineId
import com.yijie.xiangqi.engine.ProcessTransport
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.engine.UciEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** 引擎配置（来自设置页）。 */
data class EngineConfig(
    val threads: Int = defaultThreads(),
    val hashMb: Int = 128,
    /** 自定义 NNUE 的绝对路径；null 使用内置网络。 */
    val customNnue: String? = null,
) {
    companion object {
        fun defaultThreads(): Int = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 6)
    }
}

sealed class EngineState {
    data object Idle : EngineState()
    data object Preparing : EngineState()
    data class Ready(val id: EngineId, val nnue: String) : EngineState()
    data class Error(val message: String) : EngineState()
}

/**
 * Pikafish 生命周期管理：
 * - 首次使用时把 assets 中的 NNUE 复制到 filesDir 并做 SHA-256 校验；
 * - 从 nativeLibraryDir 启动 libpikafish.so 子进程；
 * - App 进入后台时立即关闭引擎子进程释放 ~490MB 内存/CPU（早于 Android 14/15 激进后台冻结窗口），回到前台按需懒启动；
 * - 所有调用均为 suspend，经 UciEngine 内部的命令队列串行化。
 */
class PikafishManager private constructor(private val app: Context) : DefaultLifecycleObserver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var engine: UciEngine? = null
    private var config = EngineConfig()
    private var appliedConfig: EngineConfig? = null
    private var backgroundJob: Job? = null
    @Volatile private var inBackground = false
    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    val state: StateFlow<EngineState> = _state

    init {
        scope.launch(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.addObserver(this@PikafishManager) }
    }

    val binary: File get() = File(app.applicationInfo.nativeLibraryDir, "libpikafish.so")

    fun configure(c: EngineConfig) {
        config = c
    }

    /** 准备内置 NNUE：复制 + 校验。返回文件路径。 */
    suspend fun ensureBundledNnue(): File = withContext(Dispatchers.IO) {
        val dir = File(app.filesDir, "engine").apply { mkdirs() }
        val target = File(dir, BUNDLED_NNUE_NAME)
        val marker = File(dir, "$BUNDLED_NNUE_NAME.sha256")
        if (target.exists() && target.length() == BUNDLED_NNUE_SIZE && marker.exists() && marker.readText().trim() == BUNDLED_NNUE_SHA256) {
            return@withContext target
        }
        val tmp = File(dir, "$BUNDLED_NNUE_NAME.tmp")
        val md = MessageDigest.getInstance("SHA-256")
        app.assets.open("engine/$BUNDLED_NNUE_NAME").use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (sha != BUNDLED_NNUE_SHA256) {
            tmp.delete()
            throw EngineException("内置 NNUE 校验失败（$sha）")
        }
        if (!tmp.renameTo(target)) throw EngineException("NNUE 写入失败")
        marker.writeText(sha)
        target
    }

    private suspend fun obtain(): UciEngine = lock.withLock {
        if (!inBackground) backgroundJob?.cancel()
        val current = engine
        if (current != null && current.isRunning && appliedConfig == config) {
            if (inBackground) scheduleBackgroundShutdown()
            return current
        }
        current?.shutdown()
        current?.close()
        _state.value = EngineState.Preparing
        try {
            val bin = binary
            if (!bin.exists()) throw EngineException("未找到引擎可执行文件：${bin.absolutePath}")
            val nnue = config.customNnue?.let(::File)?.takeIf { it.exists() } ?: ensureBundledNnue()
            val e = UciEngine({ ProcessTransport(listOf(bin.absolutePath), app.filesDir) })
            val id = e.start(
                linkedMapOf(
                    "EvalFile" to nnue.absolutePath,
                    "Threads" to config.threads.toString(),
                    "Hash" to config.hashMb.toString(),
                    "UCI_ShowWDL" to "true",
                )
            )
            engine = e
            appliedConfig = config
            _state.value = EngineState.Ready(id, nnue.name)
            Log.i(TAG, "engine ready: ${id.name} threads=${config.threads} hash=${config.hashMb} nnue=${nnue.name}")
            if (inBackground) scheduleBackgroundShutdown()
            e
        } catch (t: Throwable) {
            _state.value = EngineState.Error(t.message ?: t.toString())
            throw t
        }
    }

    suspend fun warmUp(): Result<Unit> = runCatching { obtain(); Unit }

    suspend fun search(fen: String, moves: List<String> = emptyList(), limit: SearchLimit, multiPv: Int = 1, onInfo: ((PvInfo) -> Unit)? = null): SearchResult =
        obtain().search(fen, moves, limit, multiPv, onInfo)

    suspend fun analyze(fen: String, moves: List<String> = emptyList(), multiPv: Int = 1, limit: SearchLimit = SearchLimit(infinite = true)): Flow<List<PvInfo>> =
        obtain().analyze(fen, moves, multiPv, limit)

    suspend fun newGame() = obtain().newGame()

    fun stop() { engine?.stop() }

    /** 验证一个外部 NNUE：启动临时引擎加载并跑浅层搜索。 */
    suspend fun validateNnue(file: File): Result<EngineId> = withContext(Dispatchers.IO) {
        runCatching {
            val e = UciEngine({ ProcessTransport(listOf(binary.absolutePath), app.filesDir) })
            try {
                val id = e.start(mapOf("EvalFile" to file.absolutePath, "UCI_ShowWDL" to "true"))
                val r = e.search(com.yijie.xiangqi.core.Position.START_FEN, emptyList(), SearchLimit.depth(6))
                if (r.bestMove == null) throw EngineException("该网络无法给出着法")
                id
            } finally {
                e.close()
            }
        }
    }

    /** 由 Activity.onStop（非配置变更）或 ProcessLifecycleOwner.onStop 触发：立即回收引擎进程，防止被 OEM 3s 冻结窗口锁死滞留内存。 */
    fun onAppBackgrounded() {
        inBackground = true
        engine?.stop()
        scheduleBackgroundShutdown()
    }

    fun onAppForegrounded() {
        inBackground = false
        backgroundJob?.cancel()
    }

    private fun scheduleBackgroundShutdown() {
        backgroundJob?.cancel()
        backgroundJob = scope.launch {
            lock.withLock {
                if (!inBackground) return@withLock
                val target = engine ?: return@withLock
                target.shutdown()
                target.close()
                engine = null
                appliedConfig = null
                _state.value = EngineState.Idle
                Log.i(TAG, "engine suspended in background")
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        onAppBackgrounded()
    }

    override fun onStart(owner: LifecycleOwner) {
        onAppForegrounded()
    }

    companion object {
        private const val TAG = "Pikafish"
        const val BUNDLED_NNUE_NAME = "pikafish.nnue"
        const val BUNDLED_NNUE_SHA256 = "7d13d73569a9b571ba0eb20cf1596247bc2a42738967e61afef6482b231e900e"
        const val BUNDLED_NNUE_SIZE = 50_706_378L
        const val ENGINE_VERSION = "Pikafish 2026-09-06"

        @Volatile private var instance: PikafishManager? = null
        fun get(context: Context): PikafishManager =
            instance ?: synchronized(this) { instance ?: PikafishManager(context.applicationContext).also { instance = it } }
    }
}
