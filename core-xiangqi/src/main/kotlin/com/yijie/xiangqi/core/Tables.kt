package com.yijie.xiangqi.core

/** 预计算走子表，全部基于 0..89 格子索引。 */
internal object Tables {
    /** rays[sq][dir]：上(rank+1)、下、左(file-1)、右 四个方向依次经过的格子。 */
    val rays: Array<Array<IntArray>> = Array(90) { sq ->
        val f = Square.file(sq)
        val r = Square.rank(sq)
        arrayOf(
            IntArray(9 - r) { Square.of(f, r + 1 + it) },
            IntArray(r) { Square.of(f, r - 1 - it) },
            IntArray(f) { Square.of(f - 1 - it, r) },
            IntArray(8 - f) { Square.of(f + 1 + it, r) },
        )
    }

    /** 帅/将一步走法（不含九宫限制，生成时过滤）。 */
    val orth1: Array<IntArray> = Array(90) { sq ->
        val f = Square.file(sq)
        val r = Square.rank(sq)
        listOf(0 to 1, 0 to -1, -1 to 0, 1 to 0)
            .filter { (df, dr) -> Square.isValid(f + df, r + dr) }
            .map { (df, dr) -> Square.of(f + df, r + dr) }.toIntArray()
    }

    val diag1: Array<IntArray> = Array(90) { sq ->
        val f = Square.file(sq)
        val r = Square.rank(sq)
        listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
            .filter { (df, dr) -> Square.isValid(f + df, r + dr) }
            .map { (df, dr) -> Square.of(f + df, r + dr) }.toIntArray()
    }

    /** 象：目标格与象眼成对存放 [to0, eye0, to1, eye1, ...]。 */
    val elephant: Array<IntArray> = Array(90) { sq ->
        val f = Square.file(sq)
        val r = Square.rank(sq)
        val out = ArrayList<Int>()
        for ((df, dr) in listOf(2 to 2, 2 to -2, -2 to 2, -2 to -2)) {
            if (Square.isValid(f + df, r + dr)) {
                out += Square.of(f + df, r + dr)
                out += Square.of(f + df / 2, r + dr / 2)
            }
        }
        out.toIntArray()
    }

    /** 马：目标格与马腿成对存放 [to0, leg0, ...]。 */
    val horse: Array<IntArray> = Array(90) { sq ->
        val f = Square.file(sq)
        val r = Square.rank(sq)
        val out = ArrayList<Int>()
        for ((df, dr) in listOf(1 to 2, -1 to 2, 1 to -2, -1 to -2, 2 to 1, 2 to -1, -2 to 1, -2 to -1)) {
            if (Square.isValid(f + df, r + dr)) {
                out += Square.of(f + df, r + dr)
                val leg = if (kotlin.math.abs(dr) == 2) Square.of(f, r + dr / 2) else Square.of(f + df / 2, r)
                out += leg
            }
        }
        out.toIntArray()
    }

    /**
     * 反向马：能攻击 sq 的马所在格及其马腿 [from0, leg0, ...]。
     * 马从 H 走到 T 时，马腿位于 H 沿长边方向前进一格处。
     */
    val horseAttackers: Array<IntArray> = Array(90) { sq ->
        val tf = Square.file(sq)
        val tr = Square.rank(sq)
        val out = ArrayList<Int>()
        for ((df, dr) in listOf(1 to 2, -1 to 2, 1 to -2, -1 to -2, 2 to 1, 2 to -1, -2 to 1, -2 to -1)) {
            val hf = tf - df
            val hr = tr - dr
            if (Square.isValid(hf, hr)) {
                out += Square.of(hf, hr)
                val leg = if (kotlin.math.abs(dr) == 2) Square.of(hf, hr + dr / 2) else Square.of(hf + df / 2, hr)
                out += leg
            }
        }
        out.toIntArray()
    }
}
