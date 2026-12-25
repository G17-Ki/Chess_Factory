package com.yijie.xiangqi.ui.screens.study

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.StoredAnalysis
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.analysis.Performance
import com.yijie.xiangqi.training.analysis.PlyAnalysis
import com.yijie.xiangqi.training.analysis.SideStats
import com.yijie.xiangqi.training.explain.Explanation
import com.yijie.xiangqi.ui.board.EvalMath
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/** 胜负手导航：取复盘转折点，未复盘时退回知识库标注 / 预计算曲线。 */
object TurningPoints {
    fun of(report: GameReport?, presetEvals: List<Int?>?, presetTurningPly: Int, maxPly: Int): List<Int> {
        val fromReport = report?.turningPoints.orEmpty()
        val list = if (fromReport.isNotEmpty()) fromReport
        else buildList {
            if (presetTurningPly in 1..maxPly) add(presetTurningPly)
            presetEvals?.let { addAll(EvalMath.turningPoints(it, max = 3)) }
        }
        return list.filter { it in 1..maxPly }.distinct().sorted()
    }

    /** 下一个胜负手（严格大于当前步；到末尾后回到第一个）。 */
    fun next(points: List<Int>, ply: Int): Int? = points.firstOrNull { it > ply } ?: points.firstOrNull()

    fun previous(points: List<Int>, ply: Int): Int? = points.lastOrNull { it < ply } ?: points.lastOrNull()

    /** 最关键的一手：复盘中胜率落差最大者，否则知识库标注。 */
    fun decisive(report: GameReport?, presetTurningPly: Int, presetEvals: List<Int?>?): Int? =
        report?.plies?.filter { it.ply in report.turningPoints }?.maxByOrNull { it.winDrop }?.ply
            ?: presetTurningPly.takeIf { it > 0 }
            ?: presetEvals?.let { EvalMath.decisivePly(it) }
}

/**
 * 猜招结果：三着的得分均为走子方视角 cp（已截断到 ±2000）。
 * [bestCp] 为引擎一选的分数，即该局面的评估。
 */
data class GuessOutcome(
    val ply: Int,
    val mover: Side,
    val user: Move,
    val userChinese: String,
    val master: Move,
    val masterChinese: String,
    val engineBest: Move?,
    val engineChinese: String?,
    val userCp: Int?,
    val masterCp: Int?,
    val bestCp: Int?,
    val revealed: Boolean = false,
) {
    val matchedMaster: Boolean get() = !revealed && user == master
    val matchedEngine: Boolean get() = !revealed && engineBest != null && user == engineBest

    /** 你比大师少得的分（正 = 不如大师）。 */
    val diffVsMaster: Int? get() = if (userCp != null && masterCp != null) masterCp - userCp else null
    val userLoss: Int? get() = if (userCp != null && bestCp != null) (bestCp - userCp).coerceAtLeast(0) else null
    val masterLoss: Int? get() = if (masterCp != null && bestCp != null) (bestCp - masterCp).coerceAtLeast(0) else null

    /** 大师思路吻合度 0..100：同着 100；否则按与大师着法的分差衰减（不如大师越多越低）。 */
    val similarity: Int get() = GuessScoring.similarity(this)

    val comment: String get() = GuessScoring.comment(this)
}

object GuessScoring {
    fun similarity(o: GuessOutcome): Int {
        if (o.revealed) return 0
        if (o.matchedMaster) return 100
        val d = o.diffVsMaster ?: return if (o.matchedEngine) 80 else 40
        if (d <= 0) return 90 // 引擎认为不弱于大师着法，但思路不同
        return (90.0 * exp(-d / 120.0)).roundToInt().coerceIn(0, 90)
    }

    fun comment(o: GuessOutcome): String {
        if (o.revealed) return "已揭晓：大师走 ${o.masterChinese}" + masterNote(o)
        if (o.matchedMaster) {
            return "与大师不谋而合！" + when {
                o.matchedEngine -> "也正是引擎一选。"
                o.masterLoss != null && o.masterLoss!! >= 60 -> "不过引擎更推荐 ${o.engineChinese}（多 ${o.masterLoss} 分）。"
                else -> ""
            }
        }
        val d = o.diffVsMaster ?: return if (o.matchedEngine) "与引擎一选相同，大师另有思路。" else "引擎不可用，仅能比对大师着法：大师走 ${o.masterChinese}。"
        val head = when {
            d <= -30 -> "妙！引擎认为你的 ${o.userChinese} 比大师的 ${o.masterChinese} 还好 ${-d} 分。"
            d <= 15 -> "思路不同但同样出色，与大师着法几乎等值（相差 ${abs(d)} 分）。"
            d <= 40 -> "思路接近，比大师着法仅少 $d 分。"
            d <= 100 -> "略逊一筹：比大师着法少 $d 分，属于缓手。"
            d <= 250 -> "明显失着：比大师着法少 $d 分。"
            else -> "严重失误：比大师着法少 $d 分，局势可能急转直下。"
        }
        val engine = if (o.matchedEngine) "（与引擎一选相同）" else ""
        return head + engine + masterNote(o)
    }

    private fun masterNote(o: GuessOutcome): String {
        val ml = o.masterLoss ?: return ""
        if (o.engineBest == null || o.engineBest == o.master || ml < 60) return ""
        return " 大师此着较引擎一选 ${o.engineChinese} 少 $ml 分。"
    }
}

/** 猜招会话累计。 */
data class GuessTally(val outcomes: List<GuessOutcome> = emptyList()) {
    val scored: List<GuessOutcome> get() = outcomes.filter { !it.revealed }
    val attempts: Int get() = outcomes.size
    val hits: Int get() = scored.count { it.matchedMaster }
    val engineHits: Int get() = scored.count { it.matchedEngine }
    /** 平均吻合度（揭晓计 0 分）。 */
    val matchRate: Int get() = if (outcomes.isEmpty()) 0 else outcomes.sumOf { it.similarity }.toDouble().div(outcomes.size).roundToInt()
    val avgLoss: Int? get() = scored.mapNotNull { it.userLoss }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
    val points: Int get() = outcomes.sumOf { it.similarity }

    fun plus(o: GuessOutcome) = GuessTally(outcomes.filter { it.ply != o.ply } + o)
}

/** 截断后的 cp（与复盘一致）。 */
fun clampCp(cp: Int): Int = GameAnalyzer.clampCp(cp)

/** 把 user_games.analysis_json 还原为 [GameReport]（着法与原谱不一致时返回 null）。 */
fun StoredAnalysis.toReport(startFen: String, moves: List<Move>): GameReport? {
    if (plies.size != moves.size || evalCurve.size != moves.size + 1 || winCurve.size != moves.size + 1) return null
    val pos = Fen.parse(startFen, strict = false)
    val out = ArrayList<PlyAnalysis>(moves.size)
    for ((i, m) in moves.withIndex()) {
        val sp = plies[i]
        if (sp.move != m.uci || !pos.isLegal(m)) return null
        val fenBefore = Fen.format(pos)
        val mover = pos.sideToMove
        val badge = runCatching { MoveBadge.valueOf(sp.badge) }.getOrElse { MoveBadge.GOOD }
        val best = sp.best?.let(Move::parseOrNull)
        val expl = if (sp.headline != null || sp.explanation != null) {
            Explanation(m, sp.chinese, emptyList(), sp.headline.orEmpty(), sp.explanation.orEmpty())
        } else null
        out += PlyAnalysis(
            ply = sp.ply, move = m, mover = mover, chinese = sp.chinese, fenBefore = fenBefore,
            evalBeforeRed = sp.evalBeforeRed, evalAfterRed = sp.evalAfterRed, winBefore = sp.winBefore, winAfter = sp.winAfter,
            cpLoss = sp.cpLoss, badge = badge, bestMove = best, bestLine = sp.bestLine.mapNotNull(Move::parseOrNull),
            secondGapCp = 0, accuracy = sp.accuracy, explanation = expl,
        )
        pos.makeMove(m)
    }
    fun side(s: com.yijie.xiangqi.data.user.StoredSide) = SideStats(
        accuracy = s.accuracy,
        acpl = s.acpl,
        counts = s.counts.mapNotNull { (k, v) -> runCatching { MoveBadge.valueOf(k) to v }.getOrNull() }.toMap(),
        performance = parsePerformance(s.performance),
    )
    return GameReport(startFen, out, evalCurve, winCurve, side(red), side(black), turningPoints)
}

fun parsePerformance(label: String): Performance {
    if (label == Performance.UNRELIABLE_LABEL) return Performance(Rank.entries.first(), plus = false, reliable = false)
    val plus = label.endsWith("+")
    val base = label.removeSuffix("+")
    val rank = Rank.entries.firstOrNull { it.label == base } ?: Rank.entries.first()
    return Performance(rank, plus)
}
