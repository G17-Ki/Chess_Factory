package com.yijie.xiangqi.ui.screens.mastery

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yijie.xiangqi.data.download.DownloadProgress
import com.yijie.xiangqi.data.download.InstalledPack
import com.yijie.xiangqi.data.download.PackSpec
import com.yijie.xiangqi.data.download.PackType
import com.yijie.xiangqi.data.importer.ImportResult
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 正在进行的安装任务（下载或本地导入）。 */
private class PackTask(val title: String, val job: Job)

private fun typeLabel(t: PackType) = when (t) { PackType.NNUE -> "NNUE 网络"; PackType.GAMES -> "棋谱包" }

/**
 * 扩展资产：已安装列表（启用 / 导入棋库 / 删除）、从本机文件导入（SAF）、自定义 URL + SHA-256 下载。
 * 所有安装都走 [com.yijie.xiangqi.data.download.PackDownloader]：流式校验 SHA-256 → 试加载 → 原子落盘。
 */
@Composable
internal fun PacksPage(settings: Settings) {
    val graph = LocalDataGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val installed by produceState(emptyList<InstalledPack>(), refresh) { value = withContext(Dispatchers.IO) { graph.packs.installed().sortedByDescending { it.installedAt } } }
    var task by remember { mutableStateOf<PackTask?>(null) }
    var progress by remember { mutableStateOf<DownloadProgress?>(null) }
    var message by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var importType by rememberSaveable { mutableStateOf(PackType.GAMES) }

    DisposableEffect(Unit) { onDispose { task?.job?.cancel() } }

    fun run(title: String, flow: Flow<DownloadProgress>) {
        if (task != null) return
        message = null
        progress = DownloadProgress.Downloading(0, null)
        val job = scope.launch {
            try {
                flow.collect { p ->
                    progress = p
                    when (p) {
                        is DownloadProgress.Installed -> message = true to "已安装 ${p.pack.name} · ${p.pack.info}"
                        is DownloadProgress.Failed -> message = false to p.reason
                        else -> Unit
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                message = false to "已取消"
                throw e
            } catch (e: Exception) {
                message = false to "安装失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                task = null
                progress = null
                refresh++
            }
        }
        task = PackTask(title, job)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val display = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "imported"
        val base = display.substringBeforeLast('.')
        val type = importType
        val id = MasteryLogic.packId(if (type == PackType.NNUE) "nnue" else "games", base, System.currentTimeMillis())
        run("导入 $display", graph.packs.importLocal(id, type, base, display, null) {
            context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("无法打开文件")
        })
    }

    // ---------------------------------------------------------------- 进度
    task?.let { t ->
        SectionCard("正在安装") {
            Text(t.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            val p = progress
            val (label, frac) = when (p) {
                is DownloadProgress.Downloading -> (if (p.total != null) "传输中 ${MasteryLogic.formatBytes(p.bytes)} / ${MasteryLogic.formatBytes(p.total!!)}" else "传输中 ${MasteryLogic.formatBytes(p.bytes)}") to (p.fraction ?: 0f)
                DownloadProgress.Verifying -> "校验 SHA-256…" to 1f
                DownloadProgress.TrialLoading -> "试加载验证中…" to 1f
                else -> "准备中…" to 0f
            }
            ThinProgress(frac, Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepDots(p)
                Spacer(Modifier.width(8.dp))
                Caption(label, Modifier.weight(1f))
                InkButton("取消", primary = false) { t.job.cancel() }
            }
        }
    }
    message?.let { (ok, text) ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                .background((if (ok) Color(0xFF3C8D5A) else MaterialTheme.colorScheme.error).copy(alpha = 0.12f)).padding(12.dp),
        ) { Text(text, style = MaterialTheme.typography.bodySmall, color = if (ok) Color(0xFF2F7048) else MaterialTheme.colorScheme.error) }
    }

    // ---------------------------------------------------------------- 已安装
    SectionCard("已安装资产") {
        if (installed.isEmpty()) {
            Caption("尚未安装扩展资产。内置的 Pikafish 网络与知识库已足够日常训练；可在下方导入匹配版本的 NNUE 或棋谱包。")
        }
        installed.forEach { p -> InstalledRow(p, active = settings.engine.nnuePath == p.path, onChanged = { refresh++ }, onMessage = { message = it }) }
    }

    // ---------------------------------------------------------------- 本机导入
    SectionCard("从本机文件导入") {
        Caption("通过系统文件选择器选取文件，复制到应用私有目录并计算 SHA-256；NNUE 会用引擎试加载，棋谱包会用规则内核逐着校验。")
        Spacer(Modifier.height(8.dp))
        ChoiceChips(PackType.entries, importType, ::typeLabel) { importType = it }
        Spacer(Modifier.height(10.dp))
        InkButton(if (importType == PackType.NNUE) "选择 .nnue 文件" else "选择棋谱文件（PGN / XQF / CBL…）", Modifier.fillMaxWidth(), enabled = task == null) {
            picker.launch(arrayOf("*/*"))
        }
    }

    // ---------------------------------------------------------------- URL 下载
    UrlDownloadCard(enabled = task == null) { spec -> run("下载 ${spec.name}", graph.packs.download(spec)) }
}

@Composable
private fun StepDots(p: DownloadProgress?) {
    val stage = when (p) { is DownloadProgress.Downloading -> 0; DownloadProgress.Verifying -> 1; DownloadProgress.TrialLoading -> 2; else -> -1 }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("传", "验", "试").forEachIndexed { i, s ->
            Pill(s, selected = i == stage, enabled = i <= stage) {}
        }
    }
}

@Composable
private fun InstalledRow(p: InstalledPack, active: Boolean, onChanged: () -> Unit, onMessage: (Pair<Boolean, String>) -> Unit) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var importedFirst by remember { mutableStateOf<Long?>(null) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
            StatusPill(typeLabel(p.type) + if (active) " · 使用中" else "", color = if (active) Color(0xFF3C8D5A) else MaterialTheme.colorScheme.tertiary)
        }
        Caption("${p.info} · ${MasteryLogic.formatBytes(p.sizeBytes)} · 安装于 ${formatTime(p.installedAt)}")
        Caption("sha256 ${MasteryLogic.shortSha(p.sha256)}")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (p.type == PackType.NNUE) {
                InkButton(if (active) "已启用" else "启用", enabled = !active && !busy) {
                    busy = true
                    scope.launch {
                        val r = graph.engine.validateNnue(File(p.path))
                        r.fold(
                            { graph.settings.update { it.copy(engine = it.engine.copy(nnuePath = p.path)) }; onMessage(true to "已启用 ${p.name}") },
                            { e -> onMessage(false to "无法启用：${e.message ?: "与引擎不兼容"}") },
                        )
                        busy = false
                    }
                }
            } else {
                val first = importedFirst
                if (first != null) {
                    InkButton("在打谱台打开") { nav.open(NavRequest.Study(userGameId = first, title = p.name)) }
                } else {
                    InkButton(if (busy) "导入中…" else "导入我的棋库", enabled = !busy) {
                        busy = true
                        scope.launch {
                            val r = runCatching {
                                val f = File(p.path)
                                require(f.length() <= MAX_LIBRARY_IMPORT_BYTES) { "文件过大（${MasteryLogic.formatBytes(f.length())}），请拆分后导入" }
                                val bytes = withContext(Dispatchers.IO) { f.readBytes() }
                                when (val res = graph.importers.import(bytes, f.name)) {
                                    is ImportResult.Games -> {
                                        val ids = graph.library.saveImportedGames(res.games.take(MAX_LIBRARY_GAMES), source = "pack:${p.id}")
                                        importedFirst = ids.firstOrNull()
                                        "已导入 ${ids.size} 局到我的棋库" + if (res.games.size > MAX_LIBRARY_GAMES) "（仅前 $MAX_LIBRARY_GAMES 局）" else ""
                                    }
                                    is ImportResult.Failed -> throw IllegalStateException(res.reason)
                                    else -> throw IllegalStateException("该文件不是棋谱集")
                                }
                            }
                            onMessage(r.fold({ true to it }, { false to "导入失败：${it.message}" }))
                            busy = false
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            InkButton(if (confirmRemove) "确认删除" else "删除", primary = confirmRemove, enabled = !busy) {
                if (!confirmRemove) { confirmRemove = true; return@InkButton }
                scope.launch {
                    if (active) graph.settings.update { it.copy(engine = it.engine.copy(nnuePath = null)) }
                    val ok = withContext(Dispatchers.IO) { graph.packs.remove(p.id) }
                    onMessage(if (ok) true to "已删除 ${p.name}" + (if (active) "，引擎已切回内置网络" else "") else false to "删除失败")
                    onChanged()
                }
            }
        }
    }
}

@Composable
private fun UrlDownloadCard(enabled: Boolean, onStart: (PackSpec) -> Unit) {
    var type by rememberSaveable { mutableStateOf(PackType.NNUE) }
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var sha by rememberSaveable { mutableStateOf("") }
    val urlOk = MasteryLogic.isHttpUrl(url)
    val shaOk = MasteryLogic.isSha256(sha)
    SectionCard("自定义 URL 下载") {
        Caption("应用不内置任何未经核验的下载地址。请填写可信来源的直链与其 SHA-256（64 位十六进制），下载后先校验哈希、再试加载，任何一步失败都不会安装。")
        Spacer(Modifier.height(8.dp))
        ChoiceChips(PackType.entries, type, ::typeLabel) { type = it }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("名称") }, placeholder = { Text(if (type == PackType.NNUE) "pikafish-2026xxxx" else "全国赛棋谱") })
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("下载地址") }, placeholder = { Text("https://…") },
            isError = url.isNotBlank() && !urlOk, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            sha, { sha = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("SHA-256") },
            isError = sha.isNotBlank() && !shaOk, supportingText = { Text(if (sha.isBlank() || shaOk) "${sha.length}/64" else "需为 64 位十六进制") },
        )
        Spacer(Modifier.height(8.dp))
        InkButton("校验并下载", Modifier.fillMaxWidth(), enabled = enabled && urlOk && shaOk) {
            val display = name.trim().ifEmpty { url.trim().substringAfterLast('/').substringBefore('?').ifEmpty { "pack" } }
            val id = MasteryLogic.packId(if (type == PackType.NNUE) "nnue" else "games", display, System.currentTimeMillis())
            val ext = url.trim().substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
                .takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) }
            onStart(PackSpec(id = id, type = type, url = url.trim(), sha256 = sha.lowercase(), name = display, fileName = ext?.let { "$id.$it" }))
        }
    }
}

private const val MAX_LIBRARY_IMPORT_BYTES = 8L shl 20
private const val MAX_LIBRARY_GAMES = 500

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
