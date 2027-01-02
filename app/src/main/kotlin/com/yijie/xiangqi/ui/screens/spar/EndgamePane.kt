package com.yijie.xiangqi.ui.screens.spar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Endgame
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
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

@Composable
fun EndgamePane(vm: SparViewModel, store: SparProgressStore, modifier: Modifier = Modifier) {
    val em = vm.endgames
    val kb = vm.kb
    LaunchedEffect(kb) { if (kb != null) em.load(kb, store) }
    if (em.current == null) EndgameList(vm, modifier) else EndgamePlay(vm, store, modifier)
}

private fun difficultyDots(d: Int): String = "●".repeat(d.coerceIn(0, 5)) + "○".repeat((5 - d).coerceIn(0, 5))

// ---------------------------------------------------------------- 选关

@Composable
private fun EndgameList(vm: SparViewModel, modifier: Modifier) {
    val em = vm.endgames
    val scheme = MaterialTheme.colorScheme
    val adaptive = LocalAdaptiveLayout.current
    val counts = remember(em.all) { em.familyCounts() }
    val list = em.filtered()
    AdaptiveCenteredBox(modifier, maxWidth = 880.dp) {
        Column(Modifier.fillMaxSize()) {
            ChoiceChips(
                listOf<EndgameFamily?>(null) + EndgameFamily.entries.filter { (counts[it] ?: 0) > 0 },
                em.family,
                { f -> f?.let { "${it.label} ${counts[it] ?: 0}" } ?: "全部 ${em.all.size}" },
                { em.family = it },
            )
            ChoiceChips(GoalFilter.entries, em.goal, { it.label }, { em.goal = it })
            val passed = list.count { (em.stars[it.id] ?: 0) > 0 }
            Text(
                "本组 ${list.size} 关 · 已通关 $passed · 共获 ${list.sumOf { em.stars[it.id] ?: 0 }} 星",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
            )
            when {
                vm.kbError != null -> Text(vm.kbError!!, color = scheme.error, modifier = Modifier.padding(18.dp))
                em.loadError != null -> Text(em.loadError!!, color = scheme.error, modifier = Modifier.padding(18.dp))
                em.loading || em.all.isEmpty() -> Text("正在读取残局库…", color = scheme.onSurfaceVariant, modifier = Modifier.padding(18.dp))
            }
            if (adaptive.listColumns > 1) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(adaptive.listColumns),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    gridItems(list, key = { it.id }) { e -> EndgameRow(e, em.stars[e.id] ?: 0, compactMargin = true) { em.open(e) } }
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(list, key = { it.id }) { e -> EndgameRow(e, em.stars[e.id] ?: 0) { em.open(e) } }
                }
            }
            val next = list.firstOrNull { (em.stars[it.id] ?: 0) == 0 }
            SealRow {
                SealButton(
                    next?.let { "闯下一关：${it.title}" } ?: if (list.isEmpty()) "暂无关卡" else "本组已全部通关",
                    { next?.let { em.open(it) } },
                    Modifier.weight(1f),
                    enabled = next != null,
                )
            }
        }
    }
}

@Composable
private fun EndgameRow(e: Endgame, stars: Int, compactMargin: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = if (compactMargin) 0.dp else 14.dp, vertical = if (compactMargin) 0.dp else 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.9f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(e.title, fontFamily = BrandKaiFamily, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${EndgameFamily.of(e).label} · ${e.category} · 难度 ${difficultyDots(e.difficulty)}",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            StatusPill(if (e.isWinGoal) "例胜" else "例和", color = if (e.isWinGoal) ink else scheme.primary)
            Text(starsText(stars), color = if (stars > 0) ink else scheme.outline, fontSize = 13.sp)
        }
    }
}

// ---------------------------------------------------------------- 闯关

@Composable
private fun EndgamePlay(vm: SparViewModel, store: SparProgressStore, modifier: Modifier) {
    val em = vm.endgames
    val e = em.current ?: return
    val graph = LocalDataGraph.current
    val feedback = LocalGameFeedback.current
    val scope = rememberCoroutineScope()
    val boardState = rememberBoardState()
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk

    LaunchedEffect(em.seq, em.record.size) {
        if (em.ongoing && em.position.sideToMove != em.userSide) {
            delay(300)
            em.engineMove(graph) { before, mv -> feedback.move(before, mv) }
        }
    }
    LaunchedEffect(em.seq, em.verdict.status) {
        if (em.verdict.status != EndgameStatus.ONGOING) {
            if (vm.endgameAnnounced != em.seq) {
                vm.endgameAnnounced = em.seq
                if (em.verdict.status == EndgameStatus.PASSED) feedback.success() else feedback.error()
            }
            vm.persist { em.recordResult(graph, store) }
        }
    }

    val status = em.verdict.status
    val scroll = rememberScrollState()
    val adaptive = LocalAdaptiveLayout.current
    // 闯关结束后把判定与得星滚入视野
    LaunchedEffect(em.seq, status) {
        if (status != EndgameStatus.ONGOING) { delay(200); scroll.animateScrollTo(scroll.maxValue) } else scroll.scrollTo(0)
    }
    AdaptiveBoardScaffold(
        modifier = modifier,
        hasSidebar = false,
        singlePaneBoardReserve = 140.dp,
        scrollState = scroll,
        header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = if (adaptive.isShortHeight) 10.dp else 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(e.title, fontFamily = BrandKaiFamily, fontSize = if (adaptive.isShortHeight) 16.sp else 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                StatusPill(if (e.isWinGoal) "例胜 · 限${em.limit}步" else "例和 · 守${em.limit}回合", color = if (e.isWinGoal) ink else scheme.primary)
                StatusPill("执" + if (em.userSide == Side.RED) "红" else "黑", color = scheme.tertiary)
            }
            Text(
                "${e.category} · 难度 ${difficultyDots(e.difficulty)}" + (e.mate?.let { " · 引擎测得 $it 步杀" } ?: "") + " · 对手：Pikafish 满强度",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = if (adaptive.isShortHeight) 10.dp else 18.dp, vertical = 2.dp),
            )
        },
        board = { maxBoard ->
            BoardWithSidebar(maxBoardHeight = maxBoard) { bm ->
                XiangqiBoard(
                    position = em.position,
                    modifier = bm,
                    orientation = em.userSide,
                    lastMove = em.record.lastMoveAt(em.record.size),
                    arrows = em.arrows,
                    selectableSide = em.userSide,
                    interactive = em.ongoing,
                    inputLocked = !em.userToMove,
                    state = boardState,
                    onIllegalMove = { feedback.error() },
                    onMove = { mv ->
                        val before = em.position.copy()
                        if (em.userMove(mv)) feedback.move(before, mv)
                    },
                )
            }
        },
        body = {
            if (em.record.size > 0) {
                MoveListStrip(labels = (1..em.record.size).map { em.record.label(it) }, currentPly = em.record.size, onSelectPly = {})
            }
            Text(
                when {
                    status == EndgameStatus.ONGOING && em.thinking -> "引擎应着中… · " + em.verdict.message
                    else -> em.verdict.message
                },
                fontFamily = BrandKaiFamily, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                color = when (status) { EndgameStatus.PASSED -> ink; EndgameStatus.FAILED -> scheme.error; else -> scheme.onSurface },
                modifier = Modifier.padding(horizontal = if (adaptive.isShortHeight) 12.dp else 18.dp, vertical = 4.dp),
            )
            em.engineError?.let { Text(it, color = scheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 18.dp)) }
            Text(
                buildString {
                    append("已走 ${em.userMoves} 步 · 提示 ${em.hints} · 悔棋 ${em.undos}（每次扣 1 星）")
                    if (status == EndgameStatus.PASSED) append("\n本次获得 ${starsText(em.earnedStars)}")
                    em.fsrsNote?.let { append("\n").append(it) }
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = if (adaptive.isShortHeight) 12.dp else 18.dp, vertical = 2.dp),
            )
            var sharePayload by remember { mutableStateOf<SharePosterPayload?>(null) }
            if (status == EndgameStatus.PASSED) {
                OutlinedButton(
                    onClick = {
                        val lastMv = em.record.lastMoveAt(em.record.size)
                        val before = if (em.record.size > 0) em.record.positionAt(em.record.size - 1) else null
                        sharePayload = SharePosterPayload.fromStrike(
                            title = e.title,
                            subtitle = "${e.category} · 满强度 Pikafish 残局通关",
                            sealTitle = if (e.isWinGoal) "残局胜势" else "守和通关",
                            sealSubtitle = starsText(em.earnedStars),
                            position = em.position,
                            orientation = em.userSide,
                            fatalMove = lastMv,
                            badge = MoveBadge.BRILLIANT,
                            tags = listOf(
                                if (e.isWinGoal) "例胜残局" else "例和守成",
                                "共 ${em.userMoves} 步",
                                if (em.hints == 0 && em.undos == 0) "无悔棋满星" else "得 ${em.earnedStars} 星",
                            ),
                            coachQuote = em.verdict.message.ifBlank { "顶住满强度引擎防守，精准拿下这盘经典残局！" },
                            beforePosition = before,
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Text("分享残局战报图", maxLines = 1)
                }
            }
            sharePayload?.let { payload ->
                SharePosterSheet(payload = payload, onDismiss = { sharePayload = null })
            }
            Spacer(Modifier.height(8.dp))
        },
        footer = {
            ToolBar(Modifier.padding(bottom = if (adaptive.isShortHeight) 2.dp else 6.dp)) {
                ToolButton(SparIcons.List, "选关", onClick = { em.close() })
                ToolButton(YiJieIcons.Undo, "悔棋", onClick = { em.undo() }, enabled = em.ongoing && !em.thinking && em.userMoves > 0)
                ToolButton(YiJieIcons.Hint, "提示", onClick = { scope.launch { em.hint(graph) } }, enabled = em.userToMove)
                ToolButton(YiJieIcons.Restart, "重来", onClick = { em.restart() })
                ToolButton(SparIcons.Skip, "下一关", onClick = { em.nextLevel()?.let { em.open(it) } }, enabled = status != EndgameStatus.ONGOING)
            }
        },
    )
}
