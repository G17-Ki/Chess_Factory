package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.game.Cbr
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.core.game.Xqf
import java.io.File

/** 语料中的一盘棋（主线已逐步校验合法）。 */
data class CorpusGame(
    val source: String,
    val category: String,
    val title: String,
    val event: String,
    val date: String,
    val red: String,
    val black: String,
    val result: String,
    val startFen: String,
    val moves: List<Move>,
    /** 带变化与注释的原始树（XQF/CBL），PGN 为 null。 */
    val tree: GameTree? = null,
    val file: String = "",
) {
    val isStandardStart: Boolean get() = startFen.substringBefore(' ') == Position.START_FEN.substringBefore(' ')

    /** 用于去重的指纹：起始局面 + 全部着法。 */
    fun fingerprint(): Long {
        var h = startFen.substringBefore(' ').hashCode().toLong() * 1_000_003L
        for (m in moves) h = h * 31 + m.packed
        return h
    }
}

/** 读入时被规则校验门拒绝的统计。 */
class ImportStats {
    var games = 0
    var accepted = 0
    var truncated = 0
    var rejectedMoves = 0
    var failedFiles = 0
    var duplicates = 0
}

/**
 * 流式读取多局合一的 ICCS PGN（如 WXF-41743games.pgns，约 100MB），不整读入内存。
 * 每一步都用规则内核校验；遇到非法着即截断该局（截断位置之后的着法不入库）。
 */
object IccsPgnReader {
    private val tagRe = Regex("""^\[(\w+)\s+"(.*)"\]\s*$""")
    private val moveRe = Regex("""\b([A-Ia-i])(\d)-?([A-Ia-i])(\d)\b""")

    fun read(file: File, source: String, stats: ImportStats, limit: Int = Int.MAX_VALUE, sink: (CorpusGame) -> Unit) {
        val headers = LinkedHashMap<String, String>()
        val body = StringBuilder()
        var count = 0
        fun flush() {
            if (headers.isEmpty() && body.isEmpty()) return
            if (count < limit) {
                stats.games++
                build(headers, body, source, stats)?.let { count++; sink(it) }
            }
            headers.clear(); body.setLength(0)
        }
        file.bufferedReader(Charsets.UTF_8).useLines { seq ->
            for (raw in seq) {
                if (count >= limit) break
                val line = raw.trim()
                if (line.startsWith("[")) {
                    if (body.isNotBlank()) flush()
                    tagRe.find(line)?.let { headers[it.groupValues[1]] = it.groupValues[2] }
                } else if (line.isNotEmpty()) {
                    body.append(line).append(' ')
                }
            }
        }
        flush()
    }

    private fun build(h: Map<String, String>, body: CharSequence, source: String, stats: ImportStats): CorpusGame? {
        val fen = h["FEN"]?.takeIf { it.isNotBlank() } ?: Position.START_FEN
        val pos = try { Fen.parse(fen, strict = false) } catch (e: Exception) { stats.failedFiles++; return null }
        val moves = ArrayList<Move>()
        var illegal = false
        for (mr in moveRe.findAll(body)) {
            val (f1, r1, f2, r2) = mr.destructured
            val m = Move.parseOrNull("${f1.lowercase()}$r1${f2.lowercase()}$r2")
            if (m == null || !pos.isLegal(m)) { illegal = true; break }
            pos.makeMove(m)
            moves += m
        }
        if (illegal) { stats.truncated++; stats.rejectedMoves++ }
        if (moves.isEmpty()) return null
        stats.accepted++
        return CorpusGame(
            source = source,
            category = h["Event"]?.takeIf { it != "-" } ?: "",
            title = listOfNotNull(h["Red"], h["Black"]).joinToString(" vs "),
            event = h["Event"]?.takeIf { it != "-" } ?: "",
            date = h["Date"]?.takeIf { it != "-" } ?: "",
            red = h["Red"]?.takeIf { it != "-" } ?: "",
            black = h["Black"]?.takeIf { it != "-" } ?: "",
            result = normalizeResult(h["Result"]),
            startFen = Fen.format(Fen.parse(fen, strict = false)),
            moves = moves,
        )
    }

    fun normalizeResult(r: String?): String = when (r?.trim()) {
        "1-0" -> "1-0"
        "0-1" -> "0-1"
        "1/2-1/2", "½-½", "0.5-0.5" -> "1/2-1/2"
        else -> "*"
    }
}

/**
 * “ccf0” 摆子文件（.QP，绝对精妙杀局 4000 局所用）：
 * 头 `ccf0` + 0x20 + 棋子数 n，随后 n 个三元组 (棋子码, 列 0..8, 行 0..9)。
 * 棋子码 0..6 = 黑 将士象车马炮卒，7..13 = 红 帅仕相车马炮兵；行 0 为红方底线。文件不含着法，默认红先。
 */
object QpPosition {
    private const val LETTERS = "kabrncp"

    fun toFen(b: ByteArray, redToMove: Boolean = true): String? {
        if (b.size < 6 || b[0] != 'c'.code.toByte() || b[1] != 'c'.code.toByte() || b[2] != 'f'.code.toByte()) return null
        val n = b[5].toInt() and 0xff
        if (b.size < 6 + 3 * n || n < 2) return null
        val board = Array(10) { CharArray(9) { ' ' } }
        for (i in 0 until n) {
            val code = b[6 + 3 * i].toInt() and 0xff
            val x = b[7 + 3 * i].toInt() and 0xff
            val y = b[8 + 3 * i].toInt() and 0xff
            if (code > 13 || x > 8 || y > 9 || board[y][x] != ' ') return null
            val ch = LETTERS[code % 7]
            board[y][x] = if (code >= 7) ch.uppercaseChar() else ch
        }
        val rows = (9 downTo 0).joinToString("/") { y ->
            val sb = StringBuilder(); var empty = 0
            for (x in 0..8) {
                val c = board[y][x]
                if (c == ' ') empty++ else { if (empty > 0) sb.append(empty); empty = 0; sb.append(c) }
            }
            if (empty > 0) sb.append(empty)
            sb.toString()
        }
        if (rows.count { it == 'K' } != 1 || rows.count { it == 'k' } != 1) return null
        return "$rows ${if (redToMove) 'w' else 'b'} - - 0 1"
    }
}

/** 递归读取目录中的 XQF / CBL / QP 棋谱。分类取相对目录的前两级。 */
object BinaryCorpusReader {
    fun read(root: File, source: String, stats: ImportStats, filter: (File) -> Boolean = { true }, sink: (CorpusGame) -> Unit) {
        if (!root.exists()) return
        val files = root.walkTopDown().filter { it.isFile && filter(it) }.sortedBy { it.path }.toList()
        for (f in files) {
            val ext = f.extension.lowercase()
            if (ext != "xqf" && ext != "cbl" && ext != "cbr" && ext != "qp") continue
            val rel = f.relativeTo(root).path
            val category = rel.split(File.separatorChar).dropLast(1).joinToString("/")
            val bytes = try { f.readBytes() } catch (e: Exception) { stats.failedFiles++; continue }
            if (ext == "qp") {
                stats.games++
                val fen = QpPosition.toFen(bytes)
                val ok = fen != null && runCatching { Fen.parse(fen, strict = false) }.isSuccess
                if (!ok) { stats.failedFiles++; continue }
                stats.accepted++
                sink(CorpusGame(source, category, f.nameWithoutExtension, "", "", "", "", "*", fen!!, emptyList(), null, f.path))
                continue
            }
            val trees: List<GameTree> = try {
                when (ext) {
                    "xqf" -> listOf(Xqf.parse(bytes))
                    "cbr" -> listOf(Cbr.parse(bytes))
                    else -> Cbr.parseLibrary(bytes).also { stats.failedFiles += it.failures }.games
                }
            } catch (e: Exception) {
                stats.failedFiles++; continue
            }
            for ((idx, t) in trees.withIndex()) {
                stats.games++
                val g = fromTree(t, source, category, f, if (trees.size > 1) idx else -1, stats) ?: continue
                sink(g)
            }
        }
    }

    fun fromTree(t: GameTree, source: String, category: String, f: File, idx: Int, stats: ImportStats): CorpusGame? {
        stats.rejectedMoves += t.skippedMoves
        if (t.skippedMoves > 0) stats.truncated++
        // GameTree.addMove 已逐步校验合法；这里再独立复核一次主线
        val pos = try { Fen.parse(t.startFen, strict = false) } catch (e: Exception) { stats.failedFiles++; return null }
        val moves = ArrayList<Move>()
        for (m in t.mainlineMoves()) {
            if (!pos.isLegal(m)) { stats.rejectedMoves++; break }
            pos.makeMove(m); moves += m
        }
        stats.accepted++
        val h = t.headers
        val fileTitle = f.nameWithoutExtension
        return CorpusGame(
            source = source,
            category = category,
            title = (h["Title"]?.takeIf { it.isNotBlank() && idx >= 0 } ?: fileTitle).trim(),
            event = h["Event"].orEmpty().trim(),
            date = h["Date"].orEmpty().trim(),
            red = h["Red"].orEmpty().trim(),
            black = h["Black"].orEmpty().trim(),
            result = IccsPgnReader.normalizeResult(h["Result"]),
            startFen = Fen.format(Fen.parse(t.startFen, strict = false)),
            moves = moves,
            tree = t,
            file = f.path + if (idx >= 0) "#$idx" else "",
        )
    }
}
