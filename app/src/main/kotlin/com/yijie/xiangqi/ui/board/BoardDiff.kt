package com.yijie.xiangqi.ui.board

/**
 * 两个盘面之间的单步差异，用于驱动走子动画（前进一步或后退一步都能识别）。
 *
 * @property piece 移动的棋子编码
 * @property from 动画起点
 * @property to 动画终点
 * @property captured 终点原有、需淡出的棋子（0 为无）
 * @property revived 起点在新盘面上重新出现、需淡入的棋子（后退一步时复原被吃子，0 为无）
 */
data class MoveDiff(val piece: Int, val from: Int, val to: Int, val captured: Int, val revived: Int)

object BoardDiff {
    /** 若两盘面恰好相差一步走子（含吃子/复原），返回差异，否则返回 null。 */
    fun between(old: IntArray, new: IntArray): MoveDiff? {
        if (old.size != new.size) return null
        var a = -1
        var b = -1
        for (i in old.indices) {
            if (old[i] != new[i]) {
                when {
                    a < 0 -> a = i
                    b < 0 -> b = i
                    else -> return null
                }
            }
        }
        if (a < 0 || b < 0) return null
        return match(old, new, a, b) ?: match(old, new, b, a)
    }

    private fun match(old: IntArray, new: IntArray, from: Int, to: Int): MoveDiff? {
        val piece = old[from]
        if (piece == 0 || new[to] != piece) return null
        // 起点要么空出，要么出现另一枚（后退时被吃子复原）
        if (new[from] == piece) return null
        return MoveDiff(piece = piece, from = from, to = to, captured = old[to], revived = new[from])
    }
}
