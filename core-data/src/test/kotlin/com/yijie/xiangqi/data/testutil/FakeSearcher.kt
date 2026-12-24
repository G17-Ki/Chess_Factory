package com.yijie.xiangqi.data.testutil

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.Searcher

/**
 * 确定性的"一层全着法 + 吃子静态搜索"评估器，代替真实引擎用于复盘相关测试。
 * 分值为走子方视角 cp（子力差，不含将帅）。
 */
object FakeSearcher {
    private const val QS_DEPTH = 6

    private fun eval(p: Position): Int = p.material(p.sideToMove) - p.material(p.sideToMove.opponent)

    private fun qs(p: Position, alphaIn: Int, beta: Int, depth: Int): Int {
        val stand = eval(p)
        if (depth == 0 || stand >= beta) return stand
        var alpha = maxOf(alphaIn, stand)
        val captures = p.legalMoves().filter { p.board[it.to] != 0 }
            .sortedByDescending { Piece.type(p.board[it.to]).value }
        for (m in captures) {
            val cap = p.makeMove(m)
            val s = -qs(p, -beta, -alpha, depth - 1)
            p.unmakeMove(m, cap)
            if (s >= beta) return s
            if (s > alpha) alpha = s
        }
        return alpha
    }

    fun scored(p: Position): List<Pair<Move, Int>> {
        val work = p.copy()
        return work.legalMoves().map { m ->
            val cap = work.makeMove(m)
            val s = -qs(work, -100_000, 100_000, QS_DEPTH)
            work.unmakeMove(m, cap)
            m to s
        }.sortedByDescending { it.second }
    }

    val searcher: Searcher = Searcher { fen, _, multiPv ->
        val p = Fen.parse(fen, strict = false)
        val lines = scored(p).take(multiPv.coerceAtLeast(1)).mapIndexed { i, (m, s) ->
            PvInfo(multipv = i + 1, depth = 2, score = Score(cp = s), pv = listOf(m.uci))
        }
        SearchResult(fen, lines.firstOrNull()?.move, null, lines, p.sideToMove)
    }
}
