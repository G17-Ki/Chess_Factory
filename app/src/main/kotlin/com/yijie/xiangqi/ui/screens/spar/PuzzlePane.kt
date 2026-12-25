package com.yijie.xiangqi.ui.screens.spar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.BoardScrollColumn
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun kindLabel(kind: String): String = when (kind) {
    PuzzleKinds.MATE -> "杀法"
    PuzzleKinds.TACTIC -> "战术"
    PuzzleKinds.PUNISH -> "抓失误"
    else -> kind
}

@Composable
fun PuzzlePane(vm: SparViewModel, store: SparProgressStore, modifier: Modifier = Modifier) {
    val pm = vm.puzzles
    val graph = LocalDataGraph.current
    val feedback = LocalGameFeedback.current
    val scope = rememberCoroutineScope()
    val boardState = rememberBoardState()
    val kb = vm.kb
    var showFilters by remember { mutableStateOf(false) }

    // 首次进入自动出题
    LaunchedEffect(kb) {
        if (kb != null && pm.puzzle == null) pm.next(kb, store)
    }
    // 对方按解答自动应着；揭晓答案时逐步演示
    LaunchedEffect(pm.puzzle?.id, pm.tick, pm.record.size, pm.status) {
        if (pm.opponentPending || pm.revealPending) {
            delay(if (pm.revealPending) 700 else 450)
            pm.autoStep()?.let { (before, mv) -> feedback.move(before, mv) }
        }
    }
    // 完成后写入等级分与 FSRS（ViewModel 作用域，切页不中断）
    LaunchedEffect(pm.puzzle?.id, pm.status) {
        if (pm.status != PuzzleModel.Status.SOLVING) vm.persist { pm.recordResult(graph, store) }
    }

    fun newPuzzle() {
        val k = vm.kb ?: return
        scope.launch { pm.next(k, store) }
    }

    fun sameThemePuzzle() {
        val k = vm.kb ?: return
        scope.launch { pm.nextSameTheme(k, store) }
    }

    val p = pm.puzzle
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val scroll = rememberScrollState()
    // 解出/揭晓后把判定、讲解与「同类型再练 1 题」滚入视野（含答案演示新增招法条和 FSRS 写入后重算的 maxValue）
    LaunchedEffect(pm.puzzle?.id, pm.status, scroll.maxValue) {
        if (pm.status != PuzzleModel.Status.SOLVING) {
            delay(120)
            scroll.animateScrollTo(scroll.maxValue)
        } else if (pm.record.size == 0) {
            scroll.scrollTo(0)
        }
    }
    Column(modifier) {
        BoardScrollColumn(Modifier.weight(1f), reserve = 150.dp, scroll = scroll) { maxBoard ->
            if (showFilters || p == null) {
                ChoiceChips(PuzzleKindFilter.entries, pm.kind, { it.label }, { pm.chooseKind(it); newPuzzle() })
                Spacer(Modifier.height(4.dp))
                val themes: List<PuzzleTheme?> = listOf(null) + PuzzleTheme.entries.filter { (pm.themeCounts[it] ?: 0) > 0 || pm.themeCounts.isEmpty() }
                ChoiceChips(themes, pm.theme, { t -> t?.let { "${it.label} ${pm.themeCounts[it] ?: ""}".trim() } ?: "全部专题 ${pm.poolSize.takeIf { n -> n > 0 } ?: ""}".trim() }, {
                    pm.chooseTheme(it); newPuzzle()
                })
                Spacer(Modifier.height(4.dp))
            }
            // 题目信息
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (p != null) {
                    StatusPill("${kindLabel(p.kind)} · ${p.rating}", color = ink)
                    StatusPill((if (p.solverSide == Side.RED) "红" else "黑") + "方走" + (p.mate?.let { " · ${(it + 1) / 2}步杀" } ?: ""), color = scheme.primary)
                    pm.puzzleThemes.take(2).forEach { StatusPill(it.label, color = scheme.tertiary) }
                }
            }
            if (p != null && p.themes.isNotEmpty()) {
                Text(
                    "棋理标签：" + p.themes.take(6).joinToString("、"),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                )
            }
            when {
                vm.kbError != null -> Text(vm.kbError!!, color = scheme.error, modifier = Modifier.padding(18.dp))
                p == null -> Text(pm.loadError ?: if (pm.loading) "正在读取题库…" else "正在出题…", modifier = Modifier.padding(18.dp), color = scheme.onSurfaceVariant)
                else -> {
                    BoardWithSidebar(maxBoardHeight = maxBoard) { bm ->
                        XiangqiBoard(
                            position = pm.position,
                            modifier = bm,
                            orientation = pm.solverSide,
                            lastMove = pm.record.lastMoveAt(pm.record.size),
                            arrows = pm.arrows,
                            selectableSide = pm.solverSide,
                            interactive = pm.status == PuzzleModel.Status.SOLVING,
                            inputLocked = !pm.userToMove,
                            state = boardState,
                            onIllegalMove = { feedback.error() },
                            onMove = { mv ->
                                val before = pm.position.copy()
                                scope.launch {
                                    when (pm.answer(graph, mv)) {
                                        PuzzleModel.Answer.Correct -> feedback.move(before, mv)
                                        PuzzleModel.Answer.Solved -> { feedback.move(before, mv); feedback.success() }
                                        PuzzleModel.Answer.Wrong -> feedback.error()
                                        PuzzleModel.Answer.Ignored -> Unit
                                    }
                                }
                            },
                        )
                    }
                    if (pm.record.size > 0) {
                        MoveListStrip(labels = (1..pm.record.size).map { pm.record.label(it) }, currentPly = pm.record.size, onSelectPly = {})
                    }
                    val headline = when (pm.status) {
                        PuzzleModel.Status.SOLVED -> "解题成功"
                        PuzzleModel.Status.REVEALED -> "已揭晓答案"
                        PuzzleModel.Status.SOLVING -> if (pm.verifying) "引擎复核中…" else if (pm.userToMove) "轮到你走：找出最强着" else "对方应着…"
                    }
                    Text(
                        headline,
                        fontFamily = BrandKaiFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        color = when (pm.status) { PuzzleModel.Status.SOLVED -> ink; PuzzleModel.Status.REVEALED -> scheme.onSurfaceVariant; else -> scheme.onSurface },
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                    )
                    pm.message?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp))
                    }
                    if (pm.status != PuzzleModel.Status.SOLVING) {
                        val delta = pm.ratingDelta
                        Text(
                            buildString {
                                append("战术等级分 ${pm.rating}")
                                if (delta != null) append(if (delta >= 0) "（+$delta）" else "（$delta）")
                                if (pm.wrong > 0) append(" · 错 ${pm.wrong} 次")
                                if (pm.usedHint) append(" · 用了提示")
                                pm.fsrsNote?.let { append("\n").append(it) }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.primary,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                        )
                        val missed = pm.status == PuzzleModel.Status.REVEALED || pm.wrong > 0 || pm.usedHint
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (missed) {
                                FilledTonalButton(
                                    onClick = { sameThemePuzzle() },
                                    enabled = kb != null && !pm.verifying,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("同类型再练 1 题", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { newPuzzle() },
                                    enabled = kb != null && !pm.verifying,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("下一题", maxLines = 1)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { sameThemePuzzle() },
                                    enabled = kb != null && !pm.verifying,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("同类型再练 1 题", maxLines = 1)
                                }
                                FilledTonalButton(
                                    onClick = { newPuzzle() },
                                    enabled = kb != null && !pm.verifying,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("下一题", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        ToolBar(Modifier.padding(bottom = 6.dp)) {
            ToolButton(SparIcons.List, "筛选", onClick = { showFilters = !showFilters }, selected = showFilters)
            ToolButton(YiJieIcons.Hint, "提示", onClick = { pm.hint() }, enabled = pm.userToMove)
            ToolButton(SparIcons.Reveal, "答案", onClick = { pm.reveal() }, enabled = p != null && pm.status == PuzzleModel.Status.SOLVING && !pm.verifying)
            ToolButton(YiJieIcons.Restart, "重做", onClick = { pm.retry() }, enabled = p != null && !pm.verifying)
            ToolButton(SparIcons.Skip, if (p != null && pm.status == PuzzleModel.Status.SOLVING) "跳过" else "下一题", onClick = { newPuzzle() }, enabled = kb != null && !pm.verifying)
        }
    }
}
