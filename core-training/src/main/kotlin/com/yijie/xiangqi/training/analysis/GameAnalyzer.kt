package com.yijie.xiangqi.training.analysis

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.TerminalStatus
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Searcher
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.Explanation
import com.yijie.xiangqi.training.explain.MotifExplainer
import kotlin.math.exp
import kotlin.math.roundToInt

/** 招法质量徽章。 */
enum class MoveBadge(val symbol: String, val label: String) {
    BRILLIANT("!!", "妙手"),
    STRIKE("⚡", "飞刀"),
    GOOD("✓", "正招"),
    INACCURACY("?!", "缓手"),
    MISTAKE("?", "漏着"),
    BLUNDER("??", "大漏");

    val isError: Boolean get() = this == INACCURACY || this == MISTAKE || this == BLUNDER
}

/** 单步分析结果。评估统一为红方视角 cp；胜率为走子方视角 0..1。 */
data class PlyAnalysis(
    val ply: Int,
    val move: Move,
    val mover: Side,
    val chinese: String,
    val fenBefore: String,
    val evalBeforeRed: Int,
    val evalAfterRed: Int,
    val winBefore: Double,
    val winAfter: Double,
    val cpLoss: Int,
    val badge: MoveBadge,
    val bestMove: Move?,
    val bestLine: List<Move>,
    val secondGapCp: Int,
    val accuracy: Double,
    val explanation: Explanation?,
) {
    val winDrop: Double get() = (winBefore - winAfter).coerceAtLeast(0.0)
}

/** 段位表现（如 业7+）。 */
data class Performance(val rank: Rank, val plus: Boolean, val reliable: Boolean = true) {
    val label: String get() = if (!reliable) UNRELIABLE_LABEL else rank.label + if (plus) "+" else ""

    companion object {
        /** 己方着法少于该数时样本过少，不给出等效段位（避免 1 步认输显示「业9+」）。 */
        const val MIN_MOVES = 10
        const val UNRELIABLE_LABEL = "样本不足"
    }
}

data class SideStats(val accuracy: Double, val acpl: Int, val counts: Map<MoveBadge, Int>, val performance: Performance)

data class GameReport(
    val startFen: String,
    val plies: List<PlyAnalysis>,
    /** 每个局面的红方评估（长度 = plies + 1）。 */
    val evalCurve: List<Int>,
    /** 红方胜率曲线 0..1（长度 = plies + 1）。 */
    val winCurve: List<Double>,
    val red: SideStats,
    val black: SideStats,
    /** 胜负手：胜率变化最大的若干步（按 ply 排序）。 */
    val turningPoints: List<Int>,
)

/**
 * 全盘复盘分析：逐局面 MultiPV=2 搜索，得到 cp 损失、胜率下降、徽章、准确率与等效段位。
 */
class GameAnalyzer(private val searcher: Searcher) {

    /**
     * 全盘复盘：采用从终局向开局的倒序搜索（positions.lastIndex downTo 0），
     * 让后序局面的搜索结果直接留在引擎置换表（Hash）中供前序局面复用，显著降低全盘复盘耗时。
     * [onProgress] 仍按已完成局面数单调递增回调（1..total）。
     */
    suspend fun analyze(
        startFen: String,
        moves: List<Move>,
        limit: SearchLimit = SearchLimit(depth = 14),
        explain: Boolean = true,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): GameReport {
        val pos = Fen.parse(startFen, strict = false)
        val positions = ArrayList<Position>(moves.size + 1)
        positions += pos.copy()
        for (m in moves) {
            require(pos.isLegal(m)) { "非法着法 ${m.uci} @ ${Fen.format(pos)}" }
            pos.makeMove(m)
            positions += pos.copy()
        }
        val evals = arrayOfNulls<NodeEval>(positions.size)
        var done = 0
        for (i in positions.lastIndex downTo 0) {
            evals[i] = evaluate(positions[i], limit)
            onProgress(++done, positions.size)
        }
        return build(startFen, positions, moves, evals.map { it!! }, explain)
    }

    /**
     * 可续跑的复盘：已评估的局面直接取自 [cache]（键 = FEN + 搜索上限），新评估写回缓存。
     * 采用从终局向开局倒序扫描（positions.lastIndex downTo 0）复用引擎置换表 Hash 提速；
     * 中途取消后再次调用即可从缓存断点继续（如离开页面再回来）。
     * [onNode] 在每个局面评估完成后回调（局面序号、红方 cp、局面总数），便于 UI 逐步绘制胜率曲线。
     */
    suspend fun analyzeCached(
        startFen: String,
        moves: List<Move>,
        limit: SearchLimit,
        cache: MutableMap<String, NodeEval>,
        explain: Boolean = true,
        onNode: (index: Int, redCp: Int, total: Int) -> Unit = { _, _, _ -> },
    ): GameReport {
        val pos = Fen.parse(startFen, strict = false)
        val positions = ArrayList<Position>(moves.size + 1)
        positions += pos.copy()
        for (m in moves) {
            require(pos.isLegal(m)) { "非法着法 ${m.uci} @ ${Fen.format(pos)}" }
            pos.makeMove(m)
            positions += pos.copy()
        }
        val evals = arrayOfNulls<NodeEval>(positions.size)
        for (i in positions.lastIndex downTo 0) {
            val p = positions[i]
            val key = cacheKey(p, limit)
            val e = cache[key] ?: evaluate(p, limit).also { cache[key] = it }
            evals[i] = e
            onNode(i, if (p.sideToMove == Side.RED) e.cp else -e.cp, positions.size)
        }
        return build(startFen, positions, moves, evals.map { it!! }, explain)
    }

    /** 局面评估（走子方视角）。 */
    data class NodeEval(val cp: Int, val win: Double, val lines: List<PvInfo>, val terminal: Boolean)

    private suspend fun evaluate(p: Position, limit: SearchLimit): NodeEval {
        when (p.terminalStatus()) {
            TerminalStatus.CHECKMATE, TerminalStatus.STALEMATE -> return NodeEval(-Score.MATE_CP, 0.0, emptyList(), true)
            null -> {}
        }
        val k = minOf(2, p.legalMoves().size)
        val r: SearchResult = searcher.search(Fen.format(p), limit, k)
        val best = r.best ?: return NodeEval(0, 0.5, emptyList(), false)
        return NodeEval(best.score.toCp(), humanWin(best), r.lines, false)
    }

    private fun build(startFen: String, positions: List<Position>, moves: List<Move>, evals: List<NodeEval>, explain: Boolean): GameReport {
        val plies = ArrayList<PlyAnalysis>(moves.size)
        val redCurve = evals.mapIndexed { i, e -> if (positions[i].sideToMove == Side.RED) e.cp else -e.cp }
        val redWin = evals.mapIndexed { i, e -> if (positions[i].sideToMove == Side.RED) e.win else 1.0 - e.win }
        var prevBadge: MoveBadge? = null
        for ((i, m) in moves.withIndex()) {
            val before = positions[i]
            val mover = before.sideToMove
            val eb = evals[i]
            val ea = evals[i + 1]
            val cpBefore = eb.cp
            val cpAfter = -ea.cp
            val winBefore = eb.win
            val winAfter = 1.0 - ea.win
            val bestMove = eb.lines.firstOrNull()?.move?.let(Move::parseOrNull)
            val isBest = bestMove == m
            val loss = if (isBest) 0 else (clampCp(cpBefore) - clampCp(cpAfter)).coerceAtLeast(0)
            val gap = if (eb.lines.size >= 2) clampCp(eb.lines[0].score.toCp()) - clampCp(eb.lines[1].score.toCp()) else 0
            val bestLine = eb.lines.firstOrNull()?.pv.orEmpty().mapNotNull(Move::parseOrNull)
            val pvAfter = ea.lines.firstOrNull()?.pv.orEmpty().mapNotNull(Move::parseOrNull)
            val sacrifice = isSacrifice(before, m, pvAfter)
            val drop = if (isBest) 0.0 else (winBefore - winAfter).coerceAtLeast(0.0)
            val badge = classify(loss, drop, gap, isBest || loss <= 10, sacrifice, prevBadge?.let { it == MoveBadge.MISTAKE || it == MoveBadge.BLUNDER } ?: false, winBefore)
            val acc = moveAccuracy(winBefore * 100, (winBefore - drop) * 100)
            val expl = if (explain) runCatching {
                MotifExplainer.explain(
                    before, m,
                    EngineContext(cpBefore, cpAfter, winBefore, winAfter, pvAfter, bestMove),
                )
            }.getOrNull() else null
            plies += PlyAnalysis(
                i + 1, m, mover, Notation.toChinese(before, m), Fen.format(before),
                redCurve[i], redCurve[i + 1], winBefore, winAfter, loss, badge, bestMove, bestLine, gap, acc, expl,
            )
            prevBadge = badge
        }
        val turning = plies.sortedByDescending { it.winDrop }.filter { it.winDrop >= 0.10 }.take(3).map { it.ply }.sorted()
        return GameReport(startFen, plies, redCurve, redWin, sideStats(plies, Side.RED), sideStats(plies, Side.BLACK), turning)
    }

    companion object {
        /** 将杀分截断，避免一步杀前后造成上万 cp 的损失。 */
        fun clampCp(cp: Int): Int = cp.coerceIn(-2000, 2000)

        /** [analyzeCached] 的缓存键：局面 FEN + 搜索上限。 */
        fun cacheKey(p: Position, limit: SearchLimit): String =
            "${Fen.format(p)}|d${limit.depth}|t${limit.movetimeMs}|n${limit.nodes}"

        /** 期望得分：优先 WDL，否则 cp 逻辑斯蒂。 */
        fun winOf(pv: PvInfo): Double {
            pv.wdl?.let { if (it.total > 0) return it.expectation }
            pv.score.mate?.let { return if (it > 0) 1.0 else 0.0 }
            return cpToWin(pv.score.cp ?: 0)
        }

        /**
         * 复盘用的“业余视角”胜率：cp 平滑逻辑映射（杀棋饱和到 0/1）。
         * Pikafish 的 WDL 以顶级对弈为标定，开局 +90cp 就会给出很陡的胜率跳变，
         * 用它给业5~业9 判徽章会把 70cp 的小亏判成“大漏”，且随搜索抖动跨档；cp 曲线更稳定、更贴近人类实战。
         */
        fun humanWin(pv: PvInfo): Double {
            pv.score.mate?.let { return if (it > 0) 1.0 else 0.0 }
            return cpToWin(clampCp(pv.score.cp ?: 0))
        }

        fun cpToWin(cp: Int): Double = 1.0 / (1.0 + exp(-cp / 220.0))

        /**
         * 徽章判定（纯函数）：
         * - ?? : 胜率下降 ≥ 0.20 或 cp 损失 > 300
         * - ?  : 胜率下降 ≥ 0.10 或 cp 损失 120~300
         * - ?! : 胜率下降 ≥ 0.05 或 cp 损失 50~120
         * - !! : 最佳/近最佳，且为有补偿的弃子
         * - ⚡ : 最佳着领先次佳 ≥ 150 cp（唯一正着），或精准惩罚对方上一步漏着
         * - ✓  : 其余
         */
        fun classify(
            lossCp: Int,
            winDrop: Double,
            gapCp: Int,
            isBest: Boolean,
            sacrifice: Boolean,
            punishes: Boolean,
            winBefore: Double = 0.5,
        ): MoveBadge {
            // 胜局已定时，cp 大幅波动但胜率几乎不变，不应判为大漏
            val decided = winBefore > 0.97 && winDrop < 0.05
            if (!decided) {
                if (winDrop >= 0.20 || lossCp > 300) return MoveBadge.BLUNDER
                if (winDrop >= 0.10 || lossCp >= 120) return MoveBadge.MISTAKE
                if (winDrop >= 0.05 || lossCp >= 50) return MoveBadge.INACCURACY
            }
            if (isBest && sacrifice) return MoveBadge.BRILLIANT
            if (isBest && (gapCp >= 150 || (punishes && gapCp >= 80)) && winBefore < 0.97) return MoveBadge.STRIKE
            return MoveBadge.GOOD
        }

        /** Lichess 单步准确率公式（胜率百分比）。 */
        fun moveAccuracy(winBeforePct: Double, winAfterPct: Double): Double {
            val d = (winBeforePct - winAfterPct).coerceAtLeast(0.0)
            return (103.1668 * exp(-0.04354 * d) - 3.1669).coerceIn(0.0, 100.0)
        }

        /** 全局准确率：算术平均与调和平均的均值（对少数大漏更敏感）。 */
        fun gameAccuracy(acc: List<Double>): Double {
            if (acc.isEmpty()) return 0.0
            val mean = acc.average()
            val harmonic = acc.size / acc.sumOf { 1.0 / it.coerceAtLeast(1.0) }
            return (mean + harmonic) / 2
        }

        /**
         * 等效段位：以准确率为主、ACPL 为辅。阈值由陪练 bot 自对弈校准（见 DATA_REPORT）。
         * 业9 ≥ 92，业8 ≥ 86，业7 ≥ 79，业6 ≥ 71；带 + 表示进入该档上半区。
         */
        val PERF_THRESHOLDS = doubleArrayOf(0.0, 71.0, 79.0, 86.0, 92.0)

        fun performance(accuracy: Double, acpl: Int): Performance {
            val adj = accuracy - ((acpl - 40).coerceIn(-20, 120) / 20.0)
            var idx = 0
            for (i in PERF_THRESHOLDS.indices) if (adj >= PERF_THRESHOLDS[i]) idx = i
            val lo = PERF_THRESHOLDS[idx]
            val hi = PERF_THRESHOLDS.getOrNull(idx + 1) ?: 100.0
            val plus = adj >= (lo + hi) / 2
            return Performance(Rank.entries[idx], plus)
        }

        fun sideStats(plies: List<PlyAnalysis>, side: Side): SideStats {
            val mine = plies.filter { it.mover == side }
            val acc = gameAccuracy(mine.map { it.accuracy })
            val acpl = if (mine.isEmpty()) 0 else mine.map { it.cpLoss.coerceAtMost(1000) }.average().roundToInt()
            val counts = MoveBadge.entries.associateWith { b -> mine.count { it.badge == b } }
            val perf = performance(acc, acpl).let { if (mine.size < Performance.MIN_MOVES) it.copy(reliable = false) else it }
            return SideStats(acc, acpl, counts, perf)
        }

        /** 着法后（含 PV 前 4 步）净子力下降 ≥ 200 视为弃子。 */
        fun isSacrifice(before: Position, m: Move, pvAfter: List<Move>): Boolean {
            val mover = before.sideToMove
            val opp = mover.opponent
            val base = before.material(mover) - before.material(opp)
            val p = before.copy()
            p.makeMove(m)
            var minDiff = p.material(mover) - p.material(opp)
            for ((i, r) in pvAfter.take(4).withIndex()) {
                if (!p.isLegal(r)) break
                p.makeMove(r)
                if (i % 2 == 0) minDiff = minOf(minDiff, p.material(mover) - p.material(opp))
            }
            // 被吃后最终又赢回来的“兑换”不算弃子：以 PV 末状态复核
            val end = p.material(mover) - p.material(opp)
            return base - minDiff >= 200 && base - end >= 200
        }
    }
}
