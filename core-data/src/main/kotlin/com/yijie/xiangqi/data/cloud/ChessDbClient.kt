package com.yijie.xiangqi.data.cloud

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** 云库查询结果：要么成功，要么不可用（网络、超时、服务端错误）。绝不向 UI 抛异常。 */
sealed interface CloudResult<out T> {
    data class Ok<T>(val value: T) : CloudResult<T>
    data class Unavailable(val reason: String) : CloudResult<Nothing>

    fun getOrNull(): T? = (this as? Ok<T>)?.value
}

/** 云库对一个局面的状态。 */
enum class CloudStatus {
    /** 有候选着。 */
    OK,
    /** 云库没有该局面的数据。 */
    UNKNOWN,
    /** 走子方已被将死 / 困毙（无着可走）。 */
    CHECKMATE,
    STALEMATE,
    /** 云库认为局面非法。 */
    INVALID,
}

/**
 * 一个云库候选着。score 为走子方视角（cp，杀棋折算为 ±(30000 - 步数) 的大分），
 * rank 为云库的好坏分级（2 = 最佳，1 = 次优可用，0 = 较差），winrate 为走子方胜率（%）。
 */
data class CloudMove(
    val move: Move,
    val chinese: String,
    val score: Int?,
    val rank: Int,
    val note: String,
    val winrate: Double?,
)

data class CloudQuery(val fen: String, val status: CloudStatus, val moves: List<CloudMove>) {
    val best: CloudMove? get() = moves.firstOrNull()
}

/** 云库主变。score 为走子方视角。 */
data class CloudPv(val fen: String, val status: CloudStatus, val score: Int?, val depth: Int, val pv: List<Move>, val chinese: List<String>)

/**
 * 象棋云库（chessdb.cn）客户端：`queryall` 候选着与 `querypv` 主变。
 * - 3 秒总超时，失败返回 [CloudResult.Unavailable]，调用方回退到本地 Pikafish；
 * - 成功结果进入 LRU 缓存（含 UNKNOWN，避免重复请求）；
 * - 返回的每个着法都经规则内核校验，非法着法丢弃。
 */
class ChessDbClient(
    client: OkHttpClient = OkHttpClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    cacheSize: Int = 512,
    timeoutMs: Long = 3_000,
) {
    private val http: OkHttpClient = client.newBuilder()
        .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val allCache = LruCache<String, CloudQuery>(cacheSize)
    private val pvCache = LruCache<String, CloudPv>(cacheSize)

    suspend fun queryAll(fen: String): CloudResult<CloudQuery> {
        val pos = runCatching { Fen.parse(fen, strict = false) }.getOrElse { return CloudResult.Unavailable("FEN 无效") }
        val board = Fen.format(pos)
        allCache[board]?.let { return CloudResult.Ok(it) }
        return when (val r = get("queryall", board)) {
            is CloudResult.Ok -> {
                val q = parseQueryAll(pos, r.value)
                allCache.put(board, q)
                CloudResult.Ok(q)
            }
            is CloudResult.Unavailable -> r
        }
    }

    suspend fun queryPv(fen: String): CloudResult<CloudPv> {
        val pos = runCatching { Fen.parse(fen, strict = false) }.getOrElse { return CloudResult.Unavailable("FEN 无效") }
        val board = Fen.format(pos)
        pvCache[board]?.let { return CloudResult.Ok(it) }
        return when (val r = get("querypv", board)) {
            is CloudResult.Ok -> {
                val pv = parseQueryPv(pos, r.value)
                pvCache.put(board, pv)
                CloudResult.Ok(pv)
            }
            is CloudResult.Unavailable -> r
        }
    }

    fun clearCache() { allCache.clear(); pvCache.clear() }

    private suspend fun get(action: String, board: String): CloudResult<String> = withContext(Dispatchers.IO) {
        val url = runCatching {
            baseUrl.toHttpUrl().newBuilder().addQueryParameter("action", action).addQueryParameter("board", board).build()
        }.getOrElse { return@withContext CloudResult.Unavailable("云库地址无效") }
        val call = http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build())
        try {
            call.await().use { resp ->
                if (!resp.isSuccessful) return@withContext CloudResult.Unavailable("云库 HTTP ${resp.code}")
                val body = resp.body?.string()?.trim()?.trimEnd('\u0000') ?: return@withContext CloudResult.Unavailable("云库无响应")
                CloudResult.Ok(body)
            }
        } catch (e: IOException) {
            CloudResult.Unavailable(if (e is java.io.InterruptedIOException) "云库超时" else "网络不可用")
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWith(Result.failure(e)) }
            override fun onResponse(call: Call, response: Response) { cont.resume(response) }
        })
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://www.chessdb.cn/chessdb.php"
        private const val USER_AGENT = "YiJie-Xiangqi/1.0"
        private const val MATE_CP = 30_000

        private fun status(body: String): CloudStatus? = when (body.lowercase()) {
            "unknown", "nobestmove" -> CloudStatus.UNKNOWN
            "checkmate" -> CloudStatus.CHECKMATE
            "stalemate" -> CloudStatus.STALEMATE
            "invalid board" -> CloudStatus.INVALID
            else -> null
        }

        /** 云库分值：普通 cp；|v| ≥ 29000 左右为杀棋分，原样保留（与引擎 MATE_CP 尺度一致）。 */
        private fun score(s: String?): Int? = s?.trim()?.toIntOrNull()?.coerceIn(-MATE_CP, MATE_CP)

        /** 解析 `move:h2e2,score:1,rank:2,note:! (…),winrate:50.12|move:…`。 */
        fun parseQueryAll(pos: Position, body: String): CloudQuery {
            val fen = Fen.format(pos)
            status(body.trim())?.let { return CloudQuery(fen, it, emptyList()) }
            val moves = ArrayList<CloudMove>()
            for (entry in body.split('|')) {
                val kv = fields(entry)
                val m = kv["move"]?.let(Move::parseOrNull) ?: continue
                if (!pos.isLegal(m) || moves.any { it.move == m }) continue
                moves += CloudMove(
                    move = m,
                    chinese = Notation.toChinese(pos, m),
                    score = score(kv["score"]),
                    rank = kv["rank"]?.trim()?.toIntOrNull() ?: 0,
                    note = kv["note"]?.trim().orEmpty(),
                    winrate = kv["winrate"]?.trim()?.toDoubleOrNull(),
                )
            }
            return CloudQuery(fen, if (moves.isEmpty()) CloudStatus.UNKNOWN else CloudStatus.OK, moves)
        }

        /** 解析 `score:23,depth:30,pv:h2e2|h9g7|…`；主变逐步校验，遇非法着截断。 */
        fun parseQueryPv(pos: Position, body: String): CloudPv {
            val fen = Fen.format(pos)
            status(body.trim())?.let { return CloudPv(fen, it, null, 0, emptyList(), emptyList()) }
            val kv = fields(body, pvAware = true)
            val p = pos.copy()
            val pv = ArrayList<Move>()
            val cn = ArrayList<String>()
            for (t in kv["pv"].orEmpty().split('|')) {
                val m = Move.parseOrNull(t.trim()) ?: break
                if (!p.isLegal(m)) break
                cn += Notation.toChinese(p, m)
                p.makeMove(m)
                pv += m
            }
            val st = if (pv.isEmpty()) CloudStatus.UNKNOWN else CloudStatus.OK
            return CloudPv(fen, st, score(kv["score"]), kv["depth"]?.trim()?.toIntOrNull() ?: 0, pv, cn)
        }

        /**
         * 逗号分隔的 `key:value`。note 中可能含逗号以外的任意字符；
         * querypv 的 pv 值以 `|` 分隔，需整体保留。
         */
        private fun fields(s: String, pvAware: Boolean = false): Map<String, String> {
            val out = HashMap<String, String>()
            if (pvAware) {
                val i = s.indexOf("pv:")
                val head = if (i >= 0) s.substring(0, i) else s
                if (i >= 0) out["pv"] = s.substring(i + 3).trim()
                for (part in head.split(',')) {
                    val c = part.indexOf(':')
                    if (c > 0) out[part.substring(0, c).trim()] = part.substring(c + 1)
                }
                return out
            }
            for (part in s.split(',')) {
                val c = part.indexOf(':')
                if (c > 0) out[part.substring(0, c).trim()] = part.substring(c + 1)
            }
            return out
        }
    }
}
