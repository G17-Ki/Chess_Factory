package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.DrillBatch
import com.yijie.xiangqi.data.user.ReviewItem
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class DrillPhase { ANSWER, CORRECT, WRONG }

private data class DrillNote(val bestCn: String, val playedCn: String?, val headline: String, val text: String, val playedHeadline: String?)

/** 卡片类别的中文名。 */
internal fun kindLabel(k: CardKind): String = when (k) {
    CardKind.OPENING -> "开局"
    CardKind.TRAP -> "飞刀"
    CardKind.COUNTER_TRAP -> "反飞刀"
    CardKind.TACTIC -> "战术"
    CardKind.STRATEGY -> "战略"
    CardKind.ENDGAME -> "残局"
    CardKind.MISTAKE -> "错题"
}

/**
 * 通用复习会话：在棋盘上找出正确着法；答对/答错都提交 FSRS。
 * 答错时显示你的着法（红箭头）与正解（主箭头）以及母题讲解。
 */
@Composable
internal fun DrillSession(
    title: String,
    load: suspend () -> List<ReviewItem>,
    onExit: () -> Unit,
    reload: (suspend () -> List<ReviewItem>)? = load,
    loadBatch: (suspend (extraNew: Int) -> DrillBatch)? = null,
) {
    val graph = LocalDataGraph.current
    val feedback = LocalGameFeedback.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ReviewItem>?>(null) }
    var batch by remember { mutableStateOf<DrillBatch?>(null) }
    var extraNewRequest by remember { mutableIntStateOf(0) }
    var round by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf(DrillPhase.ANSWER) }
    var played by remember { mutableStateOf<Move?>(null) }
    var hinted by remember { mutableStateOf(false) }
    var shownAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var note by remember { mutableStateOf<DrillNote?>(null) }
    var correct by remember { mutableIntStateOf(0) }
    var answered by remember { mutableIntStateOf(0) }
    var learnedNewInRound by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(round) {
        items = null
        batch = null
        error = null
        val reqExtra = extraNewRequest
        extraNewRequest = 0
        if (loadBatch != null) {
            val loaded = runCatching { withContext(Dispatchers.IO) { loadBatch(reqExtra) } }
                .onFailure { error = it.message ?: it.toString() }
                .getOrNull()
            batch = loaded
            items = loaded?.items ?: emptyList()
        } else {
            items = runCatching { withContext(Dispatchers.IO) { if (round == 0) load() else (reload ?: load)() } }
                .onFailure { error = it.message ?: it.toString() }
                .getOrDefault(emptyList())
        }
        index = 0; phase = DrillPhase.ANSWER; played = null; hinted = false; note = null; correct = 0; answered = 0; learnedNewInRound = 0
        shownAt = System.currentTimeMillis()
    }

    val list = items
    val item = list?.getOrNull(index)
    val pos: Position? = remember(item) { item?.let { runCatching { Fen.parse(it.fen, strict = false) }.getOrNull() } }

    fun next() {
        index += 1; phase = DrillPhase.ANSWER; played = null; hinted = false; note = null
        shownAt = System.currentTimeMillis()
    }

    fun answer(m: Move) {
        val cur = item ?: return
        val p = pos ?: return
        if (phase != DrillPhase.ANSWER) return
        val ok = m.uci in cur.accepted
        played = m
        feedback.move(p, m)
        if (ok) feedback.success() else feedback.error()
        phase = if (ok) DrillPhase.CORRECT else DrillPhase.WRONG
        answered += 1
        if (ok) correct += 1
        val latency = System.currentTimeMillis() - shownAt
        val usedHint = hinted
        scope.launch {
            runCatching { graph.training.submit(cur, m.uci, latency, usedHint = usedHint) }
                .onSuccess { o -> if (o.wasNew) learnedNewInRound += 1 }
            note = withContext(Dispatchers.Default) {
                runCatching {
                    val best = cur.expectedMove
                    val e = MotifExplainer.explain(p, best)
                    val pe = if (!ok) runCatching { MotifExplainer.explain(p, m) }.getOrNull() else null
                    DrillNote(Notation.toChinese(p, best), if (!ok) Notation.toChinese(p, m) else null, e.headline, e.text, pe?.headline)
                }.getOrNull()
            }
        }
    }

    val liveBatch = batch?.let { b ->
        b.copy(
            learnedNewToday = b.learnedNewToday + learnedNewInRound,
            totalNewAvailable = (b.totalNewAvailable - learnedNewInRound).coerceAtLeast(0),
        )
    }
    val quotaTag = liveBatch?.takeIf { it.dailyNewLimit > 0 && (it.totalNewAvailable > 0 || it.learnedNewToday > 0) }
        ?.let { "今日新卡 ${it.learnedNewToday}/${it.dailyNewLimit}" }

    val adaptive = LocalAdaptiveLayout.current
    val headerBlock: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = if (adaptive.isShortHeight) 4.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = if (adaptive.isShortHeight) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
                val sub = when {
                    list == null -> "加载中…"
                    list.isEmpty() -> quotaTag ?: "暂无到期题目"
                    index >= list.size -> listOfNotNull("本轮完成", quotaTag).joinToString(" · ")
                    else -> listOfNotNull(
                        "第 ${index + 1} / ${list.size} 题",
                        kindLabel(item!!.kind),
                        item.card.title.takeIf { it.isNotBlank() && it != "错题" },
                        quotaTag,
                    ).joinToString(" · ")
                }
                Caption(sub)
            }
            if (answered > 0) StatusPill2("$correct / $answered")
        }
        if (list != null && list.isNotEmpty() && index < list.size) {
            ThinProgress(index.toFloat() / list.size, Modifier.fillMaxWidth().padding(horizontal = 18.dp), height = 4.dp)
        }
    }

    if (list != null && error == null && index < list.size && item != null && pos != null) {
        val userSide = pos.sideToMove
        val shown = if (phase == DrillPhase.CORRECT && played != null) pos.copy().apply { makeMove(played!!) } else pos
        val arrows = when (phase) {
            DrillPhase.WRONG -> listOfNotNull(played?.let { BoardArrow(it, ArrowKind.THREAT) }, BoardArrow(item.expectedMove, ArrowKind.PRIMARY))
            else -> emptyList()
        }
        AdaptiveBoardScaffold(
            header = headerBlock,
            board = { maxBoard ->
                Spacer(Modifier.height(4.dp))
                BoardWithSidebar(maxBoardHeight = maxBoard) { m ->
                    XiangqiBoard(
                        position = shown,
                        modifier = m,
                        orientation = userSide,
                        lastMove = if (phase == DrillPhase.CORRECT) played else null,
                        arrows = arrows,
                        hints = if (hinted && phase == DrillPhase.ANSWER) setOf(item.expectedMove.from) else emptySet(),
                        selectableSide = if (phase == DrillPhase.ANSWER) userSide else null,
                        interactive = phase == DrillPhase.ANSWER,
                        onIllegalMove = { feedback.error() },
                        onMove = { answer(it) },
                    )
                }
            },
            body = {
                DrillVerdict(phase, userSide, note, hinted)
            },
            footer = {
                ToolBar(Modifier.padding(bottom = 6.dp)) {
                    ToolButton(YiJieIcons.Hint, "提示", onClick = { hinted = true }, enabled = phase == DrillPhase.ANSWER && !hinted, selected = hinted)
                    ToolButton(YiJieIcons.Next, if (phase == DrillPhase.ANSWER) "跳过" else "下一题", onClick = { next() }, selected = phase != DrillPhase.ANSWER)
                    ToolButton(YiJieIcons.Undo, "结束", onClick = onExit)
                }
            },
            singlePaneBoardReserve = 160.dp,
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            headerBlock()
            AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 720.dp) {
                when {
                    list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    error != null || list.isEmpty() || index >= list.size -> DrillSummary(
                        error = error,
                        empty = list.isEmpty(),
                        quotaBatch = liveBatch?.takeIf { it.newQuotaExhausted },
                        correct = correct,
                        answered = answered,
                        canReload = reload != null && list.isNotEmpty(),
                        onReload = { round += 1 },
                        onAddExtraNew = if (loadBatch != null) ({ extraNewRequest = 5; round += 1 }) else null,
                        onExit = onExit,
                    )
                    else -> DrillSummary("局面无法解析", false, null, correct, answered, false, {}, null, onExit)
                }
            }
        }
    }
}

@Composable
private fun StatusPill2(text: String) {
    com.yijie.xiangqi.ui.components.StatusPill(text)
}

@Composable
private fun DrillVerdict(phase: DrillPhase, side: Side, note: DrillNote?, hinted: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.9f))
            .padding(14.dp),
    ) {
        when (phase) {
            DrillPhase.ANSWER -> {
                Text("轮到${if (side == Side.RED) "红方" else "黑方"}走，请找出最佳着法", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                Caption(if (hinted) "已提示起子位置（本题记为“借助提示”）" else "直接在棋盘上拖动或点选走子；答错会显示正解与讲解。")
            }
            DrillPhase.CORRECT -> {
                Text("正确", color = Color(0xFF3C8D5A), fontFamily = BrandKaiFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                if (note != null) {
                    Text("${note.bestCn} · ${note.headline}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                    if (note.text.isNotBlank()) Caption(note.text)
                }
            }
            DrillPhase.WRONG -> {
                Text("未找到最佳着", color = ink, fontFamily = BrandKaiFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                if (note != null) {
                    Text("你走：${note.playedCn ?: "—"}${note.playedHeadline?.let { " · $it" } ?: ""}", style = MaterialTheme.typography.bodyMedium, color = ink)
                    Text("正解：${note.bestCn} · ${note.headline}", style = MaterialTheme.typography.bodyMedium, color = scheme.primary)
                    if (note.text.isNotBlank()) Caption(note.text)
                }
                Caption("已写入错题本并按 FSRS 缩短复习间隔。")
            }
        }
    }
}

@Composable
private fun DrillSummary(
    error: String?,
    empty: Boolean,
    quotaBatch: DrillBatch?,
    correct: Int,
    answered: Int,
    canReload: Boolean,
    onReload: () -> Unit,
    onAddExtraNew: (() -> Unit)?,
    onExit: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        when {
            error != null -> {
                Text("加载失败", style = MaterialTheme.typography.titleMedium)
                Caption(error)
            }
            empty && quotaBatch != null -> {
                Text(
                    "今日新卡配额已达 ${quotaBatch.learnedNewToday}/${quotaBatch.dailyNewLimit}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Caption("今日到期复习已清空！为防次日复习爆仓，其余 ${quotaBatch.totalNewAvailable} 张未学新卡已暂缓释放。")
            }
            empty -> {
                Text("暂无到期题目", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Caption("FSRS 会在最合适的时间把它们重新排进来。")
            }
            else -> {
                RankSeal(if (answered == 0) "毕" else "${(100 * correct / answered.coerceAtLeast(1))}", lit = true, size = 72.dp, fontSize = 24.sp)
                Spacer(Modifier.height(12.dp))
                Text("本轮完成：答对 $correct / $answered", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                if (quotaBatch != null) {
                    Spacer(Modifier.height(6.dp))
                    Caption("今日新卡配额已达 ${quotaBatch.learnedNewToday}/${quotaBatch.dailyNewLimit}，为防次日复习爆仓，其余 ${quotaBatch.totalNewAvailable} 张未学新卡已暂缓释放。")
                } else {
                    Caption("答错的题会在短间隔后再次出现。")
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (quotaBatch != null && onAddExtraNew != null) {
                InkButton("手动加练 5 张新卡", Modifier.widthIn(min = 132.dp), primary = false, onClick = onAddExtraNew)
            } else if (canReload) {
                InkButton("再来一轮", Modifier.widthIn(min = 120.dp), primary = false, onClick = onReload)
            }
            InkButton("返回", Modifier.widthIn(min = 120.dp), onClick = onExit)
        }
    }
}
