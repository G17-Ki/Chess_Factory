package com.yijie.xiangqi.training.opening

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.training.Rank
import kotlin.math.exp
import kotlin.math.pow

/** 知识库中的局面行（规范朝向）。 */
data class BookPositionRow(
    val key: Long,
    val fen: String,
    val evalCp: Int?,
    val wdl: IntArray?,
    val depth: Int,
    val best: String?,
    val games: Int,
)

/** 知识库中的边（走法为规范朝向 UCI）。 */
data class BookEdgeRow(
    val fromKey: Long,
    val toKey: Long,
    val move: String,
    val name: String?,
    val eco: String?,
    val games: Int,
    val pct: Double,
    val cpLoss: Int?,
    val systemId: String?,
)

/** 开局 DAG 数据来源（App 用 SQLite，管线用内存）。 */
interface OpeningSource {
    fun position(key: Long): BookPositionRow?
    fun edges(fromKey: Long): List<BookEdgeRow>
}

/** 面向实际局面朝向的候选着。 */
data class BookMove(
    val move: Move,
    val name: String?,
    val eco: String?,
    val games: Int,
    val pct: Double,
    val cpLoss: Int?,
    val toKey: Long,
    val systemId: String?,
)

data class BookLookup(
    val key: Long,
    val mirrored: Boolean,
    val evalCpRed: Int?,
    val wdlRed: IntArray?,
    val best: Move?,
    val games: Int,
    val moves: List<BookMove>,
)

/**
 * 开局 DAG：按规范 Zobrist 键（min(key, mirrorKey)）索引，天然合并转置与左右镜像。
 * 若实际局面不是规范朝向，取出的规范走法需镜像回实际朝向。
 */
class OpeningGraph(private val source: OpeningSource) {

    fun lookup(pos: Position): BookLookup? {
        val key = pos.canonicalKey
        val mirrored = !pos.isCanonical
        val row = source.position(key)
        val edges = source.edges(key)
        if (row == null && edges.isEmpty()) return null
        val moves = edges.mapNotNull { e ->
            val m = Move.parseOrNull(e.move) ?: return@mapNotNull null
            val actual = if (mirrored) m.mirror() else m
            if (!pos.isLegal(actual)) return@mapNotNull null
            BookMove(actual, e.name, e.eco, e.games, e.pct, e.cpLoss, e.toKey, e.systemId)
        }.sortedByDescending { it.games }
        // 规范局面行里的 FEN 可能与实际朝向/走子方视角不同；评估统一存红方视角
        val best = row?.best?.let(Move::parseOrNull)?.let { if (mirrored) it.mirror() else it }?.takeIf { pos.isLegal(it) }
        return BookLookup(key, mirrored, row?.evalCp, row?.wdl, best, row?.games ?: moves.sumOf { it.games }, moves)
    }

    /**
     * 业 r 段遭遇率 f_r(m) ∝ p(m)^α_r · exp(-cpLoss/τ_r)，p 采用加一平滑。
     */
    fun rankFrequencies(lookup: BookLookup, rank: Rank): Map<Move, Double> =
        rankFrequencies(lookup.moves.map { Triple(it.move, it.games, it.cpLoss) }, rank)

    companion object {
        fun <T> rankFrequencies(cands: List<Triple<T, Int, Int?>>, rank: Rank): Map<T, Double> {
            if (cands.isEmpty()) return emptyMap()
            val n = cands.sumOf { it.second }.toDouble()
            val k = cands.size
            val raw = cands.map { (m, games, loss) ->
                val p = (games + 1.0) / (n + k)
                val l = (loss ?: 60).coerceAtLeast(0)
                m to p.pow(rank.alpha) * exp(-l / rank.tauCp)
            }
            val z = raw.sumOf { it.second }
            return raw.associate { it.first to it.second / z }
        }

        /** 将一条走法序列（实际朝向）转换为规范键路径。 */
        fun keyPath(startFen: String, moves: List<Move>): List<Long> {
            val p = Fen.parse(startFen, strict = false)
            val out = ArrayList<Long>(moves.size + 1)
            out += p.canonicalKey
            for (m in moves) { p.makeMove(m); out += p.canonicalKey }
            return out
        }
    }
}

/** 内存实现（数据管线与单元测试使用）。 */
class InMemoryOpeningSource : OpeningSource {
    val positions = HashMap<Long, BookPositionRow>()
    val edgeMap = HashMap<Long, MutableList<BookEdgeRow>>()
    override fun position(key: Long) = positions[key]
    override fun edges(fromKey: Long): List<BookEdgeRow> = edgeMap[fromKey] ?: emptyList()

    /**
     * 按实际局面添加一条人类走法（自动规范化朝向，转置合并计数）。
     */
    fun addMove(pos: Position, move: Move, games: Int, name: String? = null, eco: String? = null, systemId: String? = null): Long {
        val mirrored = !pos.isCanonical
        val from = pos.canonicalKey
        var canonMove = if (mirrored) move.mirror() else move
        // 自身左右对称的局面（如开局初始局面）：左右等价着法归一为同一条边
        if (pos.key == pos.mirrorKey) canonMove = minOf(canonMove.packed, canonMove.mirror().packed).let(::Move)
        val child = pos.copy().also { it.makeMove(move) }
        val to = child.canonicalKey
        val list = edgeMap.getOrPut(from) { ArrayList() }
        val idx = list.indexOfFirst { it.move == canonMove.uci }
        if (idx >= 0) {
            val e = list[idx]
            list[idx] = e.copy(games = e.games + games, name = e.name ?: name, eco = e.eco ?: eco, systemId = e.systemId ?: systemId)
        } else {
            list += BookEdgeRow(from, to, canonMove.uci, name, eco, games, 0.0, null, systemId)
        }
        if (from !in positions) positions[from] = BookPositionRow(from, Fen.format(if (mirrored) pos.mirrored() else pos), null, null, 0, null, 0)
        if (to !in positions) positions[to] = BookPositionRow(to, Fen.format(if (child.isCanonical) child else child.mirrored()), null, null, 0, null, 0)
        return to
    }

    /** 重新计算每个结点的出边占比与局面总频次。 */
    fun finalizeCounts() {
        for ((k, list) in edgeMap) {
            val total = list.sumOf { it.games }.coerceAtLeast(1)
            for (i in list.indices) list[i] = list[i].copy(pct = list[i].games * 100.0 / total)
            positions[k]?.let { positions[k] = it.copy(games = maxOf(it.games, list.sumOf { e -> e.games })) }
        }
    }
}
