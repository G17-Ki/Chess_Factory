package com.yijie.xiangqi.ui.screens.courses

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.LocalOpenBoardEditor
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.AutoplayEffect
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.EvalMath
import com.yijie.xiangqi.ui.board.MoveListStrip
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
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.screens.editor.BoardEditorSeed
import com.yijie.xiangqi.ui.screens.editor.EditorMode
import com.yijie.xiangqi.ui.screens.study.CoachPanel
import com.yijie.xiangqi.ui.screens.study.CourseArrowMode
import com.yijie.xiangqi.ui.screens.study.CourseBar
import com.yijie.xiangqi.ui.screens.study.CourseBranchTree
import com.yijie.xiangqi.ui.screens.study.CourseBranchTreeSheet
import com.yijie.xiangqi.ui.screens.study.CourseForkBar
import com.yijie.xiangqi.ui.screens.study.CourseNotesPanel
import com.yijie.xiangqi.ui.screens.study.CourseVideoFullscreenHost
import com.yijie.xiangqi.ui.screens.study.CourseVideoPlayer
import com.yijie.xiangqi.ui.screens.study.CurrentMovePanel
import com.yijie.xiangqi.ui.screens.study.GuessControls
import com.yijie.xiangqi.ui.screens.study.GuessPanel
import com.yijie.xiangqi.ui.screens.study.GuessPhase
import com.yijie.xiangqi.ui.screens.study.GuessSidePicker
import com.yijie.xiangqi.ui.screens.study.GuessSides
import com.yijie.xiangqi.ui.screens.study.MiniPlyBar
import com.yijie.xiangqi.ui.screens.study.ReportPanel
import com.yijie.xiangqi.ui.screens.study.StudyIcons
import com.yijie.xiangqi.ui.screens.study.StudyViewModel
import com.yijie.xiangqi.ui.screens.study.VariationRow
import com.yijie.xiangqi.ui.screens.study.pvArrows
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 第 4 层：课程棋盘研习页（100% 复用 Cycle 3C 精讲卡 / 分叉条 / 分支树 / 互斥四级箭头 / 本地视频 / 猜招组件）。
 * 新增 Cycle 4A 全变招顺滑连学闭环：
 * - 步进到当前变例末步自动写入 `learnedCourseVars`，单讲 N/N 集齐自动写入 `watchedLessons`；
 * - 末步弹出高辨识度「下一变招 (k+1/N) → / 🎉 全讲通关 → 下一讲」衔接条 + 课内「本变默写」直达；
 * - 左上角「‹ 返回」稳妥回到本讲单讲工作台；切换底部 Tab 完整保留当前讲次与步数。
 */
@Composable
internal fun CourseStudyPane(
    page: CoursePage.StudyBoard,
    coursesVm: CoursesViewModel,
    vm: StudyViewModel,
    settings: Settings,
    onPickVideoFolder: () -> Unit,
    onStartTreeQuiz: (lessonId: String, side: Side, mode: TreeQuizMode) -> Unit,
    onStartSprint: (CourseVariation) -> Unit,
    onBack: () -> Unit,
) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val feedback = LocalGameFeedback.current
    val clipboard = LocalClipboardManager.current
    val openBoardEditor = LocalOpenBoardEditor.current
    val scope = rememberCoroutineScope()

    var showVideo by rememberSaveable { mutableStateOf(page.openVideo || page.autoSeek) }
    LaunchedEffect(page.launchToken) {
        if (coursesVm.lastAppliedStudyLaunchToken != page.launchToken) {
            coursesVm.lastAppliedStudyLaunchToken = page.launchToken
            showVideo = page.openVideo || page.autoSeek
            vm.openLesson(page.lessonId, page.variationId, autoSeek = page.autoSeek)
        }
    }

    val lesson = vm.lesson
    val curVar = vm.currentVar
    val controller = vm.controllerFor(vm.videoFor(lesson))
    if (controller != null && lesson != null) {
        controller.onCompleted = { vm.setWatched(lesson.id, true) }
    }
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

    // 切讲或切变时实时同步 CoursesViewModel 导航栈与断点续学记录
    LaunchedEffect(lesson?.id, curVar?.id) {
        val l = lesson ?: return@LaunchedEffect
        coursesVm.syncStudyLesson(page.seriesId, l.id, curVar?.id)
    }

    var orientation by rememberSaveable { mutableStateOf(Side.RED) }
    var playing by remember { mutableStateOf(false) }
    var speed by rememberSaveable { mutableStateOf(PlaybackSpeed.NORMAL) }
    var arrowsOn by rememberSaveable { mutableStateOf(true) }
    var expandPv by rememberSaveable { mutableStateOf(false) }
    var courseArrowMode by rememberSaveable { mutableStateOf(CourseArrowMode.COURSE) }
    var showBranchTree by rememberSaveable { mutableStateOf(false) }
    var showQuizModePicker by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var pickGuess by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val boardState = rememberBoardState()
    val contentScroll = rememberScrollState()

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

    // 走到本变末步时自动记为本变已学（N/N 集齐自动将本讲标记为已学完）
    val atEndOfVariation = lesson != null && curVar != null && record.size > 0 && ply == record.size && !vm.branched && !guessOn
    LaunchedEffect(lesson?.id, curVar?.id, atEndOfVariation) {
        if (atEndOfVariation && lesson != null && curVar != null && curVar.id !in settings.learnedCourseVars) {
            coursesVm.markVariationLearned(lesson, vm.lessonVars, curVar.id)
        }
    }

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

    // 实时多 PV（复盘运行中改用缓存结果）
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
        } catch (_: Exception) {
            liveLines = emptyList()
        }
    }

    val proMode = LocalAppPreferences.current.proMode
    val report = vm.report
    val onCourseMainline = lesson != null && !vm.branched && !guessOn
    val branchTree = remember(vm.lessonVars) { CourseBranchTree(vm.lessonVars) }
    val treeNodes = remember(branchTree) { branchTree.treeNodes() }
    val currentTreeNode = remember(treeNodes, curVar?.id) { treeNodes.firstOrNull { it.variation.id == curVar?.id } }
    val branchCounts = remember(branchTree, curVar, onCourseMainline) {
        if (onCourseMainline) branchTree.branchCountByPly(curVar) else emptyMap()
    }
    val branchSnapshot = remember(branchTree, curVar, ply, onCourseMainline) {
        if (onCourseMainline) branchTree.snapshot(curVar, ply) else null
    }
    val atCourseForkMouth = onCourseMainline && report == null && (branchSnapshot?.nextBranches?.size ?: 0) >= 2
    val showEngineInCourse = proMode || expandPv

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

    val seriesLessons = coursesVm.lessonsFor(page.seriesId)
    val lessonProgress = remember(lesson, vm.lessonVars, settings.learnedCourseVars, settings.watchedLessons) {
        lesson?.let { CourseProgressLogic.lessonProgress(it, vm.lessonVars, settings.learnedCourseVars, settings.watchedLessons) }
    }
    val nextContinuation = remember(vm.lessonVars, curVar?.id, settings.learnedCourseVars) {
        CourseProgressLogic.nextContinuationVariation(vm.lessonVars, curVar?.id, settings.learnedCourseVars)
    }
    val nextLesson = remember(seriesLessons, lesson?.id) {
        lesson?.let { CourseProgressLogic.nextLesson(seriesLessons, it.id) }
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
            watched = lessonProgress?.isCompleted == true,
            onPickFolder = onPickVideoFolder,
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

    Box(Modifier.fillMaxSize()) {
        AdaptiveBoardScaffold(
            hasSidebar = true,
            scrollState = contentScroll,
            scrollableTwoPaneBody = !compactVideoOnlyMode,
            header = {
                if (videoOpen) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(YiJieIcons.Back, contentDescription = "返回本讲工作台", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                        }
                        Box(Modifier.width(3.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(LocalBoardPalette.current.redInk))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            lesson?.let { "第${it.number}讲 · ${it.title}" } ?: "课程研习",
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
                            lessonProgress != null && lessonProgress.total > 0 ->
                                StatusPill("已学 ${lessonProgress.learned}/${lessonProgress.total}", color = MaterialTheme.colorScheme.tertiary)
                            else -> StatusPill("${record.size} 步", color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                } else {
                    val headerTitle = when {
                        guessOn && lesson != null -> CourseProgressLogic.formatGuessTitle(lesson)
                        lesson != null -> "第${lesson.number}讲 · ${lesson.title}"
                        else -> "课程研习"
                    }
                    val curVarIdx = curVar?.let { branchTree.indexOf(it.id) } ?: -1
                    val headerSub = CourseProgressLogic.formatCourseStudySubtitle(
                        guessOn = guessOn,
                        loading = vm.loading,
                        lesson = lesson,
                        curVar = curVar,
                        varIndex = curVarIdx,
                        totalVars = vm.lessonVars.size,
                    )
                    ScreenHeader(
                        title = headerTitle,
                        subtitle = headerSub,
                        onBack = onBack,
                    ) {
                        ProModePill(
                            proMode = proMode,
                            onToggle = { scope.launch { graph.settings.update { it.copy(proMode = !it.proMode) } } },
                        )
                        Spacer(Modifier.width(4.dp))
                        when {
                            vm.loading != null -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            guessOn -> StatusPill("猜招 ${vm.tally.matchRate}%")
                            vm.analysisRunning -> StatusPill("复盘 ${vm.analysisDone}/${vm.analysisTotal}")
                            lessonProgress != null && lessonProgress.total > 0 ->
                                StatusPill("已学 ${lessonProgress.learned}/${lessonProgress.total}", color = MaterialTheme.colorScheme.tertiary)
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
                    atEndOfVariation -> adaptive.singlePaneStudyBoardBudgetDp(viewport.value, 0.43f, 208f, 264f).dp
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
                                showVideo = true
                                vm.openLesson(off.hit.lessonId, off.hit.varId, autoSeek = true)
                            },
                            onPracticeCourseVar = { off ->
                                val target = coursesVm.varsForLesson(off.hit.lessonId).firstOrNull { it.id == off.hit.varId }
                                if (target != null) onStartSprint(target)
                            },
                        )
                        CoachPanel(vm)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            },
            footer = {
                // 末步顺滑连学衔接条：走到最后一步自动标已学并一键切「下一变招 (k+1/N) →」或「🎉 下一讲 →」
                if (atEndOfVariation && !compactVideoOnlyMode && lesson != null && curVar != null) {
                    VariationEndContinuationBar(
                        lesson = lesson,
                        totalVars = vm.lessonVars.size,
                        allCompleted = lessonProgress?.isCompleted == true,
                        nextVar = nextContinuation,
                        nextLesson = nextLesson,
                        canSprint = curVar.line.moves.size >= 2,
                        onNextVar = { target ->
                            playing = false
                            val startPly = target.branchPly.coerceIn(0, (target.line.moves.size - 1).coerceAtLeast(0))
                            vm.selectVariationKeepingPly(
                                v = target,
                                targetPly = startPly,
                                pushBackStack = true,
                                seek = controller != null && showVideo,
                            )
                        },
                        onNextLesson = { nl ->
                            playing = false
                            vm.openLesson(nl.id, variationId = null, autoSeek = false)
                        },
                        onSprintCurrent = {
                            playing = false
                            onStartSprint(curVar)
                        },
                        onBackToLesson = onBack,
                    )
                }

                if (!compactVideoOnlyMode) {
                    if (guessOn) {
                        GuessControls(vm)
                    } else {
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
                    }
                }

                ToolBar(Modifier.padding(bottom = if (videoOpen || adaptive.isShortHeight) 2.dp else 6.dp)) {
                    ToolButton(
                        StudyIcons.Library, "分支树",
                        onClick = { showBranchTree = true },
                        enabled = lesson != null && vm.lessonVars.isNotEmpty() && !guessOn,
                    )
                    ToolButton(YiJieIcons.Flip, "翻转", onClick = { orientation = orientation.opponent })
                    ToolButton(
                        YiJieIcons.Blind, "默写",
                        onClick = {
                            playing = false
                            if (lesson != null && vm.lessonVars.size > 1) {
                                showQuizModePicker = true
                            } else {
                                curVar?.let(onStartSprint)
                            }
                        },
                        enabled = !guessOn && (
                            (lesson != null && vm.lessonVars.isNotEmpty()) ||
                                (curVar != null && curVar.line.moves.size >= 2)
                            ),
                    )
                    ToolButton(
                        YiJieIcons.Hint, if (guessOn) "退出猜招" else "猜招",
                        onClick = { if (guessOn) vm.exitGuess() else { playing = false; pickGuess = true } },
                        selected = guessOn,
                        enabled = record.size > 0,
                    )
                    ToolButton(
                        StudyIcons.Analyze, if (vm.analysisRunning) "停止" else "复盘",
                        onClick = { vm.toggleAnalysis() },
                        selected = vm.analysisRunning || report != null,
                        enabled = !guessOn && record.size > 0 && (report == null || vm.analysisRunning),
                    )
                    Box {
                        ToolButton(StudyIcons.More, "更多", onClick = { menu = true })
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (lesson != null && curVar != null) {
                                val isLearned = curVar.id in settings.learnedCourseVars
                                DropdownMenuItem(
                                    text = { Text(if (isLearned) "取消本变已学标记" else "标记本变已学 ✓") },
                                    onClick = {
                                        menu = false
                                        coursesVm.toggleVariationLearned(lesson, vm.lessonVars, curVar.id, !isLearned)
                                    },
                                )
                            }
                            DropdownMenuItem(text = { Text("返回本讲全变招列表") }, onClick = { menu = false; onBack() })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("从此局开打（第 $ply 步）") }, onClick = { menu = false; nav.open(vm.sparRequest()) })
                            DropdownMenuItem(text = { Text("在开局树中定位") }, onClick = { menu = false; nav.open(vm.openingRequest()) })
                            DropdownMenuItem(text = { Text("收录到开局库（执红）") }, onClick = { menu = false; vm.saveOpening(Side.RED) })
                            DropdownMenuItem(text = { Text("收录到开局库（执黑）") }, onClick = { menu = false; vm.saveOpening(Side.BLACK) })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("复制棋谱（中文 PGN）") }, onClick = {
                                menu = false
                                clipboard.setText(AnnotatedString(vm.pgnText()))
                                vm.message = "棋谱已复制到剪贴板"
                            })
                            DropdownMenuItem(text = { Text("摆盘 / 查野路子飞刀…") }, onClick = {
                                menu = false
                                openBoardEditor(BoardEditorSeed(initialFen = fen, startMode = EditorMode.SETUP_POSITION, sourceLabel = "来自课程研习当前局面"))
                            })
                            DropdownMenuItem(text = { Text("关联本地视频文件夹…") }, onClick = { menu = false; onPickVideoFolder() })
                            if (vm.branched) {
                                DropdownMenuItem(text = { Text("回到课程原谱主线") }, onClick = { menu = false; vm.backToMainline() })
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
            currentVarId = curVar?.id,
            onSelectNode = { node ->
                playing = false
                vm.selectVariationKeepingPly(
                    v = node.variation,
                    targetPly = node.targetPly.coerceIn(0, (node.variation.line.moves.size - 1).coerceAtLeast(0)),
                    pushBackStack = true,
                    seek = controller != null && showVideo,
                )
            },
            onDismiss = { showBranchTree = false },
        )
    }
    if (showQuizModePicker && lesson != null && vm.lessonVars.isNotEmpty()) {
        val scheme = MaterialTheme.colorScheme
        val isLight = scheme.surface.luminance() > 0.5f
        val crimson = redSideAccent()
        val emerald = if (isLight) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
        val indigo = if (isLight) Color(0xFF215B91) else Color(0xFF2F69A3)
        val (redTestable, redSkipped) = remember(vm.lessonVars) { LessonTreeQuizEngine.countTestable(vm.lessonVars, Side.RED) }
        val (blackTestable, blackSkipped) = remember(vm.lessonVars) { LessonTreeQuizEngine.countTestable(vm.lessonVars, Side.BLACK) }
        val redGoodOnly = remember(vm.lessonVars) { LessonTreeQuizEngine.countGoodOnly(vm.lessonVars, Side.RED) }
        val blackGoodOnly = remember(vm.lessonVars) { LessonTreeQuizEngine.countGoodOnly(vm.lessonVars, Side.BLACK) }
        var pickerMode by remember(lesson.id) { mutableStateOf(TreeQuizMode.ALL) }
        val isGoodOnly = pickerMode == TreeQuizMode.USER_GOOD_ONLY
        val redCount = if (isGoodOnly) redGoodOnly else redTestable
        val blackCount = if (isGoodOnly) blackGoodOnly else blackTestable
        val curVarIdx = curVar?.let { branchTree.indexOf(it.id) }?.takeIf { it >= 0 } ?: 0
        AlertDialog(
            onDismissRequest = { showQuizModePicker = false },
            title = { Text("选择默写方式 · 第${lesson.number}讲") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(indigo.copy(alpha = 0.10f))
                            .border(1.dp, indigo.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "全讲全局默写 · 全 ${vm.lessonVars.size} 变",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            StatusPill("推荐", color = indigo)
                        }
                        val pillIndigo = if (isLight) Color(0xFF215B91) else Color(0xFF6AB0F3)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            QuizModeTogglePill(
                                label = "全讲全量（含反例）",
                                selected = !isGoodOnly,
                                accent = pillIndigo,
                                modifier = Modifier.weight(1f),
                                onClick = { pickerMode = TreeQuizMode.ALL },
                            )
                            QuizModeTogglePill(
                                label = "只考我方正着",
                                selected = isGoodOnly,
                                accent = emerald,
                                modifier = Modifier.weight(1f),
                                onClick = { pickerMode = TreeQuizMode.USER_GOOD_ONLY },
                            )
                        }
                        Text(
                            if (!isGoodOnly) {
                                "按整讲变招树自由默写：你走哪路变招自动跟哪路，对手自动轮考未默应法。"
                            } else {
                                "只考我方正着与反杀，剔除我方主动踩陷阱/反例的演示线。"
                            },
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = scheme.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    showQuizModePicker = false
                                    onStartTreeQuiz(lesson.id, Side.RED, pickerMode)
                                },
                                enabled = redCount > 0,
                                colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = Color.White),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("执红开考 ($redCount 变)", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    showQuizModePicker = false
                                    onStartTreeQuiz(lesson.id, Side.BLACK, pickerMode)
                                },
                                enabled = blackCount > 0,
                                colors = ButtonDefaults.buttonColors(containerColor = indigo, contentColor = Color.White),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("执黑开考 ($blackCount 变)", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                        if (isGoodOnly && (redCount == 0 || blackCount == 0)) {
                            Text(
                                buildString {
                                    if (redCount == 0) append("执红在本讲均为反例警示，请用全量模式")
                                    if (blackCount == 0) {
                                        if (isNotEmpty()) append("；")
                                        append("执黑在本讲均为反例警示，请用全量模式")
                                    }
                                },
                                fontSize = 11.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        } else if (!isGoodOnly && (redSkipped > 0 || blackSkipped > 0)) {
                            Text(
                                buildString {
                                    if (blackSkipped > 0) append("执黑自动跳过 $blackSkipped 条红方单步演示")
                                    if (redSkipped > 0) {
                                        if (isNotEmpty()) append("；")
                                        append("执红自动跳过 $redSkipped 条单步演示")
                                    }
                                },
                                fontSize = 11.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (curVar != null && curVar.line.moves.size >= 2) {
                        OutlinedButton(
                            onClick = {
                                showQuizModePicker = false
                                onStartSprint(curVar)
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            // 4B-P3-4：隐藏具体变招名，零剧透直入单变默写
                            Text(
                                "仅默当前单变（变例 ${curVarIdx + 1}/${vm.lessonVars.size}）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showQuizModePicker = false }) { Text("取消") }
            },
        )
    }

    if (pickGuess) {
        GuessSidePicker(
            onPick = { s ->
                pickGuess = false
                if (s != GuessSides.BOTH) orientation = if (s == GuessSides.RED) Side.RED else Side.BLACK
                vm.startGuess(s)
            },
            onDismiss = { pickGuess = false },
        )
    }
}

/** 末步连学衔接条：零摩擦串起「本变已学 ✓ → 下一变招 (k+1/N) → 下一讲」与课内「本变默写」。 */
@Composable
private fun VariationEndContinuationBar(
    lesson: CourseLesson,
    totalVars: Int,
    allCompleted: Boolean,
    nextVar: Pair<Int, CourseVariation>?,
    nextLesson: CourseLesson?,
    canSprint: Boolean,
    onNextVar: (CourseVariation) -> Unit,
    onNextLesson: (CourseLesson) -> Unit,
    onSprintCurrent: () -> Unit,
    onBackToLesson: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val emerald = if (scheme.surface.luminance() > 0.5f) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val shape = RoundedCornerShape(14.dp)
    val isLessonDoneBanner = allCompleted && nextVar == null
    val accent = if (isLessonDoneBanner) emerald else crimson
    val btnFg = if (accent.luminance() > 0.52f) Color(0xFF1F120E) else Color.White

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .clip(shape)
            .background(emerald.copy(alpha = 0.12f))
            .border(1.dp, emerald.copy(alpha = 0.45f), shape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val primaryLabel = when {
            nextVar != null -> {
                val short = nextVar.second.title.let { if (it.length > 10) it.take(10) + "…" else it }
                "✓ 已学 · 下一变 (${nextVar.first + 1}/$totalVars)：$short →"
            }
            nextLesson != null -> "🎉 第${lesson.number}讲 $totalVars 变通关！→ 第${nextLesson.number}讲"
            else -> "🎉 第${lesson.number}讲全部 $totalVars 变已通关！返回工作台"
        }
        Button(
            onClick = {
                when {
                    nextVar != null -> onNextVar(nextVar.second)
                    nextLesson != null -> onNextLesson(nextLesson)
                    else -> onBackToLesson()
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = btnFg),
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.weight(1f).height(34.dp),
        ) {
            Text(
                primaryLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canSprint) {
            Box(
                Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surface.copy(alpha = 0.85f))
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onSprintCurrent)
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("本变默写", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 1)
            }
        }
        Box(
            Modifier
                .height(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.surface.copy(alpha = 0.72f))
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = onBackToLesson)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("↩", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
        }
    }
}
