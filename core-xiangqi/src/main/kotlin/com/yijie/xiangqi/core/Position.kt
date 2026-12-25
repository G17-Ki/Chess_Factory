package com.yijie.xiangqi.core

/**
 * 可变局面：9×10 棋盘 + 走棋方 + 增量 Zobrist。
 * 支持 make/unmake，所有规则判定（蹩马腿、塞象眼、九宫、兵卒过河、炮翻山、将帅照面）在此实现。
 */
class Position private constructor(
    val board: IntArray,
    sideToMove: Side,
    var halfmoveClock: Int,
    var fullmoveNumber: Int,
) {
    var sideToMove: Side = sideToMove
        private set

    var key: Long = Zobrist.compute(board, sideToMove)
        private set

    private val kingSq = IntArray(2) { -1 }

    init {
        require(board.size == 90)
        for (sq in 0 until 90) {
            if (board[sq] == Piece.R_KING) kingSq[0] = sq
            if (board[sq] == Piece.B_KING) kingSq[1] = sq
        }
    }

    fun copy(): Position = Position(board.copyOf(), sideToMove, halfmoveClock, fullmoveNumber)

    operator fun get(sq: Int): Int = board[sq]
    fun pieceAt(file: Int, rank: Int): Int = board[Square.of(file, rank)]

    fun kingSquare(side: Side): Int = kingSq[side.ordinal]

    // ------------------------------------------------------------------ make / unmake

    /** 执行着法（不检查合法性），返回被吃棋子（0 为无）。 */
    fun makeMove(m: Move): Int {
        val from = m.from
        val to = m.to
        val piece = board[from]
        val captured = board[to]
        var k = key
        k = k xor Zobrist.key(piece, from)
        if (captured != 0) k = k xor Zobrist.key(captured, to)
        k = k xor Zobrist.key(piece, to)
        k = k xor Zobrist.sideKey
        board[to] = piece
        board[from] = 0
        if (piece == Piece.R_KING) kingSq[0] = to
        if (piece == Piece.B_KING) kingSq[1] = to
        if (captured == Piece.R_KING) kingSq[0] = -1
        if (captured == Piece.B_KING) kingSq[1] = -1
        key = k
        if (sideToMove == Side.BLACK) fullmoveNumber++
        sideToMove = sideToMove.opponent
        return captured
    }

    fun unmakeMove(m: Move, captured: Int) {
        val from = m.from
        val to = m.to
        val piece = board[to]
        sideToMove = sideToMove.opponent
        if (sideToMove == Side.BLACK) fullmoveNumber--
        var k = key xor Zobrist.sideKey
        k = k xor Zobrist.key(piece, to)
        if (captured != 0) k = k xor Zobrist.key(captured, to)
        k = k xor Zobrist.key(piece, from)
        board[from] = piece
        board[to] = captured
        if (piece == Piece.R_KING) kingSq[0] = from
        if (piece == Piece.B_KING) kingSq[1] = from
        if (captured == Piece.R_KING) kingSq[0] = to
        if (captured == Piece.B_KING) kingSq[1] = to
        key = k
    }

    /** 空着（仅供分析/特征提取使用）。 */
    fun makeNull() {
        sideToMove = sideToMove.opponent
        key = key xor Zobrist.sideKey
    }

    fun unmakeNull() = makeNull()

    // ------------------------------------------------------------------ attack detection

    /** 两将是否照面（同列且中间无子）。 */
    fun kingsFacing(): Boolean {
        val rk = kingSq[0]
        val bk = kingSq[1]
        if (rk < 0 || bk < 0) return false
        if (Square.file(rk) != Square.file(bk)) return false
        var sq = rk + 9
        while (sq < bk) {
            if (board[sq] != 0) return false
            sq += 9
        }
        return true
    }

    /** 格子 sq 是否被 by 方攻击（不含将帅照面，照面单独判断）。 */
    fun isAttacked(sq: Int, by: Side): Boolean {
        val sgn = by.sign
        // 车 / 炮 / 帅（直线）
        val rays = Tables.rays[sq]
        for (d in 0 until 4) {
            val ray = rays[d]
            var i = 0
            while (i < ray.size && board[ray[i]] == 0) i++
            if (i >= ray.size) continue
            val p1 = board[ray[i]]
            if (p1 == Piece.R_ROOK * sgn) return true
            if (i == 0 && p1 == Piece.R_KING * sgn && Square.inPalace(ray[i], by) && Square.inPalace(sq, by) && d < 4) {
                // 帅/将一步攻击（仅九宫内）
                return true
            }
            i++
            while (i < ray.size && board[ray[i]] == 0) i++
            if (i < ray.size && board[ray[i]] == Piece.R_CANNON * sgn) return true
        }
        // 马
        val ha = Tables.horseAttackers[sq]
        var j = 0
        while (j < ha.size) {
            if (board[ha[j]] == Piece.R_HORSE * sgn && board[ha[j + 1]] == 0) return true
            j += 2
        }
        // 兵/卒
        val f = Square.file(sq)
        val r = Square.rank(sq)
        if (by == Side.RED) {
            if (r >= 1 && board[sq - 9] == Piece.R_PAWN) return true
            if (r >= 5) {
                if (f >= 1 && board[sq - 1] == Piece.R_PAWN) return true
                if (f <= 7 && board[sq + 1] == Piece.R_PAWN) return true
            }
        } else {
            if (r <= 8 && board[sq + 9] == Piece.B_PAWN) return true
            if (r <= 4) {
                if (f >= 1 && board[sq - 1] == Piece.B_PAWN) return true
                if (f <= 7 && board[sq + 1] == Piece.B_PAWN) return true
            }
        }
        // 仕/士
        for (a in Tables.diag1[sq]) {
            if (board[a] == Piece.R_ADVISOR * sgn && Square.inPalace(sq, by)) return true
        }
        // 相/象
        if (Square.onOwnSide(sq, by)) {
            val el = Tables.elephant[sq]
            var e = 0
            while (e < el.size) {
                if (board[el[e]] == Piece.R_ELEPHANT * sgn && board[el[e + 1]] == 0) return true
                e += 2
            }
        }
        return false
    }

    /** side 方是否被将军（含将帅照面视为被“将”）。 */
    fun isInCheck(side: Side): Boolean {
        val k = kingSq[side.ordinal]
        if (k < 0) return true
        if (kingsFacing()) return true
        return isAttacked(k, side.opponent)
    }

    val inCheck: Boolean get() = isInCheck(sideToMove)

    // ------------------------------------------------------------------ move generation

    /** 生成 side 方全部伪合法着法（满足子力走法，不检查自将）。 */
    fun pseudoLegalMoves(side: Side = sideToMove, capturesOnly: Boolean = false): MutableList<Move> {
        val out = ArrayList<Move>(64)
        val sgn = side.sign
        for (from in 0 until 90) {
            val p = board[from]
            if (p == 0 || (p > 0) != (sgn > 0)) continue
            generateFor(from, p, side, capturesOnly, out)
        }
        return out
    }

    private fun addIfOk(from: Int, to: Int, side: Side, capturesOnly: Boolean, out: MutableList<Move>) {
        val t = board[to]
        if (t == 0) {
            if (!capturesOnly) out += Move(from, to)
        } else if (!Piece.belongsTo(t, side)) {
            out += Move(from, to)
        }
    }

    /** 某格棋子的伪合法着法。 */
    fun pseudoLegalMovesFrom(from: Int): List<Move> {
        val p = board[from]
        if (p == 0) return emptyList()
        val out = ArrayList<Move>(17)
        generateFor(from, p, Piece.side(p), false, out)
        return out
    }

    private fun generateFor(from: Int, p: Int, side: Side, capturesOnly: Boolean, out: MutableList<Move>) {
        when (Piece.type(p)) {
            PieceType.KING -> for (to in Tables.orth1[from]) {
                if (Square.inPalace(to, side)) addIfOk(from, to, side, capturesOnly, out)
            }
            PieceType.ADVISOR -> for (to in Tables.diag1[from]) {
                if (Square.inPalace(to, side)) addIfOk(from, to, side, capturesOnly, out)
            }
            PieceType.ELEPHANT -> {
                val el = Tables.elephant[from]
                var i = 0
                while (i < el.size) {
                    val to = el[i]
                    if (board[el[i + 1]] == 0 && Square.onOwnSide(to, side)) addIfOk(from, to, side, capturesOnly, out)
                    i += 2
                }
            }
            PieceType.HORSE -> {
                val hs = Tables.horse[from]
                var i = 0
                while (i < hs.size) {
                    if (board[hs[i + 1]] == 0) addIfOk(from, hs[i], side, capturesOnly, out)
                    i += 2
                }
            }
            PieceType.ROOK -> for (ray in Tables.rays[from]) {
                for (to in ray) {
                    val t = board[to]
                    if (t == 0) {
                        if (!capturesOnly) out += Move(from, to)
                    } else {
                        if (!Piece.belongsTo(t, side)) out += Move(from, to)
                        break
                    }
                }
            }
            PieceType.CANNON -> for (ray in Tables.rays[from]) {
                var i = 0
                while (i < ray.size && board[ray[i]] == 0) {
                    if (!capturesOnly) out += Move(from, ray[i])
                    i++
                }
                i++
                while (i < ray.size) {
                    val t = board[ray[i]]
                    if (t != 0) {
                        if (!Piece.belongsTo(t, side)) out += Move(from, ray[i])
                        break
                    }
                    i++
                }
            }
            PieceType.PAWN -> {
                val f = Square.file(from)
                val r = Square.rank(from)
                if (side == Side.RED) {
                    if (r <= 8) addIfOk(from, from + 9, side, capturesOnly, out)
                    if (r >= 5) {
                        if (f >= 1) addIfOk(from, from - 1, side, capturesOnly, out)
                        if (f <= 7) addIfOk(from, from + 1, side, capturesOnly, out)
                    }
                } else {
                    if (r >= 1) addIfOk(from, from - 9, side, capturesOnly, out)
                    if (r <= 4) {
                        if (f >= 1) addIfOk(from, from - 1, side, capturesOnly, out)
                        if (f <= 7) addIfOk(from, from + 1, side, capturesOnly, out)
                    }
                }
            }
        }
    }

    /** 着法执行后己方是否安全（不被将、不照面）。 */
    fun isLegalAfterPseudo(m: Move): Boolean {
        val mover = Piece.side(board[m.from])
        val cap = makeMove(m)
        val ok = !isInCheck(mover)
        unmakeMove(m, cap)
        return ok
    }

    /** 当前走棋方全部合法着法。 */
    fun legalMoves(): List<Move> = pseudoLegalMoves(sideToMove).filter { isLegalAfterPseudo(it) }

    fun legalCaptures(side: Side = sideToMove): List<Move> =
        pseudoLegalMoves(side, capturesOnly = true).filter { isLegalAfterPseudo(it) }

    fun legalMovesFrom(from: Int): List<Move> {
        val p = board[from]
        if (p == 0 || !Piece.belongsTo(p, sideToMove)) return emptyList()
        return pseudoLegalMovesFrom(from).filter { isLegalAfterPseudo(it) }
    }

    fun hasLegalMove(): Boolean = pseudoLegalMoves(sideToMove).any { isLegalAfterPseudo(it) }

    fun isLegal(m: Move): Boolean {
        if (m.from !in 0..89 || m.to !in 0..89) return false
        val p = board[m.from]
        if (p == 0 || !Piece.belongsTo(p, sideToMove)) return false
        if (pseudoLegalMovesFrom(m.from).none { it == m }) return false
        return isLegalAfterPseudo(m)
    }

    /** 着法是否将军。 */
    fun givesCheck(m: Move): Boolean {
        val mover = sideToMove
        val cap = makeMove(m)
        val c = isInCheck(mover.opponent)
        unmakeMove(m, cap)
        return c
    }

    /** 无合法着法时：被将军 = 将死；未被将军 = 困毙。中国象棋两者均判负。 */
    fun terminalStatus(): TerminalStatus? {
        if (hasLegalMove()) return null
        return if (inCheck) TerminalStatus.CHECKMATE else TerminalStatus.STALEMATE
    }

    // ------------------------------------------------------------------ misc

    fun mirrored(): Position {
        val b = IntArray(90)
        for (sq in 0 until 90) b[Square.mirror(sq)] = board[sq]
        return Position(b, sideToMove, halfmoveClock, fullmoveNumber)
    }

    val mirrorKey: Long get() = Zobrist.computeMirrored(board, sideToMove)

    /** 规范化（左右镜像等价）哈希：取原局面与镜像局面哈希的较小值。 */
    val canonicalKey: Long get() = minOf(key, mirrorKey)

    /** 当前局面是否为其规范形态（若否，需镜像后存取）。 */
    val isCanonical: Boolean get() = key <= mirrorKey

    fun pieceCount(): Int = board.count { it != 0 }

    fun material(side: Side): Int {
        var s = 0
        for (p in board) if (p != 0 && Piece.belongsTo(p, side) && Piece.type(p) != PieceType.KING) s += Piece.type(p).value
        return s
    }

    fun count(side: Side, type: PieceType): Int {
        val code = Piece.of(side, type)
        return board.count { it == code }
    }

    fun squaresOf(side: Side, type: PieceType): List<Int> {
        val code = Piece.of(side, type)
        return (0 until 90).filter { board[it] == code }
    }

    fun toFen(): String = Fen.format(this)

    override fun toString(): String = toFen()

    override fun equals(other: Any?): Boolean =
        other is Position && other.sideToMove == sideToMove && other.board.contentEquals(board)

    override fun hashCode(): Int = key.hashCode()

    companion object {
        const val START_FEN = "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR w - - 0 1"

        fun startpos(): Position = Fen.parse(START_FEN)

        fun fromFen(fen: String): Position = Fen.parse(fen)

        /** 允许摆盘编辑态构造任意盘面（不经严格合法性校验，配合 [Fen.diagnose] 做实时纠错提示）。 */
        fun fromBoard(board: IntArray, side: Side, halfmove: Int = 0, fullmove: Int = 1): Position =
            Position(board.copyOf(), side, halfmove, fullmove)

        internal fun create(board: IntArray, side: Side, halfmove: Int, fullmove: Int) =
            Position(board, side, halfmove, fullmove)
    }
}

enum class TerminalStatus { CHECKMATE, STALEMATE }
