package com.yijie.xiangqi.ui.screens.study

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.data.importer.ImportResult
import com.yijie.xiangqi.data.importer.ShareLinkFetcher
import com.yijie.xiangqi.data.importer.ShareLinkResult
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.screens.editor.BoardEditorSeed
import com.yijie.xiangqi.ui.screens.editor.EditorMode
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 统一「0 阻力导局 & 摆盘查飞刀」中心弹层：
 * - 粘贴导入：自动识别东萍/天天象棋 UBB（DhtmlXQ）、PGN、FEN、中文文本棋谱与公开分享链接；
 * - 一键从剪贴板读取并自动进打谱台倒序 TT 抓漏；
 * - 本地文件导入（XQF / CBR / CBL / PGN / TXT）；
 * - 15 秒极简摆盘 / 连走 3~6 步查野路子飞刀。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportHubSheet(
    onDismiss: () -> Unit,
    onOpenBoardEditor: (BoardEditorSeed) -> Unit,
    onNeedShareFallback: (ShareLinkResult.NeedsFallback) -> Unit,
    onRecognizeImage: (Uri) -> Unit = {},
) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val scope = rememberCoroutineScope()

    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(null) }

    suspend fun openImportedGame(tree: GameTree, source: String) {
        val savedId = withContext(Dispatchers.IO) {
            runCatching { graph.library.saveImportedGames(listOf(tree), source = source).firstOrNull() }.getOrNull()
        }
        val moves = tree.mainlineMoves()
        if (savedId != null && savedId > 0L) {
            nav.open(NavRequest.Study(userGameId = savedId, startPly = 0, autoAnalyze = moves.isNotEmpty()))
        } else {
            nav.open(
                NavRequest.Study(
                    startFen = tree.startFen,
                    moves = moves.map { it.uci },
                    title = tree.title ?: "导入棋谱",
                    startPly = 0,
                    autoAnalyze = moves.isNotEmpty(),
                    redName = tree.headers["Red"],
                    blackName = tree.headers["Black"],
                ),
            )
        }
        onDismiss()
    }

    fun submitText(raw: String, source: String = "import") {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || busy) return
        busy = true
        statusError = null
        scope.launch {
            try {
                // 优先检查是否为白名单公开分享链接（且非完整 UBB）
                val url = if (!com.yijie.xiangqi.core.game.DhtmlXq.isDhtmlXq(trimmed)) {
                    ShareLinkFetcher.extractWhitelistedUrl(trimmed)
                } else null

                if (url != null) {
                    when (val res = graph.shareLinkFetcher.fetch(url)) {
                        is ShareLinkResult.ParsedGame -> openImportedGame(res.tree, "share_link")
                        is ShareLinkResult.ParsedPosition -> {
                            onDismiss()
                            onOpenBoardEditor(
                                BoardEditorSeed(
                                    initialFen = res.fen,
                                    startMode = EditorMode.SETUP_POSITION,
                                    sourceLabel = "来自分享页残局",
                                ),
                            )
                        }
                        is ShareLinkResult.NeedsFallback -> {
                            onDismiss()
                            onNeedShareFallback(res)
                        }
                    }
                    return@launch
                }

                when (val r = graph.importers.import(trimmed.toByteArray(Charsets.UTF_8), "paste.txt")) {
                    is ImportResult.Games -> {
                        val first = r.games.firstOrNull()
                        if (first == null) {
                            statusError = "未识别到有效棋谱"
                        } else if (first.mainline().isEmpty()) {
                            onDismiss()
                            onOpenBoardEditor(
                                BoardEditorSeed(
                                    initialFen = first.startFen,
                                    startMode = EditorMode.SETUP_POSITION,
                                    sourceLabel = "导入的残局盘面",
                                ),
                            )
                        } else {
                            openImportedGame(first, source)
                        }
                    }
                    is ImportResult.SinglePosition -> {
                        onDismiss()
                        onOpenBoardEditor(
                            BoardEditorSeed(
                                initialFen = r.fen,
                                startMode = EditorMode.SETUP_POSITION,
                                sourceLabel = "导入的 FEN 局面",
                            ),
                        )
                    }
                    is ImportResult.Book -> statusError = "开局库文件请在「我的武器库」中导入"
                    is ImportResult.Failed -> statusError = r.reason
                }
            } finally {
                busy = false
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            onDismiss()
            onRecognizeImage(uri)
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || busy) return@rememberLauncherForActivityResult
        busy = true
        statusError = null
        scope.launch {
            try {
                val (name, bytes) = withContext(Dispatchers.IO) {
                    val nm = queryDisplayName(context, uri) ?: "导入棋谱"
                    val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    nm to data
                }
                if (bytes == null) {
                    statusError = "无法读取所选文件"
                    return@launch
                }
                when (val r = graph.importers.import(bytes, name)) {
                    is ImportResult.Games -> {
                        val first = r.games.firstOrNull()
                        if (first != null) {
                            if (r.games.size > 1) {
                                withContext(Dispatchers.IO) { runCatching { graph.library.saveImportedGames(r.games.drop(1), source = "file") } }
                            }
                            openImportedGame(first, "file")
                        } else {
                            statusError = "文件中未包含有效棋谱"
                        }
                    }
                    is ImportResult.SinglePosition -> {
                        onDismiss()
                        onOpenBoardEditor(BoardEditorSeed(initialFen = r.fen, startMode = EditorMode.SETUP_POSITION, sourceLabel = name))
                    }
                    is ImportResult.Book -> statusError = "检测到 OBK 开局库，请在「开局背谱 → 我的武器库」导入"
                    is ImportResult.Failed -> statusError = r.reason
                }
            } finally {
                busy = false
            }
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = adaptive.sheetMaxWidthDp.dp,
        containerColor = scheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = adaptive.sheetMaxHeightDp.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("导局抓漏 & 截屏识盘", fontFamily = BrandKaiFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            Text(
                "选一张《天天象棋》对局截屏，端侧离线 0.1 秒还原棋盘查飞刀破招；也可粘贴 UBB / 分享链接 / PGN 倒序抓漏。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = scheme.onSurfaceVariant,
            )

            // 模块 0：零权限端侧截屏识盘主入口（Photo Picker，DEC-005 合规）
            val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
            Button(
                onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("截屏识盘（相册选图 · 纯离线）", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
            }

            // 模块 1：直接摆盘 / 走步查飞刀
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onOpenBoardEditor(BoardEditorSeed(startMode = EditorMode.WALK_OPENING))
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("走 3~6 步查飞刀", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onOpenBoardEditor(BoardEditorSeed(startMode = EditorMode.SETUP_POSITION))
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("15 秒自由摆残局", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                }
            }

            // 模块 2：粘贴导入（东萍 DhtmlXQ UBB / 分享链接 / PGN / FEN / 中文谱）
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainer.copy(alpha = 0.72f))
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("粘贴棋谱或分享链接", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = scheme.onSurface, modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                            if (clip.isNotEmpty()) {
                                text = clip
                                submitText(clip, source = "clipboard")
                            } else {
                                statusError = "剪贴板为空"
                            }
                        },
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("读剪贴板导入", fontSize = 12.sp)
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; statusError = null },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 108.dp, max = 200.dp),
                    placeholder = {
                        Text(
                            "支持：[DhtmlXQ_movelist]...[/DhtmlXQ_movelist]、天天象棋分享链接、PGN、FEN 或中文棋谱（如 炮二平五 马8进7 …）",
                            fontSize = 12.sp,
                        )
                    },
                )
                statusError?.let {
                    Text(it, fontSize = 12.sp, color = scheme.error)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("导入本地文件", fontSize = 13.sp, maxLines = 1)
                    }
                    Button(
                        onClick = { submitText(text, source = "paste") },
                        enabled = !busy && text.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = scheme.onPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("解析中…", fontSize = 13.sp)
                        } else {
                            Text("一键抓漏复盘", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
