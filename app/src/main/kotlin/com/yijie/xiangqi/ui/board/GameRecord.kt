package com.yijie.xiangqi.ui.board

import androidx.compose.runtime.Immutable
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position

/**
 * 不可变棋谱：起始局面 + 着法序列，预先计算每一步后的局面快照与中文记谱。
 * ply 0 为起始局面，ply i 为第 i 步之后。
 */
@Immutable
class GameRecord private constructor(
    val start: Position,
    val moves: List<Move>,
    private val positions: List<Position>,
    val notation: List<String>,
) {
    val size: Int get() = moves.size

    /** 第 ply 步后的局面（返回内部快照，请勿修改；需要走子时先 copy()）。 */
    fun positionAt(ply: Int): Position = positions[ply.coerceIn(0, moves.size)]

    fun lastMoveAt(ply: Int): Move? = if (ply <= 0) null else moves.getOrNull(ply - 1)

    /** 在第 ply 步处走出 move：若与原谱下一步相同则沿用，否则截断后续并追加（形成新分支）。 */
    fun play(ply: Int, move: Move): GameRecord {
        val p = ply.coerceIn(0, moves.size)
        if (p < moves.size && moves[p] == move) return this
        val base = positionAt(p)
        require(base.isLegal(move)) { "非法着法: ${move.uci}" }
        val next = base.copy().also { it.makeMove(move) }
        return GameRecord(
            start,
            moves.subList(0, p) + move,
            positions.subList(0, p + 1) + next,
            notation.subList(0, p) + Notation.toChinese(base, move),
        )
    }

    /** 截断到 ply（悔棋）。 */
    fun truncate(ply: Int): GameRecord {
        val p = ply.coerceIn(0, moves.size)
        if (p == moves.size) return this
        return GameRecord(start, moves.subList(0, p), positions.subList(0, p + 1), notation.subList(0, p))
    }

    /** 带回合序号的记谱文本，如 “1. 炮二平五”、“马8进7”。 */
    fun label(ply: Int): String {
        val idx = ply - 1
        val mover = positionAt(idx).sideToMove
        val n = notation[idx]
        val round = positionAt(idx).fullmoveNumber
        return if (mover == com.yijie.xiangqi.core.Side.RED) "$round. $n" else n
    }

    companion object {
        fun of(start: Position = Position.startpos(), moves: List<Move> = emptyList()): GameRecord {
            val positions = ArrayList<Position>(moves.size + 1)
            val notation = ArrayList<String>(moves.size)
            var cur = start.copy()
            positions.add(cur)
            for (m in moves) {
                require(cur.isLegal(m)) { "非法着法: ${m.uci} @ ${cur.toFen()}" }
                notation.add(Notation.toChinese(cur, m))
                cur = cur.copy().also { it.makeMove(m) }
                positions.add(cur)
            }
            return GameRecord(start.copy(), moves.toList(), positions, notation)
        }

        /** 由 UCI 着法串解析，遇到非法着法即停止（保证棋谱永远合法）。 */
        fun fromUci(start: Position, uciMoves: List<String>): GameRecord {
            val legal = ArrayList<Move>()
            val cur = start.copy()
            for (s in uciMoves) {
                val m = Move.parseOrNull(s) ?: break
                if (!cur.isLegal(m)) break
                cur.makeMove(m)
                legal.add(m)
            }
            return of(start, legal)
        }
    }
}
