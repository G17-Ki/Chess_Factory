package com.yijie.xiangqi.core

import org.junit.Assert.assertEquals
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
}
