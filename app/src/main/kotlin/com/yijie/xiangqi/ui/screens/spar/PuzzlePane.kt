package com.yijie.xiangqi.ui.screens.spar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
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
    val adaptive = LocalAdaptiveLayout.current
    val toggle: @Composable () -> Unit = {
        PuzzleSubModeToggle(
            selected = vm.puzzleSubMode,
            onSelect = { vm.puzzleSubMode = it },
        )
    }
    if (adaptive.useTwoPaneBoard) {
        // 双栏态将「专项精练 | 连杀排雷」双切收入右区顶部，把 100% 纵高让给左侧大棋盘
        if (vm.puzzleSubMode == 1) {
            SurvivalRushPane(vm, store, modifier, twoPaneTopHeader = toggle)
        } else {
            PuzzlePracticePane(vm, store, modifier, twoPaneTopHeader = toggle)
        }
    } else {
        Column(modifier) {
            toggle()
            if (vm.puzzleSubMode == 1) {
                SurvivalRushPane(vm, store, Modifier.weight(1f).fillMaxWidth())
            } else {
                PuzzlePracticePane(vm, store, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PuzzleSubModeToggle(selected: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val labels = listOf("专项精练", "连杀排雷")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.85f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        labels.forEachIndexed { idx, label ->
            val on = idx == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) (if (idx == 1) crimson.copy(alpha = 0.18f) else scheme.primaryContainer) else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(idx) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontFamily = BrandKaiFamily,
                    fontSize = 14.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        on && idx == 1 -> crimson
                        on -> scheme.onPrimaryContainer
                        else -> scheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PuzzlePracticePane(
    vm: SparViewModel,
    store: SparProgressStore,
    modifier: Modifier = Modifier,
    twoPaneTopHeader: (@Composable () -> Unit)? = null,
) {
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
    val ink = redSideAccent()
    val scroll = rememberScrollState()
    val finished = pm.status != PuzzleModel.Status.SOLVING
    val adaptive = LocalAdaptiveLayout.current
    // 切新题回顶；完成后棋盘动态收紧以同屏容纳全盘 10×9 与结果操作，不再把棋盘顶部顶出视口
    LaunchedEffect(pm.puzzle?.id) {
        scroll.scrollTo(0)
    }

    AdaptiveBoardScaffold(
        modifier = modifier,
        hasSidebar = false,
        singlePaneBoardReserve = if (finished) 252.dp else 150.dp,
        scrollState = scroll,
        header = {
            if (adaptive.useTwoPaneBoard) {
                twoPaneTopHeader?.invoke()
            }
            if (showFilters || p == null) {
                ChoiceChips(PuzzleKindFilter.entries, pm.kind, { it.label }, { pm.chooseKind(it); newPuzzle() })
                Spacer(Modifier.height(4.dp))
                val themes: List<PuzzleTheme?> = listOf(null) + PuzzleTheme.entries.filter { (pm.themeCounts[it] ?: 0) > 0 || pm.themeCounts.isEmpty() }
                ChoiceChips(themes, pm.theme, { t -> t?.let { "${it.label} ${pm.themeCounts[it] ?: ""}".trim() } ?: "全部专题 ${pm.poolSize.takeIf { n -> n > 0 } ?: ""}".trim() }, {
                    pm.chooseTheme(it); newPuzzle()
                })
                Spacer(Modifier.height(4.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = if (adaptive.isShortHeight) 10.dp else 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (p != null) {
                    val kLabel = kindLabel(p.kind)
                    StatusPill("$kLabel · ${p.rating}", color = ink)
                    StatusPill((if (p.solverSide == Side.RED) "红" else "黑") + "方走" + (p.mate?.let { " · ${it}步杀" } ?: ""), color = scheme.primary)
                    pm.puzzleThemes.filter { it.label != kLabel }.take(2).forEach { StatusPill(it.label, color = scheme.tertiary) }
                }
            }
            if (!finished && p != null && p.themes.isNotEmpty()) {
                Text(
                    "棋理标签：" + p.themes.take(6).joinToString("、"),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = if (adaptive.isShortHeight) 12.dp else 18.dp, vertical = 2.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        board = { maxBoard ->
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
                }
            }
        },
        body = {
            if (p != null) {
                if (pm.record.size > 0) {
                    MoveListStrip(labels = (1..pm.record.size).map { pm.record.label(it) }, currentPly = pm.record.size, onSelectPly = {})
                }
                val headline = when (pm.status) {
                    PuzzleModel.Status.SOLVED -> "解题成功"
                    PuzzleModel.Status.REVEALED -> "已揭晓答案"
                    PuzzleModel.Status.SOLVING -> if (pm.verifying) "引擎复核中…" else if (pm.userToMove) "轮到你走：找出最强着" else "对方应着…"
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = if (adaptive.isShortHeight) 12.dp else 18.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        headline,
                        fontFamily = BrandKaiFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        color = when (pm.status) { PuzzleModel.Status.SOLVED -> ink; PuzzleModel.Status.REVEALED -> scheme.onSurfaceVariant; else -> scheme.onSurface },
                    )
                    if (finished) {
                        val delta = pm.ratingDelta
                        Text(
                            buildString {
                                append("等级分 ${pm.rating}")
                                if (delta != null) append(if (delta >= 0) "（+$delta）" else "（$delta）")
                                if (pm.wrong > 0) append(" · 错${pm.wrong}")
                                if (pm.usedHint) append(" · 提示")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                pm.message?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = if (adaptive.isShortHeight) 12.dp else 18.dp),
                    )
                }
                if (finished) {
                    val note = if (LocalAppPreferences.current.proMode) pm.fsrsNote else (pm.plainReviewNote ?: pm.fsrsNote)
                    note?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = if (adaptive.isShortHeight) 12.dp else 18.dp, vertical = 2.dp),
                        )
                    }
                    var sharePayload by remember { mutableStateOf<SharePosterPayload?>(null) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (adaptive.isShortHeight) 10.dp else 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (pm.status == PuzzleModel.Status.SOLVED) {
                            OutlinedButton(
                                onClick = {
                                    val lastMv = pm.record.lastMoveAt(pm.record.size)
                                    val before = if (pm.record.size > 0) pm.record.positionAt(pm.record.size - 1) else null
                                    sharePayload = SharePosterPayload.fromStrike(
                                        title = p.title.ifBlank { "${kindLabel(p.kind)}破局" },
                                        subtitle = "${kindLabel(p.kind)}专题 · 战术等级分 ${pm.rating}",
                                        sealTitle = if (p.kind == PuzzleKinds.MATE) "绝杀收官" else "妙手破局",
                                        sealSubtitle = "战术题战报",
                                        position = pm.position,
                                        orientation = pm.solverSide,
                                        fatalMove = lastMv,
                                        badge = MoveBadge.BRILLIANT,
                                        tags = listOfNotNull(
                                            "等级分 ${pm.rating}",
                                            if (pm.wrong == 0 && !pm.usedHint) "一次通关" else "错 ${pm.wrong} 次",
                                            p.mate?.let { "$it 步绝杀" },
                                        ),
                                        coachQuote = p.explanation.ifBlank { "关键一击精准入局，战术嗅觉越来越敏锐！" },
                                        beforePosition = before,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("分享战报图", maxLines = 1)
                            }
                        }
                        FilledTonalButton(
                            onClick = { sameThemePuzzle() },
                            enabled = kb != null && !pm.verifying,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("同类型再练 1 题", maxLines = 1)
                        }
                    }
                    sharePayload?.let { payload ->
                        SharePosterSheet(payload = payload, onDismiss = { sharePayload = null })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        },
        footer = {
            ToolBar(Modifier.padding(bottom = if (adaptive.isShortHeight) 2.dp else 6.dp)) {
                ToolButton(SparIcons.List, "筛选", onClick = { showFilters = !showFilters }, selected = showFilters)
                ToolButton(YiJieIcons.Hint, "提示", onClick = { pm.hint() }, enabled = pm.userToMove)
                ToolButton(SparIcons.Reveal, "答案", onClick = { pm.reveal() }, enabled = p != null && pm.status == PuzzleModel.Status.SOLVING && !pm.verifying)
                ToolButton(YiJieIcons.Restart, "重做", onClick = { pm.retry() }, enabled = p != null && !pm.verifying)
                ToolButton(SparIcons.Skip, if (p != null && pm.status == PuzzleModel.Status.SOLVING) "跳过" else "下一题", onClick = { newPuzzle() }, enabled = kb != null && !pm.verifying)
            }
        },
    )
}
