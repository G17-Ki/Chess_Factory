package com.yijie.xiangqi.training.traps

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.Searcher
import com.yijie.xiangqi.training.analysis.GameAnalyzer

/** 局面 v 上的一个人类候选着。 */
data class HumanMove(val move: Move, val games: Int, val pct: Double)

/** 挖掘出的陷阱（全部着法均为实际朝向且已逐步校验合法）。 */
data class MinedTrap(
    val setupFen: String,
    val bait: Move,
    val baitPct: Double,
    val baitGames: Int,
    val refutation: Move,
    val followup: List<Move>,
    val safeMove: Move?,
    val safePlan: List<Move>,
    /** 设陷方（诱使对手走 bait 的一方）。 */
    val trapper: Side,
    /** 被设陷方视角的分数下降（cp）。 */
    val cpDrop: Int,
    /** 惩罚着领先次佳着的 cp（唯一性）。 */
    val uniquenessGap: Int,
    val evalSetupCp: Int,
    val evalAfterRefutationCp: Int,
    val winDrop: Double,
)

/**
 * 陷阱挖掘（ARCHITECTURE §7）：
 * 高频诱着 b 使走子方期望骤降 ≥ minDrop cp，且对手有领先次佳 ≥ minGap 的唯一惩罚着 r。
 */
class TrapMiner(
    private val searcher: Searcher,
    private val limit: SearchLimit = SearchLimit(depth = 16),
    private val minBaitPct: Double = 8.0,
    private val minDropCp: Int = 250,
    private val minGapCp: Int = 150,
    private val maxSetupDeficitCp: Int = 150,
    private val safeMaxLossCp: Int = 30,
    private val planPlies: Int = 8,
) {
    private val cache = HashMap<String, SearchResult>()

    private suspend fun search(fen: String, multiPv: Int): SearchResult {
        val key = "$fen|$multiPv"
        cache[key]?.let { return it }
        return searcher.search(fen, limit, multiPv).also { cache[key] = it }
    }

    /** 对局面 v 的全部人类候选进行检查。 */
    suspend fun examine(v: Position, candidates: List<HumanMove>): List<MinedTrap> {
        if (candidates.isEmpty()) return emptyList()
        val legal = candidates.filter { v.isLegal(it.move) }
        if (legal.isEmpty()) return emptyList()
        val victim = v.sideToMove
        val fenV = Fen.format(v)
        val rv = search(fenV, 1)
        val evalV = rv.best?.score?.toCp()?.let(GameAnalyzer::clampCp) ?: return emptyList()
        // 被设陷方本身已大劣时，谈不上“陷阱”
        if (evalV < -maxSetupDeficitCp) return emptyList()
        val winV = rv.best?.let(GameAnalyzer::winOf) ?: 0.5

        // 每个候选着后的评估（被设陷方视角）
        data class After(val hm: HumanMove, val cp: Int, val win: Double, val res: SearchResult)
        val afters = ArrayList<After>()
        for (hm in legal) {
            val p = v.copy().also { it.makeMove(hm.move) }
            if (p.terminalStatus() != null) continue
            val k = minOf(3, p.legalMoves().size)
            val r = search(Fen.format(p), k)
            val best = r.best ?: continue
            afters += After(hm, -GameAnalyzer.clampCp(best.score.toCp()), 1.0 - GameAnalyzer.winOf(best), r)
        }
        val safe = afters.filter { evalV - it.cp <= safeMaxLossCp }.maxByOrNull { it.hm.games }

        val out = ArrayList<MinedTrap>()
        for (a in afters) {
            if (a.hm.pct < minBaitPct) continue
            val drop = evalV - a.cp
            if (drop < minDropCp) continue
            val lines = a.res.lines
            if (lines.isEmpty()) continue
            val s1 = GameAnalyzer.clampCp(lines[0].score.toCp())
            val s2 = if (lines.size >= 2) GameAnalyzer.clampCp(lines[1].score.toCp()) else -2000
            val gap = s1 - s2
            if (gap < minGapCp) continue
            val afterBait = v.copy().also { it.makeMove(a.hm.move) }
            val pv = legalPrefix(afterBait, lines[0].pv.mapNotNull(Move::parseOrNull))
            if (pv.isEmpty()) continue
            val refutation = pv.first()
            val followup = pv.drop(1).take(planPlies)
            val safePlan = safe?.let { s ->
                val p = v.copy().also { it.makeMove(s.hm.move) }
                legalPrefix(p, s.res.best?.pv.orEmpty().mapNotNull(Move::parseOrNull)).take(planPlies)
            }.orEmpty()
            out += MinedTrap(
                setupFen = fenV,
                bait = a.hm.move,
                baitPct = a.hm.pct,
                baitGames = a.hm.games,
                refutation = refutation,
                followup = followup,
                safeMove = safe?.hm?.move,
                safePlan = safePlan,
                trapper = victim.opponent,
                cpDrop = drop,
                uniquenessGap = gap,
                evalSetupCp = evalV,
                evalAfterRefutationCp = a.cp,
                winDrop = (winV - a.win).coerceAtLeast(0.0),
            )
        }
        return out
    }

    companion object {
        /** 取一条 PV 中从 start 开始连续合法的前缀。 */
        fun legalPrefix(start: Position, pv: List<Move>): List<Move> {
            val p = start.copy()
            val out = ArrayList<Move>()
            for (m in pv) {
                if (!p.isLegal(m)) break
                p.makeMove(m)
                out += m
            }
            return out
        }
    }
}
