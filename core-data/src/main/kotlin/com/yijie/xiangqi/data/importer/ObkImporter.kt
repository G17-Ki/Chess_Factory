package com.yijie.xiangqi.data.importer

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import com.yijie.xiangqi.core.game.TextDecoding
import com.yijie.xiangqi.data.db.SqlDb
import com.yijie.xiangqi.data.db.SqlType

/** OBK 开局库无法读取。 */
class ObkException(msg: String) : IllegalArgumentException(msg)

/** OBK 中一条着法记录（已按规则内核校验合法）。win/draw/lost 为原库计数（着法执行方视角）。 */
data class ObkEdge(
    val obkKey: Long,
    val fen: String,
    val move: Move,
    val chinese: String,
    val toFen: String,
    val score: Int,
    val win: Int,
    val draw: Int,
    val lost: Int,
    val memo: String?,
    val ply: Int,
) {
    val weight: Int get() = win + draw + lost
}

/** 从根到叶的一条变化。 */
data class ObkLine(val moves: List<Move>, val chinese: List<String>, val weight: Int)

data class ObkBook(
    val edges: List<ObkEdge>,
    val lines: List<ObkLine>,
    val positions: Int,
    val rows: Int,
    /** 不合法（规则内核拒绝）而被丢弃的记录数。 */
    val illegal: Int,
    /** vkey 为 NULL / 类型错误 / vmove 越界等无法解码的记录数。 */
    val undecodable: Int,
    val disabled: Int,
) {
    val startFen: String get() = Position.START_FEN
}

/**
 * OBK（象棋桥 / 兵河五四的 SQLite 开局库，表 bhobk）导入，移植自 ~/xq_build/openbook。
 *
 * - vkey：64 位 Zobrist 局面键。原库以有符号 INTEGER 存储，≥2^63 的键以 REAL（IEEE 位模式）存储，NULL 跳过；
 * - 键 = 对每个棋子异或 ZT[kind][mailbox]，mailbox = ((r+3)<<4)|(c+3)，r 为自黑方底线起的行；红方走棋时再异或 ZP；
 * - vmove：16 位，高字节为起点 mailbox，低字节为终点 mailbox；
 * - 从初始局面出发，沿 vvalid=1 的着法广度优先遍历（不可达局面无从还原，忽略），每着都经 [Position.isLegal] 校验。
 */
class ObkImporter(
    private val maxPlies: Int = 40,
    private val maxPositions: Int = 200_000,
    private val maxLines: Int = 5_000,
) {

    fun import(db: SqlDb, startFen: String = Position.START_FEN): ObkBook {
        if ("bhobk" !in db.tables().map { it.lowercase() }) throw ObkException("不是 OBK 开局库（缺少 bhobk 表）")
        val cols = db.columns("bhobk")
        val need = setOf("vkey", "vmove", "vscore", "vwin", "vdraw", "vlost", "vvalid")
        val missing = need - cols
        if (missing.isNotEmpty()) throw ObkException("OBK 缺少列 $missing")
        val hasMemo = "vmemo" in cols

        data class Row(val move: Int, val score: Int, val win: Int, val draw: Int, val lost: Int, val valid: Boolean, val memo: ByteArray?)

        val byKey = HashMap<Long, MutableList<Row>>()
        var rows = 0
        var undecodable = 0
        db.forEach(
            "SELECT vkey, vmove, vscore, vwin, vdraw, vlost, vvalid${if (hasMemo) ", vmemo" else ""} FROM bhobk ORDER BY id",
        ) { r ->
            rows++
            val key = when (r.type(0)) {
                SqlType.INTEGER -> r.long(0)
                SqlType.REAL -> java.lang.Double.doubleToRawLongBits(r.double(0))
                else -> { undecodable++; return@forEach }
            }
            if (r.type(1) != SqlType.INTEGER) { undecodable++; return@forEach }
            val memo = if (hasMemo && !r.isNull(7)) (if (r.type(7) == SqlType.BLOB) r.blob(7) else r.string(7)?.toByteArray()) else null
            byKey.getOrPut(key) { ArrayList(2) } += Row(
                r.int(1), r.intOrNull(2) ?: 0, r.intOrNull(3) ?: 0, r.intOrNull(4) ?: 0, r.intOrNull(5) ?: 0,
                (r.intOrNull(6) ?: 0) == 1, memo,
            )
        }

        val edges = ArrayList<ObkEdge>()
        val seen = HashSet<Long>()
        var illegal = 0
        var disabled = 0
        val queue = ArrayDeque<Pair<Position, Int>>()
        queue += Fen.parse(startFen, strict = false) to 0
        val children = HashMap<Long, MutableList<Pair<ObkEdge, Long>>>()
        val root = key(queue.first().first)
        while (queue.isNotEmpty() && seen.size < maxPositions) {
            val (pos, ply) = queue.removeFirst()
            val k = key(pos)
            // 只统计 / 展开步数上限以内的局面（BFS 保证先以最小步数到达）
            if (ply >= maxPlies) continue
            if (!seen.add(k)) continue
            val group = byKey[k] ?: continue
            val moved = HashSet<Move>()
            for (row in group) {
                if (!row.valid) { disabled++; continue }
                val m = decodeMove(row.move)
                if (m == null) { undecodable++; continue }
                if (!pos.isLegal(m)) { illegal++; continue }
                if (!moved.add(m)) continue
                val next = pos.copy().also { it.makeMove(m) }
                val e = ObkEdge(
                    obkKey = k, fen = Fen.format(pos), move = m, chinese = Notation.toChinese(pos, m), toFen = Fen.format(next),
                    score = row.score, win = row.win, draw = row.draw, lost = row.lost,
                    memo = row.memo?.let { decodeMemo(it) }, ply = ply,
                )
                edges += e
                children.getOrPut(k) { ArrayList() } += e to key(next)
                queue += next to ply + 1
            }
        }
        return ObkBook(edges, buildLines(root, children), seen.size, rows, illegal, undecodable, disabled)
    }

    /** 由边构造根到叶的变化（DFS，避免环；按权重优先，最多 [maxLines] 条）。 */
    private fun buildLines(root: Long, children: Map<Long, List<Pair<ObkEdge, Long>>>): List<ObkLine> {
        val out = ArrayList<ObkLine>()
        val pathKeys = HashSet<Long>()
        val moves = ArrayList<Move>()
        val cn = ArrayList<String>()
        var minWeight = Int.MAX_VALUE
        fun walk(k: Long) {
            if (out.size >= maxLines) return
            val next = children[k]?.filter { it.second !in pathKeys }?.sortedByDescending { it.first.weight }.orEmpty()
            if (next.isEmpty()) {
                if (moves.isNotEmpty()) out += ObkLine(moves.toList(), cn.toList(), if (minWeight == Int.MAX_VALUE) 0 else minWeight)
                return
            }
            for ((e, to) in next) {
                val saved = minWeight
                pathKeys += to
                moves += e.move; cn += e.chinese
                minWeight = minOf(minWeight, e.weight)
                walk(to)
                moves.removeAt(moves.size - 1); cn.removeAt(cn.size - 1)
                pathKeys -= to
                minWeight = saved
                if (out.size >= maxLines) return
            }
        }
        pathKeys += root
        walk(root)
        return out
    }

    companion object {
        private val ZT: Array<LongArray> = Array(14) { kind ->
            val hex = ObkZobristTable.KINDS[kind]
            LongArray(90) { sq -> java.lang.Long.parseUnsignedLong(hex.substring(sq * 16, sq * 16 + 16), 16) }
        }

        /** OBK 约定的局面键（与本项目 Zobrist 无关）。 */
        fun key(pos: Position): Long {
            var k = 0L
            for (sq in 0 until 90) {
                val p = pos.board[sq]
                if (p == 0) continue
                val kind = Piece.type(p).ordinal + if (p < 0) 7 else 0
                k = k xor ZT[kind][sq]
            }
            if (pos.sideToMove == Side.RED) k = k xor ObkZobristTable.PLAYER
            return k
        }

        /** 16 位 mailbox 着法 → [Move]；越界返回 null。 */
        fun decodeMove(v: Int): Move? {
            if (v !in 0..0xFFFF) return null
            val fr = ((v shr 12) and 15) - 3
            val fc = ((v shr 8) and 15) - 3
            val tr = ((v shr 4) and 15) - 3
            val tc = (v and 15) - 3
            if (fr !in 0..9 || tr !in 0..9 || fc !in 0..8 || tc !in 0..8) return null
            return Move(Square.of(fc, 9 - fr), Square.of(tc, 9 - tr))
        }

        fun encodeMove(m: Move): Int {
            fun mb(sq: Int) = ((9 - Square.rank(sq) + 3) shl 4) or (Square.file(sq) + 3)
            return (mb(m.from) shl 8) or mb(m.to)
        }

        /** vmemo 为 GBK（偶见 UTF-8）文本，去掉结尾 NUL。 */
        fun decodeMemo(b: ByteArray): String? {
            var n = b.size
            while (n > 0 && b[n - 1] == 0.toByte()) n--
            if (n == 0) return null
            return TextDecoding.decode(b.copyOf(n)).trim().ifEmpty { null }
        }
    }
}
