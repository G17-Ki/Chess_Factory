package com.yijie.xiangqi.ui.screens.traps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.engine.EngineService
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.engine.android.EngineState
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.opening.OpeningGraph
import com.yijie.xiangqi.training.sparring.HumanLikePlayer
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.EvalMath
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 基于 [EngineService]（Pikafish，跟随用户引擎设置）的训练判定：
 * - 判定：先 Multi-PV 搜索走前局面，若用户着在候选中直接取分；否则再搜索走后局面；
 * - 对手：脱谱后用 [HumanLikePlayer] 模拟指定段位（业6~业8）应着。
 */
class EngineDrillEngine(
    private val engine: EngineService,
    private val book: suspend () -> OpeningGraph?,
) : DrillEngine {

    override suspend fun judge(pos: Position, move: Move): EngineVerdict? = guard {
        val fen = Fen.format(pos)
        val res = engine.search(fen, limit = SearchLimit.movetime(JUDGE_MS), multiPv = minOf(4, pos.legalMoves().size))
        val best = res.best ?: return@guard null
        val bestCp = GameAnalyzer.clampCp(best.score.toCp())
        val bestMove = best.move?.let(Move::parseOrNull)?.takeIf { pos.isLegal(it) }
        val after = pos.copy().also { it.makeMove(move) }
        val line = res.lines.firstOrNull { it.move == move.uci }
        var reply: Move? = line?.pv?.getOrNull(1)?.let(Move::parseOrNull)?.takeIf { after.isLegal(it) }
        val moverCp = when {
            line != null -> GameAnalyzer.clampCp(line.score.toCp())
            after.terminalStatus() != null -> 2000
            else -> {
                val r2 = engine.search(Fen.format(after), limit = SearchLimit.movetime(AFTER_MS), multiPv = 1)
                val b2 = r2.best ?: return@guard null
                reply = b2.move?.let(Move::parseOrNull)?.takeIf { after.isLegal(it) }
                -GameAnalyzer.clampCp(b2.score.toCp())
            }
        }
        EngineVerdict((bestCp - moverCp).coerceAtLeast(0), bestMove, moverCp, reply)
    }

    override suspend fun best(pos: Position): Move? = guard {
        val res = engine.search(Fen.format(pos), limit = SearchLimit.movetime(BEST_MS), multiPv = 1)
        res.bestMove?.let(Move::parseOrNull)?.takeIf { pos.isLegal(it) }
    }

    override suspend fun reply(pos: Position, rank: Rank): Move? = guard {
        val player = HumanLikePlayer(engine.searcher(), book())
        player.choose(pos.copy(), HumanLikePlayer.Params(rank)).move.takeIf { pos.isLegal(it) }
    }

    private inline fun <T> guard(block: () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    companion object {
        const val JUDGE_MS = 900L
        const val AFTER_MS = 700L
        const val BEST_MS = 700L
    }
}

/** 实时分析结果（走子方视角的原始 PV）。 */
class LiveAnalysis(val lines: List<PvInfo>, val position: Position) {
    val best: PvInfo? get() = lines.minByOrNull { it.multipv }

    /** 红方视角直觉胜率 WDL（与复盘曲线和实战陪练同一口径，无刺眼白条）。 */
    val redWdl: Wdl? get() = best?.let { EvalMath.humanRedWdl(it, position.sideToMove) }

    /** Multi-PV 箭头：主选翡翠金，其余青蓝；只画合法着法。 */
    fun arrows(): List<BoardArrow> = lines.sortedBy { it.multipv }.mapIndexedNotNull { i, pv ->
        val m = pv.move?.let(Move::parseOrNull) ?: return@mapIndexedNotNull null
        if (!position.isLegal(m)) null else BoardArrow(m, if (i == 0) ArrowKind.PRIMARY else ArrowKind.SECONDARY)
    }.reversed()

    /** 主变中文（逐步校验，遇非法即截断）。 */
    fun summary(maxPlies: Int = 6): String? {
        val pv = best ?: return null
        val p = position.copy()
        val words = ArrayList<String>()
        for (s in pv.pv.take(maxPlies)) {
            val m = Move.parseOrNull(s) ?: break
            if (!p.isLegal(m)) break
            words += Notation.toChinese(p, m)
            p.makeMove(m)
        }
        return "${pv.score.display()} · 深度${pv.depth}  " + words.joinToString(" ")
    }
}

/**
 * 开启时对 [position] 做无限 Multi-PV 分析（EngineService.analyze）；局面变化或关闭 / 离开页面时自动取消（并发送 stop）。
 */
@Composable
fun rememberLiveAnalysis(enabled: Boolean, position: Position): LiveAnalysis? {
    val graph = LocalDataGraph.current
    var result by remember { mutableStateOf<LiveAnalysis?>(null) }
    val fen = Fen.format(position)
    LaunchedEffect(enabled, fen) {
        result = null
        if (!enabled || position.terminalStatus() != null) return@LaunchedEffect
        delay(160) // 快速翻步防抖
        val k = minOf(3, position.legalMoves().size).coerceAtLeast(1)
        try {
            graph.engine.analyze(fen, multiPv = k).collect { lines ->
                if (lines.isNotEmpty()) result = LiveAnalysis(lines, position)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // 引擎异常时状态胶囊显示原因
        }
    }
    return if (enabled) result else null
}

/** 引擎状态短语。 */
@Composable
fun engineStateText(): String {
    val graph = LocalDataGraph.current
    val state by graph.engine.state.collectAsState()
    return when (val s = state) {
        EngineState.Idle -> "引擎待命"
        EngineState.Preparing -> "引擎加载中…"
        is EngineState.Ready -> "Pikafish 就绪"
        is EngineState.Error -> "引擎异常：${s.message}"
    }
}
