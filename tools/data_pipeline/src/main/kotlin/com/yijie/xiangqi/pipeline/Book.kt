package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side

/** 规范朝向下的一条边的累计统计。 */
class EdgeAcc {
    var games = 0
    var redWins = 0
    var draws = 0
    var blackWins = 0
    var seedGames = 0
    var name: String? = null
    var eco: String? = null
    var fromSeed = false
    var fromGames = false
    val total: Int get() = maxOf(games, seedGames)
}

/** 剪枝后的开局结点（规范朝向）。 */
class BookNode(
    val key: Long,
    val fen: String,
    val ply: Int,
    val parentKey: Long?,
    /** 父结点规范朝向下走到本结点的规范着法。 */
    val parentMove: Move?,
) {
    var systemId: String = "qita"
    var games: Int = 0
    var evalRed: Int? = null
    var wdlRed: IntArray? = null
    var depth: Int = 0
    var best: String? = null
}

class BookEdge(
    val fromKey: Long,
    val toKey: Long,
    val move: Move,
    val acc: EdgeAcc,
    var pct: Double = 0.0,
    var cpLoss: Int? = null,
    var systemId: String = "qita",
)

/** 规范化：对称局面上的左右等价着法统一为较小的打包值。 */
fun canonicalMove(pos: Position, move: Move): Move {
    var m = if (pos.isCanonical) move else move.mirror()
    if (pos.key == pos.mirrorKey) m = Move(minOf(m.packed, m.mirror().packed))
    return m
}

fun canonicalOriented(pos: Position): Position = if (pos.isCanonical) pos else pos.mirrored()

/**
 * 开局 DAG 构建：大规模对局逐着计数（规范 Zobrist 合并转置与镜像），
 * 种子语料按“跨源取最大”合并频次并补充 ECCO 名称。
 */
class BookBuilder(private val maxPly: Int, private val minGames: Int, private val seedMaxPly: Int = 40, private val seedMinGames: Int = 5) {
    val acc = HashMap<Long, HashMap<Int, EdgeAcc>>(1 shl 20)
    var gamesCounted = 0
        private set

    private fun edge(pos: Position, move: Move): EdgeAcc =
        acc.getOrPut(pos.canonicalKey) { HashMap(4) }.getOrPut(canonicalMove(pos, move).packed) { EdgeAcc() }

    fun addGame(g: CorpusGame) {
        if (!g.isStandardStart || g.moves.size < 6) return
        gamesCounted++
        val p = Position.startpos()
        for ((i, m) in g.moves.withIndex()) {
            if (i >= maxPly) break
            val e = edge(p, m)
            e.games++
            e.fromGames = true
            when (g.result) { "1-0" -> e.redWins++; "0-1" -> e.blackWins++; "1/2-1/2" -> e.draws++ }
            p.makeMove(m)
        }
    }

    /** 种子树中的一条实际着法（调用方保证合法）。 */
    fun addSeed(pos: Position, move: Move, count: Int, name: String?, eco: String?) {
        val e = edge(pos, move)
        e.seedGames = maxOf(e.seedGames, count)
        e.fromSeed = true
        if (e.name == null && !name.isNullOrBlank()) e.name = name
        if (e.eco == null && !eco.isNullOrBlank()) e.eco = eco
    }

    /** 从初始局面 BFS，保留达到频次阈值的边，得到最终 DAG。 */
    fun build(): Pair<LinkedHashMap<Long, BookNode>, List<BookEdge>> {
        val nodes = LinkedHashMap<Long, BookNode>()
        val edges = ArrayList<BookEdge>()
        val start = Position.startpos()
        nodes[start.canonicalKey] = BookNode(start.canonicalKey, Fen.format(canonicalOriented(start)), 0, null, null)
        val queue = ArrayDeque<Long>()
        queue += start.canonicalKey
        while (queue.isNotEmpty()) {
            val k = queue.removeFirst()
            val node = nodes.getValue(k)
            val pos = Fen.parse(node.fen, strict = false)
            val out = acc[k] ?: continue
            for ((packed, e) in out) {
                val keep = (e.total >= minGames && node.ply < maxPly) || (e.fromSeed && e.seedGames >= seedMinGames && node.ply < seedMaxPly)
                if (!keep) continue
                val m = Move(packed)
                if (!pos.isLegal(m)) continue
                val child = pos.copy().also { it.makeMove(m) }
                if (child.terminalStatus() != null) continue
                val ck = child.canonicalKey
                if (ck !in nodes) {
                    nodes[ck] = BookNode(ck, Fen.format(canonicalOriented(child)), node.ply + 1, k, m)
                    queue += ck
                }
                edges += BookEdge(k, ck, m, e)
            }
        }
        // 频次与占比
        val byFrom = edges.groupBy { it.fromKey }
        for ((k, list) in byFrom) {
            val total = list.sumOf { it.acc.total }.coerceAtLeast(1)
            for (e in list) e.pct = e.acc.total * 100.0 / total
            nodes[k]?.games = total
        }
        for (e in edges) nodes[e.toKey]?.let { if (it.games == 0) it.games = e.acc.total }
        assignSystems(nodes, edges)
        return nodes to edges
    }

    /** 体系划分：按首着（及黑方首应）归入 7 大体系或“其他开局”。 */
    private fun assignSystems(nodes: Map<Long, BookNode>, edges: List<BookEdge>) {
        val startKey = Position.startpos().canonicalKey
        for (n in nodes.values) {
            if (n.key == startKey) { n.systemId = ""; continue }
            val path = actualPath(nodes, n.key)
            n.systemId = systemOf(path)
        }
        for (e in edges) e.systemId = if (e.fromKey == startKey) nodes[e.toKey]?.systemId ?: "qita" else nodes[e.fromKey]?.systemId ?: "qita"
    }

    companion object {
        /** 结点的一条实际着法路径（从标准初始局面出发，沿 BFS 父指针）。 */
        fun actualPath(nodes: Map<Long, BookNode>, key: Long): List<Move> {
            val chain = ArrayList<Move>()
            var n = nodes[key]
            while (n?.parentMove != null) { chain += n.parentMove!!; n = nodes[n.parentKey!!] }
            chain.reverse()
            val p = Position.startpos()
            val out = ArrayList<Move>(chain.size)
            for (cm in chain) {
                val actual = if (p.isCanonical) cm else cm.mirror()
                val m = if (p.isLegal(actual)) actual else cm.mirror()
                p.makeMove(m)
                out += m
            }
            return out
        }

        fun systemOf(path: List<Move>): String {
            val first = path.firstOrNull()?.uci ?: return ""
            val second = path.getOrNull(1)?.uci
            return when (first) {
                "h2e2", "b2e2" -> "zhongpao"
                "c3c4", "g3g4" -> if (second == "c6c5" || second == "g6g5") "duibing" else "xianren"
                "g0e2", "c0e2" -> "feixiang"
                "b0c2", "h0g2" -> "qima"
                "h2d2", "b2f2" -> "guogong"
                "h2f2", "b2d2" -> "shijiao"
                else -> "qita"
            }
        }

        fun sideOfPly(ply: Int): Side = if (ply % 2 == 0) Side.RED else Side.BLACK
    }
}
