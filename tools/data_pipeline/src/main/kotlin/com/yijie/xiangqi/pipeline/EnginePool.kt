package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.HostEngine
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.engine.UciEngine
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.training.Searcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 宿主机 Pikafish 进程池：每进程单线程，便于大规模并行且结果可复现。
 * 所有搜索结果写入磁盘缓存（按 FEN|限制|MultiPV），重跑管线时直接复用。
 */
class EnginePool(private val size: Int, private val cache: EvalCache, private val hashMb: Int = 32) : Closeable {
    private val idle = Channel<UciEngine>(size)
    private val all = ArrayList<UciEngine>()
    val searches = AtomicInteger()
    val cacheHits = AtomicInteger()
    var engineName: String = ""
        private set

    suspend fun start() {
        repeat(size) {
            val e = HostEngine.create()
            val id = e.start(HostEngine.defaultOptions(threads = 1, hashMb = hashMb))
            engineName = id.name
            all += e
            idle.send(e)
        }
    }

    suspend fun search(fen: String, limit: SearchLimit, multiPv: Int): SearchResult {
        val key = EvalCache.key(fen, limit, multiPv)
        cache.get(key)?.let { cacheHits.incrementAndGet(); return it }
        val e = idle.receive()
        try {
            val r = e.search(fen, emptyList(), limit, multiPv)
            searches.incrementAndGet()
            cache.put(key, r)
            return r
        } finally {
            idle.send(e)
        }
    }

    val searcher: Searcher = Searcher { fen, limit, multiPv -> search(fen, limit, multiPv) }

    /** 并行处理，限制同时在飞的协程数为进程数的 2 倍。 */
    suspend fun <T, R> map(items: List<T>, label: String, f: suspend (T) -> R): List<R> = coroutineScope {
        val sem = Semaphore(size * 2)
        val done = AtomicInteger()
        val step = (items.size / 20).coerceAtLeast(1)
        items.map { item ->
            async(Dispatchers.Default) {
                sem.withPermit { f(item) }.also {
                    val d = done.incrementAndGet()
                    if (d % step == 0 || d == items.size) Log.i("  $label: $d/${items.size}")
                }
            }
        }.awaitAll()
    }

    override fun close() {
        all.forEach { runCatching { it.close() } }
        cache.flush()
    }
}

/** 追加式磁盘缓存：一行一个结果（制表符分隔）。 */
class EvalCache(private val file: File?) {
    private val map = ConcurrentHashMap<String, SearchResult>()
    private val pending = java.util.concurrent.ConcurrentLinkedQueue<String>()

    init {
        if (file != null && file.exists()) {
            file.forEachLine { line -> decode(line)?.let { (k, v) -> map[k] = v } }
        }
    }

    val size: Int get() = map.size

    fun get(key: String): SearchResult? = map[key]

    fun put(key: String, r: SearchResult) {
        map[key] = r
        if (file != null) {
            pending += encode(key, r)
            if (pending.size >= 2000) flush()
        }
    }

    @Synchronized
    fun flush() {
        if (file == null) return
        file.parentFile?.mkdirs()
        val sb = StringBuilder()
        while (true) { val l = pending.poll() ?: break; sb.append(l).append('\n') }
        if (sb.isNotEmpty()) file.appendText(sb.toString())
    }

    companion object {
        fun key(fen: String, limit: SearchLimit, multiPv: Int): String =
            "$fen|d${limit.depth ?: 0}n${limit.nodes ?: 0}t${limit.movetimeMs ?: 0}|m$multiPv"

        // key \t side \t bestmove \t line;line;...   line = cp,mate,w,d,l,depth,pv(空格分隔)
        fun encode(key: String, r: SearchResult): String = buildString {
            append(key).append('\t').append(if (r.sideToMove == Side.RED) 'w' else 'b').append('\t').append(r.bestMove ?: "-").append('\t')
            r.lines.joinTo(this, ";") { l ->
                "${l.score.cp ?: ""},${l.score.mate ?: ""},${l.wdl?.win ?: ""},${l.wdl?.draw ?: ""},${l.wdl?.loss ?: ""},${l.depth},${l.pv.joinToString(" ")}"
            }
        }

        fun decode(line: String): Pair<String, SearchResult>? {
            val parts = line.split('\t')
            if (parts.size < 4) return null
            val key = parts[0]
            val side = if (parts[1] == "w") Side.RED else Side.BLACK
            val lines = if (parts[3].isEmpty()) emptyList() else parts[3].split(';').mapIndexedNotNull { i, s ->
                val f = s.split(',')
                if (f.size < 7) return@mapIndexedNotNull null
                val wdl = if (f[2].isNotEmpty()) Wdl(f[2].toInt(), f[3].toInt(), f[4].toInt()) else null
                PvInfo(multipv = i + 1, depth = f[5].toInt(), score = Score(f[0].toIntOrNull(), f[1].toIntOrNull()), wdl = wdl,
                    pv = f[6].split(' ').filter { it.isNotEmpty() })
            }
            val fen = key.substringBefore('|')
            return key to SearchResult(fen, parts[2].takeIf { it != "-" }, null, lines, side)
        }
    }
}
