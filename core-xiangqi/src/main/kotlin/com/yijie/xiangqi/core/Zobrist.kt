package com.yijie.xiangqi.core

/**
 * 64-bit Zobrist 哈希。使用固定种子的 SplitMix64 生成，保证 App、管线、测试三端完全一致（可复现、可持久化）。
 */
object Zobrist {
    val pieceKeys: Array<LongArray>
    val sideKey: Long

    init {
        var state = 0x59494A4945L // "YIJIE"
        fun next(): Long {
            state += -0x61c8864680b583ebL
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }
        pieceKeys = Array(14) { LongArray(90) { next() } }
        sideKey = next()
    }

    fun key(piece: Int, sq: Int): Long = pieceKeys[Piece.index(piece)][sq]

    /** 从头计算局面哈希（黑方走棋时异或 sideKey）。 */
    fun compute(board: IntArray, sideToMove: Side): Long {
        var h = 0L
        for (sq in 0 until 90) {
            val p = board[sq]
            if (p != 0) h = h xor key(p, sq)
        }
        if (sideToMove == Side.BLACK) h = h xor sideKey
        return h
    }

    /** 左右镜像局面的哈希。 */
    fun computeMirrored(board: IntArray, sideToMove: Side): Long {
        var h = 0L
        for (sq in 0 until 90) {
            val p = board[sq]
            if (p != 0) h = h xor key(p, Square.mirror(sq))
        }
        if (sideToMove == Side.BLACK) h = h xor sideKey
        return h
    }
}
