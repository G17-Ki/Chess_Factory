package com.yijie.xiangqi.core

/** 对局结论。 */
sealed class GameResult {
    data object Ongoing : GameResult()
    data class Win(val winner: Side, val reason: WinReason) : GameResult()
    data class Draw(val reason: DrawReason) : GameResult()

    val isOver: Boolean get() = this !is Ongoing

    fun describe(): String = when (this) {
        Ongoing -> "对局进行中"
        is Win -> "${winner.chineseName}胜（${reason.label}）"
        is Draw -> "和棋（${reason.label}）"
    }

    /** PGN 结果串。 */
    val pgn: String
        get() = when (this) {
            Ongoing -> "*"
            is Win -> if (winner == Side.RED) "1-0" else "0-1"
            is Draw -> "1/2-1/2"
        }
}

enum class WinReason(val label: String) {
    CHECKMATE("绝杀"),
    STALEMATE("困毙"),
    PERPETUAL_CHECK("对方长将违例"),
    PERPETUAL_CHASE("对方长捉违例"),
    RESIGN("认输"),
    TIMEOUT("超时"),
}

enum class DrawReason(val label: String) {
    REPETITION("重复局面不变作和"),
    INSUFFICIENT_MATERIAL("双方均无进攻子力"),
    MOVE_LIMIT("自然限着"),
    AGREEMENT("协议和棋"),
}

/** 单步记录：用于重复局面与长将/长捉裁决。 */
data class PlyRecord(
    val move: Move,
    val mover: Side,
    val captured: Int,
    val keyAfter: Long,
    val isCheck: Boolean,
    /** 本步新产生的“捉”目标格（着法后坐标）。 */
    val chaseTargets: Set<Int>,
)

/**
 * 规则裁判：困毙判负、将帅照面禁止、长将/长捉/一将一捉判例（亚洲象棋规则简化实现）。
 *
 * 捉的判定：着法后，己方某子（车马炮仕相；帅与兵卒捉子不算捉）可合法吃掉对方某子（非将帅、非未过河兵卒），
 * 且该目标无根，或目标价值高于攻击子（如马/炮捉车），并且该攻击关系是本步新产生的。
 */
object Rules {
    /** 子力等级：车 > 马 = 炮 > 仕 = 相 = 过河兵。 */
    private fun rankValue(t: PieceType): Int = when (t) {
        PieceType.ROOK -> 4
        PieceType.HORSE, PieceType.CANNON -> 3
        PieceType.ADVISOR, PieceType.ELEPHANT -> 2
        PieceType.PAWN -> 1
        PieceType.KING -> 9
    }

    /** side 方当前所有“有效捉子”关系（攻击子格, 目标格）。 */
    fun chasePairs(pos: Position, side: Side): Set<Long> {
        val result = HashSet<Long>()
        for (m in pos.pseudoLegalMoves(side, capturesOnly = true)) {
            val attacker = pos.board[m.from]
            val target = pos.board[m.to]
            val at = Piece.type(attacker)
            val tt = Piece.type(target)
            if (at == PieceType.KING || at == PieceType.PAWN) continue
            if (tt == PieceType.KING) continue
            if (tt == PieceType.PAWN && !Square.crossedRiver(m.to, side.opponent)) continue
            if (!pos.isLegalAfterPseudo(m)) continue
            val valuable = rankValue(tt) > rankValue(at)
            if (valuable || !isProtectedAfterCapture(pos, m)) {
                result += (m.from.toLong() shl 8) or m.to.toLong()
            }
        }
        return result
    }

    /** 攻击方吃子后，被吃方能否合法反吃（即目标是否有根）。 */
    fun isProtectedAfterCapture(pos: Position, capture: Move): Boolean {
        val owner = Piece.side(pos.board[capture.to])
        val cap = pos.makeMove(capture)
        var protected = false
        for (r in pos.pseudoLegalMoves(owner, capturesOnly = true)) {
            if (r.to == capture.to && pos.isLegalAfterPseudo(r)) {
                protected = true
                break
            }
        }
        pos.unmakeMove(capture, cap)
        return protected
    }

    /** 计算着法 m（由当前走棋方走出）新产生的捉子目标。pos 为着法前局面，函数结束后局面不变。 */
    fun newChaseTargets(pos: Position, m: Move): Set<Int> {
        val mover = pos.sideToMove
        val before = chasePairs(pos, mover).map { pair ->
            val a = (pair ushr 8).toInt()
            val t = (pair and 0xFF).toInt()
            val a2 = if (a == m.from) m.to else a
            (a2.toLong() shl 8) or t.toLong()
        }.toHashSet()
        val cap = pos.makeMove(m)
        val after = chasePairs(pos, mover)
        pos.unmakeMove(m, cap)
        return after.filter { it !in before }.map { (it and 0xFF).toInt() }.toSet()
    }

    /**
     * 根据最近一个重复循环裁决。plies 为循环内的全部着法（含双方），按时间顺序。
     * 返回 null 表示不构成违例（判和）。
     */
    fun adjudicateCycle(plies: List<PlyRecord>): GameResult {
        fun allCheck(side: Side): Boolean {
            val mine = plies.filter { it.mover == side }
            return mine.isNotEmpty() && mine.all { it.isCheck }
        }

        fun perpetualChase(side: Side): Boolean {
            val mine = plies.filter { it.mover == side }
            if (mine.isEmpty() || mine.all { it.isCheck }) return false
            if (!mine.all { it.isCheck || it.chaseTargets.isNotEmpty() }) return false
            var candidates: MutableSet<Int>? = null
            for (p in plies) {
                if (p.mover == side) {
                    if (p.isCheck && p.chaseTargets.isEmpty()) continue
                    candidates = if (candidates == null) p.chaseTargets.toMutableSet()
                    else candidates.intersect(p.chaseTargets).toMutableSet()
                    if (candidates.isEmpty()) return false
                } else if (candidates != null && p.move.from in candidates) {
                    candidates.remove(p.move.from)
                    candidates.add(p.move.to)
                }
            }
            return candidates != null && candidates.isNotEmpty()
        }

        val redCheck = allCheck(Side.RED)
        val blackCheck = allCheck(Side.BLACK)
        val redForbidden = redCheck || perpetualChase(Side.RED)
        val blackForbidden = blackCheck || perpetualChase(Side.BLACK)
        return when {
            redForbidden && !blackForbidden ->
                GameResult.Win(Side.BLACK, if (redCheck) WinReason.PERPETUAL_CHECK else WinReason.PERPETUAL_CHASE)
            blackForbidden && !redForbidden ->
                GameResult.Win(Side.RED, if (blackCheck) WinReason.PERPETUAL_CHECK else WinReason.PERPETUAL_CHASE)
            else -> GameResult.Draw(DrawReason.REPETITION)
        }
    }

    fun hasAttackingMaterial(pos: Position, side: Side): Boolean =
        pos.board.any { p ->
            p != 0 && Piece.belongsTo(p, side) &&
                Piece.type(p).let { it == PieceType.ROOK || it == PieceType.HORSE || it == PieceType.CANNON || it == PieceType.PAWN }
        }
}

/**
 * 带完整历史的对局状态：落子合法性校验、终局判断（将死/困毙）、重复局面与长打裁决、自然限着。
 */
class GameState(startFen: String = Position.START_FEN, val repetitionThreshold: Int = 3, val moveLimitPlies: Int = 120) {
    val startPosition: Position = Fen.parse(startFen, strict = false)
    val position: Position = startPosition.copy()
    private val _history = ArrayList<PlyRecord>()
    val history: List<PlyRecord> get() = _history
    private var pliesSinceCapture = 0
    private val captureClock = ArrayList<Int>()

    var result: GameResult = GameResult.Ongoing
        private set

    init {
        position.terminalStatus()?.let { result = terminalResult(it) }
    }

    val moves: List<Move> get() = _history.map { it.move }
    val sideToMove: Side get() = position.sideToMove

    fun legalMoves(): List<Move> = if (result.isOver) emptyList() else position.legalMoves()

    /** 走子；非法着法抛异常。返回本步记录。 */
    fun play(m: Move): PlyRecord {
        require(!result.isOver) { "对局已结束" }
        require(position.isLegal(m)) { "非法着法 ${m.uci} @ ${position.toFen()}" }
        val mover = position.sideToMove
        val chase = Rules.newChaseTargets(position, m)
        val cap = position.makeMove(m)
        val check = position.isInCheck(mover.opponent)
        val rec = PlyRecord(m, mover, cap, position.key, check, chase)
        _history += rec
        captureClock += pliesSinceCapture
        pliesSinceCapture = if (cap != 0) 0 else pliesSinceCapture + 1
        result = evaluateResult()
        return rec
    }

    fun play(text: String): PlyRecord = play(Notation.parseAnyOrThrow(position, text))

    fun undo(): PlyRecord? {
        val last = _history.removeLastOrNull() ?: return null
        position.unmakeMove(last.move, last.captured)
        pliesSinceCapture = captureClock.removeLast()
        result = GameResult.Ongoing
        return last
    }

    private fun terminalResult(t: TerminalStatus): GameResult {
        val loser = position.sideToMove
        return GameResult.Win(loser.opponent, if (t == TerminalStatus.CHECKMATE) WinReason.CHECKMATE else WinReason.STALEMATE)
    }

    private fun evaluateResult(): GameResult {
        position.terminalStatus()?.let { return terminalResult(it) }
        // 重复局面
        val key = position.key
        val occurrences = ArrayList<Int>() // 历史中出现该局面的 ply 索引（-1 表示初始局面）
        if (startPosition.key == key) occurrences += -1
        for (i in _history.indices) if (_history[i].keyAfter == key) occurrences += i
        if (occurrences.size >= repetitionThreshold) {
            val prev = occurrences[occurrences.size - 2]
            val cycle = _history.subList(prev + 1, _history.size)
            return Rules.adjudicateCycle(cycle)
        }
        if (!Rules.hasAttackingMaterial(position, Side.RED) && !Rules.hasAttackingMaterial(position, Side.BLACK)) {
            return GameResult.Draw(DrawReason.INSUFFICIENT_MATERIAL)
        }
        if (pliesSinceCapture >= moveLimitPlies) return GameResult.Draw(DrawReason.MOVE_LIMIT)
        return GameResult.Ongoing
    }

    /** 外部宣布结果（认输、超时、协议和）。 */
    fun declare(r: GameResult) {
        result = r
    }

    /** 当前局面在历史中出现的次数（含当前）。 */
    fun repetitionCount(): Int {
        val key = position.key
        var c = if (startPosition.key == key) 1 else 0
        for (h in _history) if (h.keyAfter == key) c++
        return c
    }
}
