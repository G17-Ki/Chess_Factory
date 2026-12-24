package com.yijie.xiangqi.ui.screens.traps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.EvalGraph
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.WdlBar
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.InfoLine
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.screens.common.engineStatusText
import com.yijie.xiangqi.ui.screens.common.passTurnFen
import com.yijie.xiangqi.ui.screens.common.rememberPikafish
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 单个局面的引擎结论（红方视角）。 */
private data class NodeEval(
    val redCp: Int,
    val redWdl: Wdl?,
    val best: Move?,
    /** 走子方视角：最佳领先次佳的 cp。 */
    val gapCp: Int,
    val winForMover: Double,
)

/**
 * 飞刀实验室：自由摆走 + Pikafish 实时 Multi-PV。主选翡翠金箭头、次选青蓝箭头、
 * 对方威胁猩红箭头；每步按 cp 损失 / 胜率下降自动打上 !! ⚡ ✓ ?! ? ?? 徽章。
 */
@Composable
fun TrapLabScreen(modifier: Modifier = Modifier) {
    val feedback = LocalGameFeedback.current
    val engine = rememberPikafish()
    val status = engineStatusText(engine)
    var record by remember { mutableStateOf(GameRecord.of()) }
    var ply by remember { mutableIntStateOf(0) }
    var orientation by remember { mutableStateOf(Side.RED) }
    var showArrows by remember { mutableStateOf(true) }
    var showThreat by remember { mutableStateOf(true) }
    val cache = remember { mutableStateMapOf<Long, NodeEval>() }
    var live by remember { mutableStateOf<List<PvInfo>>(emptyList()) }
    var threat by remember { mutableStateOf<Move?>(null) }
    var thinking by remember { mutableStateOf(false) }
    val boardState = rememberBoardState()

    val position = record.positionAt(ply)
    val key = position.key

    LaunchedEffect(key) {
        live = emptyList()
        threat = null
        if (position.terminalStatus() != null) return@LaunchedEffect
        delay(180) // 快速翻步时防抖
        thinking = true
        val fen = Fen.format(position)
        val snapshot = sortedMapOf<Int, PvInfo>()
        val flow = MutableStateFlow<List<PvInfo>>(emptyList())
        val collector = launch { flow.collect { live = it } }
        try {
            val k = minOf(3, position.legalMoves().size)
            val result = engine.search(fen, emptyList(), SearchLimit.movetime(1400), k) { info ->
                synchronized(snapshot) {
                    snapshot[info.multipv] = info
                    flow.value = snapshot.values.toList()
                }
            }
            live = result.lines
            val best = result.best
            if (best != null) {
                val second = result.lines.getOrNull(1)
                cache[key] = NodeEval(
                    redCp = result.redCp(best),
                    redWdl = result.redWdl(best),
                    best = best.move?.let(Move::parseOrNull),
                    gapCp = if (second != null) GameAnalyzer.clampCp(best.score.toCp()) - GameAnalyzer.clampCp(second.score.toCp()) else 0,
                    winForMover = GameAnalyzer.winOf(best),
                )
            }
            // 威胁：若轮到对方走，他最想走什么
            val passFen = passTurnFen(position)
            if (passFen != null) {
                val t = engine.search(passFen, emptyList(), SearchLimit.movetime(450), 1)
                val m = t.bestMove?.let(Move::parseOrNull)
                if (m != null) {
                    val passed = runCatching { Position.fromFen(passFen) }.getOrNull()
                    val meaningful = passed != null && passed.isLegal(m) && (passed[m.to] != 0 || passed.givesCheck(m))
                    threat = if (meaningful) m else null
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            // 引擎不可用时状态胶囊会显示原因，棋盘仍可自由走子
        } finally {
            collector.cancel()
            thinking = false
        }
    }

    // ---------------------------------------------------------------- 覆盖层
    val arrows = buildList {
        if (showArrows) {
            live.sortedBy { it.multipv }.forEachIndexed { i, pv ->
                val m = pv.move?.let(Move::parseOrNull) ?: return@forEachIndexed
                if (position.isLegal(m)) add(BoardArrow(m, if (i == 0) ArrowKind.PRIMARY else ArrowKind.SECONDARY))
            }
        }
        if (showThreat) threat?.let { add(BoardArrow(it, ArrowKind.THREAT)) }
    }.reversed() // 主选画在最上层

    val badgeByPly: Map<Int, MoveBadge> = (1..record.size).mapNotNull { p ->
        badgeFor(record, p, cache)?.let { p to it }
    }.toMap()
    val lastMove = record.lastMoveAt(ply)
    val badges = listOfNotNull(lastMove?.let { m -> badgeByPly[ply]?.let { BoardBadge(m.to, it) } })

    val liveBest = live.minByOrNull { it.multipv }
    val currentWdl: Wdl? = cache[key]?.redWdl ?: liveBest?.wdl?.let { if (position.sideToMove == Side.RED) it else it.flip() }
    val evals = (0..record.size).map { cache[record.positionAt(it).key]?.redCp }

    Column(modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("飞刀实验室", "自由摆走 · 实时多路主变与威胁") {
            StatusPill(if (thinking) "推演中…" else status)
        }
        BoardWithSidebar(
            sidebar = { m -> WdlBar(currentWdl, m, orientation) },
        ) { m ->
            XiangqiBoard(
                position = position,
                modifier = m,
                orientation = orientation,
                lastMove = lastMove,
                arrows = arrows,
                badges = badges,
                state = boardState,
                onSwipe = { d -> ply = (ply + d).coerceIn(0, record.size) },
                onIllegalMove = { feedback.error() },
                onMove = { mv ->
                    feedback.move(position, mv)
                    record = record.play(ply, mv)
                    ply += 1
                },
            )
        }
        Spacer(Modifier.height(4.dp))
        MoveListStrip(
            labels = (1..record.size).map { record.label(it) },
            currentPly = ply,
            onSelectPly = { ply = it },
            badges = badgeByPly,
        )
        val pvText = liveBest?.let { pv ->
            val moves = pv.pv.mapNotNull(Move::parseOrNull)
            val words = runCatching { Notation.lineToChinese(position, moves.take(6)) }.getOrDefault(emptyList())
            "${pv.score.display()} · 深度${pv.depth}  " + words.joinToString(" ")
        }
        InfoLine(pvText ?: if (position.terminalStatus() != null) "对局已结束" else "等待引擎主变…")
        if (record.size > 0) {
            EvalGraph(
                evals = evals,
                currentPly = ply,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp).height(84.dp),
                onSelectPly = { ply = it },
            )
        }
        Spacer(Modifier.height(4.dp))
        ToolBar {
            ToolButton(YiJieIcons.Prev, "后退", onClick = { ply = (ply - 1).coerceAtLeast(0) }, enabled = ply > 0)
            ToolButton(YiJieIcons.Next, "前进", onClick = { ply = (ply + 1).coerceAtMost(record.size) }, enabled = ply < record.size)
            ToolButton(YiJieIcons.Hint, "主变", onClick = { showArrows = !showArrows }, selected = showArrows)
            ToolButton(YiJieIcons.Decisive, "威胁", onClick = { showThreat = !showThreat }, selected = showThreat)
            ToolButton(YiJieIcons.Flip, "翻转", onClick = { orientation = orientation.opponent })
            ToolButton(YiJieIcons.Restart, "清空", onClick = { record = GameRecord.of(); ply = 0 })
        }
        Text(
            "箭头：翡翠金为最佳着，青蓝为备选，猩红为对方威胁。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = FontFamily.Serif,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

/** 第 p 步（走出 record.moves[p-1]）的徽章：需要走子前后两个局面的评估都已得到。 */
private fun badgeFor(record: GameRecord, p: Int, cache: Map<Long, NodeEval>): MoveBadge? {
    val before = record.positionAt(p - 1)
    val after = record.positionAt(p)
    val move = record.moves[p - 1]
    val eb = cache[before.key] ?: return null
    val mover = before.sideToMove
    val ea: NodeEval = cache[after.key] ?: run {
        // 终局（将死/困毙）无需搜索：走子方获胜
        if (after.terminalStatus() != null) return MoveBadge.GOOD
        return null
    }
    val sign = if (mover == Side.RED) 1 else -1
    val beforeCp = GameAnalyzer.clampCp(eb.redCp * sign)
    val afterCp = GameAnalyzer.clampCp(ea.redCp * sign)
    val loss = (beforeCp - afterCp).coerceAtLeast(0)
    val winBefore = eb.winForMover
    val winAfter = 1.0 - ea.winForMover
    return GameAnalyzer.classify(
        lossCp = loss,
        winDrop = (winBefore - winAfter).coerceAtLeast(0.0),
        gapCp = eb.gapCp,
        isBest = eb.best == move,
        sacrifice = false,
        punishes = false,
        winBefore = winBefore,
    )
}
