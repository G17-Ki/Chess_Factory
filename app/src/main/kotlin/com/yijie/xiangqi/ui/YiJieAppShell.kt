package com.yijie.xiangqi.ui

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.Role
import com.yijie.xiangqi.ui.adaptive.AdaptiveLayoutSpec
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.adaptive.RailDensity
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yijie.xiangqi.data.importer.ClipboardCandidate
import com.yijie.xiangqi.data.importer.ClipboardDeduper
import com.yijie.xiangqi.data.importer.ClipboardSniffer
import com.yijie.xiangqi.data.importer.ShareLinkResult
import com.yijie.xiangqi.ocr.BoardOcrEngine
import com.yijie.xiangqi.ocr.BoardOcrResult
import com.yijie.xiangqi.ocr.GridBox
import com.yijie.xiangqi.ui.components.LocalToolBarCount
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.LocalMasteryBadge
import com.yijie.xiangqi.ui.nav.MasteryBadgeState
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.screens.courses.CoursesScreen
import com.yijie.xiangqi.ui.screens.editor.BoardCropOverlay
import com.yijie.xiangqi.ui.screens.editor.BoardEditorOverlay
import com.yijie.xiangqi.ui.screens.editor.BoardEditorSeed
import com.yijie.xiangqi.ui.screens.editor.EditorMode
import com.yijie.xiangqi.ui.screens.mastery.MasteryLogic
import com.yijie.xiangqi.ui.screens.mastery.MasteryScreen
import com.yijie.xiangqi.ui.screens.onboarding.OnboardingOverlay
import com.yijie.xiangqi.ui.screens.openings.OpeningsScreen
import com.yijie.xiangqi.ui.screens.spar.SparScreen
import com.yijie.xiangqi.ui.screens.study.ImportHubSheet
import com.yijie.xiangqi.ui.screens.study.StudyScreen
import com.yijie.xiangqi.ui.screens.traps.TrapLabScreen
import com.yijie.xiangqi.ui.theme.LocalAppTheme
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 任意子页面均可调用，用于随时重温「30 秒破冰体验」（不覆写现有档案）。 */
val LocalReplayOnboarding = staticCompositionLocalOf<() -> Unit> { {} }

/** 任意子页面均可调用，打开极简摆盘 / 3~6 步查野路子飞刀工作台（也是 Cycle 2C 截屏识盘交接入口）。 */
val LocalOpenBoardEditor = staticCompositionLocalOf<(BoardEditorSeed) -> Unit> { {} }

/** 任意子页面均可调用，打开统一「0 阻力导局 & 摆盘」入口弹层。 */
val LocalOpenImportHub = staticCompositionLocalOf<() -> Unit> { {} }

private val AppTab.icon: ImageVector
    get() = when (this) {
        AppTab.COURSES -> YiJieIcons.Courses
        AppTab.OPENINGS -> YiJieIcons.Openings
        AppTab.TRAPS -> YiJieIcons.Traps
        AppTab.STUDY -> YiJieIcons.Study
        AppTab.SPAR -> YiJieIcons.Spar
    }

private data class ManualCropRequest(
    val cachedImagePath: String,
    val initialBox: GridBox? = null,
)

/** App 外壳：材质渐变背景 + 五页底部导航 + 首次 30 秒破冰浮层 + 合规前台剪贴板嗅探条 + 摆盘/导局/端侧截屏识盘全屏入口。 */
@Composable
fun YiJieAppShell(
    focusTick: Int = 0,
    sharedImageRequest: Pair<Int, Uri>? = null,
    onSharedImageConsumed: (Int) -> Unit = {},
) {
    val nav = LocalAppNavigator.current
    val graph = LocalDataGraph.current
    val tabIndex = nav.tab.ordinal
    val theme = LocalAppTheme.current
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var onboardingChecked by remember { mutableStateOf(false) }
    var showColdStartOnboarding by remember { mutableStateOf(false) }
    var showReplayOnboarding by remember { mutableStateOf(false) }
    var editorSeed by remember { mutableStateOf<BoardEditorSeed?>(null) }
    var showImportHub by remember { mutableStateOf(false) }
    val masterySnapshot by remember(graph) { graph.mastery.observe() }.collectAsState(initial = null)
    val openMistakes by remember(graph) { graph.training.observeOpenMistakes() }.collectAsState(initial = emptyList())
    val masteryBadge = remember(masterySnapshot, openMistakes.size) {
        MasteryBadgeState(
            rankLabel = masterySnapshot?.let { MasteryLogic.sealLabel(it.currentRank) } ?: "业5",
            openMistakeCount = openMistakes.size,
        )
    }

    // Android 10+ 合规前台剪贴板嗅探状态
    val deduper = remember { ClipboardDeduper(maxEntries = 20) }
    var clipCandidate by remember { mutableStateOf<ClipboardCandidate?>(null) }
    var linkFetching by remember { mutableStateOf(false) }
    var shareFallback by remember { mutableStateOf<ShareLinkResult.NeedsFallback?>(null) }
    val activeToolBarCount = remember { mutableIntStateOf(0) }

    // Cycle 2C 端侧截屏识盘状态（零存储权限）
    var ocrBusy by remember { mutableStateOf(false) }
    var ocrNotDetected by remember { mutableStateOf<BoardOcrResult.BoardNotDetected?>(null) }
    var ocrDecodeError by remember { mutableStateOf<String?>(null) }
    var manualCropReq by remember { mutableStateOf<ManualCropRequest?>(null) }

    fun applyOcrResult(res: BoardOcrResult) {
        when (res) {
            is BoardOcrResult.Success -> {
                val dec = res.decoded
                val label = "${if (res.usedManualCrop) "框选识盘" else "识盘"} · ${res.totalMs}ms"
                ocrNotDetected = null
                ocrDecodeError = null
                manualCropReq = null
                editorSeed = BoardEditorSeed(
                    initialFen = dec.fen,
                    startMode = EditorMode.SETUP_POSITION,
                    uncertainSquares = dec.uncertainSquares,
                    sourceLabel = label,
                    ocrImagePath = res.cachedImagePath,
                    ocrGridBox = res.gridBox,
                    fromOcr = true,
                    autoFlipped = dec.autoFlipped,
                )
            }
            is BoardOcrResult.BoardNotDetected -> {
                ocrDecodeError = null
                manualCropReq = null
                ocrNotDetected = res
            }
            is BoardOcrResult.DecodeFailed -> {
                ocrNotDetected = null
                manualCropReq = null
                ocrDecodeError = res.reason
            }
        }
    }

    fun startOcrFromUri(uri: Uri) {
        if (ocrBusy) return
        showImportHub = false
        showColdStartOnboarding = false
        showReplayOnboarding = false
        ocrBusy = true
        scope.launch {
            try {
                val res = BoardOcrEngine.recognizeUri(context, uri)
                applyOcrResult(res)
            } finally {
                ocrBusy = false
            }
        }
    }

    fun startOcrWithManualBox(cachedImagePath: String, box: GridBox) {
        if (ocrBusy) return
        manualCropReq = null
        ocrBusy = true
        scope.launch {
            try {
                val res = BoardOcrEngine.recognizeCachedWithManualBox(context, cachedImagePath, box)
                applyOcrResult(res)
            } finally {
                ocrBusy = false
            }
        }
    }

    val ocrRepickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            ocrNotDetected = null
            ocrDecodeError = null
            manualCropReq = null
            startOcrFromUri(uri)
        }
    }

    // 入口 2：系统分享 ACTION_SEND (image/*) 冷启动 / 热启动直达端侧识盘
    LaunchedEffect(sharedImageRequest) {
        val req = sharedImageRequest ?: return@LaunchedEffect
        onSharedImageConsumed(req.first)
        startOcrFromUri(req.second)
    }

    LaunchedEffect(Unit) {
        val show = withContext(Dispatchers.IO) {
            val s = graph.settings.current()
            val shouldShow = graph.training.shouldShowOnboarding(s)
            // 老用户静默免打扰：若已有历史数据但尚未置位 onboarded，静默补置，永不弹窗打扰
            if (!shouldShow && !s.onboarded) {
                graph.settings.update { it.copy(onboarded = true) }
            }
            shouldShow
        }
        showColdStartOnboarding = show
        onboardingChecked = true
    }

    // 仅在窗口获得前台焦点且已完成冷启动破冰、无全屏浮层遮挡时嗅探剪贴板（零后台监听、零悬浮窗权限）
    LaunchedEffect(focusTick, onboardingChecked, showColdStartOnboarding, showReplayOnboarding, editorSeed) {
        if (focusTick <= 0 || !onboardingChecked || showColdStartOnboarding || showReplayOnboarding || editorSeed != null) {
            return@LaunchedEffect
        }
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val raw = runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()
        if (raw.isNullOrBlank()) {
            clipCandidate = null
            return@LaunchedEffect
        }
        val cand = withContext(Dispatchers.Default) { ClipboardSniffer.sniff(raw) }
        if (cand == null) {
            clipCandidate = null
            return@LaunchedEffect
        }
        if (deduper.shouldPrompt(cand.hash)) {
            clipCandidate = cand
        } else if (clipCandidate?.hash != cand.hash) {
            clipCandidate = null
        }
    }

    // 11 秒自动收起未操作的剪贴板提示条，避免长时间滞留干扰视线
    LaunchedEffect(clipCandidate?.hash, linkFetching) {
        val active = clipCandidate
        if (active != null && !linkFetching) {
            delay(11_000L)
            if (clipCandidate?.hash == active.hash && !linkFetching) {
                deduper.markHandled(active.hash)
                clipCandidate = null
            }
        }
    }

    fun handleCandidateAction(cand: ClipboardCandidate) {
        deduper.markHandled(cand.hash)
        clipCandidate = null
        val tree = cand.game
        when {
            tree != null && tree.mainline().isNotEmpty() -> {
                scope.launch {
                    val savedId = withContext(Dispatchers.IO) {
                        runCatching { graph.library.saveImportedGames(listOf(tree), source = "clipboard").firstOrNull() }.getOrNull()
                    }
                    if (savedId != null && savedId > 0L) {
                        nav.open(NavRequest.Study(userGameId = savedId, startPly = 0, autoAnalyze = true))
                    } else {
                        nav.open(
                            NavRequest.Study(
                                startFen = tree.startFen,
                                moves = tree.mainlineMoves().map { it.uci },
                                title = tree.title ?: "剪贴板棋谱",
                                startPly = 0,
                                autoAnalyze = true,
                                redName = tree.headers["Red"],
                                blackName = tree.headers["Black"],
                            ),
                        )
                    }
                }
            }
            cand.fen != null -> {
                val candFen = cand.fen
                if (candFen != null) {
                    editorSeed = BoardEditorSeed(
                        initialFen = candFen,
                        startMode = EditorMode.SETUP_POSITION,
                        sourceLabel = "剪贴板局面",
                    )
                }
            }
            cand.kind == ClipboardCandidate.Kind.SHARE_URL -> {
                linkFetching = true
                scope.launch {
                    try {
                        when (val res = graph.shareLinkFetcher.fetch(cand.payload)) {
                            is ShareLinkResult.ParsedGame -> {
                                val savedId = withContext(Dispatchers.IO) {
                                    runCatching { graph.library.saveImportedGames(listOf(res.tree), source = "share_link").firstOrNull() }.getOrNull()
                                }
                                if (savedId != null && savedId > 0L) {
                                    nav.open(NavRequest.Study(userGameId = savedId, startPly = 0, autoAnalyze = true))
                                } else {
                                    nav.open(
                                        NavRequest.Study(
                                            startFen = res.tree.startFen,
                                            moves = res.tree.mainlineMoves().map { it.uci },
                                            title = res.tree.title ?: "分享页棋谱",
                                            startPly = 0,
                                            autoAnalyze = true,
                                            redName = res.tree.headers["Red"],
                                            blackName = res.tree.headers["Black"],
                                        ),
                                    )
                                }
                            }
                            is ShareLinkResult.ParsedPosition -> {
                                editorSeed = BoardEditorSeed(
                                    initialFen = res.fen,
                                    startMode = EditorMode.SETUP_POSITION,
                                    sourceLabel = "来自分享页残局",
                                )
                            }
                            is ShareLinkResult.NeedsFallback -> shareFallback = res
                        }
                    } finally {
                        linkFetching = false
                    }
                }
            }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(theme.backdrop)),
    ) {
        val adaptive = remember(maxWidth, maxHeight) {
            AdaptiveLayoutSpec.from(maxWidth.value.roundToInt(), maxHeight.value.roundToInt())
        }
        val dockAtTop = activeToolBarCount.intValue > 0
        val showClipBar = (linkFetching || (clipCandidate != null && nav.tab != AppTab.SPAR)) &&
            !nav.masteryOverlay && editorSeed == null && !showColdStartOnboarding && !showReplayOnboarding && !showImportHub

        val saveableStateHolder = rememberSaveableStateHolder()
        val tabContent = remember {
            movableContentOf<Int, Modifier> { currentTabIndex, contentModifier ->
                saveableStateHolder.SaveableStateProvider("yijie_main_tabs") {
                    AnimatedContent(
                        targetState = AppTab.entries[currentTabIndex],
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                        label = "tab",
                        modifier = contentModifier,
                    ) { tab ->
                        val m = Modifier.fillMaxSize()
                        when (tab) {
                            AppTab.COURSES -> CoursesScreen(m)
                            AppTab.OPENINGS -> OpeningsScreen(m)
                            AppTab.TRAPS -> TrapLabScreen(m)
                            AppTab.STUDY -> StudyScreen(m)
                            AppTab.SPAR -> SparScreen(m)
                        }
                    }
                }
            }
        }

        CompositionLocalProvider(
            LocalContentColor provides scheme.onSurface,
            LocalAdaptiveLayout provides adaptive,
            LocalReplayOnboarding provides { showReplayOnboarding = true },
            LocalOpenBoardEditor provides { seed -> editorSeed = seed },
            LocalOpenImportHub provides { showImportHub = true },
            LocalToolBarCount provides activeToolBarCount,
            LocalMasteryBadge provides masteryBadge,
        ) {
            Box(Modifier.fillMaxSize()) {
                if (adaptive.useNavigationRail) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing),
                    ) {
                        AppNavigationRail(
                            adaptive = adaptive,
                            selectedIndex = tabIndex,
                            badge = masteryBadge,
                            onSelectTab = { nav.select(it) },
                            onOpenMastery = { nav.openMastery() },
                        )
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            tabContent(tabIndex, Modifier.fillMaxSize())

                            ClipboardFloatingBar(
                                visible = showClipBar,
                                dockAtTop = dockAtTop,
                                useNavigationRail = true,
                                linkFetching = linkFetching,
                                candidate = clipCandidate,
                                crimson = crimson,
                                onPrimaryAction = { handleCandidateAction(it) },
                                onDismiss = { cand ->
                                    deduper.markHandled(cand.hash)
                                    clipCandidate = null
                                },
                                modifier = Modifier.align(if (dockAtTop) Alignment.TopCenter else Alignment.BottomCenter),
                            )
                        }
                    }
                } else {
                    Scaffold(
                        containerColor = Color.Transparent,
                        // 透明容器推不出内容色（会回落成黑色），显式给出主题前景色，未指定颜色的文字才不会在深色主题下"隐身"
                        contentColor = scheme.onSurface,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        bottomBar = {
                            NavigationBar(containerColor = scheme.surfaceContainer.copy(alpha = 0.96f), tonalElevation = 0.dp) {
                                AppTab.entries.forEach { tab ->
                                    NavigationBarItem(
                                        selected = tab.ordinal == tabIndex,
                                        onClick = { nav.select(tab) },
                                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                                        label = {
                                            Text(
                                                tab.label,
                                                fontSize = 11.sp,
                                                fontWeight = if (tab.ordinal == tabIndex) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = scheme.onPrimaryContainer,
                                            selectedTextColor = scheme.primary,
                                            indicatorColor = scheme.primaryContainer,
                                            unselectedIconColor = scheme.onSurfaceVariant,
                                            unselectedTextColor = scheme.onSurfaceVariant,
                                        ),
                                    )
                                }
                            }
                        },
                    ) { inner ->
                        tabContent(tabIndex, Modifier.padding(inner))
                    }

                    ClipboardFloatingBar(
                        visible = showClipBar,
                        dockAtTop = dockAtTop,
                        useNavigationRail = false,
                        linkFetching = linkFetching,
                        candidate = clipCandidate,
                        crimson = crimson,
                        onPrimaryAction = { handleCandidateAction(it) },
                        onDismiss = { cand ->
                            deduper.markHandled(cand.hash)
                            clipCandidate = null
                        },
                        modifier = Modifier.align(if (dockAtTop) Alignment.TopCenter else Alignment.BottomCenter),
                    )
                }

                // 全局全屏「段位成长 · 我的」浮层（由各主 Tab 顶栏右上角常驻印章 / 侧轨顶部印章或 NavRequest.Mastery 呼出）
                AnimatedVisibility(
                    visible = nav.masteryOverlay,
                    enter = fadeIn(tween(200)),
                    exit = fadeOut(tween(150)),
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(theme.backdrop))
                            .windowInsetsPadding(WindowInsets.safeDrawing),
                    ) {
                        MasteryScreen(
                            modifier = Modifier.fillMaxSize(),
                            onBack = { nav.closeMastery() },
                        )
                    }
                }

            if (showImportHub) {
                ImportHubSheet(
                    onDismiss = { showImportHub = false },
                    onOpenBoardEditor = { seed -> editorSeed = seed },
                    onNeedShareFallback = { fb -> shareFallback = fb },
                    onRecognizeImage = { uri -> startOcrFromUri(uri) },
                )
            }

            val fallback = shareFallback
            if (fallback != null) {
                AlertDialog(
                    onDismissRequest = { shareFallback = null },
                    title = { Text("该分享页未公开完整棋谱") },
                    text = {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(fallback.reason, fontSize = 14.sp, color = scheme.onSurface)
                            Text(
                                "你可以选择在棋牌 App 内复制「东萍 UBB / 文本棋谱」粘贴导入，或者直接花 15 秒摆出关键局面让离线引擎算破招。",
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            shareFallback = null
                            editorSeed = BoardEditorSeed(startMode = EditorMode.WALK_OPENING, sourceLabel = "分享页兜底 · 摆盘查破招")
                        }) {
                            Text("15 秒摆关键局面", fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            shareFallback = null
                            showImportHub = true
                        }) {
                            Text("粘贴 UBB / 文本谱")
                        }
                    },
                )
            }

            val seed = editorSeed
            if (seed != null) {
                BoardEditorOverlay(
                    seed = seed,
                    onDismiss = { editorSeed = null },
                    onRequestReCrop = seed.ocrImagePath?.let { imgPath ->
                        { manualCropReq = ManualCropRequest(imgPath, seed.ocrGridBox) }
                    },
                )
            }

            val cropReq = manualCropReq
            if (cropReq != null) {
                BoardCropOverlay(
                    cachedImagePath = cropReq.cachedImagePath,
                    initialBox = cropReq.initialBox,
                    onConfirm = { box -> startOcrWithManualBox(cropReq.cachedImagePath, box) },
                    onRepickImage = {
                        ocrRepickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onCancel = { manualCropReq = null },
                )
            }

            val notFound = ocrNotDetected
            if (notFound != null) {
                AlertDialog(
                    onDismissRequest = { ocrNotDetected = null },
                    title = { Text("未自动识别到象棋棋盘") },
                    text = {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(notFound.reason, fontSize = 14.sp, color = scheme.onSurface)
                            Text(
                                "若截图中确实包含棋盘，点「手动框选棋盘」拖动四角对齐外框即可 2 秒完成识盘。",
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            ocrNotDetected = null
                            manualCropReq = ManualCropRequest(notFound.cachedImagePath, initialBox = null)
                        }) {
                            Text("手动框选棋盘", fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                ocrNotDetected = null
                                ocrRepickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }) {
                                Text("重选图片")
                            }
                            TextButton(onClick = {
                                ocrNotDetected = null
                                editorSeed = BoardEditorSeed(startMode = EditorMode.SETUP_POSITION, sourceLabel = "手工摆盘")
                            }) {
                                Text("手工摆盘")
                            }
                        }
                    },
                )
            }

            val errMsg = ocrDecodeError
            if (errMsg != null) {
                AlertDialog(
                    onDismissRequest = { ocrDecodeError = null },
                    title = { Text("图片读取失败") },
                    text = { Text(errMsg, fontSize = 14.sp, color = scheme.onSurface) },
                    confirmButton = {
                        TextButton(onClick = {
                            ocrDecodeError = null
                            ocrRepickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) {
                            Text("重选图片", fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            ocrDecodeError = null
                            editorSeed = BoardEditorSeed(startMode = EditorMode.SETUP_POSITION, sourceLabel = "手工摆盘")
                        }) {
                            Text("手工摆盘")
                        }
                    },
                )
            }

            if (ocrBusy) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.36f)),
                    contentAlignment = Alignment.Center,
                ) {
                    val pillShape = RoundedCornerShape(16.dp)
                    Row(
                        Modifier
                            .shadow(10.dp, pillShape)
                            .clip(pillShape)
                            .background(scheme.surfaceContainerHigh)
                            .border(1.dp, crimson.copy(alpha = 0.45f), pillShape)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.4.dp, color = crimson)
                        Text("端侧离线识盘中…", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                    }
                }
            }

            if (showColdStartOnboarding || showReplayOnboarding) {
                OnboardingOverlay(
                    isReplay = showReplayOnboarding && !showColdStartOnboarding,
                    onDismiss = {
                        showColdStartOnboarding = false
                        showReplayOnboarding = false
                    },
                )
            }
            }
        }
    }
}

/**
 * 宽屏/横屏左侧导航轨（`SPEC-CYCLE5-ADAPTIVE §3`）：
 * - 超紧凑轨（`h < 500dp`，宽 `60dp`）：36dp 朱砂段位印章 + 4dp 分隔 + 5×48dp 入口 + 上下 4dp 留白 = 288dp，360dp 屏零溢出；
 * - 标准轨（`h >= 500dp`，宽 `72–76dp`）：48dp 段位印章+「我的」 + 5×56dp 入口。
 * 外层统一挂 `verticalScroll` 兜底极端 `<320dp` 分屏。
 */
@Composable
private fun AppNavigationRail(
    adaptive: AdaptiveLayoutSpec,
    selectedIndex: Int,
    badge: MasteryBadgeState,
    onSelectTab: (AppTab) -> Unit,
    onOpenMastery: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val ultraCompact = adaptive.railDensity == RailDensity.ULTRA_COMPACT
    val railWidth = adaptive.railWidthDp.dp

    Row(Modifier.fillMaxHeight()) {
        Column(
            Modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(scheme.surfaceContainer.copy(alpha = 0.96f))
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (ultraCompact) 4.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶部常驻「段位·我的」朱砂方印（含未清错题红点）
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (ultraCompact) 36.dp else 50.dp)
                    .clickable(role = Role.Button, onClick = onOpenMastery),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box {
                        Box(
                            Modifier
                                .size(if (ultraCompact) 26.dp else 30.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(ink)
                                .border(0.8.dp, Color(0xFFF3D9B0).copy(alpha = 0.78f), RoundedCornerShape(7.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                badge.rankLabel,
                                color = Color(0xFFFFF3E0),
                                fontFamily = BrandKaiFamily,
                                fontSize = if (ultraCompact) 10.sp else 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        if (badge.openMistakeCount > 0) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFE53935))
                                    .border(1.dp, scheme.surfaceContainer, CircleShape),
                            )
                        }
                    }
                    if (!ultraCompact) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "我的",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier
                    .padding(vertical = if (ultraCompact) 2.dp else 6.dp)
                    .width(if (ultraCompact) 28.dp else 36.dp),
                thickness = 1.dp,
                color = scheme.outlineVariant.copy(alpha = 0.55f),
            )

            AppTab.entries.forEach { tab ->
                val selected = tab.ordinal == selectedIndex
                val itemHeight = if (ultraCompact) 48.dp else 56.dp
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .clickable(role = Role.Tab) { onSelectTab(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier
                            .width(if (ultraCompact) 42.dp else 48.dp)
                            .height(if (ultraCompact) 26.dp else 30.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) scheme.primaryContainer else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            tab.icon,
                            contentDescription = tab.label,
                            tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            modifier = Modifier.size(if (ultraCompact) 20.dp else 22.dp),
                        )
                    }
                    Spacer(Modifier.height(if (ultraCompact) 1.dp else 2.dp))
                    Text(
                        tab.label,
                        fontSize = if (ultraCompact) 10.sp else 11.sp,
                        lineHeight = if (ultraCompact) 12.sp else 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(scheme.outlineVariant.copy(alpha = 0.45f)),
        )
    }
}

/** 克制单行剪贴板悬浮条：Rail 态移入内容区居中且限宽 `560.dp`（底停 `12.dp`）；底栏态避让 `NavigationBar`（`86.dp`）。 */
@Composable
private fun ClipboardFloatingBar(
    visible: Boolean,
    dockAtTop: Boolean,
    useNavigationRail: Boolean,
    linkFetching: Boolean,
    candidate: ClipboardCandidate?,
    crimson: Color,
    onPrimaryAction: (ClipboardCandidate) -> Unit,
    onDismiss: (ClipboardCandidate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dockModifier = when {
        useNavigationRail && dockAtTop -> modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)
        useNavigationRail -> modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
        dockAtTop -> modifier.statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp)
        else -> modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 86.dp)
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { if (dockAtTop) -it / 2 else it / 2 } + fadeIn(tween(180)),
        exit = slideOutVertically { if (dockAtTop) -it / 2 else it / 2 } + fadeOut(tween(140)),
        modifier = dockModifier,
    ) {
        val shape = RoundedCornerShape(16.dp)
        val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
        Row(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .shadow(8.dp, shape)
                .clip(shape)
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.97f))
                .border(1.dp, crimson.copy(alpha = 0.45f), shape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (linkFetching) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = crimson)
                Text(
                    "正在尝试读取公开分享页棋谱…",
                    fontSize = 13.sp,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else if (candidate != null) {
                Text(
                    candidate.summary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { onPrimaryAction(candidate) },
                    colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(candidate.primaryActionLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
                Text(
                    "忽略",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onDismiss(candidate) }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                )
            }
        }
    }
}
