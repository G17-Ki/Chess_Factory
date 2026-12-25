package com.yijie.xiangqi.training.sparring

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Searcher
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.opening.OpeningGraph
import kotlin.math.exp
import kotlin.random.Random

/** 候选着（带拟人化打分细节，供 UI 展示“陪练为什么这样走”）。 */
data class Candidate(
    val move: Move,
    val expectation: Double,
    val loss: Double,
    val cp: Int,
    val utility: Double,
    val probability: Double,
)

enum class ChoiceReason(val label: String) {
    BOOK("开局库（按段位频率）"),
    MATE("发现杀棋"),
    NATURAL("拟人选择"),
    BLUNDER("复杂局面失误"),
    STEER("牵引至你的薄弱分支"),
    ONLY("唯一着法"),
}

data class SparringChoice(
    val move: Move,
    val reason: ChoiceReason,
    val candidates: List<Candidate>,
    val complexity: Double,
    val search: SearchResult?,
)

/**
 * 拟人化分段陪练（模型三）：Multi-PV + WDL + 复杂度。
 * 纯逻辑部分（[decide]）与搜索解耦，便于确定性单元测试。
 */
class HumanLikePlayer(
    private val searcher: Searcher,
    private val book: OpeningGraph? = null,
    private val random: Random = Random.Default,
) {
    data class Params(
        val rank: Rank,
        val style: Style = Style.SOLID,
        /** 用户薄弱局面（规范键），陪练会在不明显吃亏时把对局带向这些局面。 */
        val weakKeys: Set<Long> = emptySet(),
        /** 陷阱型风格使用的诱着局面键。 */
        val trapKeys: Set<Long> = emptySet(),
        val useBook: Boolean = true,
    )

    suspend fun choose(pos: Position, params: Params): SparringChoice {
        val legal = pos.legalMoves()
        require(legal.isNotEmpty()) { "无合法着法" }
        if (legal.size == 1) return SparringChoice(legal[0], ChoiceReason.ONLY, emptyList(), 0.0, null)

        if (params.useBook && book != null) {
            val lk = book.lookup(pos)
            if (lk != null && lk.moves.isNotEmpty() && lk.games >= 8) {
                val freqs = book.rankFrequencies(lk, params.rank)
                val styled = freqs.mapValues { (m, f) -> f * exp(STEER_BOOK * steerBonus(pos, m, params)) }
                val z = styled.values.sum()
                // 左右对称局面（如初始局面）库里只存规范朝向的着法，这里随机镜像，避免陪练永远只走一侧
                val pick = sample(styled.mapValues { it.value / z })?.let { m ->
                    val mm = m.mirror()
                    if (pos.key == pos.mirrorKey && mm != m && random.nextBoolean() && pos.isLegal(mm)) mm else m
                }
                if (pick != null) {
                    val cands = styled.map { (m, f) -> Candidate(m, 0.0, 0.0, 0, f, f / z) }.sortedByDescending { it.probability }
                    return SparringChoice(pick, ChoiceReason.BOOK, cands, 0.0, null)
                }
            }
        }
        val fen = Fen.format(pos)
        val k = minOf(params.rank.multiPv, legal.size)
        val result = searcher.search(fen, SearchLimit(nodes = params.rank.nodes), k)
        return decide(pos, result, params, random)
    }

    companion object {
        private const val STEER_BOOK = 1.2
        private const val BETA_STYLE = 0.6
        private const val BETA_STEER = 1.5
        private const val STEER_MAX_LOSS = 0.05

        /** WDL 期望得分（走子方视角）；无 WDL 时用 cp 逻辑斯蒂近似。 */
        fun expectation(pv: PvInfo): Double {
            pv.wdl?.let { if (it.total > 0) return it.expectation }
            pv.score.mate?.let { return if (it > 0) 1.0 else 0.0 }
            val cp = pv.score.cp ?: 0
            return 1.0 / (1.0 + exp(-cp / 220.0))
        }

        /** 由 Multi-PV 估计复杂度 χ ∈ [0,1]：好棋越少、唯一着越突出，越复杂。 */
        fun complexity(lines: List<PvInfo>): Double {
            if (lines.size < 2) return 0.0
            val e = lines.map(::expectation)
            val best = e.max()
            val good = e.count { best - it <= 0.03 }
            val scarcity = 1.0 - (good - 1).toDouble() / (lines.size - 1).coerceAtLeast(1)
            val gap = (best - e.sortedDescending()[1]).coerceIn(0.0, 0.3) / 0.3
            val balance = 1.0 - kotlin.math.abs(best - 0.5) * 1.6 // 胜负已分的局面不再“复杂”
            return ((0.65 * scarcity + 0.35 * gap) * balance.coerceIn(0.2, 1.0)).coerceIn(0.0, 1.0)
        }

        fun styleFeature(pos: Position, m: Move, style: Style, pv: PvInfo?, trapKeys: Set<Long>): Double {
            val mover = pos.sideToMove
            val captured = pos[m.to]
            val piece = pos[m.from]
            val check = pos.givesCheck(m)
            return when (style) {
                Style.AGGRESSIVE -> {
                    var s = 0.0
                    if (check) s += 0.6
                    if (captured != 0) s += 0.4 + Piece.type(captured).value / 2000.0
                    val forward = if (mover == Side.RED) Square.rank(m.to) - Square.rank(m.from) else Square.rank(m.from) - Square.rank(m.to)
                    if (forward > 0 && Piece.type(piece) != PieceType.KING) s += 0.15
                    if (Square.crossedRiver(m.to, mover) && !Square.crossedRiver(m.from, mover)) s += 0.25
                    s
                }
                Style.SOLID -> {
                    var s = 0.0
                    pv?.wdl?.let { s += it.draw / 1000.0 * 0.6 }
                    val t = Piece.type(piece)
                    if (t == PieceType.ADVISOR || t == PieceType.ELEPHANT) s += 0.2
                    if (Square.crossedRiver(m.to, mover) && t != PieceType.PAWN) s -= 0.15
                    s
                }
                Style.TRAPPY -> {
                    var s = 0.0
                    val after = pos.copy().also { it.makeMove(m) }
                    if (after.canonicalKey in trapKeys) s += 1.0
                    pv?.wdl?.let { s += (1.0 - it.draw / 1000.0) * 0.3 }
                    if (check) s += 0.2
                    s
                }
            }
        }

        private fun steerBonus(pos: Position, m: Move, params: Params): Double {
            if (params.weakKeys.isEmpty()) return 0.0
            val after = pos.copy().also { it.makeMove(m) }
            if (after.canonicalKey in params.weakKeys) return 1.0
            // 两层内可达
            for (r in after.legalMoves()) {
                val c = after.makeMove(r)
                val hit = after.canonicalKey in params.weakKeys
                after.unmakeMove(r, c)
                if (hit) return 0.6
            }
            return 0.0
        }

        private fun naturalness(pos: Position, m: Move): Double {
            var s = 1.0
            if (pos[m.to] != 0) s += 1.0
            if (pos.givesCheck(m)) s += 0.8
            val mover = pos.sideToMove
            val fwd = if (mover == Side.RED) Square.rank(m.to) - Square.rank(m.from) else Square.rank(m.from) - Square.rank(m.to)
            if (fwd > 0) s += 0.4
            return s
        }

        /**
         * 拟人化决策（纯函数）：将杀保护 → 失误模型 → softmax(效用) 抽样。
         */
        fun decide(pos: Position, result: SearchResult, params: Params, random: Random): SparringChoice {
            val lines = result.lines.filter { it.move != null }
            if (lines.isEmpty()) {
                val m = result.bestMove?.let(Move::parseOrNull) ?: pos.legalMoves().first()
                return SparringChoice(m, ChoiceReason.NATURAL, emptyList(), 0.0, result)
            }
            val rank = params.rank
            val chi = complexity(lines)
            val best = lines.first()
            val bestMove = Move.parse(best.move!!)
            // 1) 将杀保护
            val mate = best.score.mate
            if (mate != null && mate > 0 && mate <= rank.protectMate) {
                return SparringChoice(bestMove, ChoiceReason.MATE, emptyList(), chi, result)
            }
            val exps = lines.map(::expectation)
            val eBest = exps.max()
            data class Raw(val move: Move, val e: Double, val loss: Double, val cp: Int, val pv: PvInfo)
            val raws = lines.mapIndexedNotNull { i, pv ->
                val m = Move.parseOrNull(pv.move!!) ?: return@mapIndexedNotNull null
                if (!pos.isLegal(m)) return@mapIndexedNotNull null
                Raw(m, exps[i], eBest - exps[i], pv.score.toCp(), pv)
            }
            // 2) 复杂度驱动的失误：在“看起来自然的错着”中抽样
            val pBlunder = rank.blunderBase * chi
            if (random.nextDouble() < pBlunder) {
                val pool = raws.filter { it.loss >= 0.06 && it.loss <= rank.blunderMaxLoss }
                if (pool.isNotEmpty()) {
                    val w = pool.associate { it.move to naturalness(pos, it.move) }
                    val z = w.values.sum()
                    val pick = sample(w.mapValues { it.value / z }, random)!!
                    val cands = raws.map { Candidate(it.move, it.e, it.loss, it.cp, 0.0, if (it.move == pick) 1.0 else 0.0) }
                    return SparringChoice(pick, ChoiceReason.BLUNDER, cands, chi, result)
                }
            }
            // 3) softmax 效用
            val utils = raws.map { r ->
                var u = -r.loss / rank.temperature
                u += BETA_STYLE * styleFeature(pos, r.move, params.style, r.pv, params.trapKeys)
                if (r.loss <= STEER_MAX_LOSS) u += BETA_STEER * steerBonus(pos, r.move, params)
                u
            }
            val maxU = utils.max()
            val ex = utils.map { exp(it - maxU) }
            val z = ex.sum()
            val probs = ex.map { it / z }
            val cands = raws.indices.map { Candidate(raws[it].move, raws[it].e, raws[it].loss, raws[it].cp, utils[it], probs[it]) }
            val pick = sample(cands.associate { it.move to it.probability }, random)!!
            val steered = params.weakKeys.isNotEmpty() && steerBonus(pos, pick, params) > 0 && pick != bestMove
            return SparringChoice(pick, if (steered) ChoiceReason.STEER else ChoiceReason.NATURAL, cands.sortedByDescending { it.probability }, chi, result)
        }

        fun <T> sample(probs: Map<T, Double>, random: Random = Random.Default): T? {
            if (probs.isEmpty()) return null
            var r = random.nextDouble()
            var last: T? = null
            for ((k, p) in probs) {
                last = k
                r -= p
                if (r <= 0) return k
            }
            return last
        }
    }

    private fun sample(probs: Map<Move, Double>): Move? = Companion.sample(probs, random)
}
