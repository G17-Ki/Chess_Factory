package com.yijie.xiangqi.core

/**
 * 着法：起点/终点打包为单个 Int（from * 128 + to），零分配。
 */
@JvmInline
value class Move(val packed: Int) {
    constructor(from: Int, to: Int) : this((from shl 7) or to)

    val from: Int get() = packed ushr 7
    val to: Int get() = packed and 127

    /** UCI/UCCI 着法串，如 "h2e2"。 */
    val uci: String get() = Square.name(from) + Square.name(to)

    /** ICCS 着法串，如 "H2-E2"。 */
    val iccs: String get() = "${('A' + Square.file(from))}${Square.rank(from)}-${('A' + Square.file(to))}${Square.rank(to)}"

    fun mirror(): Move = Move(Square.mirror(from), Square.mirror(to))

    override fun toString(): String = uci

    companion object {
        val NONE = Move(0)

        /** 解析 UCI ("h2e2") 或 ICCS ("H2-E2"/"h2-e2") 坐标着法。 */
        fun parse(s: String): Move {
            val t = s.trim().replace("-", "")
            require(t.length == 4) { "非法坐标着法: $s" }
            return Move(Square.parse(t.substring(0, 2)), Square.parse(t.substring(2, 4)))
        }

        fun parseOrNull(s: String): Move? = runCatching { parse(s) }.getOrNull()
    }
}
