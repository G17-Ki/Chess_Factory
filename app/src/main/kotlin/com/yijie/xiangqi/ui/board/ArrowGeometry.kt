package com.yijie.xiangqi.ui.board

import androidx.compose.ui.geometry.Offset
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 箭头几何（纯计算）：由起止交叉点生成 7 顶点的箭头多边形。
 *
 * 顶点顺序：箭尾左、颈左、翼左、箭尖、翼右、颈右、箭尾右（左/右相对行进方向）。
 * 箭尾从起点棋子边缘附近出发（偏移 [START_INSET] 格），箭尖停在终点前 [TIP_INSET] 格，
 * 短箭头（如马、士一步）会等比缩小箭头以免箭头吞掉箭杆。
 */
object ArrowGeometry {
    const val START_INSET = 0.3f
    const val TIP_INSET = 0.1f
    const val HEAD_LENGTH = 0.5f
    const val HEAD_HALF_WIDTH = 0.3f

    data class Arrow(val points: List<Offset>, val tail: Offset, val tip: Offset)

    fun build(from: Offset, to: Offset, cell: Float, shaftHalfWidth: Float = 0.1f): Arrow? {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val len = sqrt(dx * dx + dy * dy)
        if (len < 1e-3f || cell <= 0f) return null
        val ux = dx / len
        val uy = dy / len
        // 左法向（屏幕坐标 y 向下，左手边为 (uy, -ux)）
        val nx = uy
        val ny = -ux
        val startInset = min(START_INSET * cell, len * 0.3f)
        val tipInset = min(TIP_INSET * cell, len * 0.1f)
        val tail = Offset(from.x + ux * startInset, from.y + uy * startInset)
        val tip = Offset(to.x - ux * tipInset, to.y - uy * tipInset)
        val usable = len - startInset - tipInset
        val headLen = min(HEAD_LENGTH * cell, usable * 0.55f)
        val scale = headLen / (HEAD_LENGTH * cell)
        val headHalf = HEAD_HALF_WIDTH * cell * max(scale, 0.6f)
        val shaftHalf = min(shaftHalfWidth * cell, headHalf * 0.6f)
        val neck = Offset(tip.x - ux * headLen, tip.y - uy * headLen)
        val pts = listOf(
            Offset(tail.x + nx * shaftHalf, tail.y + ny * shaftHalf),
            Offset(neck.x + nx * shaftHalf, neck.y + ny * shaftHalf),
            Offset(neck.x + nx * headHalf, neck.y + ny * headHalf),
            tip,
            Offset(neck.x - nx * headHalf, neck.y - ny * headHalf),
            Offset(neck.x - nx * shaftHalf, neck.y - ny * shaftHalf),
            Offset(tail.x - nx * shaftHalf, tail.y - ny * shaftHalf),
        )
        return Arrow(pts, tail, tip)
    }
}
