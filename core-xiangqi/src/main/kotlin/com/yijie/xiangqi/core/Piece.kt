package com.yijie.xiangqi.core

/** 红黑双方。 */
enum class Side {
    RED, BLACK;

    val opponent: Side get() = if (this == RED) BLACK else RED
    val sign: Int get() = if (this == RED) 1 else -1
    val chineseName: String get() = if (this == RED) "红方" else "黑方"
    val short: String get() = if (this == RED) "红" else "黑"
}

/** 七种兵种。ordinal 顺序与 [Piece] 编码一致（编码 = ordinal + 1）。 */
enum class PieceType(val fenChar: Char, val redName: Char, val blackName: Char, val wxf: Char, val value: Int) {
    KING('k', '帅', '将', 'K', 10000),
    ADVISOR('a', '仕', '士', 'A', 200),
    ELEPHANT('b', '相', '象', 'E', 200),
    HORSE('n', '马', '马', 'H', 400),
    ROOK('r', '车', '车', 'R', 900),
    CANNON('c', '炮', '炮', 'C', 450),
    PAWN('p', '兵', '卒', 'P', 100);

    fun nameFor(side: Side): Char = if (side == Side.RED) redName else blackName

    companion object {
        fun fromFenChar(c: Char): PieceType? = when (c.lowercaseChar()) {
            'k' -> KING
            'a' -> ADVISOR
            'b', 'e' -> ELEPHANT
            'n', 'h' -> HORSE
            'r' -> ROOK
            'c' -> CANNON
            'p' -> PAWN
            else -> null
        }
    }
}

/**
 * 棋子以 Int 编码：0 = 空；红方 1..7；黑方 -1..-7（绝对值 = [PieceType.ordinal] + 1）。
 * 以纯函数方式操作，避免对象分配，便于高速走法生成。
 */
object Piece {
    const val EMPTY = 0
    const val R_KING = 1
    const val R_ADVISOR = 2
    const val R_ELEPHANT = 3
    const val R_HORSE = 4
    const val R_ROOK = 5
    const val R_CANNON = 6
    const val R_PAWN = 7
    const val B_KING = -1
    const val B_ADVISOR = -2
    const val B_ELEPHANT = -3
    const val B_HORSE = -4
    const val B_ROOK = -5
    const val B_CANNON = -6
    const val B_PAWN = -7

    fun of(side: Side, type: PieceType): Int = (type.ordinal + 1) * side.sign
    fun type(p: Int): PieceType = PieceType.entries[(if (p < 0) -p else p) - 1]
    fun side(p: Int): Side = if (p > 0) Side.RED else Side.BLACK
    fun isRed(p: Int) = p > 0
    fun isBlack(p: Int) = p < 0
    fun belongsTo(p: Int, side: Side) = if (side == Side.RED) p > 0 else p < 0
    fun abs(p: Int) = if (p < 0) -p else p

    fun fenChar(p: Int): Char {
        val c = type(p).fenChar
        return if (p > 0) c.uppercaseChar() else c
    }

    fun fromFenChar(c: Char): Int {
        val t = PieceType.fromFenChar(c) ?: return EMPTY
        return of(if (c.isUpperCase()) Side.RED else Side.BLACK, t)
    }

    fun chineseName(p: Int): Char = type(p).nameFor(side(p))

    /** Zobrist 索引 0..13。 */
    fun index(p: Int): Int = if (p > 0) p - 1 else 6 - p
}
