package com.yijie.xiangqi.engine

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Side
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicBoolean

/** 引擎双向文本通道。 */
interface UciTransport {
    /** 发送一行命令（不含换行）。 */
    fun send(line: String)
    /** 阻塞读取一行；返回 null 表示引擎已退出。 */
    fun readLine(): String?
    fun close()
    val isAlive: Boolean
}

/**
 * 以子进程方式运行 UCI 引擎。宿主机测试/数据管线与 Android（从 nativeLibraryDir 启动 libpikafish.so）共用。
 */
class ProcessTransport(command: List<String>, workDir: File? = null) : UciTransport {
    private val process: Process = ProcessBuilder(command)
        .apply { if (workDir != null) directory(workDir) }
        .redirectErrorStream(true)
        .start()
    private val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
    private val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))

    override fun send(line: String) {
        synchronized(writer) {
            writer.write(line)
            writer.write("\n")
            writer.flush()
        }
    }

    override fun readLine(): String? = try { reader.readLine() } catch (e: java.io.IOException) { null }

    override val isAlive: Boolean get() = process.isAlive

    override fun close() {
        runCatching { send("quit") }
        runCatching { writer.close() }
        if (!process.waitFor(800, java.util.concurrent.TimeUnit.MILLISECONDS)) process.destroyForcibly()
        runCatching { reader.close() }
    }
}

class EngineException(msg: String, cause: Throwable? = null) : Exception(msg, cause)

/**
 * UCI 客户端：
 * - 独立读线程把输出推入 SharedFlow；
 * - 互斥锁串行化“命令队列”，新搜索会先 stop 并等待上一次 bestmove，避免指令交错；
 * - 全部 suspend，主线程零阻塞（无 ANR）。
 */
class UciEngine(
    private val transportFactory: () -> UciTransport,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : AutoCloseable {
    private var transport: UciTransport? = null
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val _lines = MutableSharedFlow<String>(extraBufferCapacity = 4096, onBufferOverflow = BufferOverflow.SUSPEND)
    val lines: SharedFlow<String> = _lines.asSharedFlow()
    private val mutex = Mutex()
    private val searching = AtomicBoolean(false)
    @Volatile var id: EngineId? = null
        private set
    private val appliedOptions = LinkedHashMap<String, String>()

    val isRunning: Boolean get() = transport?.isAlive == true

    /** 启动并完成 uci/isready 握手；options 在握手后统一设置。 */
    suspend fun start(options: Map<String, String> = emptyMap(), timeoutMs: Long = 15_000): EngineId = mutex.withLock {
        withContext(io) {
            if (transport?.isAlive == true) return@withContext id!!
            val t = try { transportFactory() } catch (e: Exception) { throw EngineException("引擎启动失败: ${e.message}", e) }
            transport = t
            // 读线程：引擎输出 → SharedFlow
            scope.launch {
                while (true) {
                    val l = t.readLine() ?: break
                    _lines.emit(l)
                }
                _lines.emit(EOF)
            }
            val names = HashMap<String, String>()
            var name = "UCI Engine"
            var author = ""
            withTimeout(timeoutMs) {
                val collector = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    lines.takeWhile { it != "uciok" && it != EOF }.collect { l ->
                        when {
                            l.startsWith("id name ") -> name = l.removePrefix("id name ")
                            l.startsWith("id author ") -> author = l.removePrefix("id author ")
                            else -> UciParser.parseOption(l)?.let { (k, v) -> names[k] = v }
                        }
                    }
                }
                t.send("uci")
                collector.join()
            }
            if (!t.isAlive) throw EngineException("引擎握手失败（进程已退出）")
            for ((k, v) in options) setOptionLocked(k, v)
            syncReadyLocked(timeoutMs)
            EngineId(name, author, names).also { id = it }
        }
    }

    private fun setOptionLocked(name: String, value: String) {
        transport?.send("setoption name $name value $value")
        appliedOptions[name] = value
    }

    private suspend fun syncReadyLocked(timeoutMs: Long = 30_000) {
        val t = transport ?: throw EngineException("引擎未启动")
        withTimeout(timeoutMs) {
            val waiter = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                lines.first { it == "readyok" || it == EOF }
            }
            t.send("isready")
            waiter.join()
        }
        if (!t.isAlive) throw EngineException("引擎在初始化时退出（可能是 NNUE 文件无效）")
    }

    suspend fun setOptions(options: Map<String, String>) = mutex.withLock {
        withContext(io) {
            stopLocked()
            options.forEach { (k, v) -> if (appliedOptions[k] != v) setOptionLocked(k, v) }
            syncReadyLocked()
        }
    }

    suspend fun newGame() = mutex.withLock {
        withContext(io) {
            stopLocked()
            transport?.send("ucinewgame")
            syncReadyLocked()
        }
    }

    private suspend fun stopLocked() {
        if (searching.get()) {
            // 先订阅再发送 stop，避免 bestmove 在订阅前到达而被漏掉（随后会被下一次搜索误读）
            val waiter = scope.async(start = CoroutineStart.UNDISPATCHED) {
                withTimeoutOrNull(10_000) { lines.first { it.startsWith("bestmove") || it == EOF } }
            }
            transport?.send("stop")
            waiter.await()
            searching.set(false)
        }
    }

    /** 请求停止当前搜索（可从任意线程调用，不需获取锁）。 */
    fun stop() {
        if (searching.get()) transport?.send("stop")
    }

    private fun positionCommand(fen: String, moves: List<String>): String =
        "position fen $fen" + if (moves.isNotEmpty()) " moves " + moves.joinToString(" ") else ""

    /**
     * 阻塞式搜索直至 bestmove。返回每条 multipv 的最终信息。
     */
    suspend fun search(
        fen: String,
        moves: List<String> = emptyList(),
        limit: SearchLimit,
        multiPv: Int = 1,
        onInfo: ((PvInfo) -> Unit)? = null,
    ): SearchResult = mutex.withLock {
        withContext(io) {
            val t = transport ?: throw EngineException("引擎未启动")
            if (!t.isAlive) throw EngineException("引擎进程已退出")
            stopLocked()
            if (appliedOptions["MultiPV"] != multiPv.toString()) setOptionLocked("MultiPV", multiPv.toString())
            val latest = sortedMapOf<Int, PvInfo>()
            var best: Pair<String?, String?>? = null
            val side = sideAfter(fen, moves)
            var collector: kotlinx.coroutines.Job? = null
            try {
                collector = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    lines.takeWhile { l ->
                        if (l == EOF) false
                        else {
                            val bm = UciParser.parseBestMove(l)
                            if (bm != null) { best = bm; false } else true
                        }
                    }.collect { l ->
                        UciParser.parseInfo(l)?.let { info ->
                            if (info.pv.isNotEmpty() && info.score.bound == Score.Bound.EXACT) {
                                latest[info.multipv] = info
                                onInfo?.invoke(info)
                            }
                        }
                    }
                }
                t.send(positionCommand(fen, moves))
                searching.set(true)
                t.send(limit.toGo())
                collector.join()
                searching.set(false)
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(NonCancellable) { stopLocked() }
                throw e
            } finally {
                collector?.cancel()
                searching.set(false)
            }
            if (best == null && !t.isAlive) throw EngineException("搜索中引擎进程退出")
            SearchResult(fen, best?.first, best?.second, latest.values.toList(), side)
        }
    }

    /** 实时分析流：持续发出最新的 multipv 快照，取消收集即停止搜索。 */
    fun analyze(fen: String, moves: List<String> = emptyList(), multiPv: Int = 1, limit: SearchLimit = SearchLimit(infinite = true)): Flow<List<PvInfo>> = channelFlow {
        val snapshot = sortedMapOf<Int, PvInfo>()
        search(fen, moves, limit, multiPv) { info ->
            snapshot[info.multipv] = info
            // 只在同一深度各 PV 齐备后再推送，避免 UI 闪烁
            trySend(snapshot.values.toList())
        }
        send(snapshot.values.toList())
    }

    override fun close() {
        runCatching { transport?.close() }
        transport = null
        scope.cancel()
    }

    /** 引擎被系统挂起/回收后，下一次 start 会重建进程。 */
    suspend fun shutdown() {
        // 先无锁发送 stop 唤醒可能正持有 mutex 的无限分析流，避免 shutdown 在 mutex.withLock 上死锁
        stop()
        val closedCleanly = withTimeoutOrNull(2_000) {
            mutex.withLock {
                withContext(io) {
                    runCatching { stopLocked() }
                    runCatching { transport?.close() }
                    transport = null
                    appliedOptions.clear()
                }
            }
            true
        } ?: false
        if (!closedCleanly) {
            withContext(io) {
                runCatching { transport?.close() }
                transport = null
                appliedOptions.clear()
            }
        }
    }

    companion object {
        private const val EOF = "\u0000EOF"

        fun sideAfter(fen: String, moves: List<String>): Side {
            val p = Fen.parse(fen, strict = false)
            return if (moves.size % 2 == 0) p.sideToMove else p.sideToMove.opponent
        }
    }
}
