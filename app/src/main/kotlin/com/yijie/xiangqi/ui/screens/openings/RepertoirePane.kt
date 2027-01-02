package com.yijie.xiangqi.ui.screens.openings

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.data.importer.ImportResult
import com.yijie.xiangqi.data.importer.ObkBook
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.LinePreset
import com.yijie.xiangqi.data.user.RepertoireEntity
import com.yijie.xiangqi.data.user.RepertoireGap
import com.yijie.xiangqi.data.user.RepertoireGapScanResult
import com.yijie.xiangqi.data.user.RepertoireGapScanner
import com.yijie.xiangqi.data.user.WeaponEntity
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.redSideAccent
import com.yijie.xiangqi.ui.theme.sideAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private class PendingGames(val fileName: String, val trees: List<GameTree>, val failures: Int, val candidates: List<OpeningLogic.ImportCandidate>)
private class PendingBook(val book: ObkBook, val name: String)

/** 导入文件的大小上限（OBK 可能较大）。 */
private const val MAX_IMPORT_BYTES = 64L * 1024 * 1024

/**
 * 我的武器库：一键启用业5→业9 红/黑推荐套餐；自由剪枝、批注；导入个人谱（PGN/XQF/CBR/OBK 等）；
 * 云库 / 星图收藏的秘密武器。
 */
@Composable
internal fun RepertoirePane(
    model: OpeningsModel,
    onBack: () -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
    onDrill: (DrillScope) -> Unit,
) {
    val context = LocalContext.current
    val navigator = LocalAppNavigator.current
    val proMode = LocalAppPreferences.current.proMode
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var rank by remember { mutableStateOf(model.settings.trainingRank) }
    var withMirror by remember { mutableStateOf(false) }
    var filter by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf<Long?>(null) }
    var editing by remember { mutableStateOf<RepertoireEntity?>(null) }
    var deleting by remember { mutableStateOf<RepertoireEntity?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var pendingGames by remember { mutableStateOf<PendingGames?>(null) }
    var pendingBook by remember { mutableStateOf<PendingBook?>(null) }
    var pendingCoursePack by remember { mutableStateOf<Triple<String, List<CourseVariation>, Side>?>(null) }
    var gapSide by remember { mutableStateOf(Side.RED) }
    var gapShowTop5 by remember { mutableStateOf(false) }
    var stdGapExpanded by remember { mutableStateOf(false) }
    var gapRefreshToken by remember { mutableIntStateOf(0) }
    val kb = model.kb

    val gapScan by produceState<RepertoireGapScanResult?>(
        null,
        kb,
        gapSide,
        rank,
        model.repertoire,
        gapRefreshToken,
    ) {
        value = if (kb == null) null else withContext(Dispatchers.Default) {
            val obk = runCatching { model.graph.library.allRepertoireMoves() }.getOrDefault(emptyList())
            val personal = runCatching { model.graph.library.recentPersonalGames(20) }.getOrDefault(emptyList())
            RepertoireGapScanner.scan(
                kb = kb,
                side = gapSide,
                rank = rank,
                repertoireLines = model.repertoire,
                obkMoves = obk,
                recentGames = personal,
            )
        }
    }

    val stdHighRiskGaps by produceState<List<RepertoireGap>>(
        emptyList(),
        kb,
        proMode,
        rank,
        model.repertoire,
        gapRefreshToken,
    ) {
        value = if (kb == null || proMode) emptyList() else withContext(Dispatchers.Default) {
            val obk = runCatching { model.graph.library.allRepertoireMoves() }.getOrDefault(emptyList())
            val personal = runCatching { model.graph.library.recentPersonalGames(20) }.getOrDefault(emptyList())
            val redGaps = RepertoireGapScanner.scan(kb, Side.RED, rank, model.repertoire, obk, personal).highRiskGaps
            val blackGaps = RepertoireGapScanner.scan(kb, Side.BLACK, rank, model.repertoire, obk, personal).highRiskGaps
            (redGaps + blackGaps).sortedByDescending { it.dangerScore }.take(5)
        }
    }

    LaunchedEffect(proMode, gapScan != null, stdHighRiskGaps.isNotEmpty()) {
        if (listState.firstVisibleItemIndex <= 1 && listState.firstVisibleItemScrollOffset == 0) {
            listState.scrollToItem(0)
        }
    }

    fun applyGapFix(gap: RepertoireGap) {
        model.launch {
            busy = "正在补齐盲区…"
            try {
                val res = model.graph.training.addGapFix(gap, rank, withMirror)
                gapRefreshToken++
                model.toast(
                    when {
                        res.alreadyCovered -> "「${res.lineName}」已在武器库中"
                        res.usedCourseLine -> "已按《布局一点通》补齐「${res.lineName}」，新增 ${res.addedCards} 张卡"
                        else -> "已补进武器库「${res.lineName}」，新增 ${res.addedCards} 张卡"
                    },
                )
            } finally {
                busy = null
            }
        }
    }

    val presetCounts by produceState(IntArray(2) { -1 }, kb, rank) {
        value = if (kb == null) IntArray(2) { -1 } else withContext(Dispatchers.IO) {
            intArrayOf(kb.presetLines(rank, Side.RED).size, kb.presetLines(rank, Side.BLACK).size)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        model.launch {
            busy = "正在读取文件…"
            try {
                val (bytes, name) = withContext(Dispatchers.IO) {
                    val cr = context.contentResolver
                    val display = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val size = c.getLong(1)
                            if (size > MAX_IMPORT_BYTES) throw IllegalArgumentException("文件过大（${size / 1024 / 1024} MB）")
                            c.getString(0)
                        } else null
                    } ?: uri.lastPathSegment.orEmpty()
                    val data = cr.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("无法打开文件")
                    data to display
                }
                busy = "正在识别「$name」…"
                when (val r = model.graph.importers.import(bytes, name)) {
                    is ImportResult.Games -> {
                        val cands = withContext(Dispatchers.Default) { OpeningLogic.candidatesFromTrees(r.games, maxPlies = 24) }
                        if (cands.isEmpty()) model.toast("「$name」中没有可用的着法") else pendingGames = PendingGames(name, r.games, r.failures, cands)
                    }
                    is ImportResult.Book -> pendingBook = PendingBook(r.book, r.name.ifBlank { name.substringBeforeLast('.') })
                    is ImportResult.SinglePosition -> {
                        model.toast("识别为单个局面，已在星图中打开")
                        onOpenTree(OpeningsPage.Tree(r.fen, emptyList()))
                    }
                    is ImportResult.Failed -> model.toast("无法导入「$name」：${r.reason}")
                }
            } finally {
                busy = null
            }
        }
    }

    val active = model.repertoire.count { !it.pruned }
    val pruned = model.repertoire.size - active
    val courseLineIds = remember(model.courseVars) { model.courseVars.map { it.line.id }.toSet() }
    val courseChapters = remember(model.courseLessons, model.courseVars) {
        val byLesson = model.courseVars.groupBy { it.lessonId }
        model.courseLessons.groupBy { it.chapter }.mapNotNull { (ch, ls) ->
            val vars = ls.flatMap { byLesson[it.id].orEmpty() }
            if (vars.isEmpty()) null else ch to vars
        }
    }
    var selectedChapter by remember { mutableIntStateOf(0) }
    val shown = when (filter) {
        1 -> model.repertoire.filter { !it.pruned && it.side == "red" }
        2 -> model.repertoire.filter { !it.pruned && it.side == "black" }
        3 -> model.repertoire.filter { it.pruned }
        else -> model.repertoire.filter { !it.pruned }
    }

    fun executeCoursePack(label: String, list: List<CourseVariation>, side: Side) {
        model.launch {
            busy = "正在收录「$label」…"
            try {
                var cards = 0
                for (v in list) cards += model.graph.training.addLine(v.line, side, rank, withMirror)
                val sideText = if (side == Side.RED) "红" else "黑"
                model.toast(
                    if (cards > 0) "已收录「$label」${list.size} 条课程深谱（执$sideText），新增 $cards 张背诵卡"
                    else "「$label」（执$sideText）已全部在武器库中",
                )
            } finally {
                busy = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        PaneHeader("我的武器库", "在背 $active 条 · 已剪枝 $pruned 条 · 秘密武器 ${model.weapons.size} 招", onBack) {
            if (busy != null) {
                StatusPill(busy!!, color = OpeningColors.Ochre)
            } else {
                SmallAction("导入谱", onClick = { picker.launch(arrayOf("*/*")) }, icon = OpeningIcons.Import, color = redSideAccent())
            }
        }
        AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 880.dp) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            // 常驻索引 0 槽位 + 非零高度容器：确保异步扫描完成展开时稳居视口最顶，绝不被 LazyColumn 锚点顶出屏幕外
            item(key = "gap-scanner-slot") {
                Box(Modifier.fillMaxWidth().heightIn(min = 1.dp)) {
                    if (proMode && gapScan != null) {
                        ProGapScannerCard(
                            result = gapScan!!,
                            side = gapSide,
                            onSideChange = { gapSide = it; gapShowTop5 = false },
                            showTop5 = gapShowTop5,
                            onToggleShowTop5 = { gapShowTop5 = !gapShowTop5 },
                            enabled = busy == null,
                            onFix = ::applyGapFix,
                            onWatchCourse = { hit ->
                                navigator.open(NavRequest.Course(lessonId = hit.lessonId, variationId = hit.varId, autoSeek = true))
                            },
                            onOpenTree = { gap ->
                                onOpenTree(
                                    OpeningsPage.Tree(
                                        Position.START_FEN,
                                        gap.pathMoves,
                                        preferMirror = true,
                                        orientation = gap.side,
                                    ),
                                )
                            },
                        )
                    } else if (!proMode && stdHighRiskGaps.isNotEmpty()) {
                        StandardGapHintBar(
                            gaps = stdHighRiskGaps,
                            expanded = stdGapExpanded,
                            onToggle = { stdGapExpanded = !stdGapExpanded },
                            enabled = busy == null,
                            onFix = ::applyGapFix,
                            onWatchCourse = { hit ->
                                navigator.open(NavRequest.Course(lessonId = hit.lessonId, variationId = hit.varId, autoSeek = true))
                            },
                            onOpenTree = { gap ->
                                onOpenTree(
                                    OpeningsPage.Tree(
                                        Position.START_FEN,
                                        gap.pathMoves,
                                        preferMirror = true,
                                        orientation = gap.side,
                                    ),
                                )
                            },
                        )
                    }
                }
            }
            item(key = "preset") {
                PresetCard(
                    rank = rank,
                    onRank = { rank = it },
                    counts = presetCounts,
                    enabled = { side -> model.repertoire.count { it.preset == LinePreset(rank, side).dbValue } },
                    withMirror = withMirror,
                    onMirror = { withMirror = it },
                    onEnable = { side ->
                        model.launch {
                            busy = "正在启用${LinePreset(rank, side).label}…"
                            try {
                                val n = model.graph.training.enablePreset(rank, side, withMirror)
                                model.toast(if (n > 0) "已启用${LinePreset(rank, side).label}：新增 $n 张背诵卡" else "${LinePreset(rank, side).label}已全部在库")
                            } finally {
                                busy = null
                            }
                        }
                    },
                )
            }
            if (courseChapters.isNotEmpty()) {
                item(key = "course-pack") {
                    CoursePackCard(
                        chapters = courseChapters,
                        selectedIdx = selectedChapter.coerceIn(0, courseChapters.lastIndex),
                        onSelectChapter = { selectedChapter = it },
                        enrolledCount = { list, side ->
                            val s = OpeningLogic.sideValue(side)
                            val ids = list.map { it.line.id }.toSet()
                            model.repertoire.count {
                                it.source == "knowledge" && it.side == s && OpeningLogic.knowledgeLineId(it) in ids
                            }
                        },
                        enabled = busy == null,
                        onEnable = { label, list, side ->
                            if (list.size >= 20) pendingCoursePack = Triple(label, list, side)
                            else executeCoursePack(label, list, side)
                        },
                    )
                }
            }
            item(key = "filter") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillChoice(listOf("在背", "执红", "执黑", "已剪枝"), filter, { filter = it })
                    Spacer(Modifier.weight(1f))
                    Text("${shown.size} 条", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    NoteBlock(
                        null,
                        if (filter == 3) "没有被剪枝的线。" else "武器库还是空的：启用上方的推荐套餐，或点右上角「导入谱」导入自己的 PGN / XQF / OBK，或在星图里「收录」任意变例。",
                        accent = OpeningColors.Indigo,
                    )
                }
            }
            items(shown, key = { "r${it.id}" }) { e ->
                RepertoireRow(
                    entity = e,
                    courseLineIds = courseLineIds,
                    progress = OpeningLogic.progressOf(model.cards.cardsFor(e)),
                    heat = OpeningLogic.heatOf(model.cards.cardsFor(e)),
                    expanded = expanded == e.id,
                    onToggle = { expanded = if (expanded == e.id) null else e.id },
                    onDrill = { onDrill(DrillScope.Entity(e)) },
                    onTree = {
                        val moves = OpeningLogic.parseUci(e.moves)
                        onOpenTree(
                            OpeningsPage.Tree(
                                e.startFen, moves, preferMirror = OpeningLogic.inferPreferMirror(e.startFen, moves),
                                orientation = OpeningLogic.sideOf(e.side),
                            ),
                        )
                    },
                    onNotes = { editing = e },
                    onPrune = {
                        model.launch {
                            model.graph.training.setPruned(e.id, !e.pruned)
                            model.toast(if (e.pruned) "已恢复「${e.name}」" else "已剪枝「${e.name}」：不再出卡")
                        }
                    },
                    onDelete = if (e.source != "knowledge") ({ deleting = e }) else null,
                )
            }
            item(key = "weapons-h") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
                    Text("秘密武器", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("星图 / 云库中收藏的单步", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (model.weapons.isEmpty()) {
                item(key = "weapons-e") { NoteBlock(null, "在星图中打开「云库」，点候选着法旁的「存」即可收藏。", accent = OpeningColors.Ochre) }
            }
            items(model.weapons, key = { "w${it.id}" }) { w ->
                WeaponRow(
                    w,
                    onOpen = { onOpenTree(OpeningsPage.Tree(w.fen, emptyList(), orientation = runCatching { Fen.parse(w.fen, strict = false).sideToMove }.getOrDefault(Side.RED))) },
                    onDelete = { model.launch { model.graph.library.deleteWeapon(w.id); model.toast("已删除秘密武器 ${w.chinese}") } },
                )
            }
            item { Spacer(Modifier.height(14.dp)) }
        }
        }
    }

    pendingCoursePack?.let { (label, list, side) ->
        val sideText = if (side == Side.RED) "红" else "黑"
        AlertDialog(
            onDismissRequest = { pendingCoursePack = null },
            title = { Text("确认收录「$label」${list.size} 条深谱？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "将以执${sideText}身份把该章 ${list.size} 条课程变化加入武器库并建卡。\n\n" +
                            "受每日新卡上限（当前 ${model.settings.dailyNewCardLimit} 张/天）保护，新卡会按天分批释放。",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingCoursePack = null
                    executeCoursePack(label, list, side)
                }) { Text("确认收录", color = OpeningColors.Pine, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingCoursePack = null }) { Text("取消") }
            },
        )
    }

    editing?.let { e ->
        NotesDialog(e, onDismiss = { editing = null }) { text ->
            editing = null
            model.launch {
                model.graph.library.updateNotes(e.id, text)
                model.toast("批注已保存")
            }
        }
    }
    deleting?.let { e ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除「${e.name}」？") },
            text = { Text("将从武器库移除这条线并停止出卡（复习记录保留）。") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    model.launch {
                        model.graph.training.setPruned(e.id, true)
                        model.graph.library.deleteLine(e.id)
                        model.toast("已删除「${e.name}」")
                    }
                }) { Text("删除", color = redSideAccent()) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
    pendingGames?.let { p ->
        ImportGamesDialog(p, onDismiss = { pendingGames = null }) { selected, side, mirror, saveGames ->
            pendingGames = null
            model.launch {
                busy = "正在加入 ${selected.size} 条…"
                try {
                    var lines = 0
                    var cards = 0
                    for (c in selected) {
                        val (_, n) = model.graph.training.addRepertoireLine(OpeningLogic.importEntity(p.fileName, c, side), rank, mirror)
                        lines++
                        cards += n
                    }
                    if (saveGames) model.graph.library.saveImportedGames(p.trees)
                    model.toast("已加入 $lines 条线，新增 $cards 张卡" + if (saveGames) "；${p.trees.size} 盘棋谱已存入我的对局" else "")
                } finally {
                    busy = null
                }
            }
        }
    }
    pendingBook?.let { p ->
        ImportBookDialog(p, onDismiss = { pendingBook = null }) { name, side, top, mirror ->
            pendingBook = null
            model.launch {
                busy = "正在写入开局库「$name」…"
                try {
                    val saved = model.graph.library.saveBook(p.book, name, side, top)
                    var cards = 0
                    for (e in OpeningLogic.obkEntities(p.book, name, side, top)) {
                        cards += model.graph.training.addRepertoireLine(e, rank, mirror).second
                    }
                    model.toast("开局库「$name」：新增 $saved 条线、$cards 张卡（${p.book.positions} 个局面已可在陪练中使用）")
                } finally {
                    busy = null
                }
            }
        }
    }
}

@Composable
private fun PresetCard(
    rank: Rank,
    onRank: (Rank) -> Unit,
    counts: IntArray,
    enabled: (Side) -> Int,
    withMirror: Boolean,
    onMirror: (Boolean) -> Unit,
    onEnable: (Side) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.9f))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("一键推荐套餐", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Row(Modifier.clickable { onMirror(!withMirror) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = withMirror, onCheckedChange = onMirror)
                Text("含镜像卡", fontSize = 12.sp)
            }
        }
        Text("按业余段位实战频率挑选的先后手开局线，启用后为你执的一方逐步建卡。", fontSize = 12.sp, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        PillChoice(Rank.entries.map { it.label }, Rank.entries.indexOf(rank), { onRank(Rank.entries[it]) })
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(Side.RED, Side.BLACK).forEachIndexed { i, side ->
                val total = counts[i]
                val on = enabled(side)
                val color = sideAccent(side)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(color.copy(alpha = 0.09f))
                        .padding(12.dp),
                ) {
                    Text(if (side == Side.RED) "先手 · 执红" else "后手 · 执黑", fontWeight = FontWeight.Bold, color = color)
                    Text(
                        when {
                            total < 0 -> "统计中…"
                            total == 0 -> "此段位暂无套餐"
                            else -> "$total 条线 · 已启用 ${on.coerceAtMost(total)}"
                        },
                        fontSize = 12.sp, color = scheme.onSurfaceVariant,
                    )
                    if (total > 0) {
                        Spacer(Modifier.height(4.dp))
                        ThinProgress(on.toFloat() / total, color = color, height = 4.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                    SmallAction(
                        if (total in 1..on) "已启用 · 补齐" else "一键启用",
                        onClick = { onEnable(side) },
                        color = color,
                        filled = on < total,
                        enabled = total > 0,
                    )
                }
            }
        }
    }
}

@Composable
private fun CoursePackCard(
    chapters: List<Pair<String, List<CourseVariation>>>,
    selectedIdx: Int,
    onSelectChapter: (Int) -> Unit,
    enrolledCount: (List<CourseVariation>, Side) -> Int,
    enabled: Boolean,
    onEnable: (String, List<CourseVariation>, Side) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val proMode = LocalAppPreferences.current.proMode
    val (chapterName, vars) = chapters[selectedIdx]
    val maxPly = vars.maxOfOrNull { it.line.moves.size } ?: 0
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(crimson.copy(alpha = 0.07f))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("课程深谱包 · 布局一点通", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusPill("最深 $maxPly 步", color = OpeningColors.Pine)
        }
        Text(
            if (proMode) "按章一键将黄丹青视频课程的深水变化加入 FSRS 盲背队列。" else "按章一键将黄丹青视频课程的深水变化加入抗遗忘盲背队列。",
            fontSize = 12.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        ChipRow(Modifier.padding(horizontal = 0.dp)) {
            chapters.forEachIndexed { idx, (ch, list) ->
                SmallAction(
                    "${ch.take(8)}(${list.size})",
                    onClick = { onSelectChapter(idx) },
                    filled = idx == selectedIdx,
                    color = crimson,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(Side.RED, Side.BLACK).forEach { side ->
                val on = enrolledCount(vars, side)
                val total = vars.size
                val color = sideAccent(side)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(color.copy(alpha = 0.09f))
                        .padding(12.dp),
                ) {
                    Text(if (side == Side.RED) "执红盲背" else "执黑盲背", fontWeight = FontWeight.Bold, color = color)
                    Text("$total 条深谱 · 已收录 ${on.coerceAtMost(total)}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    if (total > 0) {
                        Spacer(Modifier.height(4.dp))
                        ThinProgress(on.toFloat() / total, color = color, height = 4.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                    SmallAction(
                        if (on >= total) "已收录 · 补齐" else "一键收录",
                        onClick = { onEnable(chapterName, vars, side) },
                        color = color,
                        filled = on < total,
                        enabled = enabled && total > 0,
                    )
                }
            }
        }
    }
}

@Composable
private fun RepertoireRow(
    entity: RepertoireEntity,
    courseLineIds: Set<Long>,
    progress: LineProgress,
    heat: MasteryHeat,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDrill: () -> Unit,
    onTree: () -> Unit,
    onNotes: () -> Unit,
    onPrune: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val plies = entity.moves.split(' ').count { it.isNotBlank() }
    val rowSideColor = sideAccent(if (entity.side == "black") Side.BLACK else Side.RED)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.88f))
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .alpha(if (entity.pruned) 0.6f else 1f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeatDot(heat, size = 12.dp)
            Spacer(Modifier.width(10.dp))
            Text(entity.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            val presetLabel = LinePreset.parse(entity.preset)?.rank?.label
            Text(
                (presetLabel?.let { "套餐·$it" } ?: OpeningLogic.sourceLabel(entity, courseLineIds)) + " · " + if (entity.side == "black") "黑" else "红",
                fontSize = 11.sp,
                color = rowSideColor,
            )
        }
        Text(
            entity.chinese.split(' ').filter { it.isNotBlank() }.take(8).joinToString(" ") + if (plies > 8) " …（$plies 步）" else "",
            fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 22.dp),
        )
        if (entity.notes.isNotBlank()) {
            Text("批注：${entity.notes}", fontSize = 12.sp, fontStyle = FontStyle.Italic, color = OpeningColors.Indigo, maxLines = if (expanded) 6 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 22.dp))
        }
        if (progress.total > 0) {
            Row(Modifier.padding(start = 22.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ThinProgress(progress.fraction, Modifier.weight(1f), color = OpeningColors.heat(heat).takeIf { heat != MasteryHeat.UNSEEN } ?: OpeningColors.Pine, height = 4.dp)
                Spacer(Modifier.width(8.dp))
                Text("掌握 ${progress.mastered}/${progress.total}", fontSize = 11.sp, color = scheme.onSurfaceVariant)
            }
        }
        AnimatedVisibility(expanded) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                SmallAction("盲背此线", onClick = onDrill, icon = YiJieIcons.Blind, enabled = !entity.pruned, filled = true, color = OpeningColors.Pine)
                SmallAction("星图", onClick = onTree, icon = OpeningIcons.Tree, color = OpeningColors.Indigo)
                SmallAction("批注", onClick = onNotes, icon = OpeningIcons.Note, color = OpeningColors.Indigo)
                SmallAction(if (entity.pruned) "恢复" else "剪枝", onClick = onPrune, icon = if (entity.pruned) OpeningIcons.Restore else OpeningIcons.Prune, color = OpeningColors.Ochre)
                if (onDelete != null) SmallAction("删除", onClick = onDelete, icon = OpeningIcons.Close, color = redSideAccent())
            }
        }
    }
}

@Composable
private fun WeaponRow(w: WeaponEntity, onOpen: () -> Unit, onDelete: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow.copy(alpha = 0.9f))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(OpeningIcons.Star, contentDescription = null, tint = OpeningColors.Ochre, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(w.chinese, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            val detail = listOfNotNull(
                w.note.takeIf { it.isNotBlank() },
                w.score?.let { "分 $it" },
                w.winrate?.let { String.format("胜率 %.1f%%", it) },
                when (w.source) { "chessdb" -> "云库"; "book" -> "谱库"; "engine" -> "引擎"; "obk" -> "OBK"; else -> w.source },
            ).joinToString(" · ")
            Text(detail, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SmallAction("删", onClick = onDelete, icon = OpeningIcons.Close, color = redSideAccent())
    }
}

@Composable
private fun NotesDialog(entity: RepertoireEntity, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember(entity.id) { mutableStateOf(entity.notes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批注 · ${entity.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(500) },
                    label = { Text("思路、对手习惯、注意点…") }, minLines = 3, maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim()) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ImportGamesDialog(
    p: PendingGames,
    onDismiss: () -> Unit,
    onConfirm: (List<OpeningLogic.ImportCandidate>, Side, Boolean, Boolean) -> Unit,
) {
    val selected = remember(p) { mutableStateListOf<Int>().apply { addAll(p.candidates.indices.take(20)) } }
    var side by remember(p) { mutableStateOf(Side.RED) }
    var mirror by remember(p) { mutableStateOf(false) }
    var saveGames by remember(p) { mutableStateOf(true) }
    val adaptive = LocalAdaptiveLayout.current
    val listMaxH = (adaptive.windowHeightDp * 0.34f).coerceIn(100f, 280f).dp
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入「${p.fileName}」") },
        text = {
            Column {
                Text(
                    "${p.trees.size} 盘棋谱，提取出 ${p.candidates.size} 条开局变化（取前 24 步）" + if (p.failures > 0) "；${p.failures} 盘无法解析已跳过" else "",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("我执", modifier = Modifier.padding(end = 8.dp))
                    PillChoice(listOf("红方", "黑方"), if (side == Side.RED) 0 else 1, { side = if (it == 0) Side.RED else Side.BLACK })
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        if (selected.size == p.candidates.size) selected.clear() else { selected.clear(); selected.addAll(p.candidates.indices) }
                    }) { Text(if (selected.size == p.candidates.size) "全不选" else "全选") }
                }
                LazyColumn(Modifier.heightIn(max = listMaxH)) {
                    items(p.candidates.indices.toList()) { i ->
                        val c = p.candidates[i]
                        Row(
                            Modifier.fillMaxWidth().clickable { if (i in selected) selected.remove(i) else selected.add(i) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = i in selected, onCheckedChange = { if (it) selected.add(i) else selected.remove(i) })
                            Column {
                                Text(c.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(c.chinese.take(6).joinToString(" ") + " …（${c.moves.size} 步）", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                }
                Row(Modifier.clickable { mirror = !mirror }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = mirror, onCheckedChange = { mirror = it })
                    Text("同时生成镜像卡", fontSize = 13.sp)
                }
                Row(Modifier.clickable { saveGames = !saveGames }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = saveGames, onCheckedChange = { saveGames = it })
                    Text("棋谱同时存入「我的对局」", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected.sorted().map { p.candidates[it] }, side, mirror, saveGames) }, enabled = selected.isNotEmpty()) {
                Text("加入 ${selected.size} 条")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ImportBookDialog(p: PendingBook, onDismiss: () -> Unit, onConfirm: (String, Side, Int, Boolean) -> Unit) {
    var name by remember(p) { mutableStateOf(p.name.ifBlank { "我的开局库" }) }
    var side by remember(p) { mutableStateOf(Side.RED) }
    var topIdx by remember(p) { mutableIntStateOf(1) }
    var mirror by remember(p) { mutableStateOf(false) }
    val tops = listOf(10, 30, 100)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入开局库（OBK）") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${p.book.positions} 个局面 · ${p.book.edges.size} 条着法 · 可展开 ${p.book.lines.size} 条主要变化" +
                        if (p.book.illegal > 0) "（${p.book.illegal} 条不合法记录已丢弃）" else "",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, label = { Text("库名") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("我执", modifier = Modifier.padding(end = 8.dp))
                    PillChoice(listOf("红方", "黑方"), if (side == Side.RED) 0 else 1, { side = if (it == 0) Side.RED else Side.BLACK })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("背诵前", modifier = Modifier.padding(end = 8.dp))
                    PillChoice(tops.map { "$it 条" }, topIdx, { topIdx = it })
                }
                Row(Modifier.clickable { mirror = !mirror }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = mirror, onCheckedChange = { mirror = it })
                    Text("同时生成镜像卡", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.ifBlank { "我的开局库" }, side, tops[topIdx], mirror) }, enabled = p.book.lines.isNotEmpty()) { Text("导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ProGapScannerCard(
    result: RepertoireGapScanResult,
    side: Side,
    onSideChange: (Side) -> Unit,
    showTop5: Boolean,
    onToggleShowTop5: () -> Unit,
    enabled: Boolean,
    onFix: (RepertoireGap) -> Unit,
    onWatchCourse: (com.yijie.xiangqi.data.knowledge.CoursePositionHit) -> Unit,
    onOpenTree: (RepertoireGap) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = sideAccent(side)
    val crimson = redSideAccent()
    val sideLabel = if (side == Side.RED) "执红" else "执黑"
    val shownGaps = result.gaps.take(if (showTop5) 5 else 3)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.94f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("开局盲区扫描仪", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "BFS × ${result.rank.label}频次 × 实战×3 · ${result.elapsedMs}ms",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PillChoice(listOf("执红", "执黑"), if (side == Side.RED) 0 else 1, { onSideChange(if (it == 0) Side.RED else Side.BLACK) })
        }

        if (!result.hasRepertoire) {
            Text(
                "尚未收录${sideLabel}开局谱，启用下方段位套餐或导入谱后即可扫描盲区。",
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
            )
            return
        }

        val pctInt = result.coveragePct.roundToInt()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${result.rank.label} ${sideLabel}常见变例覆盖 $pctInt%",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                modifier = Modifier.weight(1f),
            )
            if (result.gaps.isEmpty()) {
                StatusPill("主线全覆盖", color = OpeningColors.Pine)
            } else {
                StatusPill("检出 ${result.gaps.size} 处盲区", color = crimson)
            }
        }
        ThinProgress((result.coveragePct / 100.0).toFloat(), color = if (pctInt >= 80) OpeningColors.Pine else accent, height = 5.dp)

        if (shownGaps.isEmpty()) {
            Text(
                "前 14 半回合主流应对已全部覆盖，可尝试提升段位继续深挖冷门变例。",
                fontSize = 12.sp,
                color = OpeningColors.Pine,
            )
        } else {
            shownGaps.forEachIndexed { idx, gap ->
                GapRowItem(
                    index = idx + 1,
                    gap = gap,
                    proMode = true,
                    enabled = enabled,
                    onFix = { onFix(gap) },
                    onWatchCourse = { gap.courseHit?.let(onWatchCourse) },
                    onOpenTree = { onOpenTree(gap) },
                )
            }
            if (result.gaps.size > 3) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onToggleShowTop5) {
                        Text(if (showTop5) "收起到 Top 3" else "展开 Top ${minOf(5, result.gaps.size)}")
                    }
                }
            }
        }
    }
}

@Composable
private fun StandardGapHintBar(
    gaps: List<RepertoireGap>,
    expanded: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean,
    onFix: (RepertoireGap) -> Unit,
    onWatchCourse: (com.yijie.xiangqi.data.knowledge.CoursePositionHit) -> Unit,
    onOpenTree: (RepertoireGap) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(crimson.copy(alpha = 0.08f))
            .border(1.dp, crimson.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "发现 ${gaps.size} 处你这个段位最容易撞上的开局漏洞",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (expanded) "收起" else "去补齐 ›",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = crimson,
                maxLines = 1,
                softWrap = false,
            )
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                gaps.take(3).forEachIndexed { idx, gap ->
                    GapRowItem(
                        index = idx + 1,
                        gap = gap,
                        proMode = false,
                        enabled = enabled,
                        onFix = { onFix(gap) },
                        onWatchCourse = { gap.courseHit?.let(onWatchCourse) },
                        onOpenTree = { onOpenTree(gap) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GapRowItem(
    index: Int,
    gap: RepertoireGap,
    proMode: Boolean,
    enabled: Boolean,
    onFix: () -> Unit,
    onWatchCourse: () -> Unit,
    onOpenTree: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val lead = gap.openingLabel?.takeIf { it.isNotBlank() } ?: if (gap.side == Side.RED) "执红主线" else "执黑主线"
    val trigger = gap.opponentTriggerChinese ?: "对手变招"
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surface.copy(alpha = 0.85f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "$index. 对手走「$trigger」· $lead",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (proMode) {
                StatusPill(OpeningLogic.pctText(gap.reachProb * 100.0), color = OpeningColors.Indigo)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (gap.realHits > 0) StatusPill("实战遇过 ×${gap.realHits}", color = crimson)
            gap.courseHit?.let { hit -> StatusPill("第${hit.lessonNumber}讲专解", color = OpeningColors.Ochre) }
            if (gap.trapHitCount > 0) StatusPill("⚠️ 含飞刀", color = crimson)
            if (!proMode && gap.realHits == 0 && gap.courseHit == null && gap.trapHitCount == 0) {
                StatusPill(if (gap.side == Side.RED) "执红易漏" else "执黑易漏", color = OpeningColors.Indigo)
            }
        }
        Text(
            buildString {
                append(gap.pathChinese.takeLast(6).joinToString(" "))
                gap.recommendedChinese?.let { append("  →  推荐「$it」") }
            },
            fontSize = 12.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        ChipRow(Modifier.padding(top = 2.dp)) {
            SmallAction(
                "一键补齐",
                onClick = onFix,
                color = OpeningColors.Pine,
                filled = true,
                enabled = enabled && (gap.recommendedMove != null || gap.courseHit != null),
            )
            gap.courseHit?.let { hit ->
                SmallAction("第${hit.lessonNumber}讲", onClick = onWatchCourse, icon = YiJieIcons.Play, color = OpeningColors.Indigo)
            }
            SmallAction("星图", onClick = onOpenTree, icon = OpeningIcons.Tree, color = OpeningColors.Ochre)
        }
    }
}
