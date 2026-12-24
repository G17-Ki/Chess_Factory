package com.yijie.xiangqi.core

class FenException(msg: String) : IllegalArgumentException(msg)

/** FEN 读写。首段从黑方底线（rank 9）写到红方底线（rank 0）。 */
object Fen {
    fun parse(fen: String, strict: Boolean = true): Position {
        val parts = fen.trim().split(Regex("\\s+"))
        if (parts.isEmpty() || parts[0].isEmpty()) throw FenException("空 FEN")
        val rows = parts[0].split('/')
        if (rows.size != 10) throw FenException("FEN 行数应为 10: $fen")
        val board = IntArray(90)
        for ((i, row) in rows.withIndex()) {
            val rank = 9 - i
            var file = 0
            for (c in row) {
                if (c.isDigit()) {
                    file += c - '0'
                } else {
                    val p = Piece.fromFenChar(c)
                    if (p == 0) throw FenException("非法棋子字符 '$c': $fen")
                    if (file > 8) throw FenException("行溢出: $fen")
                    board[Square.of(file, rank)] = p
                    file++
                }
                if (file > 9) throw FenException("行溢出: $fen")
            }
            if (file != 9) throw FenException("第 ${i + 1} 行列数 $file != 9: $fen")
        }
        val side = when (parts.getOrNull(1)?.lowercase()) {
            null, "w", "r", "red" -> Side.RED
            "b" -> Side.BLACK
            else -> throw FenException("非法走棋方: ${parts[1]}")
        }
        val half = parts.getOrNull(4)?.toIntOrNull() ?: 0
        val full = parts.getOrNull(5)?.toIntOrNull() ?: 1
        val pos = Position.create(board, side, half, full)
        val err = if (strict) validate(pos) else basicValidate(pos)
        if (err != null) throw FenException("$err: $fen")
        return pos
    }

    fun parseOrNull(fen: String): Position? = runCatching { parse(fen) }.getOrNull()

    fun format(pos: Position): String = buildString {
        for (rank in 9 downTo 0) {
            var empty = 0
            for (file in 0..8) {
                val p = pos.board[Square.of(file, rank)]
                if (p == 0) {
                    empty++
                } else {
                    if (empty > 0) append(empty)
                    empty = 0
                    append(Piece.fenChar(p))
                }
            }
            if (empty > 0) append(empty)
            if (rank > 0) append('/')
        }
        append(if (pos.sideToMove == Side.RED) " w" else " b")
        append(" - - ").append(pos.halfmoveClock).append(' ').append(pos.fullmoveNumber)
    }

    /** 仅棋盘+走棋方（用于去重与存储）。 */
    fun boardKey(pos: Position): String = format(pos).split(' ').take(2).joinToString(" ")

    /** 宽松校验：仅要求双方各一将帅且位于九宫。 */
    fun basicValidate(pos: Position): String? {
        for (side in Side.entries) {
            if (pos.count(side, PieceType.KING) != 1) return "${side.chineseName}将帅数量非法"
            if (!Square.inPalace(pos.kingSquare(side), side)) return "将帅不在九宫"
        }
        return null
    }

    /** 校验局面基本合法性；返回 null 表示合法。 */
    fun validate(pos: Position): String? {
        val b = pos.board
        for (side in Side.entries) {
            val kings = pos.count(side, PieceType.KING)
            if (kings != 1) return "${side.chineseName}将帅数量为 $kings"
            if (pos.count(side, PieceType.ADVISOR) > 2) return "${side.chineseName}仕士过多"
            if (pos.count(side, PieceType.ELEPHANT) > 2) return "${side.chineseName}相象过多"
            if (pos.count(side, PieceType.HORSE) > 2) return "${side.chineseName}马过多"
            if (pos.count(side, PieceType.ROOK) > 2) return "${side.chineseName}车过多"
            if (pos.count(side, PieceType.CANNON) > 2) return "${side.chineseName}炮过多"
            if (pos.count(side, PieceType.PAWN) > 5) return "${side.chineseName}兵卒过多"
        }
        for (sq in 0 until 90) {
            val p = b[sq]
            if (p == 0) continue
            val side = Piece.side(p)
            val f = Square.file(sq)
            val r = Square.rank(sq)
            when (Piece.type(p)) {
                PieceType.KING -> if (!Square.inPalace(sq, side)) return "将帅不在九宫: ${Square.name(sq)}"
                PieceType.ADVISOR -> {
                    val ok = Square.inPalace(sq, side) && ((f == 4 && (r == 1 || r == 8)) || (f != 4 && r != 1 && r != 8))
                    if (!ok) return "仕士位置非法: ${Square.name(sq)}"
                }
                PieceType.ELEPHANT -> {
                    val rr = if (side == Side.RED) r else 9 - r
                    val ok = (rr == 0 && (f == 2 || f == 6)) || (rr == 2 && (f == 0 || f == 4 || f == 8)) || (rr == 4 && (f == 2 || f == 6))
                    if (!ok) return "相象位置非法: ${Square.name(sq)}"
                }
                PieceType.PAWN -> {
                    val rr = if (side == Side.RED) r else 9 - r
                    if (rr < 3) return "兵卒位置非法: ${Square.name(sq)}"
                    if (rr <= 4 && f % 2 == 1) return "未过河兵卒位置非法: ${Square.name(sq)}"
                }
                else -> {}
            }
        }
        if (pos.kingsFacing()) return "将帅照面"
        if (pos.isInCheck(pos.sideToMove.opponent)) return "非走棋方处于被将状态"
        return null
    }
}
