package com.yijie.xiangqi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FenDiagnoseTest {

    @Test
    fun startPosHasZeroIssues() {
        assertTrue(Fen.diagnose(Position.startpos()).isEmpty())
    }

    @Test
    fun missingKingIsReportedGlobally() {
        val board = IntArray(Square.COUNT)
        board[Square.of(4, 0)] = Piece.of(Side.RED, PieceType.KING)
        val pos = Position.fromBoard(board, Side.RED)
        val issues = Fen.diagnose(pos)
        assertEquals(1, issues.size)
        assertEquals(null, issues.first().square)
        assertTrue(issues.first().message.contains("黑将"))
    }

    @Test
    fun kingOutsidePalaceAndExtraRooksFlagSpecificSquares() {
        val board = IntArray(Square.COUNT)
        val badRedKing = Square.of(0, 0)
        board[badRedKing] = Piece.of(Side.RED, PieceType.KING)
        board[Square.of(4, 9)] = Piece.of(Side.BLACK, PieceType.KING)
        val r1 = Square.of(0, 1)
        val r2 = Square.of(1, 1)
        val r3 = Square.of(2, 1)
        board[r1] = Piece.of(Side.RED, PieceType.ROOK)
        board[r2] = Piece.of(Side.RED, PieceType.ROOK)
        board[r3] = Piece.of(Side.RED, PieceType.ROOK)

        val issues = Fen.diagnose(Position.fromBoard(board, Side.RED))
        assertTrue(issues.any { it.square == badRedKing && it.message.contains("九宫") })
        assertTrue(issues.count { it.square in setOf(r1, r2, r3) && it.message.contains("红车") } == 3)
    }

    @Test
    fun illegalAdvisorElephantAndUncrossedPawnSquaresAreDetected() {
        val board = IntArray(Square.COUNT)
        board[Square.of(4, 0)] = Piece.of(Side.RED, PieceType.KING)
        board[Square.of(3, 9)] = Piece.of(Side.BLACK, PieceType.KING)
        val badAdvisor = Square.of(4, 0).let { Square.of(4, 2) } // 九宫顶中非斜线点
        val badElephant = Square.of(2, 5) // 红相过河
        val badPawnBack = Square.of(0, 2) // 兵卒线后方
        val badPawnFile = Square.of(1, 3) // 未过河停在偶数路(index 1)
        board[badAdvisor] = Piece.of(Side.RED, PieceType.ADVISOR)
        board[badElephant] = Piece.of(Side.RED, PieceType.ELEPHANT)
        board[badPawnBack] = Piece.of(Side.RED, PieceType.PAWN)
        board[badPawnFile] = Piece.of(Side.RED, PieceType.PAWN)

        val issues = Fen.diagnose(Position.fromBoard(board, Side.RED))
        val badSqs = issues.mapNotNull { it.square }.toSet()
        assertTrue(badAdvisor in badSqs)
        assertTrue(badElephant in badSqs)
        assertTrue(badPawnBack in badSqs)
        assertTrue(badPawnFile in badSqs)
    }

    @Test
    fun kingsFacingAndNonMoverInCheckAreDetected() {
        val facingBoard = IntArray(Square.COUNT)
        facingBoard[Square.of(4, 0)] = Piece.of(Side.RED, PieceType.KING)
        facingBoard[Square.of(4, 9)] = Piece.of(Side.BLACK, PieceType.KING)
        val facingIssues = Fen.diagnose(Position.fromBoard(facingBoard, Side.RED))
        assertEquals(2, facingIssues.size)
        assertTrue(facingIssues.all { it.message.contains("照面") })

        val checkBoard = IntArray(Square.COUNT)
        checkBoard[Square.of(4, 0)] = Piece.of(Side.RED, PieceType.KING)
        checkBoard[Square.of(3, 9)] = Piece.of(Side.BLACK, PieceType.KING)
        checkBoard[Square.of(3, 2)] = Piece.of(Side.RED, PieceType.ROOK)
        // 轮到红走，但黑方已被红车将军
        val checkIssues = Fen.diagnose(Position.fromBoard(checkBoard, Side.RED))
        assertEquals(1, checkIssues.size)
        assertEquals(Square.of(3, 9), checkIssues.first().square)
        assertTrue(checkIssues.first().message.contains("将军"))
        // 切换为黑先走则完全合法
        assertTrue(Fen.diagnose(Position.fromBoard(checkBoard, Side.BLACK)).isEmpty())
    }

    @Test
    fun parseRawPreservesPartialBoardWhenKingsMissingDuplicatedOrOutsidePalace() {
        // 1. 缺红帅的 28 子中局 FEN（模拟识盘被弹窗/印章遮住红帅）
        val missingRedKingFen = "r1bakab1r/9/1cn4c1/p1p1p1p1p/9/2P6/P3P1P1P/1C2C1N2/9/R1BA1AB1R w - - 0 1"
        assertThrows(FenException::class.java) { Fen.parse(missingRedKingFen, strict = false) }
        val parsedMissing = Fen.parseRaw(missingRedKingFen)
        assertEquals(missingRedKingFen, Fen.format(parsedMissing))
        assertEquals(0, parsedMissing.count(Side.RED, PieceType.KING))
        assertEquals(29, parsedMissing.pieceCount())
        val missingIssues = Fen.diagnose(parsedMissing)
        assertTrue(missingIssues.any { it.square == null && it.message.contains("缺少红帅") })

        // 2. 双红帅的中局 FEN（模拟印章噪点把邻格误识为第二颗红帅）
        val doubleRedKingFen = "r1bakab1r/9/1cn4c1/p1p1p1p1p/9/2P6/P3P1P1P/1C2C1N2/9/R1BAKAK1R w - - 0 1"
        assertThrows(FenException::class.java) { Fen.parse(doubleRedKingFen, strict = false) }
        val parsedDouble = Fen.parseRaw(doubleRedKingFen)
        assertEquals(doubleRedKingFen, Fen.format(parsedDouble))
        assertEquals(2, parsedDouble.count(Side.RED, PieceType.KING))
        val doubleIssues = Fen.diagnose(parsedDouble)
        assertEquals(2, doubleIssues.count { it.message.contains("红帅只能有 1 个") })

        // 3. 黑将越出九宫的中局 FEN
        val outOfPalaceKingFen = "k1ba1ab1r/9/1cn4c1/p1p1p1p1p/9/2P6/P3P1P1P/1C2C1N2/9/R1BAKAB1R w - - 0 1"
        assertThrows(FenException::class.java) { Fen.parse(outOfPalaceKingFen, strict = false) }
        val parsedOut = Fen.parseRaw(outOfPalaceKingFen)
        assertEquals(outOfPalaceKingFen, Fen.format(parsedOut))
        assertEquals(Piece.B_KING, parsedOut[Square.of(0, 9)])
        val outIssues = Fen.diagnose(parsedOut)
        assertTrue(outIssues.any { it.square == Square.of(0, 9) && it.message.contains("九宫") })

        // 4. 语法本身畸形（行数/列数/非法字符）仍必须抛 FenException
        assertThrows(FenException::class.java) { Fen.parseRaw("") }
        assertThrows(FenException::class.java) { Fen.parseRaw("9/9/9 w - - 0 1") }
        assertThrows(FenException::class.java) { Fen.parseRaw("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAXABNR w - - 0 1") }
    }
}
