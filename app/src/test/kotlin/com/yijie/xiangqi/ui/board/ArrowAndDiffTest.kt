package com.yijie.xiangqi.ui.board

import androidx.compose.ui.geometry.Offset
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class ArrowGeometryTest {
    private val cell = 100f

    @Test
    fun arrowHasSevenPointsAndStaysInsideEndpoints() {
        val a = ArrowGeometry.build(Offset(0f, 0f), Offset(0f, -400f), cell, 0.1f)!!
        assertEquals(7, a.points.size)
        assertEquals(-400f + ArrowGeometry.TIP_INSET * cell, a.tip.y, 1e-3f)
        assertEquals(-ArrowGeometry.START_INSET * cell, a.tail.y, 1e-3f)
        // 箭尖为第 4 个顶点
        assertEquals(a.tip, a.points[3])
    }

    @Test
    fun arrowIsMirrorSymmetricAboutShaft() {
        val from = Offset(100f, 100f)
        val to = Offset(400f, 500f)
        val a = ArrowGeometry.build(from, to, cell, 0.1f)!!
        val ux = (to.x - from.x) / hypot(to.x - from.x, to.y - from.y)
        val uy = (to.y - from.y) / hypot(to.x - from.x, to.y - from.y)
        fun side(p: Offset) = (p.x - from.x) * uy - (p.y - from.y) * ux
        for ((l, r) in listOf(0 to 6, 1 to 5, 2 to 4)) {
            assertEquals(abs(side(a.points[l])), abs(side(a.points[r])), 1e-2f)
            assertTrue(side(a.points[l]) * side(a.points[r]) < 0f)
        }
        // 箭杆宽 = 2 × shaftHalfWidth × cell
        assertEquals(10f, abs(side(a.points[0])), 1e-2f)
        // 翼比箭杆宽
        assertTrue(abs(side(a.points[2])) > abs(side(a.points[1])))
    }

    @Test
    fun shortArrowScalesHeadButKeepsShaft() {
        val a = ArrowGeometry.build(Offset(0f, 0f), Offset(100f, 200f), cell, 0.1f)!! // 马步
        val headLen = hypot(a.tip.x - (a.points[1].x + a.points[5].x) / 2, a.tip.y - (a.points[1].y + a.points[5].y) / 2)
        val shaftLen = hypot(a.tail.x - a.tip.x, a.tail.y - a.tip.y) - headLen
        assertTrue("shaft visible", shaftLen > 0f)
        assertTrue(headLen <= ArrowGeometry.HEAD_LENGTH * cell + 1e-3f)
    }

    @Test
    fun degenerateArrowIsNull() {
        assertNull(ArrowGeometry.build(Offset(5f, 5f), Offset(5f, 5f), cell))
        assertNull(ArrowGeometry.build(Offset(0f, 0f), Offset(10f, 0f), 0f))
    }

    @Test
    fun boardArrowGeometryUsesSquareCenters() {
        val g = BoardGeometry(900f, 900f / BoardGeometry.aspectRatio(true))
        val m = Move.parse("h2e2")
        val a = ArrowGeometry.build(g.center(m.from), g.center(m.to), g.cell)!!
        // 水平箭头：所有顶点的 y 关于中线对称
        val cy = g.center(m.from).y
        assertEquals(cy, a.tip.y, 1e-3f)
        assertEquals(cy - a.points[0].y, a.points[6].y - cy, 1e-3f)
    }
}

class BoardDiffTest {
    @Test
    fun forwardQuietMove() {
        val p = Position.startpos()
        val before = p.board.copyOf()
        val m = Move.parse("h2e2")
        p.makeMove(m)
        val d = BoardDiff.between(before, p.board)!!
        assertEquals(m.from, d.from)
        assertEquals(m.to, d.to)
        assertEquals(0, d.captured)
        assertEquals(0, d.revived)
        assertTrue(Piece.isRed(d.piece))
    }

    @Test
    fun forwardCaptureAndBackwardRevive() {
        val p = Position.startpos()
        p.makeMove(Move.parse("h2e2"))
        p.makeMove(Move.parse("h9g7"))
        val before = p.board.copyOf()
        val cap = Move.parse("e2e6") // 炮五进四 打中卒
        p.makeMove(cap)
        val after = p.board.copyOf()
        val fwd = BoardDiff.between(before, after)!!
        assertEquals(cap.from, fwd.from)
        assertEquals(cap.to, fwd.to)
        assertTrue(fwd.captured != 0 && !Piece.isRed(fwd.captured))
        // 后退一步：炮从 e6 回到 e2，中卒在 e6 复原
        val back = BoardDiff.between(after, before)!!
        assertEquals(cap.to, back.from)
        assertEquals(cap.from, back.to)
        assertEquals(fwd.captured, back.revived)
        assertEquals(0, back.captured)
    }

    @Test
    fun nonSingleStepReturnsNull() {
        val p = Position.startpos()
        val before = p.board.copyOf()
        p.makeMove(Move.parse("h2e2"))
        p.makeMove(Move.parse("h9g7"))
        assertNull(BoardDiff.between(before, p.board))
        assertNull(BoardDiff.between(before, before.copyOf()))
    }
}
