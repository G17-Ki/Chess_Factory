package com.yijie.xiangqi.ui.screens.study

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.launch
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.LocalOpenBoardEditor
import com.yijie.xiangqi.ui.LocalOpenImportHub
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.AutoplayEffect
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.EvalMath
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.PlaybackControls
import com.yijie.xiangqi.ui.board.PlaybackSpeed
import com.yijie.xiangqi.ui.board.VolumeKeyStepper
import com.yijie.xiangqi.ui.board.WdlBar
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.HighlightSealOverlay
import com.yijie.xiangqi.ui.components.ProModePill
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.SealEvent
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.ConsumeNavRequests
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.screens.courses.CourseProgressLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** 课程分叉口棋盘箭头归属（互斥，绝不同屏叠绘课程箭头与引擎多 PV）。 */
internal enum class CourseArrowMode { COURSE, ENGINE }

/**
 * 课程研习与高速打谱台：
 * 视频课程（黄丹青《布局一点通》：本地视频 + 讲义 + 逐着变化上棋盘）/ 我的棋谱 / 全能导入（名局库作为进阶入口）→ 极速流式打谱（横滑、音量键、时间轴、0.5×–4× 自动播放）→
 * 一键全盘复盘（胜率曲线、胜负手、准确率与段位表现、逐步徽章、多 PV 箭头、棋理解说、AI 教练）与猜招打谱。
 */
@Composable
fun StudyScreen(modifier: Modifier = Modifier) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val feedback = LocalGameFeedback.current
    val clipboard = LocalClipboardManager.current
    val openImportHub = LocalOpenImportHub.current
    val openBoardEditor = LocalOpenBoardEditor.current
    val vm: StudyViewModel = viewModel { StudyViewModel(graph) }
    val settings by graph.settings.settings.collectAsState(initial = Settings())

    var showVideo by rememberSaveable { mutableStateOf(true) }
    var showMasters by rememberSaveable { mutableStateOf(false) }
    var showLibrary by rememberSaveable { mutableStateOf(false) }
    ConsumeNavRequests(AppTab.STUDY) { req ->
        if (req is NavRequest.Study) {
            showLibrary = false
            showMasters = false
            vm.handle(req)
        }
    }
    LaunchedEffect(Unit) { vm.ensureInitialGame() }
    val context = LocalContext.current
    LaunchedEffect(settings.courseFolderUri) { vm.scanVideos(context, settings.courseFolderUri) }
    val pickFolder = rememberCourseFolderPicker { vm.setCourseFolder(it) }
    val lesson = vm.lesson
    val controller = vm.controllerFor(vm.videoFor(lesson))
    if (controller != null && lesson != null) controller.onCompleted = { vm.setWatched(lesson.id, true) }
    LaunchedEffect(vm.seekRequest, controller) {
        val r = vm.seekRequest ?: return@LaunchedEffect
        val c = controller ?: return@LaunchedEffect
        showVideo = true
        c.seekTo(r.ms)
        c.play()
        vm.clearSeek(r.token)
    }
    DisposableEffect(vm) {
        vm.onShown()
        onDispose { vm.onHidden() }
    }

    var orientation by rememberSaveable { mutableStateOf(Side.RED) }
    var playing by remember { mutableStateOf(false) }
    var speed by rememberSaveable { mutableStateOf(PlaybackSpeed.NORMAL) }
    var arrowsOn by rememberSaveable { mutableStateOf(true) }
    var expandPv by rememberSaveable { mutableStateOf(false) }
    var courseArrowMode by rememberSaveable { mutableStateOf(CourseArrowMode.COURSE) }
    var showBranchTree by rememberSaveable { mutableStateOf(false) }
    var libraryTab by rememberSaveable { mutableStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var pickGuess by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val boardState = rememberBoardState()
    val contentScroll = rememberScrollState()
    val scope = rememberCoroutineScope()

    fun jumpToPly(targetPly: Int, scrollTop: Boolean = false) {
        playing = false
        vm.goTo(targetPly)
        if (scrollTop) scope.launch { contentScroll.animateScrollTo(0) }
    }

    LaunchedEffect(vm.message) {
        vm.message?.let { snackbar.showSnackbar(it); vm.message = null }
    }
    LaunchedEffect(vm.game?.key) { playing = false }
    LaunchedEffect(lesson?.id, vm.guessOn) { contentScroll.scrollTo(0) }

    val record = vm.record
    val ply = vm.ply
    val pos: Position = record.positionAt(ply)
    val fen = remember(pos) { Fen.format(pos) }
    val guessOn = vm.guessOn

    fun step(delta: Int) {
        val target = (ply + delta).coerceIn(0, record.size)
        if (target == ply + 1) record.moves.getOrNull(ply)?.let { feedback.move(record.positionAt(ply), it) }
        vm.goTo(target)
    }

    VolumeKeyStepper(enabled = !guessOn) { d -> playing = false; step(d) }
    AutoplayEffect(playing && !guessOn, speed, ply, record.size, onAdvance = { step(1) }, onFinished = { playing = false })

    // 猜招：非猜招方自动应着
    LaunchedEffect(guessOn, ply, vm.guessPhase) {
        if (guessOn && vm.guessPhase == GuessPhase.Waiting && ply < record.size && !vm.isGuessTurn()) {
            delay(650)
            record.moves.getOrNull(ply)?.let { feedback.move(record.positionAt(ply), it) }
            vm.autoStep()
        }
    }
    LaunchedEffect(vm.guessPhase) {
        (vm.guessPhase as? GuessPhase.Result)?.outcome?.let { o ->
            if (o.matchedMaster) feedback.success() else if (!o.revealed && (o.diffVsMaster ?: 0) > 100) feedback.error()
        }
    }

    // 实时多 PV（复盘运行中改用缓存结果，避免与复盘争用引擎）
    var liveLines by remember { mutableStateOf<List<PvInfo>>(emptyList()) }
    val liveAllowed = arrowsOn && !guessOn && !vm.analysisRunning && !playing
    LaunchedEffect(fen, liveAllowed) {
        liveLines = emptyList()
        if (!liveAllowed || pos.legalMoves().isEmpty()) return@LaunchedEffect
        delay(350)
        try {
            graph.engine.analyze(fen, multiPv = 3, limit = SearchLimit(depth = settings.engine.depth.coerceIn(10, 24)))
                .collect { liveLines = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            liveLines = emptyList()
        }
    }

    val proMode = LocalAppPreferences.current.proMode
    val report = vm.report
    val onCourseMainline = lesson != null && !vm.branched && !guessOn
    val branchTree = remember(vm.lessonVars) { CourseBranchTree(vm.lessonVars) }
    val treeNodes = remember(branchTree) { branchTree.treeNodes() }
    val currentTreeNode = remember(treeNodes, vm.currentVar?.id) { treeNodes.firstOrNull { it.variation.id == vm.currentVar?.id } }
    val branchCounts = remember(branchTree, vm.currentVar, onCourseMainline) {
        if (onCourseMainline) branchTree.branchCountByPly(vm.currentVar) else emptyMap()
    }
    val branchSnapshot = remember(branchTree, vm.currentVar, ply, onCourseMainline) {
        if (onCourseMainline) branchTree.snapshot(vm.currentVar, ply) else null
    }
    val atCourseForkMouth = onCourseMainline && report == null && (branchSnapshot?.nextBranches?.size ?: 0) >= 2
    val showEngineInCourse = proMode || expandPv

    // 箭头 / 徽章（严格四级优先级，绝不同屏叠绘课程箭头与引擎多 PV）
    val guessResult = (vm.guessPhase as? GuessPhase.Result)?.outcome
    val arrows: List<BoardArrow> = when {
        guessOn -> guessResult?.let { o ->
            buildList {
                add(BoardArrow(o.master, ArrowKind.PRIMARY))
                o.engineBest?.takeIf { it != o.master }?.let { add(BoardArrow(it, ArrowKind.SECONDARY)) }
                if (!o.revealed && o.user != o.master && o.user != o.engineBest) add(BoardArrow(o.user, ArrowKind.THREAT))
            }
        }.orEmpty()
        !arrowsOn -> emptyList()
        onCourseMainline && report == null -> when {
            atCourseForkMouth && (courseArrowMode == CourseArrowMode.COURSE || !showEngineInCourse) ->
                branchTree.courseArrows(branchSnapshot!!)
            showEngineInCourse ->
                pvArrows(pos, liveLines.ifEmpty { vm.cachedLines(pos) })
            else -> emptyList()
        }
        else -> pvArrows(pos, liveLines.ifEmpty { vm.cachedLines(pos) })
    }
    val badgeByPly = if (guessOn) emptyMap() else report?.plies?.associate { it.ply to it.badge }.orEmpty()
    val lastMove = record.lastMoveAt(ply)
    val badges = listOfNotNull(lastMove?.let { m -> badgeByPly[ply]?.let { BoardBadge(m.to, it) } })
    val evalNow = vm.evalCurve().getOrNull(ply)
    val liveWdl = liveLines.minByOrNull { it.multipv }?.let { EvalMath.humanRedWdl(it, pos.sideToMove) }
    var sealEvent by remember { mutableStateOf<SealEvent?>(null) }
    var sealCounter by remember { mutableIntStateOf(0) }
    var lastSealedKey by remember { mutableStateOf<String?>(null) }

    // 步入妙手 !! / 飞刀 ⚡ 瞬间落朱砂印章 + 金鸣音效（克制仪式感）
    LaunchedEffect(vm.game?.key, ply, badgeByPly[ply], guessOn) {
        if (guessOn) return@LaunchedEffect
        val badge = badgeByPly[ply]
        if (badge == MoveBadge.BRILLIANT || badge == MoveBadge.STRIKE) {
            val k = "${vm.game?.key}:$ply:${badge.name}"
            if (lastSealedKey != k) {
                lastSealedKey = k
                sealCounter++
                sealEvent = SealEvent(
                    stamp = sealCounter,
                    title = if (badge == MoveBadge.BRILLIANT) "妙手 !!" else "飞刀 ⚡",
                    subtitle = record.notation.getOrNull(ply - 1),
                )
                feedback.strike()
            }
        }
    }

    val videoOpen = lesson != null && controller != null && showVideo && !guessOn
    val adaptive = LocalAdaptiveLayout.current
    val compactLandscapeVideo = adaptive.useTwoPaneBoard && !adaptive.useThreeZoneCourse && videoOpen
    val deferCourseBarToBody = adaptive.useTwoPaneBoard && adaptive.isShortHeight && !videoOpen
    var compactVideoTabOn by rememberSaveable(lesson?.id) { mutableStateOf(true) }
    val compactVideoOnlyMode = compactLandscapeVideo && compactVideoTabOn && controller != null

    val renderCourseBar: @Composable () -> Unit = {
        CourseBar(
            vm = vm,
            branchTree = branchTree,
            controller = controller,
            showVideo = showVideo,
            onToggleVideo = { if (showVideo) controller?.pause(); showVideo = !showVideo },
            folderChosen = settings.courseFolderUri != null,
            watched = lesson != null && lesson.id in settings.watchedLessons,
            onPickFolder = pickFolder,
            onOpenBranchTree = { showBranchTree = true },
            videoMaxHeight = adaptive.inlineVideoMaxHeightDp().dp,
            embedVideo = !compactLandscapeVideo,
            compactVideoTabOn = if (compactLandscapeVideo) compactVideoTabOn else null,
            onToggleCompactVideoTab = if (compactLandscapeVideo) {
                {
                    if (compactVideoTabOn) controller?.pause()
                    compactVideoTabOn = !compactVideoTabOn
                }
            } else {
                null
            },
        )
    }

    Box(modifier) {
        AdaptiveBoardScaffold(
            hasSidebar = true,
            scrollState = contentScroll,
            scrollableTwoPaneBody = !compactVideoOnlyMode,
            header = {
                if (videoOpen) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .clickable { libraryTab = 0; showLibrary = true }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(3.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(LocalBoardPalette.current.redInk))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            vm.game?.title ?: "课程研习",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(6.dp))
                        when {
                            vm.loading != null -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            guessOn -> StatusPill("猜招 ${vm.tally.matchRate}%")
                            vm.analysisRunning -> StatusPill("复盘 ${vm.analysisDone}/${vm.analysisTotal}")
                            else -> StatusPill("${record.size} 步", color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                } else {
                    val headerTitle = when {
                        guessOn && lesson != null -> CourseProgressLogic.formatGuessTitle(lesson)
                        else -> vm.game?.title?.let { if (it.length > 16) it.take(16) + "…" else it } ?: "高速打谱"
                    }
                    ScreenHeader(
                        title = headerTitle,
                        subtitle = CourseProgressLogic.formatStudySubtitle(
                            guessOn = guessOn,
                            loading = vm.loading,
                            lesson = lesson,
                            gameSubtitle = vm.game?.subtitle,
                        ),
                        modifier = Modifier.clickable { libraryTab = 0; showLibrary = true },
                    ) {
                        StatusPill(
                            "导局",
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { openImportHub() },
                        )
                        Spacer(Modifier.width(4.dp))
                        ProModePill(
                            proMode = proMode,
                            onToggle = { scope.launch { graph.settings.update { it.copy(proMode = !it.proMode) } } },
                        )
                        Spacer(Modifier.width(4.dp))
                        when {
                            vm.loading != null -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            guessOn -> StatusPill("猜招 ${vm.tally.matchRate}%")
                            vm.analysisRunning -> StatusPill("复盘 ${vm.analysisDone}/${vm.analysisTotal}")
                            report != null -> {
                                val label = if (report.red.performance.reliable || report.black.performance.reliable) {
                                    "红${report.red.performance.label} · 黑${report.black.performance.label}"
                                } else {
                                    "已复盘"
                                }
                                StatusPill(label)
                            }
                            vm.analysisError != null -> StatusPill("引擎不可用", color = MaterialTheme.colorScheme.error)
                            else -> StatusPill("${record.size} 步", color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
                if (lesson != null && !guessOn && !deferCourseBarToBody) {
                    renderCourseBar()
                }
            },
            singlePaneBoardHeightProvider = { viewport ->
                when {
                    videoOpen -> (viewport - 2.dp).coerceAtLeast(180.dp)
                    guessOn -> adaptive.singlePaneStudyBoardBudgetDp(viewport.value, 0.44f, 206f, 272f).dp
                    lesson != null -> adaptive.singlePaneStudyBoardBudgetDp(viewport.value, 0.52f, 236f, 316f).dp
                    else -> adaptive.singlePaneBoardBudgetDp(viewport.value, 52f, 260f).dp
                }
            },
            board = { boardHeight ->
                BoardWithSidebar(
                    maxBoardHeight = boardHeight,
                    sidebar = { m ->
                        val winCurve = report?.winCurve?.getOrNull(ply)?.toFloat()
                        when {
                            guessOn -> WdlBar(null, m, orientation)
                            liveWdl != null -> WdlBar(liveWdl, m, orientation)
                            winCurve != null -> WdlBar(winCurve, 0f, 1f - winCurve, m, orientation)
                            evalNow != null -> EvalMath.winProbability(evalNow).let { WdlBar(it, 0f, 1f - it, m, orientation) }
                            else -> WdlBar(null, m, orientation)
                        }
                    },
                ) { m ->
                    if (guessOn) {
                        XiangqiBoard(
                            position = pos,
                            modifier = m,
                            orientation = orientation,
                            lastMove = lastMove,
                            arrows = arrows,
                            interactive = vm.isGuessTurn(),
                            inputLocked = vm.guessPhase is GuessPhase.Evaluating,
                            state = boardState,
                            onIllegalMove = { feedback.error() },
                            onMove = { mv -> feedback.move(pos, mv); vm.submitGuess(mv) },
                        )
                    } else {
                        Box(m) {
                            XiangqiBoard(
                                position = pos,
                                modifier = Modifier.fillMaxSize(),
                                orientation = orientation,
                                lastMove = lastMove,
                                arrows = arrows,
                                badges = badges,
                                state = boardState,
                                onSwipe = { d -> playing = false; step(d) },
                                onIllegalMove = { feedback.error() },
                                onMove = { mv: Move ->
                                    playing = false
                                    feedback.move(pos, mv)
                                    vm.play(mv)
                                },
                            )
                            HighlightSealOverlay(
                                event = sealEvent,
                                modifier = Modifier.fillMaxSize(),
                                avoidSquare = lastMove?.to,
                                orientation = orientation,
                            )
                        }
                    }
                }
            },
            body = {
                if (compactVideoOnlyMode && controller != null) {
                    BoxWithConstraints(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val surfaceMaxH = adaptive.compactVideoSurfaceMaxHeightDp(maxHeight.value).dp
                        key(controller.uri) {
                            CourseVideoPlayer(
                                controller = controller,
                                maxHeight = surfaceMaxH,
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                    val labels = remember(record) { (1..record.size).map { record.label(it) } }
                    MoveListStrip(
                        labels = if (guessOn) labels.take(ply) else labels,
                        currentPly = ply,
                        onSelectPly = { if (!guessOn) { playing = false; vm.goTo(it) } },
                        badges = badgeByPly,
                        branchCounts = branchCounts,
                    )
                    if (branchSnapshot != null && vm.lessonVars.isNotEmpty()) {
                        CourseForkBar(
                            snapshot = branchSnapshot,
                            totalVars = vm.lessonVars.size,
                            canGoBack = vm.varBackStack.isNotEmpty(),
                            onPopBack = {
                                playing = false
                                vm.popVariationBack(seek = false)
                            },
                            onSelectNextBranch = { opt ->
                                playing = false
                                val nextPly = branchSnapshot.ply + 1
                                if (opt.representative.id == vm.currentVar?.id) {
                                    record.moves.getOrNull(branchSnapshot.ply)?.let { feedback.move(pos, it) }
                                    vm.goTo(nextPly)
                                } else {
                                    vm.selectVariationKeepingPly(opt.representative, targetPly = nextPly, pushBackStack = true, seek = false)
                                }
                            },
                            onSelectSibling = { opt ->
                                playing = false
                                vm.selectVariationKeepingPly(opt.representative, targetPly = branchSnapshot.ply, pushBackStack = true, seek = false)
                            },
                            onJumpToPly = { target -> jumpToPly(target) },
                            onOpenBranchTree = { showBranchTree = true },
                        )
                    }
                    if (!guessOn) VariationRow(vm)
                    if (guessOn) {
                        GuessPanel(vm)
                    } else {
                        val isDeviatingPly = currentTreeNode != null &&
                            ((currentTreeNode.trueBranchPly > 0 && ply == currentTreeNode.trueBranchPly + 1) ||
                                (currentTreeNode.trueBranchPly == 0 && ply == 1))
                        val isPrincipleOnlyOverview = lesson != null && vm.lessonVars.isEmpty() && !vm.branched && report == null
                        if (isPrincipleOnlyOverview) {
                            CourseNotesPanel(vm, hasVideo = controller != null, onOpenTree = { nav.open(vm.openingRequest(fullLine = true)) })
                        }
                        CurrentMovePanel(
                            vm = vm,
                            liveLines = liveLines,
                            arrowsOn = arrowsOn,
                            onToggleArrows = { arrowsOn = !arrowsOn },
                            expandPv = expandPv,
                            onToggleExpandPv = { expandPv = !expandPv },
                            branchSnapshot = branchSnapshot,
                            isDeviatingPly = isDeviatingPly,
                            atCourseForkMouth = atCourseForkMouth,
                            courseArrowMode = courseArrowMode,
                            onToggleCourseArrowMode = {
                                courseArrowMode = if (courseArrowMode == CourseArrowMode.COURSE) CourseArrowMode.ENGINE else CourseArrowMode.COURSE
                            },
                        )
                        if (lesson != null && deferCourseBarToBody) {
                            Spacer(Modifier.height(4.dp))
                            renderCourseBar()
                        }
                        if (lesson != null && !isPrincipleOnlyOverview) {
                            CourseNotesPanel(vm, hasVideo = controller != null, onOpenTree = { nav.open(vm.openingRequest(fullLine = true)) })
                        }
                        ReportPanel(
                            vm = vm,
                            defaultSide = orientation,
                            onSelectPly = { jumpToPly(it, scrollTop = true) },
                            onOpenCourseVideo = { off ->
                                playing = false
                                nav.open(NavRequest.Course(lessonId = off.hit.lessonId, variationId = off.hit.varId, autoSeek = true))
                            },
                            onPracticeCourseVar = { off ->
                                playing = false
                                nav.open(NavRequest.Course(lessonId = off.hit.lessonId, variationId = off.hit.varId))
                            },
                        )
                        CoachPanel(vm)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            },
            footer = {
                // ---------------- 底部：高频操作（视频展开、矮屏横态或课程研习首屏态使用紧凑步进条；手机横屏视频独占态释放步进条高度给视频）
                if (!compactVideoOnlyMode) {
                    if (guessOn) {
                        GuessControls(vm)
                    } else if (videoOpen || lesson != null || adaptive.isShortHeight) {
                        MiniPlyBar(
                            ply = ply,
                            maxPly = record.size,
                            playing = playing,
                            onStep = { d -> playing = false; step(d) },
                            onPlyChange = { playing = false; vm.goTo(it) },
                            onTogglePlay = { playing = !playing },
                            speed = if (videoOpen) null else speed,
                            onCycleSpeed = if (videoOpen) null else {
                                val all = PlaybackSpeed.entries
                                { speed = all[(all.indexOf(speed) + 1) % all.size] }
                            },
                        )
                    } else {
                        PlaybackControls(
                            ply = ply,
                            maxPly = record.size,
                            onPlyChange = { vm.goTo(it) },
                            playing = playing,
                            onPlayingChange = { playing = it },
                            speed = speed,
                            onSpeedChange = { speed = it },
                        )
                    }
                }
                ToolBar(Modifier.padding(bottom = if (videoOpen || adaptive.isShortHeight) 2.dp else 6.dp)) {
                    ToolButton(StudyIcons.Library, "棋库", onClick = { libraryTab = 0; showLibrary = true })
                    ToolButton(YiJieIcons.Flip, "翻转", onClick = { orientation = orientation.opponent })
                    ToolButton(
                        YiJieIcons.Decisive, "胜负手",
                        onClick = {
                            val target = TurningPoints.next(vm.turningPoints(), ply)
                            if (target == null) {
                                vm.message = if (report != null) "本局发挥平稳，无明显胜负手" else "尚无胜负手数据：先点“复盘”"
                            } else {
                                jumpToPly(target, scrollTop = true)
                            }
                        },
                        enabled = !guessOn,
                    )
                    ToolButton(
                        YiJieIcons.Hint, if (guessOn) "退出猜招" else "猜招",
                        onClick = { if (guessOn) vm.exitGuess() else { playing = false; pickGuess = true } },
                        selected = guessOn,
                    )
                    ToolButton(
                        StudyIcons.Analyze, if (vm.analysisRunning) "停止" else "复盘",
                        onClick = { vm.toggleAnalysis() },
                        selected = vm.analysisRunning || report != null,
                        enabled = !guessOn && (report == null || vm.analysisRunning),
                    )
                    Box {
                        ToolButton(StudyIcons.More, "更多", onClick = { menu = true })
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("从此局开打（第 $ply 步）") }, onClick = { menu = false; nav.open(vm.sparRequest()) })
                            DropdownMenuItem(text = { Text("在开局树中定位") }, onClick = { menu = false; nav.open(vm.openingRequest()) })
                            DropdownMenuItem(text = { Text("收录到开局库（执红）") }, onClick = { menu = false; vm.saveOpening(Side.RED) })
                            DropdownMenuItem(text = { Text("收录到开局库（执黑）") }, onClick = { menu = false; vm.saveOpening(Side.BLACK) })
                            HorizontalDivider()
                            if (vm.game?.userGameId == null || vm.branched) {
                                DropdownMenuItem(
                                    text = { Text(if (vm.branched) "当前变着存入我的棋谱" else "存入我的棋谱") },
                                    onClick = { menu = false; vm.saveToLibrary() },
                                )
                            }
                            DropdownMenuItem(text = { Text("复制棋谱（中文 PGN）") }, onClick = {
                                menu = false
                                clipboard.setText(AnnotatedString(vm.pgnText()))
                                vm.message = "棋谱已复制到剪贴板"
                            })
                            DropdownMenuItem(text = { Text("导局 / 粘贴棋谱…") }, onClick = { menu = false; openImportHub() })
                            DropdownMenuItem(text = { Text("摆盘 / 查野路子飞刀…") }, onClick = {
                                menu = false
                                openBoardEditor(com.yijie.xiangqi.ui.screens.editor.BoardEditorSeed(initialFen = fen, startMode = com.yijie.xiangqi.ui.screens.editor.EditorMode.SETUP_POSITION, sourceLabel = "来自打谱台当前局面"))
                            })
                            DropdownMenuItem(text = { Text("导入本地文件…") }, onClick = { menu = false; libraryTab = 2; showLibrary = true })
                            DropdownMenuItem(text = { Text("我的棋谱…") }, onClick = { menu = false; libraryTab = 0; showLibrary = true })
                            DropdownMenuItem(text = { Text("名局库…") }, onClick = { menu = false; libraryTab = 1; showLibrary = true })
                            if (vm.branched) {
                                DropdownMenuItem(text = { Text("回到原谱主线") }, onClick = { menu = false; vm.backToMainline() })
                            }
                            if (ply < record.size) {
                                DropdownMenuItem(text = { Text("删除此后着法") }, onClick = { menu = false; vm.truncateHere() })
                            }
                        }
                    }
                }
            },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (adaptive.isShortHeight) 80.dp else 150.dp))
    }

    // 顶层稳定全屏视频宿主：位于布局分支之外，防止横竖屏重排时闪退全屏
    CourseVideoFullscreenHost(controller)

    if (showBranchTree && lesson != null && vm.lessonVars.isNotEmpty()) {
        CourseBranchTreeSheet(
            lesson = lesson,
            nodes = treeNodes,
            currentVarId = vm.currentVar?.id,
            onSelectNode = { node ->
                playing = false
                vm.selectVariationKeepingPly(
                    v = node.variation,
                    targetPly = node.targetPly,
                    pushBackStack = true,
                    seek = controller != null && showVideo,
                )
            },
            onDismiss = { showBranchTree = false },
        )
    }
    if (showLibrary) StudyLibrarySheet(
        vm = vm,
        onDismiss = { showLibrary = false },
        initialTab = libraryTab,
    )
    if (showMasters) MasterLibrarySheet(vm, onDismiss = { showMasters = false })
    if (pickGuess) GuessSidePicker(
        onPick = { s ->
            pickGuess = false
            if (s != GuessSides.BOTH) orientation = if (s == GuessSides.RED) Side.RED else Side.BLACK
            vm.startGuess(s)
        },
        onDismiss = { pickGuess = false },
    )
}

/** 本步的变着与“回到原谱”。 */
@Composable
internal fun VariationRow(vm: StudyViewModel) {
    val g = vm.game ?: return
    val vars = if (vm.branched) emptyList() else g.variations[vm.ply].orEmpty()
    if (vars.isEmpty() && !vm.branched) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (vm.branched) {
            StatusPill("变着研究中", color = MaterialTheme.colorScheme.tertiary)
            AssistChip(onClick = { vm.backToMainline() }, label = { Text("↩ 回到原谱") })
        }
        vars.forEach { v -> AssistChip(onClick = { vm.enterVariation(v) }, label = { Text("变着：${v.label}") }) }
    }
}

/** 紧凑步进条（34dp）：‹ / 进度细条 / X/Y / › / 自动（可选倍速切换），保障视频态与课程零滚屏首屏空间。 */
@Composable
internal fun MiniPlyBar(
    ply: Int,
    maxPly: Int,
    playing: Boolean,
    onStep: (Int) -> Unit,
    onPlyChange: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    speed: PlaybackSpeed? = null,
    onCycleSpeed: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable(enabled = ply > 0) { onStep(-1) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    YiJieIcons.Prev, "上一步",
                    tint = if (ply > 0) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp),
                )
            }
            Slider(
                value = if (maxPly <= 0) 0f else ply.toFloat() / maxPly,
                onValueChange = { f -> if (maxPly > 0) onPlyChange((f * maxPly).toInt().coerceIn(0, maxPly)) },
                enabled = maxPly > 0,
                modifier = Modifier.weight(1f).height(20.dp),
            )
            Text(
                "$ply/$maxPly",
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable(enabled = ply < maxPly) { onStep(1) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    YiJieIcons.Next, "下一步",
                    tint = if (ply < maxPly) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp),
                )
            }
            Box(
                Modifier
                    .height(26.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (playing) scheme.primary else scheme.surfaceContainerHigh)
                    .clickable(enabled = maxPly > 0, onClick = onTogglePlay)
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (playing) "暂停" else "自动",
                    fontSize = 11.sp,
                    color = if (playing) scheme.onPrimary else scheme.onSurface,
                    maxLines = 1,
                )
            }
            if (speed != null && onCycleSpeed != null) {
                Box(
                    Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(50))
                        .background(scheme.surfaceContainerHigh)
                        .clickable(onClick = onCycleSpeed)
                        .padding(horizontal = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(speed.label, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

/** 引擎多 PV → 箭头：一选 PRIMARY，其余 SECONDARY（仅取合法着法，最多 3 条）。 */
internal fun pvArrows(pos: Position, lines: List<PvInfo>): List<BoardArrow> {
    val out = ArrayList<BoardArrow>(3)
    val seen = HashSet<Move>()
    for (l in lines.sortedBy { it.multipv }.take(3)) {
        val m = l.move?.let(Move::parseOrNull) ?: continue
        if (!pos.isLegal(m) || !seen.add(m)) continue
        out += BoardArrow(m, if (out.isEmpty()) ArrowKind.PRIMARY else ArrowKind.SECONDARY)
    }
    return out
}
