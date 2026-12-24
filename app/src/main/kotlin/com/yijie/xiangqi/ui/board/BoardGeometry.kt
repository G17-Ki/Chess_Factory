package com.yijie.xiangqi.ui.board

import androidx.compose.ui.geometry.Offset
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 棋盘几何（纯计算，无 Android 依赖，可单测）。
 *
 * 以格宽 `cell` 为单位的版式：
 * - 网格 8×9 格（9 条纵线、10 条横线）；
 * - 左右各留 [MARGIN_X] 格木边，上下各留 [MARGIN_Y] 格木边；
 * - 显示坐标时，上下再各加 [COORD_BAND] 格的坐标带。
 *
 * 屏幕列/行：`col 0..8` 自左向右，`row 0..9` 自上而下。
 * 红方在下（[orientation] = RED）时：`col = file`，`row = 9 - rank`；黑方在下时整体旋转 180°。
 */
class BoardGeometry(
    val width: Float,
    val height: Float,
    val orientation: Side = Side.RED,
    val showCoordinates: Boolean = true,
) {
    val cell: Float = min(width / WIDTH_UNITS, height / heightUnits(showCoordinates))
    val boardWidth: Float = cell * WIDTH_UNITS
    val boardHeight: Float = cell * heightUnits(showCoordinates)
    val left: Float = (width - boardWidth) / 2f
    val top: Float = (height - boardHeight) / 2f
    val gridLeft: Float = left + MARGIN_X * cell
    val gridTop: Float = top + (MARGIN_Y + coordBand(showCoordinates)) * cell
    val gridRight: Float get() = gridLeft + 8 * cell
    val gridBottom: Float get() = gridTop + 9 * cell

    /** 棋子直径。 */
    val pieceDiameter: Float get() = cell * PIECE_SCALE

    fun column(square: Int): Int = if (orientation == Side.RED) Square.file(square) else 8 - Square.file(square)
    fun row(square: Int): Int = if (orientation == Side.RED) 9 - Square.rank(square) else Square.rank(square)

    /** 屏幕列/行 → 格子索引。 */
    fun squareAt(col: Int, row: Int): Int =
        if (orientation == Side.RED) Square.of(col, 9 - row) else Square.of(8 - col, row)

    fun xOfColumn(col: Int): Float = gridLeft + col * cell
    fun yOfRow(row: Int): Float = gridTop + row * cell

    fun center(square: Int): Offset = Offset(xOfColumn(column(square)), yOfRow(row(square)))

    /**
     * 命中测试：返回距触点最近的交叉点格子；触点距该交叉点超过 `tolerance × cell`（欧氏距离）
     * 或落在网格外半格以上时返回 null。
     */
    fun hitTest(x: Float, y: Float, tolerance: Float = HIT_TOLERANCE): Int? {
        if (cell <= 0f) return null
        val fc = (x - gridLeft) / cell
        val fr = (y - gridTop) / cell
        val col = fc.roundToInt()
        val row = fr.roundToInt()
        if (col !in 0..8 || row !in 0..9) return null
        val d = hypot(fc - col, fr - row)
        if (d > tolerance) return null
        return squareAt(col, row)
    }

    fun hitTest(p: Offset, tolerance: Float = HIT_TOLERANCE): Int? = hitTest(p.x, p.y, tolerance)

    /** 某一屏幕列的坐标文字：底部为下方一方的记谱数字，顶部为上方一方的数字。 */
    fun fileLabel(col: Int, bottom: Boolean): String {
        val side = if (bottom) orientation else orientation.opponent
        val file = if (orientation == Side.RED) col else 8 - col
        return Notation.numeral(side, Notation.fileNumber(side, file))
    }

    /** 坐标文字中心的 y 值。 */
    fun labelY(bottom: Boolean): Float {
        val offset = (MARGIN_Y + COORD_BAND * 0.5f) * cell
        return if (bottom) gridBottom + offset else gridTop - offset
    }

    /** 屏幕位移 → 是否构成横向滑动翻步（返回 +1 下一步 / -1 上一步 / 0 不是）。 */
    fun swipeDirection(dx: Float, dy: Float): Int {
        if (abs(dx) < cell * SWIPE_CELLS || abs(dx) < abs(dy) * 1.4f) return 0
        return if (dx < 0) 1 else -1
    }

    companion object {
        const val MARGIN_X = 0.62f
        const val MARGIN_Y = 0.62f
        const val COORD_BAND = 0.42f
        const val PIECE_SCALE = 0.9f
        const val HIT_TOLERANCE = 0.5f
        const val SWIPE_CELLS = 0.9f
        const val WIDTH_UNITS = 8f + 2 * MARGIN_X

        fun coordBand(showCoordinates: Boolean): Float = if (showCoordinates) COORD_BAND else 0f
        fun heightUnits(showCoordinates: Boolean): Float = 9f + 2 * (MARGIN_Y + coordBand(showCoordinates))

        /** 宽 / 高。 */
        fun aspectRatio(showCoordinates: Boolean): Float = WIDTH_UNITS / heightUnits(showCoordinates)

        /** 兵（卒）与炮的十字星位（file, rank）。 */
        val STAR_POINTS: List<Pair<Int, Int>> = buildList {
            for (r in listOf(2, 7)) for (f in listOf(1, 7)) add(f to r)
            for (r in listOf(3, 6)) for (f in listOf(0, 2, 4, 6, 8)) add(f to r)
        }
    }
}
