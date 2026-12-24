package com.yijie.xiangqi.core

/**
 * 坐标约定（严格遵循中国象棋 UCI/ICCS）：
 * - 文件列 file 0..8 对应 a..i（从红方视角由左至右）；
 * - 行 rank 0..9，0 为红方底线，9 为黑方底线；
 * - 格子索引 sq = rank * 9 + file，范围 0..89。
 */
object Square {
    const val COUNT = 90
    const val FILES = 9
    const val RANKS = 10

    fun of(file: Int, rank: Int): Int = rank * 9 + file
    fun file(sq: Int): Int = sq % 9
    fun rank(sq: Int): Int = sq / 9
    fun isValid(file: Int, rank: Int) = file in 0..8 && rank in 0..9

    fun name(sq: Int): String = "${'a' + file(sq)}${rank(sq)}"

    fun parse(s: String): Int {
        require(s.length == 2) { "非法坐标: $s" }
        val f = s[0].lowercaseChar() - 'a'
        val r = s[1] - '0'
        require(isValid(f, r)) { "非法坐标: $s" }
        return of(f, r)
    }

    /** 左右镜像（a<->i）。 */
    fun mirror(sq: Int): Int = of(8 - file(sq), rank(sq))

    /** 上下翻转（红黑视角互换时的中心对称为 rotate180）。 */
    fun rotate180(sq: Int): Int = of(8 - file(sq), 9 - rank(sq))

    fun inPalace(sq: Int, side: Side): Boolean {
        val f = file(sq)
        val r = rank(sq)
        if (f < 3 || f > 5) return false
        return if (side == Side.RED) r <= 2 else r >= 7
    }

    fun onOwnSide(sq: Int, side: Side): Boolean = if (side == Side.RED) rank(sq) <= 4 else rank(sq) >= 5

    fun crossedRiver(sq: Int, side: Side): Boolean = !onOwnSide(sq, side)
}
