package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.Rank
import java.util.PriorityQueue
import kotlin.math.exp

/**
 * 从开局 DAG 生成：
 * - 骨架线（Skeleton Sprint）：每个体系按路径概率最高的若干条主干；
 * - 段位预设开局库（业5→业9，红/黑）：己方每步取“流行且稳健”的一着，对方覆盖占比 ≥ 阈值的全部应着。
 */
class LinesBuilder(private val nodes: Map<Long, BookNode>, edges: List<BookEdge>, private val seedKeys: Set<Long> = emptySet()) {
    private val out = edges.groupBy { it.fromKey }
    private val nameOf = HashMap<Pair<Long, Int>, String>().also { m -> edges.forEach { e -> e.acc.name?.let { m[e.fromKey to e.move.packed] = it } } }

    /** 在实际局面 p 上列出书中着法（实际朝向）。 */
    private fun bookMoves(p: Position): List<Pair<Move, BookEdge>> {
        val key = p.canonicalKey
        val list = out[key] ?: return emptyList()
        val mirrored = !p.isCanonical
        return list.mapNotNull { e ->
            val m = if (mirrored) e.move.mirror() else e.move
            when {
                p.isLegal(m) -> m to e
                p.key == p.mirrorKey && p.isLegal(e.move.mirror()) -> e.move.mirror() to e
                else -> null
            }
        }
    }

    private fun lineName(moves: List<Move>): String {
        val p = Position.startpos()
        var last = "开局"
        for (m in moves) {
            nameOf[p.canonicalKey to canonicalMove(p, m).packed]?.let { last = it }
            p.makeMove(m)
        }
        return last
    }

    private class Partial(val moves: List<Move>, val logP: Double, val games: Int)

    fun skeletons(systems: List<SystemSeed>, perSystem: Int = 6, maxPly: Int = 16, minGames: Int = 30): List<LineRow> {
        val rows = ArrayList<LineRow>()
        val root = Position.startpos()
        for (s in systems + SystemSeed("qita", "其他开局", "", 0, 99)) {
            val firstMoves = bookMoves(root).filter { (m, _) -> BookBuilder.systemOf(listOf(m)) == s.id || (s.id == "duibing" && BookBuilder.systemOf(listOf(m)) == "xianren") }
            if (firstMoves.isEmpty()) continue
            val pq = PriorityQueue<Partial>(compareByDescending { it.logP })
            for ((m, e) in firstMoves) pq += Partial(listOf(m), 0.0, e.acc.total)
            val done = ArrayList<Partial>()
            var expanded = 0
            while (pq.isNotEmpty() && done.size < perSystem && expanded < 20000) {
                val cur = pq.poll()
                expanded++
                if (BookBuilder.systemOf(cur.moves) != s.id && cur.moves.size >= 2) continue
                val p = Position.startpos().also { q -> cur.moves.forEach { q.makeMove(it) } }
                val next = bookMoves(p).filter { it.second.acc.total >= minGames }
                if (cur.moves.size >= maxPly || next.isEmpty()) { if (cur.moves.size >= 8) done += cur; continue }
                val total = next.sumOf { it.second.acc.total }.toDouble()
                for ((m, e) in next) pq += Partial(cur.moves + m, cur.logP + kotlin.math.ln(e.acc.total / total), e.acc.total)
            }
            for (d in done) rows += conventionalOrientation(d.moves, seedKeys).let { mv -> LineRow(s.id, lineName(mv), Position.START_FEN, mv, "skeleton", "开局库路径概率", d.games, null, List(mv.size) { null }, null, null) }
        }
        return rows
    }

    fun presets(): List<LineRow> {
        val rows = ArrayList<LineRow>()
        for (rank in Rank.entries) {
            val depth = when (rank) { Rank.L5 -> 10; Rank.L6 -> 14; Rank.L7 -> 18; Rank.L8 -> 22; Rank.L9 -> 26 }
            val thr = when (rank) { Rank.L5 -> 30.0; Rank.L6 -> 20.0; Rank.L7 -> 12.0; Rank.L8 -> 8.0; Rank.L9 -> 5.0 }
            val cap = when (rank) { Rank.L5 -> 16; Rank.L6 -> 40; Rank.L7 -> 80; Rank.L8 -> 140; Rank.L9 -> 220 }
            for (side in Side.entries) {
                val leaves = ArrayList<Pair<List<Move>, Int>>()
                fun dfs(p: Position, moves: List<Move>, games: Int) {
                    if (leaves.size >= cap) return
                    val bm = bookMoves(p).filter { it.second.acc.total >= 5 }
                    if (moves.size >= depth || bm.isEmpty()) { if (moves.size >= 4) leaves += moves to games; return }
                    if (p.sideToMove == side) {
                        // 己方：流行度 × 稳健度（cpLoss 越小越好）
                        val pick = bm.maxByOrNull { (_, e) -> e.acc.total * exp(-(e.cpLoss ?: 40) / 35.0) } ?: return
                        val c = p.makeMove(pick.first)
                        dfs(p, moves + pick.first, pick.second.acc.total)
                        p.unmakeMove(pick.first, c)
                    } else {
                        val opp = bm.filter { it.second.pct >= thr }.sortedByDescending { it.second.acc.total }
                        if (opp.isEmpty()) { if (moves.size >= 4) leaves += moves to games; return }
                        for ((m, e) in opp) {
                            val c = p.makeMove(m)
                            dfs(p, moves + m, e.acc.total)
                            p.unmakeMove(m, c)
                        }
                    }
                }
                dfs(Position.startpos(), emptyList(), 0)
                val tag = "${rank.name}|${if (side == Side.RED) "red" else "black"}"
                for ((raw, games) in leaves) {
                    val moves = conventionalOrientation(raw, seedKeys)
                    rows += LineRow(BookBuilder.systemOf(moves), "${rank.label}·${side.chineseName}·${lineName(moves)}", Position.START_FEN, moves,
                        "preset", "开局库（己方流行稳健着 + 对方占比≥${thr.toInt()}% 应着）", games, null, List(moves.size) { null }, tag, null)
                }
            }
        }
        return rows
    }

    companion object {
        fun fromSeed(lines: List<SeedLine>): List<LineRow> {
            val idxOf = HashMap<String, Int>()
            lines.forEachIndexed { i, l -> l.externalId?.let { idxOf[it] = i } }
            return lines.map { l ->
                val sys = if (Fen.parse(l.startFen, strict = false).key == Position.startpos().key) BookBuilder.systemOf(l.moves).ifEmpty { "qita" } else "qita"
                LineRow(sys, l.name, l.startFen, l.moves, l.kind, l.source, l.games, l.parentExternalId?.let { idxOf[it] }, l.comments, null, l.explanation)
            }
        }
    }
}
