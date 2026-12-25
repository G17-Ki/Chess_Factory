package com.yijie.xiangqi.ui.screens.editor

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardEditorModelTest {

    private fun testScope(): CoroutineScope = CoroutineScope(Dispatchers.Unconfined)

    @Test
    fun missingRedKingOcrDraftPreservesMiddlegameAndNeverFallsBackToStartpos() {
        val midFen = "r1bakab1r/9/1cn4c1/p1p1p1p1p/9/2P6/P3P1P1P/1C2C1N2/9/R1BA1AB1R w - - 0 1"
        val redKingSq = Square.of(4, 0)
        val extraUncertain = Square.of(6, 0)
        val model = BoardEditorModel.forTest(
            scope = testScope(),
            seed = BoardEditorSeed(
                initialFen = midFen,
                startMode = EditorMode.SETUP_POSITION,
                uncertainSquares = setOf(redKingSq, extraUncertain),
                sourceLabel = "识盘 · 270ms",
                fromOcr = true,
                autoFlipped = true,
            ),
        )

        assertNotEquals(Position.START_FEN, model.currentFen)
        assertEquals(midFen, model.currentFen)
        assertEquals(29, model.position.pieceCount())
        assertEquals(0, model.position.count(Side.RED, PieceType.KING))
        assertFalse(model.isValid)
        assertTrue(model.issues.any { it.message.contains("缺少红帅") })
        assertEquals("识盘 · 270ms · 2格待核", model.headerSubtitle)

        // 1 秒点修补回红帅：盘面其余 29 子毫发无损，盘面即刻恢复合法且待核数递减
        model.selectedBrush = Piece.R_KING
        model.onEditSquareTap(redKingSq)
        assertEquals(30, model.position.pieceCount())
        assertEquals(Piece.R_KING, model.position[redKingSq])
        assertTrue(model.isValid)
        assertEquals(setOf(extraUncertain), model.uncertainSquares)
        assertEquals("识盘 · 270ms · 1格待核", model.headerSubtitle)
    }

    @Test
    fun doubleRedKingOcrDraftPreservesMiddlegameAndAutoClearsDuplicateOnTap() {
        val doubleKingFen = "r1bakab1r/9/1cn4c1/p1p1p1p1p/9/2P6/P3P1P1P/1C2C1N2/9/R1BAKAK1R w - - 0 1"
        val realKingSq = Square.of(4, 0)
        val fakeKingSq = Square.of(6, 0)
        val model = BoardEditorModel.forTest(
            scope = testScope(),
            seed = BoardEditorSeed(
                initialFen = doubleKingFen,
                startMode = EditorMode.SETUP_POSITION,
                uncertainSquares = setOf(realKingSq, fakeKingSq),
                sourceLabel = "识盘 · 265ms",
                fromOcr = true,
            ),
        )

        assertNotEquals(Position.START_FEN, model.currentFen)
        assertEquals(doubleKingFen, model.currentFen)
        assertEquals(2, model.position.count(Side.RED, PieceType.KING))
        assertFalse(model.isValid)
        assertTrue(model.issues.any { it.square == realKingSq && it.message.contains("红帅只能有 1 个") })
        assertTrue(model.issues.any { it.square == fakeKingSq && it.message.contains("红帅只能有 1 个") })
        assertTrue(realKingSq in model.warningSquares && fakeKingSq in model.warningSquares)

        // 点选橡皮擦移除误识的 fakeKingSq，保留其余全部中局棋子
        model.selectedBrush = Piece.EMPTY
        model.onEditSquareTap(fakeKingSq)
        assertTrue(model.isValid)
        assertEquals(Piece.R_KING, model.position[realKingSq])
        assertEquals(Piece.EMPTY, model.position[fakeKingSq])
        assertEquals("识盘 · 265ms · 1格待核", model.headerSubtitle)
    }

    @Test
    fun outOfPalaceKingOcrDraftPreservesMiddlegameAndFixesByDrag() {
        val outPalaceFen = "k1ba1ab1r/9/1cn4c1/p1p1p1p1p/9/2P6/P3P1P1P/1C2C1N2/9/R1BAKAB1R w - - 0 1"
        val badSq = Square.of(0, 9)
        val palaceSq = Square.of(4, 9)
        val model = BoardEditorModel.forTest(
            scope = testScope(),
            seed = BoardEditorSeed(
                initialFen = outPalaceFen,
                startMode = EditorMode.WALK_OPENING,
                uncertainSquares = setOf(badSq),
                sourceLabel = "框选识盘 · 49ms",
                fromOcr = true,
            ),
        )

        assertNotEquals(Position.START_FEN, model.currentFen)
        assertEquals(outPalaceFen, model.currentFen)
        // 含非法局面时自动进入自由摆盘态，立即可拖可改
        assertEquals(EditorMode.SETUP_POSITION, model.mode)
        assertFalse(model.isValid)
        assertTrue(model.issues.any { it.square == badSq && it.message.contains("九宫") })
        assertEquals("框选识盘 · 49ms · 1格待核", model.headerSubtitle)

        model.onEditSquareDrag(badSq, palaceSq)
        assertTrue(model.isValid)
        assertEquals(Piece.B_KING, model.position[palaceSq])
        assertTrue(model.uncertainSquares.isEmpty())
        assertEquals("框选识盘 · 49ms · 已核清", model.headerSubtitle)
    }

    @Test
    fun malformedSyntaxStillSafelyFallsBackToStartpos() {
        val model = BoardEditorModel.forTest(
            scope = testScope(),
            seed = BoardEditorSeed(initialFen = "not-a-valid-fen", startMode = EditorMode.SETUP_POSITION),
        )
        assertEquals(Position.START_FEN, model.currentFen)
        assertTrue(model.isValid)
    }

    @Test
    fun headerSubtitleTracksLiveUncertainCountAndNonOcrLabels() {
        val sq1 = Square.of(0, 0)
        val sq2 = Square.of(1, 0)
        val sq3 = Square.of(2, 0)
        val ocrModel = BoardEditorModel.forTest(
            scope = testScope(),
            seed = BoardEditorSeed(
                initialFen = Position.START_FEN,
                startMode = EditorMode.SETUP_POSITION,
                uncertainSquares = setOf(sq1, sq2, sq3),
                sourceLabel = "识盘 · 281ms",
                fromOcr = true,
            ),
        )
        assertEquals("识盘 · 281ms · 3格待核", ocrModel.headerSubtitle)
        ocrModel.selectedBrush = Piece.R_ROOK
        ocrModel.onEditSquareTap(sq1) // 同子清除
        assertEquals("识盘 · 281ms · 2格待核", ocrModel.headerSubtitle)
        ocrModel.onEditSquareDrag(sq2, null) // 拖出清除
        assertEquals("识盘 · 281ms · 1格待核", ocrModel.headerSubtitle)
        ocrModel.onEditSquareTap(sq3) // 改子
        assertEquals("识盘 · 281ms · 已核清", ocrModel.headerSubtitle)

        // 初始 0 格待核的纯净识盘保持干净副标题（不冗余拼接「已核清」）
        val cleanOcr = BoardEditorModel.forTest(
            scope = testScope(),
            seed = BoardEditorSeed(
                initialFen = Position.START_FEN,
                startMode = EditorMode.SETUP_POSITION,
                uncertainSquares = emptySet(),
                sourceLabel = "识盘 · 160ms",
                fromOcr = true,
            ),
        )
        assertEquals("识盘 · 160ms", cleanOcr.headerSubtitle)

        // 非识盘场景沿用原有副标题
        val clipModel = BoardEditorModel.forTest(
            scope = testScope(),
            seed = BoardEditorSeed(
                initialFen = Fen.format(Position.startpos()),
                startMode = EditorMode.SETUP_POSITION,
                sourceLabel = "剪贴板局面",
                fromOcr = false,
            ),
        )
        assertEquals("剪贴板局面", clipModel.headerSubtitle)
    }
}
