package com.yijie.xiangqi.ui.screens.study

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.GameSummary
import com.yijie.xiangqi.data.user.UserGameEntity
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 打谱台棋库面板（DEC-014 去重）：我的棋谱 / 名局库 / 全能导入。
 * 视频课程已收归顶层 [课程] Tab 统一承载，打谱台回归纯粹的复盘分析、名局检索与全能导局工作台。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyLibrarySheet(
    vm: StudyViewModel,
    onDismiss: () -> Unit,
    initialTab: Int = 0,
) {
    val adaptive = LocalAdaptiveLayout.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by rememberSaveable { mutableStateOf(initialTab.coerceIn(0, 2)) }
    val height = (adaptive.windowHeightDp * 0.82f).coerceIn(260f, 640f).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        sheetMaxWidth = adaptive.sheetMaxWidthDp.dp,
    ) {
        Column(Modifier.fillMaxWidth().height(height)) {
            PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                listOf("我的棋谱", "名局库", "全能导入").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal) })
                }
            }
            when (tab) {
                0 -> UserGamesPane(vm, onOpen = { vm.openUser(it); onDismiss() })
                1 -> MasterGamesPane(vm, onOpen = { vm.openMaster(it); onDismiss() })
                else -> ImportPane(vm, onOpened = onDismiss)
            }
        }
    }
}

/** 进阶入口：2,400 局名局库（检索 + 体系筛选 + 分页）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MasterLibrarySheet(vm: StudyViewModel, onDismiss: () -> Unit) {
    val adaptive = LocalAdaptiveLayout.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val height = (adaptive.windowHeightDp * 0.82f).coerceIn(260f, 640f).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        sheetMaxWidth = adaptive.sheetMaxWidthDp.dp,
    ) {
        Column(Modifier.fillMaxWidth().height(height)) {
            Text("名局库 · 进阶", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 18.dp, top = 2.dp))
            Text(
                "历代大师实战谱，适合布局学扎实之后研究中残局与大局观。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            MasterGamesPane(vm, onOpen = { vm.openMaster(it); onDismiss() })
        }
    }
}

// ---------------------------------------------------------------------- 名局

@Composable
private fun MasterGamesPane(vm: StudyViewModel, onOpen: (Long) -> Unit) {
    LaunchedEffect(Unit) {
        vm.loadSystems()
        if (vm.libGames.isEmpty()) vm.setLibraryFilter()
    }
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 6
        }
    }
    LaunchedEffect(nearEnd, vm.libGames.size) { if (nearEnd && vm.libGames.isNotEmpty()) vm.loadMoreGames() }
    LaunchedEffect(vm.libQuery, vm.libSystem) { listState.scrollToItem(0) }

    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = vm.libQuery,
            onValueChange = { vm.setLibraryFilter(query = it) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            singleLine = true,
            leadingIcon = { Icon(StudyIcons.Search, null) },
            placeholder = { Text("棋手 / 赛事 / 开局，多个关键词用空格分隔") },
            trailingIcon = { if (vm.libQuery.isNotEmpty()) TextButton(onClick = { vm.setLibraryFilter(query = "") }) { Text("清除") } },
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = vm.libSystem == null, onClick = { vm.setLibraryFilter(system = null) }, label = { Text("全部体系") })
            vm.systems.forEach { (s, n) ->
                FilterChip(
                    selected = vm.libSystem == s.id,
                    onClick = { vm.setLibraryFilter(system = if (vm.libSystem == s.id) null else s.id) },
                    label = { Text("${s.name} $n") },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (vm.libLoading && vm.libGames.isEmpty()) "检索中…" else "共 ${vm.libTotal} 局 · 已载入 ${vm.libGames.size}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
            if (vm.libLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().fillMaxHeight(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(vm.libGames, key = { it.id }) { g -> MasterGameRow(g, onClick = { onOpen(g.id) }) }
            if (!vm.libLoading && vm.libGames.isEmpty()) {
                item { EmptyHint("没有找到符合条件的名局，换个关键词试试。") }
            }
        }
    }
}

@Composable
private fun MasterGameRow(g: GameSummary, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResultSeal(g.result)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(g.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(g.event.ifBlank { g.source }, g.date, "${g.plies} 步").filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 印章式胜负标记。 */
@Composable
private fun ResultSeal(result: String) {
    val palette = LocalBoardPalette.current
    val (text, color) = when (result) {
        "1-0" -> "红胜" to palette.redInk
        "0-1" -> "黑胜" to MaterialTheme.colorScheme.onSurface
        "1/2-1/2" -> "和" to Color(0xFF7D7262)
        else -> "未完" to Color(0xFF9A8F80)
    }
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).border(1.5.dp, color, RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontSize = if (text.length > 1) 12.sp else 16.sp, fontWeight = FontWeight.Bold) }
}

// ---------------------------------------------------------------------- 我的棋谱

@Composable
private fun UserGamesPane(vm: StudyViewModel, onOpen: (Long) -> Unit) {
    val graph = LocalDataGraph.current
    val games by remember { graph.library.observeGames() }.collectAsState(initial = null)
    var confirm by remember { mutableStateOf<UserGameEntity?>(null) }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }
    val list = games
    when {
        list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        list.isEmpty() -> EmptyHint("还没有自己的棋谱。进阶实战的陪练对局、导入的棋谱都会出现在这里。")
        else -> LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(list, key = { it.id }) { g ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(g.id) }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ResultSeal(g.result)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(g.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val plies = g.moves.split(' ').count { it.isNotEmpty() }
                        Text(
                            listOf(StudyGame.sourceLabel(g.source), fmt.format(Date(g.playedAt)), "$plies 步").joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        )
                    }
                    if (g.performance != null) StatusPill("${g.performance}" + (g.accuracy?.let { " · ${it.toInt()}%" } ?: ""))
                    else if (g.analysisJson != null) StatusPill("已复盘")
                    TextButton(onClick = { confirm = g }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    confirm?.let { g ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("删除棋谱") },
            text = { Text("确定删除《${g.title}》？复盘记录一并删除，已生成的错题卡保留。") },
            confirmButton = { TextButton(onClick = { vm.deleteUserGame(g.id); confirm = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
        )
    }
}

// ---------------------------------------------------------------------- 全能导入

private const val MAX_IMPORT_BYTES = 64L * 1024 * 1024

@Composable
private fun ImportPane(vm: StudyViewModel, onOpened: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var paste by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        uris.forEachIndexed { i, uri ->
            scope.launch {
                val name = displayName(context, uri) ?: uri.lastPathSegment ?: "棋谱"
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val buf = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                val n = input.read(chunk)
                                if (n < 0) break
                                total += n
                                if (total > MAX_IMPORT_BYTES) throw java.io.IOException("文件超过 64MB")
                                buf.write(chunk, 0, n)
                            }
                            buf.toByteArray()
                        } ?: throw java.io.IOException("无法打开文件")
                    }
                }
                bytes.onSuccess { vm.importBytes(name, it, openFirst = i == 0) }
                    .onFailure { vm.importFailed(name, it.message ?: it.javaClass.simpleName) }
            }
        }
    }
    LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                "支持 PGN（ICCS/中文着法）、XQF、象棋桥 CBR / CBL 棋库、OBK 开局库、FEN 局面与中文文本棋谱（UTF-8 / GBK 自动识别）。" +
                    "每一步都经规则内核校验；棋谱自动存入“我的棋谱”，保留变着与注释。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { launcher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(StudyIcons.Import, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("选择文件")
                }
                FilledTonalButton(onClick = { paste = true }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("粘贴文本 / FEN") }
            }
        }
        if (vm.importing) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("解析中…") } }
        if (vm.imports.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("本次导入", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.clearImports() }) { Text("清空记录") }
                }
            }
        }
        items(vm.imports, key = { it.id }) { e -> ImportEntryCard(vm, e, onOpened) }
    }
    if (paste) PasteDialog(onDismiss = { paste = false }) { text ->
        paste = false
        vm.importBytes("粘贴文本.txt", text.toByteArray(Charsets.UTF_8))
    }
}

@Composable
private fun ImportEntryCard(vm: StudyViewModel, e: ImportEntry, onOpened: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (e.error) scheme.errorContainer.copy(alpha = 0.5f) else scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(e.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            StatusPill(e.format, color = if (e.error) scheme.error else scheme.primary)
        }
        Spacer(Modifier.height(4.dp))
        Text(e.message, style = MaterialTheme.typography.bodySmall, color = if (e.error) scheme.error else scheme.onSurfaceVariant)
        if (e.book != null && !e.bookSaved) {
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.saveBook(e, Side.RED) }) { Text("作为红方库保存") }
                OutlinedButton(onClick = { vm.saveBook(e, Side.BLACK) }) { Text("作为黑方库保存") }
            }
        }
        if (e.fen != null) {
            TextButton(onClick = { vm.open(StudyGame.fromLine(e.fen, emptyList(), "导入局面：${e.name}")); onOpened() }) { Text("在棋盘打开") }
        }
        e.games.take(if (e.games.size > 8) 6 else 8).forEach { (id, t) ->
            val g = remember(t) { StudyGame.fromTree(t, id, e.name) }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { vm.open(g); onOpened() }.padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("▸ ${g.title}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${g.moves.size} 步" + if (g.variations.isNotEmpty()) " · 变着 ${g.variations.values.sumOf { it.size }}" else "",
                    style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                )
            }
        }
        if (e.games.size > 8) Text("其余棋谱请在“我的棋谱”中查看", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun PasteDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val adaptive = LocalAdaptiveLayout.current
    val maxFieldH = (adaptive.windowHeightDp * 0.36f).coerceIn(110f, 280f).dp
    val minFieldH = if (adaptive.isShortHeight) 96.dp else 160.dp
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("粘贴棋谱") },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = minFieldH, max = maxFieldH),
                placeholder = { Text("例如：\n1. 炮二平五 马8进7\n2. 马二进三 车9平8\n或 PGN / FEN") },
            )
        },
        confirmButton = { TextButton(onClick = { onImport(text) }, enabled = text.isNotBlank()) { Text("导入") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    )
}

private fun displayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
