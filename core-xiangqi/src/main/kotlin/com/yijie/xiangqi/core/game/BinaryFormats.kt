package com.yijie.xiangqi.core.game

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import java.nio.charset.Charset

class FormatException(msg: String) : IllegalArgumentException(msg)

/** 文本编码自动识别：BOM → 严格 UTF-8 → GB18030（兼容 GBK/GB2312）。 */
object TextDecoding {
    val GB18030: Charset = Charset.forName("GB18030")

    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val dec = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        return try {
            dec.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            String(bytes, GB18030)
        }
    }

    fun gb(bytes: ByteArray, offset: Int, len: Int): String {
        if (len <= 0 || offset < 0 || offset >= bytes.size) return ""
        val l = minOf(len, bytes.size - offset)
        return String(bytes, offset, l, GB18030).trimEnd('\u0000').trim()
    }

    fun utf16le(bytes: ByteArray, offset: Int, maxLen: Int): String {
        if (offset >= bytes.size) return ""
        var end = offset
        val limit = minOf(bytes.size, offset + maxLen)
        while (end + 1 < limit && !(bytes[end] == 0.toByte() && bytes[end + 1] == 0.toByte())) end += 2
        return String(bytes, offset, end - offset, Charsets.UTF_16LE).trim()
    }
}

private fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF
private fun le32(b: ByteArray, i: Int): Int =
    u8(b, i) or (u8(b, i + 1) shl 8) or (u8(b, i + 2) shl 16) or (u8(b, i + 3) shl 24)

private fun boardToTree(board: IntArray, side: Side): GameTree {
    // 构造 FEN（宽松校验：允许残局/排局）
    val sb = StringBuilder()
    for (rank in 9 downTo 0) {
        var empty = 0
        for (file in 0..8) {
            val p = board[Square.of(file, rank)]
            if (p == 0) empty++ else {
                if (empty > 0) sb.append(empty)
                empty = 0
                sb.append(Piece.fenChar(p))
            }
        }
        if (empty > 0) sb.append(empty)
        if (rank > 0) sb.append('/')
    }
    sb.append(if (side == Side.RED) " w - - 0 1" else " b - - 0 1")
    return GameTree(sb.toString())
}

/**
 * XQF（象棋演播室）格式解析：支持 v1.0~v1.8 及加密版本，GB18030 注释。
 * 坐标字节 = x * 10 + y（x 为 a..i 列，y 为 0..9 行，0 为红方底线）。
 */
object Xqf {
    private const val HEADER = 0x400
    private val KINDS = "RNBAKABNRCCPPPPP"

    private class Keys(val xy: Int, val xyf: Int, val xyt: Int, val rmkSize: Int, val f32: IntArray)

    private fun square(code: Int): Int? {
        val x = code / 10
        val y = code % 10
        return if (x in 0..8 && y in 0..9) Square.of(x, y) else null
    }

    fun parse(bytes: ByteArray): GameTree {
        if (bytes.size < HEADER || bytes[0] != 'X'.code.toByte() || bytes[1] != 'Q'.code.toByte()) {
            throw FormatException("不是 XQF 文件")
        }
        val version = u8(bytes, 2)
        val keys: Keys? = if (version <= 0x0A) null else initKeys(bytes)
        // 32 子初始位置
        val men = IntArray(32)
        val raw = IntArray(32) { u8(bytes, 16 + it) }
        if (keys == null) {
            for (i in 0 until 32) men[i] = raw[i]
        } else {
            for (i in 0 until 32) {
                if (version >= 12) men[(keys.xy + i + 1) and 0x1F] = raw[i] else men[i] = raw[i]
            }
            for (i in 0 until 32) {
                men[i] = (men[i] - keys.xy) and 0xFF
                if (men[i] > 89) men[i] = 0xFF
            }
        }
        val board = IntArray(90)
        for (side in 0..1) for (k in 0 until 16) {
            val code = men[side * 16 + k]
            if (code == 0xFF) continue
            val sq = square(code) ?: continue
            val t = PieceType.fromFenChar(KINDS[k])!!
            board[sq] = Piece.of(if (side == 0) Side.RED else Side.BLACK, t)
        }
        // 走子方：按首着棋子颜色推断，默认红先
        val res = u8(bytes, 0x33)
        val title = TextDecoding.gb(bytes, 0x51, u8(bytes, 0x50))
        val event = TextDecoding.gb(bytes, 0xD1, u8(bytes, 0xD0))
        val date = TextDecoding.gb(bytes, 0x111, u8(bytes, 0x110))
        val place = TextDecoding.gb(bytes, 0x121, u8(bytes, 0x120))
        val red = TextDecoding.gb(bytes, 0x131, u8(bytes, 0x130))
        val black = TextDecoding.gb(bytes, 0x141, u8(bytes, 0x140))

        val data = bytes.copyOfRange(HEADER, bytes.size)
        if (keys != null) {
            for (i in data.indices) data[i] = ((u8(data, i) - keys.f32[(HEADER + i) % 32]) and 0xFF).toByte()
        }
        val reader = Reader(data, version, keys)

        // 推断先手：尝试红先，若首着棋子为黑则黑先
        val firstSide = reader.peekFirstMoverSide(board) ?: Side.RED
        val tree = boardToTree(board, firstSide)
        if (title.isNotEmpty()) tree.headers["Title"] = title
        if (event.isNotEmpty()) tree.headers["Event"] = event
        if (date.isNotEmpty()) tree.headers["Date"] = date
        if (place.isNotEmpty()) tree.headers["Site"] = place
        if (red.isNotEmpty()) tree.headers["Red"] = red
        if (black.isNotEmpty()) tree.headers["Black"] = black
        tree.headers["Result"] = when (res) { 1 -> "1-0"; 2 -> "0-1"; 3, 4 -> "1/2-1/2"; else -> "*" }

        // 首记录：初始注释
        val init = reader.readRecord()
        if (init != null) tree.root.comment = init.comment
        if (init != null && init.hasNext) reader.readSteps(tree, tree.root)
        return tree
    }

    private fun initKeys(b: ByteArray): Keys {
        val keyMask = u8(b, 3)
        val keyOrA = u8(b, 8)
        val keyOrB = u8(b, 9)
        val keyOrC = u8(b, 10)
        val keyOrD = u8(b, 11)
        val keysSum = u8(b, 12)
        val hXY = u8(b, 13)
        val hXYf = u8(b, 14)
        val hXYt = u8(b, 15)
        fun f(k: Int, mul: Int) = (((((k * k) * 3 + 9) * 3 + 8) * 2 + 1) * 3 + 8) * mul and 0xFF
        val xy = f(hXY, hXY)
        val xyf = f(hXYf, xy)
        val xyt = f(hXYt, xyf)
        val wKey = keysSum * 256 + hXY
        val rmk = ((wKey % 32000) + 767) and 0xFFFF
        val fk = intArrayOf((keysSum and keyMask) or keyOrA, (hXY and keyMask) or keyOrB, (hXYf and keyMask) or keyOrC, (hXYt and keyMask) or keyOrD)
        val copyright = "[(C) Copyright Mr. Dong Shiwei.]".toByteArray(Charsets.US_ASCII)
        val f32 = IntArray(32) { (copyright[it].toInt() and 0xFF) and fk[it % 4] }
        return Keys(xy, xyf, xyt, rmk, f32)
    }

    private class Record(val from: Int, val to: Int, val hasNext: Boolean, val hasVar: Boolean, val comment: String?)

    private class Reader(val data: ByteArray, val version: Int, val keys: Keys?) {
        var idx = 0

        fun readRecord(): Record? {
            if (idx + 4 > data.size) return null
            val b0 = u8(data, idx)
            val b1 = u8(data, idx + 1)
            var b2 = u8(data, idx + 2)
            idx += 4
            val hasNext: Boolean
            val hasVar: Boolean
            var len = 0
            val from: Int
            val to: Int
            if (version <= 0x0A) {
                hasNext = (b2 and 0xF0) != 0
                hasVar = (b2 and 0x0F) != 0
                if (idx + 4 <= data.size) { len = le32(data, idx); idx += 4 }
                from = (b0 - 0x18) and 0xFF
                to = (b1 - 0x20) and 0xFF
            } else {
                b2 = b2 and 0xE0
                hasNext = (b2 and 0x80) != 0
                hasVar = (b2 and 0x40) != 0
                if ((b2 and 0x20) != 0 && idx + 4 <= data.size) {
                    len = le32(data, idx) - keys!!.rmkSize
                    idx += 4
                }
                from = (b0 - 0x18 - keys!!.xyf) and 0xFF
                to = (b1 - 0x20 - keys.xyt) and 0xFF
            }
            var comment: String? = null
            if (len > 0 && len < 1_000_000 && idx + len <= data.size) {
                comment = String(data, idx, len, TextDecoding.GB18030).trimEnd('\u0000').trim().ifEmpty { null }
                idx += len
            } else if (len > 0) {
                idx = data.size
            }
            return Record(from, to, hasNext, hasVar, comment)
        }

        fun peekFirstMoverSide(board: IntArray): Side? {
            val save = idx
            val init = readRecord()
            var side: Side? = null
            if (init != null && init.hasNext) {
                val r = readRecord()
                if (r != null) {
                    val sq = square(r.from)
                    if (sq != null && board[sq] != 0) side = Piece.side(board[sq])
                }
            }
            idx = save
            return side
        }

        /** 深度优先读取：读取 parent 之后的一着，并递归处理后续与变着。 */
        fun readSteps(tree: GameTree, parent: GameNode?) {
            // 主线循环，变着递归。parent == null 表示该分支因非法着法被丢弃，仍需消费记录以保持流对齐。
            var cur = parent
            while (true) {
                val rec = readRecord() ?: return
                val fromSq = square(rec.from)
                val toSq = square(rec.to)
                var node: GameNode? = null
                if (cur != null) {
                    if (fromSq != null && toSq != null && cur.position().isLegal(Move(fromSq, toSq))) {
                        node = tree.addMove(cur, Move(fromSq, toSq))
                        rec.comment?.let { node.comment = it }
                    } else {
                        tree.skippedMoves++
                    }
                }
                if (rec.hasNext) {
                    if (rec.hasVar) {
                        readSteps(tree, node)
                        continue // 变着以 cur 为父
                    }
                    cur = node
                    continue
                }
                if (rec.hasVar) continue
                return
            }
        }
    }
}

/**
 * 象棋桥 CBR（单局）/ CBL（棋谱库）格式解析。文本为 UTF-16LE。
 * 棋盘数组按行自上（黑方底线）而下存放；坐标 p：x = p % 9，y = 9 - p / 9。
 */
object Cbr {
    private val PIECES = mapOf(
        0x11 to Piece.R_ROOK, 0x12 to Piece.R_HORSE, 0x13 to Piece.R_ELEPHANT, 0x14 to Piece.R_ADVISOR,
        0x15 to Piece.R_KING, 0x16 to Piece.R_CANNON, 0x17 to Piece.R_PAWN,
        0x21 to Piece.B_ROOK, 0x22 to Piece.B_HORSE, 0x23 to Piece.B_ELEPHANT, 0x24 to Piece.B_ADVISOR,
        0x25 to Piece.B_KING, 0x26 to Piece.B_CANNON, 0x27 to Piece.B_PAWN,
    )
    private val RECORD_MAGIC = "CCBridge Record".toByteArray(Charsets.US_ASCII)
    private val LIB_MAGIC = "CCBridgeLibrary".toByteArray(Charsets.US_ASCII)
    private const val CBL_RECORD = 4096

    fun isCbr(b: ByteArray) = startsWith(b, 0, RECORD_MAGIC)
    fun isCbl(b: ByteArray) = startsWith(b, 0, LIB_MAGIC)

    private fun startsWith(b: ByteArray, off: Int, magic: ByteArray): Boolean {
        if (b.size < off + magic.size) return false
        for (i in magic.indices) if (b[off + i] != magic[i]) return false
        return true
    }

    private fun sq(p: Int): Int? = if (p in 0..89) Square.of(p % 9, 9 - p / 9) else null

    fun parse(bytes: ByteArray, offset: Int = 0): GameTree {
        val b = bytes
        if (!startsWith(b, offset, RECORD_MAGIC)) throw FormatException("不是 CBR 记录")
        if (b.size < offset + 2214) throw FormatException("CBR 记录过短")
        val title = TextDecoding.utf16le(b, offset + 180, 128)
        val event = TextDecoding.utf16le(b, offset + 692, 64)
        val red = TextDecoding.utf16le(b, offset + 1076, 64)
        val black = TextDecoding.utf16le(b, offset + 1300, 64)
        val result = u8(b, offset + 2076)
        val moveSide = u8(b, offset + 2116) or (u8(b, offset + 2117) shl 8)
        val board = IntArray(90)
        for (y in 0 until 10) for (x in 0 until 9) {
            val v = u8(b, offset + 2120 + y * 9 + x)
            PIECES[v]?.let { board[Square.of(x, 9 - y)] = it }
        }
        val tree = boardToTree(board, if (moveSide == 1) Side.RED else Side.BLACK)
        if (title.isNotEmpty()) tree.headers["Title"] = title
        if (event.isNotEmpty()) tree.headers["Event"] = event
        if (red.isNotEmpty()) tree.headers["Red"] = red
        if (black.isNotEmpty()) tree.headers["Black"] = black
        tree.headers["Result"] = when (result) { 1 -> "1-0"; 2 -> "0-1"; 3, 4 -> "1/2-1/2"; else -> "*" }
        val r = R(b, offset + 2214)
        // 初始注释
        if (r.has(4)) {
            val aLen = r.int()
            if (aLen != 0 && r.has(4)) {
                val len = r.int()
                tree.root.comment = r.str(len)
            }
        }
        readSteps(r, tree, tree.root)
        return tree
    }

    private class R(val b: ByteArray, var i: Int) {
        val end = b.size
        fun has(n: Int) = i + n <= end
        fun int(): Int { val v = le32(b, i); i += 4; return v }
        fun str(len: Int): String? {
            if (len <= 0 || !has(len)) { if (len > 0) i = end; return null }
            val s = TextDecoding.utf16le(b, i, len)
            i += len
            return s.ifEmpty { null }
        }
    }

    private fun readSteps(r: R, tree: GameTree, parent: GameNode?) {
        var cur = parent
        while (true) {
            if (!r.has(4)) return
            val mark = u8(r.b, r.i)
            val from = u8(r.b, r.i + 2)
            val to = u8(r.b, r.i + 3)
            if (mark == 0 && u8(r.b, r.i + 1) == 0 && from == 0 && to == 0) return
            r.i += 4
            val hasNext = (mark and 0x01) == 0
            val hasVar = (mark and 0x02) != 0
            val comment = if ((mark and 0x04) != 0 && r.has(4)) r.str(r.int()) else null
            val f = sq(from)
            val t = sq(to)
            var node: GameNode? = null
            if (cur != null) {
                if (f != null && t != null && cur.position().isLegal(Move(f, t))) {
                    node = tree.addMove(cur, Move(f, t))
                    if (comment != null) node.comment = comment
                } else {
                    tree.skippedMoves++
                }
            }
            if (hasNext && hasVar) {
                readSteps(r, tree, node)
                continue // 变着与本着同父 cur
            }
            if (hasNext) { cur = node; continue }
            if (hasVar) continue
            return
        }
    }

    /** 解析 CBL 棋谱库，返回（库名, 对局列表）。单局解析失败将被跳过并计入 failures。 */
    fun parseLibrary(bytes: ByteArray): CblLibrary {
        if (!isCbl(bytes)) throw FormatException("不是 CBL 文件")
        val count = le32(bytes, 60)
        val name = TextDecoding.utf16le(bytes, 64, 512)
        val start = when {
            count <= 128 -> 101952
            count <= 256 -> 137280
            count <= 384 -> 151080
            count <= 512 -> 207936
            else -> 349248
        }
        val games = ArrayList<GameTree>()
        var failures = 0
        val errors = ArrayList<String>()
        var idx = indexOf(bytes, RECORD_MAGIC, start)
        while (idx >= 0 && idx + 2214 <= bytes.size) {
            try {
                games += parse(bytes, idx)
            } catch (e: IllegalArgumentException) {
                failures++
                errors += "@$idx: ${e.message}"
            }
            idx += CBL_RECORD
            if (idx < bytes.size && !startsWith(bytes, idx, RECORD_MAGIC)) idx = indexOf(bytes, RECORD_MAGIC, idx)
        }
        return CblLibrary(name, count, games, failures, errors)
    }

    private fun indexOf(b: ByteArray, magic: ByteArray, from: Int): Int {
        var i = maxOf(0, from)
        while (i + magic.size <= b.size) {
            if (startsWith(b, i, magic)) return i
            i++
        }
        return -1
    }
}

data class CblLibrary(val name: String, val declaredCount: Int, val games: List<GameTree>, val failures: Int, val errors: List<String> = emptyList())

/** 纯文本中文棋谱（无 PGN 结构）：按顺序抽取着法并逐步校验。 */
object TextGame {
    private val FEN_RE = Regex("([rnbakcpheRNBAKCPHE1-9]+/){9}[rnbakcpheRNBAKCPHE1-9]+(\\s+[wbr])?")
    private val MOVE_RE = Regex(
        "[前中后後一二三四五车車俥马馬傌炮砲包相象仕士帅帥将將兵卒][一二三四五六七八九1-9１-９前中后後车車俥马馬傌炮砲包兵卒相象仕士帅帥将將][进進退平][一二三四五六七八九1-9１-９]" +
            "|[A-Ia-i][0-9]-?[A-Ia-i][0-9]"
    )

    fun parse(text: String): GameTree {
        val fen = FEN_RE.find(text)?.value
        val startFen = if (fen != null) Fen.format(Fen.parse(if (fen.contains(' ')) fen else "$fen w", strict = false)) else Position.START_FEN
        val body = if (fen != null) text.replace(fen, " ") else text
        val tree = GameTree(startFen)
        var cur = tree.root
        for (m in MOVE_RE.findAll(body)) {
            val pos = cur.position()
            val mv = com.yijie.xiangqi.core.Notation.parseAny(pos, m.value)
                ?: throw FormatException("第 ${cur.ply + 1} 手无法解析 \"${m.value}\" @ ${cur.fen}")
            cur = tree.addMove(cur, mv)
        }
        if (fen == null && tree.root.children.isEmpty()) throw FormatException("文本中未找到着法或 FEN")
        return tree
    }
}

/** 统一导入入口：按魔数/扩展名识别 XQF、CBR、CBL、PGN、FEN、中文文本。OBK 由数据层处理。 */
object GameImporter {
    data class Result(val games: List<GameTree>, val format: String, val failures: Int = 0)

    fun import(bytes: ByteArray, fileName: String = ""): Result {
        val lower = fileName.lowercase()
        if (bytes.size >= 0x400 && bytes[0] == 'X'.code.toByte() && bytes[1] == 'Q'.code.toByte()) {
            return Result(listOf(Xqf.parse(bytes)), "XQF")
        }
        if (Cbr.isCbl(bytes)) {
            val lib = Cbr.parseLibrary(bytes)
            return Result(lib.games, "CBL", lib.failures)
        }
        if (Cbr.isCbr(bytes)) return Result(listOf(Cbr.parse(bytes)), "CBR")
        if (bytes.size >= 16 && String(bytes, 0, 15, Charsets.US_ASCII) == "SQLite format 3") {
            throw FormatException("OBK/SQLite 开局库需通过开局库导入功能处理")
        }
        val text = TextDecoding.decode(bytes)
        return importText(text)
    }

    fun importText(text: String): Result {
        val t = text.trim()
        if (DhtmlXq.isDhtmlXq(t)) {
            return Result(listOf(DhtmlXq.parse(t)), "DHTMLXQ")
        }
        // 单行 FEN
        Fen.parseOrNull(t)?.let { return Result(listOf(GameTree(Fen.format(it))), "FEN") }
        if (t.lines().size == 1) {
            runCatching { Fen.parse(t, strict = false) }.getOrNull()?.let { return Result(listOf(GameTree(Fen.format(it))), "FEN") }
        }
        val looksPgn = t.contains(Regex("\\[\\w+\\s+\"")) || t.contains(Regex("(^|\\s)1\\s*\\."))
        if (looksPgn) {
            val games = runCatching { Pgn.parseAll(t) }.getOrNull()
            if (!games.isNullOrEmpty()) return Result(games, "PGN")
        }
        return Result(listOf(TextGame.parse(t)), "TEXT")
    }
}
