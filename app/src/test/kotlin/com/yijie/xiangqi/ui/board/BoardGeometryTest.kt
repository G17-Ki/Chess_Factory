package com.yijie.xiangqi.ui.board

import androidx.compose.ui.geometry.Offset
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BoardGeometryTest {
    private val w = 900f
    private fun geo(side: Side, coords: Boolean = true) =
        BoardGeometry(w, w / BoardGeometry.aspectRatio(coords), side, coords)

    @Test
    fun redOrientationPutsRedHomeAtBottomLeft() {
        val g = geo(Side.RED)
        val a0 = Square.of(0, 0)
        assertEquals(0, g.column(a0))
        assertEquals(9, g.row(a0))
        val i9 = Square.of(8, 9)
        assertEquals(8, g.column(i9))
        assertEquals(0, g.row(i9))
    }

    @Test
    fun blackOrientationRotatesBoard180() {
        val g = geo(Side.BLACK)
        val a0 = Square.of(0, 0)
        assertEquals(8, g.column(a0))
        assertEquals(0, g.row(a0))
        val i9 = Square.of(8, 9)
        assertEquals(0, g.column(i9))
        assertEquals(9, g.row(i9))
    }

    @Test
    fun squareAtIsInverseOfColumnRowForBothOrientations() {
        for (side in Side.entries) {
            val g = geo(side)
            for (sq in 0 until 90) assertEquals(sq, g.squareAt(g.column(sq), g.row(sq)))
        }
    }

    @Test
    fun hitTestReturnsSquareAtEveryIntersection() {
        for (side in Side.entries) for (coords in listOf(true, false)) {
            val g = geo(side, coords)
            for (sq in 0 until 90) assertEquals(sq, g.hitTest(g.center(sq)))
        }
    }

    @Test
    fun hitTestToleranceAndOutside() {
        val g = geo(Side.RED)
        val c = g.center(Square.of(4, 4))
        assertEquals(Square.of(4, 4), g.hitTest(Offset(c.x + g.cell * 0.3f, c.y - g.cell * 0.3f)))
        // 交点之间（对角距离 ≈ 0.707 格）超出 0.5 格容差
        assertNull(g.hitTest(Offset(c.x + g.cell * 0.5f, c.y + g.cell * 0.5f)))
        assertNotNull(g.hitTest(Offset(c.x + g.cell * 0.5f, c.y + g.cell * 0.5f), tolerance = 0.75f))
        assertNull(g.hitTest(Offset(-50f, -50f)))
        assertNull(g.hitTest(Offset(g.gridRight + g.cell, g.gridBottom)))
    }

    @Test
    fun boardFitsInsideCanvasAndKeepsAspect() {
        val g = BoardGeometry(1000f, 2000f, Side.RED, true)
        assertTrue(g.boardWidth <= 1000f + 0.01f && g.boardHeight <= 2000f + 0.01f)
        assertEquals(BoardGeometry.aspectRatio(true), g.boardWidth / g.boardHeight, 1e-4f)
        assertEquals(8 * g.cell, g.gridRight - g.gridLeft, 1e-3f)
        assertEquals(9 * g.cell, g.gridBottom - g.gridTop, 1e-3f)
        assertTrue(BoardGeometry.aspectRatio(false) > BoardGeometry.aspectRatio(true))
    }

    @Test
    fun fileLabelsRedChineseBottomBlackArabicTop() {
        val g = geo(Side.RED)
        assertEquals(listOf("九", "八", "七", "六", "五", "四", "三", "二", "一"), (0..8).map { g.fileLabel(it, bottom = true) })
        assertEquals((1..9).map { it.toString() }, (0..8).map { g.fileLabel(it, bottom = false) })
    }

    @Test
    fun fileLabelsFlipWithOrientation() {
        val g = geo(Side.BLACK)
        // 黑方在下：底部为黑方 9~1（自左向右，与红方在下时“九~一”同理：各方从自己右手边数起），
        // 顶部为红方一~九（红方坐在上方面朝下，其右手在屏幕左侧）
        assertEquals((9 downTo 1).map { it.toString() }, (0..8).map { g.fileLabel(it, bottom = true) })
        assertEquals(listOf("一", "二", "三", "四", "五", "六", "七", "八", "九"), (0..8).map { g.fileLabel(it, bottom = false) })
        // 同一条纵线在两种方位下的标签一致（坐标随棋盘一起翻转）
        val red = geo(Side.RED)
        for (file in 0..8) {
            val sq = com.yijie.xiangqi.core.Square.of(file, 0)
            assertEquals(red.fileLabel(red.column(sq), bottom = true), g.fileLabel(g.column(sq), bottom = false))
        }
    }

    @Test
    fun labelBandsLieOutsideGrid() {
        val g = geo(Side.RED)
        assertTrue(g.labelY(true) > g.gridBottom)
        assertTrue(g.labelY(false) < g.gridTop)
        assertTrue(g.labelY(true) < g.top + g.boardHeight)
        assertTrue(g.labelY(false) > g.top)
    }

    @Test
    fun swipeDirection() {
        val g = geo(Side.RED)
        assertEquals(1, g.swipeDirection(-g.cell * 1.2f, 0f))
        assertEquals(-1, g.swipeDirection(g.cell * 1.2f, g.cell * 0.2f))
        assertEquals(0, g.swipeDirection(g.cell * 0.4f, 0f))
        assertEquals(0, g.swipeDirection(g.cell * 1.2f, g.cell * 1.2f))
    }

    @Test
    fun starPointsAreSymmetricAndCorrectCount() {
        assertEquals(14, BoardGeometry.STAR_POINTS.size)
        for ((f, r) in BoardGeometry.STAR_POINTS) assertTrue(BoardGeometry.STAR_POINTS.contains((8 - f) to (9 - r)))
    }

    @Test
    fun centersAreEvenlySpaced() {
        val g = geo(Side.RED)
        val a = g.center(Square.of(0, 0))
        val b = g.center(Square.of(1, 0))
        val c = g.center(Square.of(0, 1))
        assertEquals(g.cell, b.x - a.x, 1e-3f)
        assertEquals(g.cell, abs(c.y - a.y), 1e-3f)
        assertTrue(c.y < a.y)
    }
}
