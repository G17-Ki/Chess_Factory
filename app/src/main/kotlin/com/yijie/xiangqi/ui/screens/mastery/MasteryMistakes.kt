package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardDisplayOptions
import com.yijie.xiangqi.ui.board.LocalBoardDisplay
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 错题的预解析结果（局面、中文记谱、母题）。 */
@Immutable
internal class MistakeView(
    val m: MistakeEntity,
    val pos: Position?,
    val played: Move?,
    val best: Move?,
    val playedCn: String,
    val bestCn: String?,
    val motifs: List<String>,
    val headline: String,
    val bestText: String,
)

internal fun mistakeOriginLabel(m: MistakeEntity): String = when (m.origin) {
    MistakeOrigins.GAME -> if (m.ply > 0) "实战 · 第 ${m.ply} 手" else "实战漏招"
    MistakeOrigins.OCR -> "截屏识盘 · 复仇"
    MistakeOrigins.EDITOR -> "摆盘录入 · 复仇"
    MistakeOrigins.SURVIVAL -> "连杀排雷 · 绊脚石"
    else -> "练习错题"
}

internal fun buildMistakeView(m: MistakeEntity): MistakeView {
    val pos = runCatching { Fen.parse(m.fen, strict = false) }.getOrNull()
    val played = Move.parseOrNull(m.played)?.takeIf { pos != null && pos.isLegal(it) }
    val best = m.best?.let(Move::parseOrNull)?.takeIf { pos != null && pos.isLegal(it) }
    val playedCn = when {
        pos != null && played != null -> Notation.toChinese(pos, played)
        m.origin == MistakeOrigins.OCR -> "截屏识盘复仇局面"
        m.origin == MistakeOrigins.EDITOR -> "摆盘录入复仇局面"
        m.origin == MistakeOrigins.SURVIVAL -> "连杀排雷绊脚石局面"
        m.played.isNotBlank() -> m.played
        else -> "待练复仇局面"
    }
    val bestCn = if (pos != null && best != null) Notation.toChinese(pos, best) else null
    val pe = if (pos != null && played != null) runCatching { MotifExplainer.explain(pos, played) }.getOrNull() else null
    val be = if (pos != null && best != null) runCatching { MotifExplainer.explain(pos, best) }.getOrNull() else null
    val motifs = (pe?.motifs.orEmpty().map { it.motif.label } + be?.motifs.orEmpty().map { it.motif.label }).distinct().take(4)
    return MistakeView(m, pos, played, best, playedCn, bestCn, motifs, pe?.headline.orEmpty(), be?.let { "${it.headline}。${it.text}" }.orEmpty())
}

/** 实战漏招 & 错题复习本。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MasteryMistakes(onDrill: (DrillRequest) -> Unit) {
    val graph = LocalDataGraph.current
    val raw by remember { graph.training.observeOpenMistakes() }.collectAsState(null)
    val mistakeCards by remember { graph.training.observeCardsOfKind(CardKind.MISTAKE) }.collectAsState(emptyList())
    val views by produceState<List<MistakeView>?>(null, raw) {
        val r = raw ?: return@produceState
        value = withContext(Dispatchers.Default) { r.map(::buildMistakeView) }
    }
    var filter by remember { mutableStateOf(MasteryLogic.MistakeFilter()) }
    var showFilters by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Long?>(null) }
    val proMode = LocalAppPreferences.current.proMode

    val all = views
    val shown = remember(all, filter) { all?.let { MasteryLogic.filterMistakes(it, filter, { v -> v.m }, { v -> v.motifs }) } }
    val motifOptions = remember(all) { MasteryLogic.topMotifs(all.orEmpty().map { it.motifs }) }
    val now = System.currentTimeMillis()
    val dueMistakeCards = mistakeCards.count { !it.suspended && (it.reps == 0 || it.due <= now) }

    val detail = opened?.let { id -> all?.firstOrNull { it.m.id == id } }
    if (detail != null) {
        MistakeDetail(detail, onBack = { opened = null }, onDrill = onDrill)
        return
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionCard("错题复习本") {
                Row {
                    StatBlock("${all?.size ?: "…"}", "未解错题", Modifier.weight(1f))
                    StatBlock("${all?.count { MistakeOrigins.isCombatRevenge(it.m.origin) } ?: 0}", "实战/复仇", Modifier.weight(1f))
                    StatBlock("${all?.count { !MistakeOrigins.isCombatRevenge(it.m.origin) } ?: 0}", "练习错题", Modifier.weight(1f))
                    StatBlock("$dueMistakeCards", "错题卡到期", Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Caption("对局复盘中的漏着/大漏与复习中的答错会自动汇入本册；在局面中找到正解即视为掌握。")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InkButton(
                        if (proMode) "FSRS 复习（$dueMistakeCards）" else "错题复习（$dueMistakeCards）",
                        Modifier.weight(1f),
                        enabled = dueMistakeCards > 0,
                    ) {
                        onDrill(DrillRequest("错题复习") { graph.training.drill(setOf(CardKind.MISTAKE), limit = 30) })
                    }
                    val f = filter
                    InkButton("练当前筛选（${shown?.size ?: 0}）", Modifier.weight(1f), primary = false, enabled = (shown?.size ?: 0) > 0) {
                        onDrill(
                            DrillRequest("错题本练习") {
                                val fresh = graph.training.observeOpenMistakes().first().map(::buildMistakeView)
                                MasteryLogic.filterMistakes(fresh, f, { v -> v.m }, { v -> v.motifs }).take(30).mapNotNull { graph.training.mistakeReviewItem(it.m) }
                            },
                        )
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                if (!proMode) {
                    val hasFilter = filter != MasteryLogic.MistakeFilter()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(
                            if (showFilters) "收起筛选" else if (hasFilter) "筛选（已启用）" else "筛选条件",
                            selected = showFilters || hasFilter,
                        ) { showFilters = !showFilters }
                        if (hasFilter) {
                            Pill("重置", selected = false) { filter = MasteryLogic.MistakeFilter() }
                        }
                    }
                    if (showFilters) Spacer(Modifier.height(6.dp))
                }
                if (proMode || showFilters) {
                    ChoiceChips(MasteryLogic.OriginFilter.entries, filter.origin, { it.label }) { filter = filter.copy(origin = it) }
                    Spacer(Modifier.height(6.dp))
                    ChoiceChips(MasteryLogic.Severity.entries, filter.severity, { it.label }) { filter = filter.copy(severity = it) }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Caption("排序", Modifier.padding(end = 6.dp))
                        ChoiceChips(MasteryLogic.SortBy.entries, filter.sort, { it.label }) { filter = filter.copy(sort = it) }
                    }
                    if (motifOptions.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        ChoiceChips(listOf<String?>(null) + motifOptions, filter.motif, { it ?: "全部母题" }) { filter = filter.copy(motif = it) }
                    }
                }
            }
        }
        when {
            shown == null -> item { Caption("正在整理错题…", Modifier.padding(18.dp)) }
            shown.isEmpty() -> item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    RankSeal("净", lit = all.isNullOrEmpty(), size = 64.dp, fontSize = 26.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(if (all.isNullOrEmpty()) "错题本是空的" else "没有符合筛选的错题", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Caption(if (all.isNullOrEmpty()) "与陪练对局并复盘、或在复习中答错，漏招会自动出现在这里。" else "调整上方筛选条件试试。")
                }
            }
            else -> items(shown, key = { it.m.id }) { v -> MistakeRow(v) { opened = v.m.id } }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MistakeRow(v: MistakeView, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.9f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(104.dp)) {
            if (v.pos != null) MiniBoard(v.pos, listOfNotNull(v.played?.let { BoardArrow(it, ArrowKind.THREAT) }, v.best?.let { BoardArrow(it, ArrowKind.PRIMARY) }))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val proMode = LocalAppPreferences.current.proMode
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (proMode) MasteryLogic.formatLoss(v.m.cpLoss) else CoachNarrator.cpToShortLoss(v.m.cpLoss, v.m.cpLoss >= 1200),
                    color = ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Spacer(Modifier.width(8.dp))
                Text(mistakeOriginLabel(v.m), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                if (v.m.count > 1) { Spacer(Modifier.width(6.dp)); StatusPill("重犯×${v.m.count}", color = scheme.tertiary) }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (v.played != null) "你走 ${v.playedCn}" else v.playedCn,
                style = MaterialTheme.typography.bodyMedium,
                color = if (v.played != null) ink else scheme.onSurface,
            )
            Text(if (v.bestCn != null) "正解 ${v.bestCn}" else "正解待引擎复盘", style = MaterialTheme.typography.bodyMedium, color = scheme.primary)
            if (v.motifs.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    v.motifs.forEach { MotifTag(it) }
                }
            }
            Caption(formatTime(v.m.lastAt), Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
internal fun MotifTag(text: String) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        fontSize = 11.sp,
        color = scheme.secondary,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(scheme.secondary.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** 小棋盘（只读、无坐标、无动画）。 */
@Composable
internal fun MiniBoard(pos: Position, arrows: List<BoardArrow> = emptyList(), modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalBoardDisplay provides BoardDisplayOptions(glyphStyle = LocalAppPreferences.current.glyphStyle, showCoordinates = false, animateMoves = false)) {
        XiangqiBoard(
            position = pos,
            modifier = modifier.fillMaxWidth(),
            orientation = pos.sideToMove,
            arrows = arrows,
            selectableSide = null,
            interactive = false,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MistakeDetail(v: MistakeView, onBack: () -> Unit, onDrill: (DrillRequest) -> Unit) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    var showBest by remember { mutableStateOf(true) }
    var showPlayed by remember { mutableStateOf(true) }
    AdaptiveBoardScaffold(
        header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(mistakeOriginLabel(v.m), style = MaterialTheme.typography.titleLarge, color = scheme.onBackground, maxLines = 1)
                    Caption("失分 ${MasteryLogic.formatLoss(v.m.cpLoss)} · 胜率 -${(v.m.winDrop * 100).toInt()}% · 首次 ${formatTime(v.m.createdAt)}${if (v.m.count > 1) " · 重犯 ${v.m.count} 次" else ""}")
                }
            }
        },
        board = { maxBoard ->
            if (v.pos != null) {
                BoardWithSidebar(maxBoardHeight = maxBoard) { m ->
                    XiangqiBoard(
                        position = v.pos,
                        modifier = m,
                        orientation = v.pos.sideToMove,
                        arrows = listOfNotNull(
                            v.played?.takeIf { showPlayed }?.let { BoardArrow(it, ArrowKind.THREAT) },
                            v.best?.takeIf { showBest }?.let { BoardArrow(it, ArrowKind.PRIMARY) },
                        ),
                        selectableSide = null,
                        interactive = false,
                    )
                }
            }
        },
        body = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainer.copy(alpha = 0.9f))
                    .padding(14.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (v.played != null) Pill("你的着法", showPlayed) { showPlayed = !showPlayed }
                    if (v.best != null) Pill("正解箭头", showBest) { showBest = !showBest }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (v.played != null) "你走：${v.playedCn}${if (v.headline.isNotBlank()) " · ${v.headline}" else ""}"
                    else "来源：${v.playedCn}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (v.played != null) ink else scheme.onSurface,
                )
                Text(if (v.bestCn != null) "正解：${v.bestCn}" else "正解：该局对局尚未完成引擎复盘", style = MaterialTheme.typography.bodyLarge, color = scheme.primary)
                val text = v.m.explanation.ifBlank { v.bestText }
                if (text.isNotBlank()) { Spacer(Modifier.height(6.dp)); Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface) }
                if (v.motifs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { v.motifs.forEach { MotifTag(it) } }
                }
            }
            Spacer(Modifier.height(8.dp))
        },
        footer = {
            ToolBar(Modifier.padding(bottom = 6.dp)) {
                ToolButton(YiJieIcons.Undo, "返回", onClick = onBack)
                ToolButton(YiJieIcons.Hint, "练这题", enabled = v.best != null || v.m.cardId != null, onClick = {
                    onDrill(DrillRequest("错题重练") { listOfNotNull(graph.training.mistakeReviewItem(v.m)) })
                })
                ToolButton(YiJieIcons.Study, "打谱台", onClick = {
                    val gid = v.m.gameId
                    nav.open(
                        if (v.m.origin == "game" && gid != null) NavRequest.Study(userGameId = gid, startPly = (v.m.ply - 1).coerceAtLeast(0), title = "错题来源对局")
                        else NavRequest.Study(startFen = v.m.fen, moves = listOfNotNull(v.m.best), title = "错题局面"),
                    )
                })
                ToolButton(YiJieIcons.Spar, "从此开打", onClick = {
                    nav.open(NavRequest.Spar(startFen = v.m.fen, title = "错题局面实战", source = "错题本", userSide = v.pos?.sideToMove))
                })
                ToolButton(YiJieIcons.Check, "已掌握", onClick = {
                    scope.launch { graph.training.setMistakeResolved(v.m.id, true) }
                    onBack()
                })
            }
        },
        singlePaneBoardReserve = 180.dp,
    )
}
