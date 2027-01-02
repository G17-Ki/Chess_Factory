package com.yijie.xiangqi.ui.screens.mastery

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.audio.MoveEvent
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.cloud.CloudResult
import com.yijie.xiangqi.data.coach.CoachRequest
import com.yijie.xiangqi.data.coach.CoachSource
import com.yijie.xiangqi.data.download.PackType
import com.yijie.xiangqi.data.settings.ByokConfig
import com.yijie.xiangqi.data.settings.ClockPreset
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.android.EngineState
import com.yijie.xiangqi.engine.android.PikafishManager
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.ui.LocalReplayOnboarding
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardDisplayOptions
import com.yijie.xiangqi.ui.board.LocalBoardDisplay
import com.yijie.xiangqi.ui.board.PieceGlyphStyle
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.theme.AppTheme
import com.yijie.xiangqi.ui.theme.LocalAppTheme
import com.yijie.xiangqi.ui.theme.YiJieTheme
import com.yijie.xiangqi.ui.theme.redSideAccent
import com.yijie.xiangqi.ui.toAppTheme
import com.yijie.xiangqi.ui.toBoardTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 设置子页。 */
internal enum class SettingsPage(val label: String) { ENGINE("引擎"), NETWORK("云库·教练"), LOOK("外观·声效"), TRAINING("训练"), PACKS("扩展资产"), ABOUT("关于") }

/** 设置：全部经 [com.yijie.xiangqi.data.settings.SettingsRepository.update] 持久化。 */
@Composable
internal fun MasterySettings(settings: Settings?, page: SettingsPage, onPage: (SettingsPage) -> Unit) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val proMode = settings?.proMode == true
    Column(Modifier.fillMaxSize()) {
        if (settings != null) {
            InterfaceModeBanner(
                proMode = proMode,
                onSelect = { target ->
                    if (target != proMode) {
                        scope.launch { graph.settings.update { it.copy(proMode = target) } }
                    }
                },
            )
        }
        if (proMode) {
            // Pro 模式：6 个子页 2×3 全量直出（引擎 / 云库·教练 / 外观·声效 / 训练 / 扩展资产 / 关于）
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SettingsPage.entries.chunked(3).forEach { rowPages ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowPages.forEach { p ->
                            SettingsTabCell(p.label, selected = p == page, Modifier.weight(1f)) { onPage(p) }
                        }
                    }
                }
            }
        } else {
            // 标准私教模式：4 项高频入口（外观·声效 / 私教·训练 / 引擎·云库 / 关于），工程参数折叠收纳，零断链
            val advancedSelected = page == SettingsPage.ENGINE || page == SettingsPage.NETWORK || page == SettingsPage.PACKS
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SettingsTabCell("外观·声效", selected = page == SettingsPage.LOOK, Modifier.weight(1f)) { onPage(SettingsPage.LOOK) }
                SettingsTabCell("私教·训练", selected = page == SettingsPage.TRAINING, Modifier.weight(1f)) { onPage(SettingsPage.TRAINING) }
                SettingsTabCell("引擎·资产", selected = advancedSelected, Modifier.weight(1f)) {
                    if (!advancedSelected) onPage(SettingsPage.ENGINE)
                }
                SettingsTabCell("关于", selected = page == SettingsPage.ABOUT, Modifier.weight(1f)) { onPage(SettingsPage.ABOUT) }
            }
            if (advancedSelected) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SettingsTabCell("本地引擎", selected = page == SettingsPage.ENGINE, Modifier.weight(1f)) { onPage(SettingsPage.ENGINE) }
                    SettingsTabCell("云库·教练", selected = page == SettingsPage.NETWORK, Modifier.weight(1f)) { onPage(SettingsPage.NETWORK) }
                    SettingsTabCell("扩展资产", selected = page == SettingsPage.PACKS, Modifier.weight(1f)) { onPage(SettingsPage.PACKS) }
                }
            }
        }
        if (settings == null) {
            Caption("读取设置中…", Modifier.padding(18.dp))
            return@Column
        }
        val scroll = rememberScrollState()
        LaunchedEffect(page) { scroll.scrollTo(0) }
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            when (page) {
                SettingsPage.ENGINE -> EngineSettingsPage(settings) { onPage(SettingsPage.PACKS) }
                SettingsPage.NETWORK -> { CloudCard(settings); ByokCard(settings) }
                SettingsPage.LOOK -> { ThemeCard(settings); BoardDisplayCard(settings); SoundCard(settings) }
                SettingsPage.TRAINING -> TrainingCard(settings)
                SettingsPage.PACKS -> PacksPage(settings)
                SettingsPage.ABOUT -> AboutPage(settings)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsTabCell(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) scheme.primary.copy(alpha = 0.18f) else scheme.surfaceVariant.copy(alpha = 0.35f))
            .border(1.dp, if (selected) scheme.primary.copy(alpha = 0.7f) else scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = if (selected) scheme.primary else scheme.onSurface,
            maxLines = 1,
        )
    }
}

/** 设置页顶部 C 位「界面模式」切换卡（DEC-002：标准私教模式 vs 专业棋手模式 Pro）。 */
@Composable
private fun InterfaceModeBanner(proMode: Boolean, onSelect: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.92f))
            .border(1.dp, if (proMode) crimson.copy(alpha = 0.55f) else scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("界面模式", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, modifier = Modifier.weight(1f))
            StatusPill(
                if (proMode) "专业棋手 Pro" else "标准私教",
                color = if (proMode) crimson else scheme.tertiary,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val stdSelected = !proMode
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (stdSelected) scheme.tertiary.copy(alpha = 0.16f) else scheme.surfaceVariant.copy(alpha = 0.35f))
                    .border(1.dp, if (stdSelected) scheme.tertiary.copy(alpha = 0.7f) else scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .clickable { onSelect(false) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Column {
                    Text("标准私教模式", fontSize = 13.sp, color = if (stdSelected) scheme.tertiary else scheme.onSurface, maxLines = 1)
                    Text("大白话战场账 · 专注涨棋", fontSize = 10.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (proMode) crimson.copy(alpha = 0.16f) else scheme.surfaceVariant.copy(alpha = 0.35f))
                    .border(1.dp, if (proMode) crimson.copy(alpha = 0.7f) else scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .clickable { onSelect(true) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Column {
                    Text("专业棋手 Pro", fontSize = 13.sp, color = if (proMode) crimson else scheme.onSurface, maxLines = 1)
                    Text("多变 PV · 精确 cp/ACPL", fontSize = 10.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

// ============================================================ 引擎

@Composable
private fun EngineSettingsPage(s: Settings, onManagePacks: () -> Unit) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val e = s.engine
    val state by graph.engine.state.collectAsState()
    val cores = remember { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }
    fun save(t: (com.yijie.xiangqi.data.settings.EngineSettings) -> com.yijie.xiangqi.data.settings.EngineSettings) {
        scope.launch { graph.settings.update { it.copy(engine = t(it.engine)) } }
    }
    SectionCard("引擎参数调优") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(PikafishManager.ENGINE_VERSION, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            when (val st = state) {
                EngineState.Idle -> StatusPill("待命", color = MaterialTheme.colorScheme.onSurfaceVariant)
                EngineState.Preparing -> StatusPill("加载中…")
                is EngineState.Ready -> StatusPill("就绪 · ${st.nnue.substringAfterLast('/')}", color = Color(0xFF3C8D5A))
                is EngineState.Error -> StatusPill("异常", color = MaterialTheme.colorScheme.error)
            }
        }
        (state as? EngineState.Error)?.let { Caption(it.message, color = MaterialTheme.colorScheme.error) }
        Caption("修改后即时生效：空闲引擎会按新参数重启（线程/Hash/网络），深度与时间用于分析默认上限。")
        Spacer(Modifier.height(8.dp))
        StepSlider("线程数", (e.threads - 1).coerceIn(0, cores - 1), cores, { "${it + 1} / $cores 核" }, { i -> save { it.copy(threads = i + 1) } }, subtitle = "多线程更快但更耗电发热，推荐留 2 核给界面")
        StepSlider("置换表 Hash", MasteryLogic.nearestIndexInt(MasteryLogic.HASH_STEPS, e.hashMb), MasteryLogic.HASH_STEPS.size, { "${MasteryLogic.HASH_STEPS[it]} MB" }, { i -> save { it.copy(hashMb = MasteryLogic.HASH_STEPS[i]) } })
        StepSlider("思考深度上限", (e.depth - MasteryLogic.DEPTH_MIN).coerceIn(0, MasteryLogic.DEPTH_MAX - MasteryLogic.DEPTH_MIN), MasteryLogic.DEPTH_MAX - MasteryLogic.DEPTH_MIN + 1, { "${it + MasteryLogic.DEPTH_MIN} 层" }, { i -> save { it.copy(depth = i + MasteryLogic.DEPTH_MIN) } })
        StepSlider("单步思考时间", MasteryLogic.nearestIndex(MasteryLogic.MOVETIME_STEPS, e.movetimeMs), MasteryLogic.MOVETIME_STEPS.size, { MasteryLogic.formatSeconds(MasteryLogic.MOVETIME_STEPS[it]) }, { i -> save { it.copy(movetimeMs = MasteryLogic.MOVETIME_STEPS[i]) } }, subtitle = "深度与时间先到先停")
        Text("候选着数 MultiPV", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
        ChoiceChips((1..5).toList(), e.multiPv.coerceIn(1, 5), { "$it 条" }) { n -> save { it.copy(multiPv = n) } }
        Spacer(Modifier.height(10.dp))
        EngineBenchmark()
    }
    NnueCard(s, onManagePacks)
}

@Composable
private fun EngineBenchmark() {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(Unit) { onDispose { if (job?.isActive == true) { job?.cancel(); graph.engine.stop() } } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("引擎试算", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Caption(result ?: "以当前参数分析开局局面 2 秒，查看深度与速度")
        }
        InkButton(if (running) "停止" else "试算", primary = !running) {
            if (running) { graph.engine.stop(); return@InkButton }
            running = true
            result = "思考中…"
            job = scope.launch {
                val r = runCatching {
                    val sr = graph.engine.search(Position.START_FEN, emptyList(), SearchLimit(movetimeMs = 2_000), graph.engine.current.value.multiPv)
                    val best = sr.best
                    val pos = Fen.parse(Position.START_FEN, strict = false)
                    val mv = sr.bestMove?.let(Move::parseOrNull)?.takeIf(pos::isLegal)
                    "首选 ${mv?.let { Notation.toChinese(pos, it) } ?: "—"} · 深度 ${best?.depth ?: 0} · ${(best?.nps ?: 0) / 1000} 千节点/秒 · ${best?.timeMs ?: 0} ms"
                }
                result = r.getOrElse { "试算失败：${it.message}" }
                running = false
            }
        }
    }
}

@Composable
private fun NnueCard(s: Settings, onManagePacks: () -> Unit) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    val packs by produceState(emptyList<com.yijie.xiangqi.data.download.InstalledPack>(), refresh) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { graph.packs.installed(PackType.NNUE) } }
    var status by remember { mutableStateOf<String?>(null) }
    var validating by remember { mutableStateOf<String?>(null) }
    val active = s.engine.nnuePath
    SectionCard("NNUE 评估网络") {
        NnueOption(
            title = "内置网络（推荐）",
            subtitle = "sha256 ${MasteryLogic.shortSha(PikafishManager.BUNDLED_NNUE_SHA256)} · ${MasteryLogic.formatBytes(PikafishManager.BUNDLED_NNUE_SIZE)}",
            selected = active == null,
            busy = false,
        ) {
            scope.launch { graph.settings.update { it.copy(engine = it.engine.copy(nnuePath = null)) }; status = "已切回内置网络" }
        }
        packs.forEach { p ->
            NnueOption(
                title = p.name,
                subtitle = "${p.info} · ${MasteryLogic.formatBytes(p.sizeBytes)} · ${MasteryLogic.shortSha(p.sha256)}",
                selected = active == p.path,
                busy = validating == p.id,
            ) {
                if (validating != null) return@NnueOption
                validating = p.id
                status = "正在试加载 ${p.name}…"
                scope.launch {
                    val r = graph.engine.validateNnue(File(p.path))
                    validating = null
                    r.fold(
                        { id -> graph.settings.update { it.copy(engine = it.engine.copy(nnuePath = p.path)) }; status = "已启用 ${p.name}（${id.name}）" },
                        { err -> status = "无法启用：${err.message ?: "与引擎不兼容"}" },
                    )
                }
            }
        }
        if (active != null && packs.none { it.path == active }) {
            Caption("当前配置的网络文件已不存在，引擎将回退到内置网络。", color = MaterialTheme.colorScheme.error)
        }
        status?.let { Caption(it, color = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(8.dp))
        Caption("更换网络前会用引擎试加载验证；官方 master-net 与内置引擎版本 (${PikafishManager.ENGINE_VERSION}) 不兼容，请使用匹配版本的网络。")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InkButton("导入 / 下载网络", Modifier.weight(1f), primary = false, onClick = onManagePacks)
            InkButton("刷新列表", primary = false) { refresh++ }
        }
    }
}

@Composable
private fun NnueOption(title: String, subtitle: String, selected: Boolean, busy: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) scheme.primary.copy(alpha = 0.1f) else Color.Transparent)
            .border(1.dp, if (selected) scheme.primary.copy(alpha = 0.6f) else scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(18.dp).height(18.dp).clip(RoundedCornerShape(9.dp))
                .border(2.dp, if (selected) scheme.primary else scheme.outline, RoundedCornerShape(9.dp))
                .padding(4.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (selected) scheme.primary else Color.Transparent),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
            Caption(if (busy) "试加载中…" else subtitle)
        }
    }
}

// ============================================================ 云库 & 教练

@Composable
private fun CloudCard(s: Settings) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    SectionCard("象棋云库") {
        SwitchRow("启用云库", "chessdb.cn 海量对局库：优先给出云库着法，离线或超时自动回退本地引擎", s.cloudEnabled) { on ->
            scope.launch { graph.settings.update { it.copy(cloudEnabled = on) } }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("连通性测试", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                val r = result
                Caption(r?.second ?: "查询开局局面的云库候选着并测量延迟", color = when (r?.first) { true -> Color(0xFF3C8D5A); false -> MaterialTheme.colorScheme.error; null -> MaterialTheme.colorScheme.onSurfaceVariant })
            }
            InkButton(if (testing) "测试中…" else "测试", primary = false, enabled = !testing) {
                testing = true
                scope.launch {
                    graph.cloud.clearCache()
                    val t0 = System.nanoTime()
                    val r = runCatching { graph.cloud.queryAll(Position.START_FEN) }
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    result = r.fold(
                        { q ->
                            when (q) {
                                is CloudResult.Ok -> true to "可用 · ${ms} ms · 候选 ${q.value.moves.size} 着${q.value.best?.let { " · 首选 ${it.chinese}" } ?: ""}"
                                is CloudResult.Unavailable -> false to "不可用：${q.reason}（${ms} ms）"
                            }
                        },
                        { false to "不可用：${it.message}" },
                    )
                    testing = false
                }
            }
        }
        if (!s.cloudEnabled) Caption("云库已关闭：所有着法建议均由本地 Pikafish 计算。")
    }
}

@Composable
private fun ByokCard(s: Settings) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val b = s.byok
    var baseUrl by rememberSaveable(b.baseUrl) { mutableStateOf(b.baseUrl) }
    var model by rememberSaveable(b.model) { mutableStateOf(b.model) }
    var key by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<Triple<CoachSource, String, String?>?>(null) }
    val dirty = baseUrl.trim() != b.baseUrl || model.trim() != b.model || key.isNotBlank()

    suspend fun persist() {
        val newKey = key.trim()
        graph.settings.update { it.copy(byok = ByokConfig(baseUrl.trim(), model.trim(), if (newKey.isNotEmpty()) newKey else it.byok.apiKey)) }
        key = ""
    }

    SectionCard("BYOK 教练") {
        Caption("自带 OpenAI 兼容接口，为复盘与错题生成自然语言讲解。未配置或调用失败时自动使用本地母题讲解。API Key 经 Android Keystore 加密存储。")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = baseUrl, onValueChange = { baseUrl = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Base URL") }, placeholder = { Text("https://api.openai.com/v1") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            isError = baseUrl.isNotBlank() && !MasteryLogic.isHttpUrl(baseUrl),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = model, onValueChange = { model = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("模型") }, placeholder = { Text("gpt-4o-mini") })
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = key, onValueChange = { key = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("API Key") },
            placeholder = { Text(if (b.apiKey.isNotEmpty()) "已保存 ${MasteryLogic.maskKey(b.apiKey)}（留空则不变）" else "sk-…") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(if (b.isConfigured) "已配置" else "未配置", color = if (b.isConfigured) Color(0xFF3C8D5A) else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            saved?.let { Caption(it, color = MaterialTheme.colorScheme.primary) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InkButton("保存", enabled = dirty && (baseUrl.isBlank() || MasteryLogic.isHttpUrl(baseUrl))) {
                scope.launch { persist(); saved = "已保存" }
            }
            InkButton("清除 Key", primary = false, enabled = b.apiKey.isNotEmpty()) {
                scope.launch { graph.settings.clearByokKey(); saved = "已清除 API Key" }
            }
            InkButton(if (testing) "测试中…" else "测试讲解", Modifier.weight(1f), primary = false, enabled = !testing) {
                testing = true
                test = null
                scope.launch {
                    if (dirty) persist()
                    val pos = Fen.parse(Position.START_FEN, strict = false)
                    val reply = runCatching { graph.coach.explain(CoachRequest(fen = Position.START_FEN, move = Move.parse("h2e2").takeIf(pos::isLegal))) }
                    test = reply.fold({ Triple(it.source, it.text, it.error) }, { Triple(CoachSource.LOCAL, "", it.message) })
                    testing = false
                }
            }
        }
        test?.let { (src, text, err) ->
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(if (src == CoachSource.REMOTE) "REMOTE · 远程模型" else "LOCAL · 本地讲解", color = if (src == CoachSource.REMOTE) Color(0xFF3C8D5A) else MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Caption("样例：开局 炮二平五")
                }
                if (err != null) Caption("远程调用失败：$err", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                if (text.isNotBlank()) Text(text.take(400), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

// ============================================================ 外观 & 声效

@Composable
private fun ThemeCard(s: Settings) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val current = s.theme.toAppTheme()
    SectionCard("材质主题") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTheme.entries.forEach { t ->
                ThemePreview(t, current == t, s.traditionalGlyphs, Modifier.weight(1f)) {
                    scope.launch { graph.settings.update { it.copy(theme = t.toBoardTheme()) } }
                }
            }
        }
    }
}

/** 主题卡：以该主题实时渲染开局局面 + 中炮箭头。 */
@Composable
private fun ThemePreview(theme: AppTheme, selected: Boolean, traditional: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val outer = MaterialTheme.colorScheme
    val pos = remember { Fen.parse(Position.START_FEN, strict = false) }
    val arrow = remember { BoardArrow(Move.parse("h2e2"), ArrowKind.PRIMARY) }
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) outer.primary else outer.outlineVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        YiJieTheme(theme) {
            CompositionLocalProvider(LocalBoardDisplay provides BoardDisplayOptions(glyphStyle = if (traditional) PieceGlyphStyle.TRADITIONAL else PieceGlyphStyle.SIMPLIFIED, showCoordinates = false, animateMoves = false)) {
                Box(Modifier.clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(LocalAppTheme.current.backdrop))) {
                    XiangqiBoard(position = pos, modifier = Modifier.fillMaxWidth(), arrows = listOf(arrow), selectableSide = null, interactive = false)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(theme.label, style = MaterialTheme.typography.labelLarge, color = if (selected) outer.primary else outer.onSurface, maxLines = 1, softWrap = false, fontSize = 12.sp, letterSpacing = 0.sp)
        Text(theme.blurb, style = MaterialTheme.typography.labelSmall, color = outer.onSurfaceVariant, maxLines = 1, fontSize = 9.sp)
    }
}

@Composable
private fun BoardDisplayCard(s: Settings) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    fun upd(t: (Settings) -> Settings) { scope.launch { graph.settings.update(t) } }
    SectionCard("棋子与棋盘") {
        Text("棋子字形", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        ChoiceChips(listOf(true, false), s.traditionalGlyphs, { if (it) "繁体 帥俥傌炮" else "简体 帅车马炮" }) { v -> upd { it.copy(traditionalGlyphs = v) } }
        Spacer(Modifier.height(4.dp))
        SwitchRow("显示棋盘坐标", "红方一~九在下，黑方 1~9 在上，翻转自动换位", s.showCoordinates) { v -> upd { it.copy(showCoordinates = v) } }
        SwitchRow("走子动画", "约 150ms 弧线抬子与落影", s.animateMoves) { v -> upd { it.copy(animateMoves = v) } }
        SwitchRow("音量键翻步", "打谱/复盘时用音量键前进后退", s.volumeKeyStepping) { v -> upd { it.copy(volumeKeyStepping = v) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundCard(s: Settings) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val feedback = LocalGameFeedback.current
    fun upd(t: (Settings) -> Settings) { scope.launch { graph.settings.update(t) } }
    SectionCard("声音与触感") {
        SwitchRow("音效", "落子、吃子、将军、绝杀均为程序化合成音色", s.soundOn) { v -> upd { it.copy(soundOn = v) } }
        StepSlider("音量", (s.soundVolume * 20).toInt().coerceIn(0, 20), 21, { "${it * 5}%" }, { i -> upd { it.copy(soundVolume = i / 20f) } }, enabled = s.soundOn)
        SwitchRow("触感反馈", "落子轻 · 吃子中 · 将军/绝杀强", s.haptics) { v -> upd { it.copy(haptics = v) } }
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("试听 落子", false) { feedback.event(MoveEvent.MOVE) }
            Pill("吃子", false) { feedback.event(MoveEvent.CAPTURE) }
            Pill("将军", false) { feedback.event(MoveEvent.CHECK) }
            Pill("妙手/飞刀", false) { feedback.strike() }
            Pill("绝杀", false) { feedback.event(MoveEvent.MATE) }
            Pill("错误", false) { feedback.error() }
            Pill("成功", false) { feedback.success() }
        }
    }
}

// ============================================================ 训练

@Composable
private fun TrainingCard(s: Settings) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val replayOnboarding = LocalReplayOnboarding.current
    fun upd(t: (Settings) -> Settings) { scope.launch { graph.settings.update(t) } }
    SectionCard("私教口吻与体验") {
        Text("私教点评风格", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Caption("离线大白话私教与 BYOK 远程大模型统一遵循此风格")
        Spacer(Modifier.height(6.dp))
        ChoiceChips(CoachTone.entries, s.coachTone, { it.label }) { tone -> upd { it.copy(coachTone = tone) } }
        Spacer(Modifier.height(4.dp))
        Caption(s.coachTone.blurb)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("30 秒破冰体验", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Caption("随时重温首启「选印章 → 破飞刀」引导，不会覆盖当前档案")
            }
            InkButton("重温体验", primary = false) { replayOnboarding() }
        }
    }
    SectionCard("训练偏好") {
        Text("训练段位", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Caption("决定开局套餐、遭遇率权重与新题难度")
        Spacer(Modifier.height(6.dp))
        ChoiceChips(Rank.entries, s.trainingRank, { it.label }) { r -> upd { it.copy(trainingRank = r) } }
        Spacer(Modifier.height(8.dp))
        StepSlider(
            "每日目标",
            MasteryLogic.nearestIndexInt(MasteryLogic.GOAL_STEPS, s.dailyGoal),
            MasteryLogic.GOAL_STEPS.size,
            { "${MasteryLogic.GOAL_STEPS[it]} 题" },
            { i -> upd { it.copy(dailyGoal = MasteryLogic.GOAL_STEPS[i]) } },
            subtitle = "热力日历以此为满格",
        )
        StepSlider(
            "每日新卡上限",
            MasteryLogic.nearestIndexInt(MasteryLogic.NEW_CARD_STEPS, s.dailyNewCardLimit),
            MasteryLogic.NEW_CARD_STEPS.size,
            { "${MasteryLogic.NEW_CARD_STEPS[it]} 张" },
            { i -> upd { it.copy(dailyNewCardLimit = MasteryLogic.NEW_CARD_STEPS[i]) } },
            subtitle = "FSRS 每日新卡限流，防收全章后隔天到期爆仓（默认 15 张）",
        )
        SwitchRow("镜像随机", "复习时随机左右镜像局面，防止“背位置”", s.mirrorRandom) { v -> upd { it.copy(mirrorRandom = v) } }
        StepSlider(
            "飞刀快反限时",
            (s.reflexTimeLimitSec - MasteryLogic.REFLEX_MIN).coerceIn(0, MasteryLogic.REFLEX_MAX - MasteryLogic.REFLEX_MIN),
            MasteryLogic.REFLEX_MAX - MasteryLogic.REFLEX_MIN + 1,
            { "${it + MasteryLogic.REFLEX_MIN} 秒" },
            { i -> upd { it.copy(reflexTimeLimitSec = i + MasteryLogic.REFLEX_MIN) } },
        )
    }
    SectionCard("陪练默认") {
        Text("陪练段位", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        ChoiceChips(Rank.entries, s.sparringRank, { it.label }) { r -> upd { it.copy(sparringRank = r) } }
        Spacer(Modifier.height(10.dp))
        Text("陪练风格", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        ChoiceChips(Style.entries, s.sparringStyle, { it.label }) { st -> upd { it.copy(sparringStyle = st) } }
        Spacer(Modifier.height(10.dp))
        Text("实战棋钟", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        ChoiceChips(ClockPreset.entries, s.sparringClock, { it.label }) { cl -> upd { it.copy(sparringClock = cl) } }
        Spacer(Modifier.height(6.dp))
        SwitchRow("大漏防漏自查", "陪练走子亏 ≥2.5 分时暂停拦截提醒（段位考核局强制关闭）", s.sparringBlunderGuard) { v ->
            upd { it.copy(sparringBlunderGuard = v) }
        }
        if (s.proMode) {
            SwitchRow("竞技专注（隐藏实时胜率条）", "Pro 专属：陪练对局中关闭侧边胜率条与胜率百分比，模拟纯实战", s.sparringHideWdl) { v ->
                upd { it.copy(sparringHideWdl = v) }
            }
        }
    }
    BackupCard()
}

@Composable
private fun BackupCard() {
    val graph = LocalDataGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var pendingRestore by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = null
        scope.launch {
            val res = runCatching {
                val (json, summary) = graph.backup.exportJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("无法打开目标文件")
                }
                summary
            }
            status = res.fold(
                { sm ->
                    val progPart = buildList {
                        sm.puzzleRating?.let { add("等级分 $it") }
                        if (sm.endgameCleared > 0) add("${sm.endgameCleared} 残局")
                        if (sm.survivalRecords > 0) add("${sm.survivalRecords} 档连杀纪录")
                    }.joinToString(" · ")
                    true to "导出成功：${sm.cards} 卡 · ${sm.repertoire} 谱 · ${sm.mistakes} 错题 · ${sm.games} 局 · ${sm.watchedLessons} 讲已学" +
                        if (progPart.isNotEmpty()) " · $progPart" else ""
                },
                { err -> false to "导出失败：${err.message ?: err.javaClass.simpleName}" },
            )
            busy = false
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = null
        scope.launch {
            val read = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("无法读取该文件")
                }
            }
            busy = false
            read.fold(
                { raw -> pendingRestore = raw },
                { err -> status = false to "读取失败：${err.message ?: err.javaClass.simpleName}" },
            )
        }
    }

    SectionCard("学习档案备份") {
        Caption("一键导出或恢复 FSRS 记忆卡、武器库、错题本、对局记录、热力日历、战术等级分、残局星级、连杀各档纪录与已学课程进度（JSON 明文）。安全红线：绝不导出 BYOK API Key，换机重装零丢失。")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InkButton(if (busy) "处理中…" else "导出备份", Modifier.weight(1f), primary = true, enabled = !busy) {
                val stamp = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                exportLauncher.launch("yijie-backup-$stamp.json")
            }
            InkButton("从备份恢复", Modifier.weight(1f), primary = false, enabled = !busy) {
                restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        }
        status?.let { (ok, text) ->
            Spacer(Modifier.height(8.dp))
            Caption(text, color = if (ok) Color(0xFF3C8D5A) else MaterialTheme.colorScheme.error)
        }
    }

    val rawToRestore = pendingRestore
    if (rawToRestore != null) {
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("从备份恢复学习档案") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("将使用所选 JSON 备份覆盖本机的 FSRS 复习卡、错题本、开局库、对局记录、战术/残局/连杀进度与课程已学进度。本机已加密存储的 BYOK API Key 与本地视频文件夹授权将保留不变。确定继续吗？")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val data = rawToRestore
                    pendingRestore = null
                    busy = true
                    scope.launch {
                        val res = runCatching { graph.backup.restoreJson(data) }
                        status = res.fold(
                            { sm ->
                                val progPart = buildList {
                                    sm.puzzleRating?.let { add("等级分 $it") }
                                    if (sm.endgameCleared > 0) add("${sm.endgameCleared} 残局")
                                    if (sm.survivalRecords > 0) add("${sm.survivalRecords} 档连杀纪录")
                                }.joinToString(" · ")
                                true to "恢复完成：${sm.cards} 卡 · ${sm.repertoire} 谱 · ${sm.mistakes} 错题 · ${sm.games} 局 · ${sm.watchedLessons} 讲已学" +
                                    if (progPart.isNotEmpty()) " · $progPart" else ""
                            },
                            { err -> false to "恢复失败：${err.message ?: "备份文件格式无效"}" },
                        )
                        busy = false
                    }
                }) { Text("确定恢复") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("取消") } },
        )
    }
}

