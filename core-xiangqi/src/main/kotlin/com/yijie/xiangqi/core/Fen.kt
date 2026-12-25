package com.yijie.xiangqi.core

class FenException(msg: String) : IllegalArgumentException(msg)

/** 单条盘面合法性诊断结果（用于摆盘实时标红与大白话纠错提示）。 */
data class PositionIssue(
    /** 违规棋子所在格（0..89）；缺帅/缺将等全局问题为 null。 */
    val square: Int?,
    val message: String,
)

/** FEN 读写。首段从黑方底线（rank 9）写到红方底线（rank 0）。 */
object Fen {
    /** 单个兵种在一方棋盘上的合法上限。 */
    fun maxCount(type: PieceType): Int = when (type) {
        PieceType.KING -> 1
        PieceType.PAWN -> 5
        else -> 2
    }

    /** 逐格诊断摆盘问题：返回所有违规格子与大白话提示；空列表表示局面完全合法、可直接送引擎或开战。 */
    fun diagnose(pos: Position): List<PositionIssue> {
        val issues = ArrayList<PositionIssue>()
        val b = pos.board
        var redKings = 0
        var blackKings = 0

        for (side in Side.entries) {
            val kingName = if (side == Side.RED) "红帅" else "黑将"
            val kingSqs = pos.squaresOf(side, PieceType.KING)
            if (side == Side.RED) redKings = kingSqs.size else blackKings = kingSqs.size
            if (kingSqs.isEmpty()) {
                issues += PositionIssue(null, "缺少$kingName")
            } else if (kingSqs.size > 1) {
                for (sq in kingSqs) issues += PositionIssue(sq, "${kingName}只能有 1 个")
            }
            for (type in PieceType.entries) {
                if (type == PieceType.KING) continue
                val max = maxCount(type)
                val sqs = pos.squaresOf(side, type)
                if (sqs.size > max) {
                    val label = "${side.short}${type.nameFor(side)}"
                    for (sq in sqs) issues += PositionIssue(sq, "${label}最多只能摆 $max 个（当前 ${sqs.size} 个）")
                }
            }
        }

        for (sq in 0 until Square.COUNT) {
            val p = b[sq]
            if (p == 0) continue
            val side = Piece.side(p)
            val f = Square.file(sq)
            val r = Square.rank(sq)
            when (Piece.type(p)) {
                PieceType.KING -> if (!Square.inPalace(sq, side)) {
                    val kingName = if (side == Side.RED) "红帅" else "黑将"
                    issues += PositionIssue(sq, "${kingName}必须放在己方九宫内")
                }
                PieceType.ADVISOR -> {
                    val ok = Square.inPalace(sq, side) && ((f == 4 && (r == 1 || r == 8)) || (f != 4 && r != 1 && r != 8))
                    if (!ok) {
                        issues += PositionIssue(sq, "${side.short}${PieceType.ADVISOR.nameFor(side)}需放在九宫斜线 5 点")
                    }
                }
                PieceType.ELEPHANT -> {
                    val rr = if (side == Side.RED) r else 9 - r
                    val ok = (rr == 0 && (f == 2 || f == 6)) || (rr == 2 && (f == 0 || f == 4 || f == 8)) || (rr == 4 && (f == 2 || f == 6))
                    if (!ok) {
                        issues += PositionIssue(sq, "${side.short}${PieceType.ELEPHANT.nameFor(side)}不能过河且须在己方田字位")
                    }
                }
                PieceType.PAWN -> {
                    val rr = if (side == Side.RED) r else 9 - r
                    val name = "${side.short}${PieceType.PAWN.nameFor(side)}"
                    if (rr < 3) {
                        issues += PositionIssue(sq, "${name}不能摆在兵卒线后方")
                    } else if (rr <= 4 && f % 2 == 1) {
                        issues += PositionIssue(sq, "未过河的${name}只能停在一三五七九路")
                    }
                }
                else -> {}
            }
        }

        if (redKings == 1 && blackKings == 1) {
            if (pos.kingsFacing()) {
                issues += PositionIssue(pos.kingSquare(Side.RED), "红帅与黑将不能直接照面")
                issues += PositionIssue(pos.kingSquare(Side.BLACK), "红帅与黑将不能直接照面")
            } else if (pos.isInCheck(pos.sideToMove.opponent)) {
                val opp = pos.sideToMove.opponent
                issues += PositionIssue(
                    pos.kingSquare(opp),
                    "当前轮到${pos.sideToMove.chineseName}走棋，但${opp.chineseName}正被将军（可点下方切换先手方）",
                )
            }
        }
        return issues
    }

    /**
     * 仅校验 10×9 棋盘 FEN 语法格式、跳过将帅/子力合法性校验的无校验解析入口：
     * 专供截屏识盘初稿与自由摆盘编辑器读取暂未合法的残缺盘面（如缺帅/双将/越宫），
     * 保留其余已识别棋子并交由 [diagnose] 实时标环提示。
     */
    fun parseRaw(fen: String): Position {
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
        return Position.create(board, side, half, full)
    }

    fun parse(fen: String, strict: Boolean = true): Position {
        val pos = parseRaw(fen)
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
