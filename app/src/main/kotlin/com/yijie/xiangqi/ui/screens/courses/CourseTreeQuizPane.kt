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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CourseTranscriptSanitizer
import com.yijie.xiangqi.training.explain.StepNoteSource
import com.yijie.xiangqi.training.explain.StepQuality
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.screens.openings.OpeningLogic
import com.yijie.xiangqi.ui.screens.study.VariationNature
import com.yijie.xiangqi.ui.screens.study.variationNatureColor
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Cycle 4B：单讲「全讲变招树全局默写」独立交互页（`SPEC-CYCLE4B-TREE-QUIZ`）。
 *
 * - 严格守住 100% 零剧透红线：等待/对弈态不泄露任何变例名、招法名、分叉角标或原声讲评；
 * - 我方任意课内分支自动识别；对手确定性优先走本轮未默应法；
 * - 单变默通后 1 键「考下一路未默变招 →」自底向上直跳最近未默分叉口；
 * - 踩入 `❌/⚠️` 不判错温和演完反击；重走已通分支不判错停在分叉口并支持「就重练这路」；
 * - 每默通 1 变即时同步 `Settings.learnedCourseVars`，绝不强塞 26 变污染 FSRS 每日队列。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseTreeQuizPane(
    lesson: CourseLesson,
    lessonVars: List<CourseVariation>,
    userSide: Side,
    mode: TreeQuizMode = TreeQuizMode.ALL,
    initialPathUci: List<String> = emptyList(),
    launchToken: Int,
    settings: Settings = Settings(),
    coursesVm: CoursesViewModel,
    onSwitchSide: (Side) -> Unit,
    onOpenVariationStudy: (CourseVariation) -> Unit,
    onExit: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.surface.luminance() > 0.5f
    val crimson = redSideAccent()
    val emerald = if (isLight) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val amber = if (isLight) Color(0xFFB36B00) else Color(0xFFF0B44C)
    val indigo = if (isLight) Color(0xFF2B6CB0) else Color(0xFF6AB0F3)
    val feedback = LocalGameFeedback.current

    val engine = remember(lesson.id, userSide, mode, launchToken, lessonVars.size) {
        LessonTreeQuizEngine(lessonVars, userSide, mode)
    }
    var snap by remember(engine) { mutableStateOf(engine.snapshot()) }
    var elapsedOffsetMs by remember(engine) { mutableLongStateOf(0L) }
    var startedAt by remember(engine) { mutableLongStateOf(System.currentTimeMillis()) }
    var nowMs by remember(engine) { mutableLongStateOf(System.currentTimeMillis()) }
    var finishedAt by remember(engine) { mutableLongStateOf(0L) }
    var fsrsAdded by remember(engine) { mutableStateOf(false) }
    var showChecklistSheet by remember(engine) { mutableStateOf(false) }
    var pendingCheckpoint by remember(engine) {
        mutableStateOf(
            if (initialPathUci.isNotEmpty()) {
                null
            } else {
                val cp = TreeQuizCheckpoint.find(settings.courseTreeQuizCheckpoints, lesson.id, userSide, mode)
                val validIds = engine.forest.trees.flatMap { it.testableVars }.map { it.id }.toSet()
                cp?.takeIf {
                    it.passedVarIds.isNotEmpty() &&
                        it.passedVarIds.size < validIds.size &&
                        it.passedVarIds.all { id -> id in validIds }
                }
            },
        )
    }

    val boardState = rememberBoardState()
    val noteScroll = rememberScrollState()

    fun currentElapsedMs(): Long {
        val base = if (snap.phase == QuizPhase.LESSON_ALL_PASSED && finishedAt > 0L) finishedAt else System.currentTimeMillis()
        return (elapsedOffsetMs + (base - startedAt).coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    fun persistNewlyPassed(newlyPassedIds: List<String>, hadWrong: Boolean, usedHint: Boolean) {
        if (newlyPassedIds.isEmpty()) return
        val byId = lessonVars.associateBy { it.id }
        for (id in newlyPassedIds) {
            coursesVm.markVariationLearned(lesson, lessonVars, id)
            byId[id]?.let { v ->
                coursesVm.silentSyncExistingRepertoireCards(v, userSide, hadMistake = hadWrong, usedHint = usedHint)
            }
        }
    }

    fun syncCheckpoint(latestSnap: TreeQuizSnapshot) {
        if (latestSnap.phase == QuizPhase.LESSON_ALL_PASSED) {
            coursesVm.clearTreeQuizCheckpoint(lesson.id, userSide, mode)
        } else if (latestSnap.passedCount > 0) {
            engine.exportCheckpoint(lesson.id, currentElapsedMs(), System.currentTimeMillis())
                ?.let(coursesVm::saveTreeQuizCheckpoint)
        }
    }

    // 单变默写无缝切入全讲全局默写：恢复前缀并触发末步即时判性
    LaunchedEffect(engine) {
        if (initialPathUci.isEmpty()) return@LaunchedEffect
        val prefixMoves = initialPathUci.mapNotNull(Move::parseOrNull)
        if (prefixMoves.isEmpty()) return@LaunchedEffect
        val res = engine.restorePrefix(prefixMoves)
        val q = res.snapshot.lastUserMoveVerdict?.quality
        if (q != null) {
            if (q.isWarning) feedback.warning() else feedback.success()
        }
        if (res.newlyPassedVarIds.isNotEmpty()) {
            persistNewlyPassed(res.newlyPassedVarIds, hadWrong = false, usedHint = false)
            syncCheckpoint(res.snapshot)
        }
        snap = res.snapshot
    }

    // 退出页面自动保存未完断点（全通时自动清除）
    DisposableEffect(engine) {
        onDispose {
            val latest = engine.snapshot()
            if (latest.phase == QuizPhase.LESSON_ALL_PASSED) {
                coursesVm.clearTreeQuizCheckpoint(lesson.id, userSide, mode)
            } else if (latest.passedCount > 0) {
                engine.exportCheckpoint(lesson.id, currentElapsedMs(), System.currentTimeMillis())
                    ?.let(coursesVm::saveTreeQuizCheckpoint)
            }
        }
    }

    LaunchedEffect(engine, snap.phase) {
        if (snap.phase == QuizPhase.LESSON_ALL_PASSED && finishedAt == 0L) {
            finishedAt = System.currentTimeMillis()
        }
        while (isActive && snap.phase != QuizPhase.LESSON_ALL_PASSED) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    // 对手自动应着（420~480ms 节奏停顿，含 rewindNonce 取消竞态与断点弹窗暂停）
    LaunchedEffect(engine, snap.phase, snap.path.size, snap.treeIndex, snap.rewindNonce, pendingCheckpoint != null) {
        if (pendingCheckpoint != null || snap.phase != QuizPhase.OPPONENT_TURN) return@LaunchedEffect
        val pauseMs = when {
            snap.forkJumpBanner != null -> 480L
            snap.path.isEmpty() -> 360L
            else -> 440L
        }
        delay(pauseMs)
        val prevPos = snap.currentPosition
        val res = engine.stepOpponentMove()
        res.moved?.let { feedback.move(prevPos, it) }
        if (res.newlyPassedVarIds.isNotEmpty()) {
            feedback.success()
            persistNewlyPassed(res.newlyPassedVarIds, hadWrong = res.snapshot.totalWrongCount > 0, usedHint = res.snapshot.hintCount > 0)
            syncCheckpoint(res.snapshot)
        }
        snap = res.snapshot
    }

    LaunchedEffect(snap.phase, snap.feedback, snap.lastUserMoveVerdict?.ply) {
        noteScroll.scrollTo(0)
    }

    val elapsedMs = elapsedOffsetMs + ((if (snap.phase == QuizPhase.LESSON_ALL_PASSED && finishedAt > 0L) finishedAt else nowMs) - startedAt).coerceAtLeast(0L)
    val fraction = if (snap.totalTestableCount <= 0) 1f else (snap.passedCount.toFloat() / snap.totalTestableCount).coerceIn(0f, 1f)
    val isWaitingInput = pendingCheckpoint == null && (snap.phase == QuizPhase.USER_TURN || snap.phase == QuizPhase.ALREADY_PASSED_PROMPT)
    val isFinishedCard = snap.phase == QuizPhase.VARIATION_FINISHED || snap.phase == QuizPhase.GROUP_FINISHED || snap.phase == QuizPhase.LESSON_ALL_PASSED
    val adaptive = LocalAdaptiveLayout.current

    AdaptiveBoardScaffold(
        hasSidebar = false,
        scrollableSinglePane = false,
        scrollableTwoPaneBody = false,
        header = {
            // 顶栏严格零剧透：绝不含变例名、目标招法名或性质徽标；4C-P3-1 收紧右侧胶囊内边距与标题字号确保零省略
            ScreenHeader(
                title = LessonTreeQuizEngine.formatQuizHeaderTitle(lesson, userSide),
                subtitle = LessonTreeQuizEngine.formatQuizHeaderSubtitle(
                    passedCount = snap.passedCount,
                    totalTestableCount = snap.totalTestableCount,
                    skippedOnePlyCount = snap.skippedOnePlyCount,
                    groupIndex = snap.treeIndex,
                    groupCount = snap.forest.trees.size,
                    mode = snap.mode,
                ),
                onBack = onExit,
                compactTitle = true,
            ) {
                StatusPill(
                    text = if (userSide == Side.RED) "执红 ⇄" else "执黑 ⇄",
                    color = if (userSide == Side.RED) crimson else indigo,
                    horizontalPadding = 7.dp,
                    modifier = Modifier.clickable(role = Role.Button) {
                        onSwitchSide(userSide.opponent)
                    },
                )
                Spacer(Modifier.width(4.dp))
                StatusPill(
                    text = "${snap.passedCount}/${snap.totalTestableCount} ▾",
                    color = if (snap.phase == QuizPhase.LESSON_ALL_PASSED) emerald else scheme.tertiary,
                    horizontalPadding = 7.dp,
                    modifier = Modifier.clickable(role = Role.Button) {
                        showChecklistSheet = true
                    },
                )
            }

            // 顶部细进度条
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (adaptive.isShortHeight) 10.dp else 16.dp, vertical = 2.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50)),
                color = emerald,
                trackColor = scheme.onSurface.copy(alpha = 0.10f),
                drawStopIndicator = {},
            )
        },
        singlePaneBoardHeightProvider = { viewport ->
            if (isFinishedCard) {
                adaptive.singlePaneStudyBoardBudgetDp(viewport.value, 0.42f, 190f, 260f).dp
            } else {
                adaptive.singlePaneStudyBoardBudgetDp(viewport.value, 0.49f, 220f, 310f).dp
            }
        },
        board = { boardMax ->
            BoardWithSidebar(maxBoardHeight = boardMax) { m ->
                val arrows = listOfNotNull(snap.hintArrow?.let { BoardArrow(it, ArrowKind.PRIMARY) })
                val badges = snap.lastUserMoveVerdict
                    ?.takeIf { v ->
                        !isFinishedCard && (v.ply == snap.path.size || (v.quality.isWarning && v.ply == snap.path.size - 1))
                    }
                    ?.let { v ->
                        val overwritten = v.ply < snap.path.size && snap.lastMove?.to == v.move.to
                        if (overwritten) emptyList()
                        else listOf(BoardBadge(v.move.to, stepQualityToBoardBadge(v.quality)))
                    }
                    .orEmpty()
                XiangqiBoard(
                    position = snap.currentPosition,
                    modifier = m,
                    orientation = userSide,
                    lastMove = snap.lastMove,
                    arrows = arrows,
                    badges = badges,
                    selectableSide = if (isWaitingInput) userSide else null,
                    interactive = isWaitingInput,
                    state = boardState,
                    onIllegalMove = { feedback.error() },
                    onMove = { mv ->
                        val prevPos = snap.currentPosition
                        val res = engine.submitUserMove(mv)
                        when {
                            res.isError -> {
                                feedback.error()
                            }
                            res.moved != null -> {
                                val q = res.snapshot.lastUserMoveVerdict?.quality ?: StepQuality.GOOD
                                feedback.move(prevPos, res.moved)
                                // Cycle 4C（FB-005）：踩入 ⚠️/❌ 绝不播放欢快叮咚，改播低沉柔和警示音
                                if (q.isWarning) {
                                    feedback.warning()
                                } else {
                                    feedback.success()
                                }
                                if (res.newlyPassedVarIds.isNotEmpty()) {
                                    persistNewlyPassed(
                                        res.newlyPassedVarIds,
                                        hadWrong = res.snapshot.stepWrongCount > 0,
                                        usedHint = false,
                                    )
                                    syncCheckpoint(res.snapshot)
                                }
                            }
                            else -> {
                                // 善意提示（对称起手或已默通分支）：绝不报刺耳错误音效
                            }
                        }
                        snap = res.snapshot
                    },
                )
            }
        },
        body = {
            // 步数条：仅展示已走步，严格隐藏分叉角标与未来步；点击任意历史步无损回退
            MoveListStrip(
                labels = snap.notation,
                currentPly = snap.notation.size,
                onSelectPly = { targetPly ->
                    if (targetPly < snap.path.size && !isFinishedCard) {
                        snap = engine.rewindToPly(targetPly).snapshot
                    }
                },
                branchCounts = emptyMap(),
            )

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(noteScroll)
                    .padding(horizontal = if (adaptive.isShortHeight) 10.dp else 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (snap.phase) {
                    QuizPhase.LESSON_ALL_PASSED -> AllPassedSummaryCard(
                        lesson = lesson,
                        lessonVars = lessonVars,
                        snap = snap,
                        elapsedMs = elapsedMs,
                        fsrsAdded = fsrsAdded,
                        collecting = coursesVm.collecting,
                        emerald = emerald,
                        crimson = crimson,
                        indigo = indigo,
                        onAddFsrs = {
                            fsrsAdded = true
                            val targetVars = if (snap.wrongVarIds.isNotEmpty()) {
                                lessonVars.filter { it.id in snap.wrongVarIds }
                            } else {
                                snap.forest.trees.flatMap { it.testableVars }
                            }
                            val label = if (snap.wrongVarIds.isNotEmpty()) "错步变招" else "本讲变招"
                            coursesVm.collectVariationsToFsrs(lesson, targetVars, userSide, label)
                        },
                        onSwitchSide = { onSwitchSide(userSide.opponent) },
                        onRestart = {
                            fsrsAdded = false
                            elapsedOffsetMs = 0L
                            startedAt = System.currentTimeMillis()
                            finishedAt = 0L
                            coursesVm.clearTreeQuizCheckpoint(lesson.id, userSide, mode)
                            snap = engine.restart().snapshot
                        },
                        onExit = onExit,
                    )
                    QuizPhase.GROUP_FINISHED -> GroupFinishedCard(
                        snap = snap,
                        emerald = emerald,
                        crimson = crimson,
                        onNextGroup = {
                            snap = engine.advanceToNextGroup().snapshot
                        },
                    )
                    QuizPhase.VARIATION_FINISHED -> VariationFinishedCard(
                        snap = snap,
                        emerald = emerald,
                        crimson = crimson,
                        indigo = indigo,
                        onNextFork = {
                            snap = engine.jumpToNextUnfinishedFork().snapshot
                        },
                        onStudyVariation = onOpenVariationStudy,
                    )
                    QuizPhase.OPPONENT_TURN,
                    QuizPhase.USER_TURN,
                    QuizPhase.ALREADY_PASSED_PROMPT,
                    -> ActiveQuizCards(
                        snap = snap,
                        crimson = crimson,
                        emerald = emerald,
                        amber = amber,
                        indigo = indigo,
                        onUndoUserMove = { snap = engine.undoLastUserMove().snapshot },
                        onConfirmReplay = {
                            val prevPos = snap.currentPosition
                            val res = engine.confirmReplayCompletedBranch()
                            res.moved?.let { feedback.move(prevPos, it) }
                            snap = res.snapshot
                        },
                        onHint = { snap = engine.requestHint().snapshot },
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        },
        footer = {
            // 底部精简工具栏（新增无损「悔一步」）
            ToolBar(Modifier.padding(bottom = if (adaptive.isShortHeight) 2.dp else 6.dp)) {
                ToolButton(
                    YiJieIcons.Undo,
                    "悔一步",
                    onClick = { snap = engine.undoLastUserMove().snapshot },
                    enabled = snap.canUndoUserMove && !isFinishedCard && pendingCheckpoint == null,
                )
                if (isWaitingInput || snap.phase == QuizPhase.OPPONENT_TURN) {
                    ToolButton(
                        YiJieIcons.Hint,
                        "提示",
                        onClick = { snap = engine.requestHint().snapshot },
                        enabled = isWaitingInput,
                    )
                }
                ToolButton(
                    YiJieIcons.Flip,
                    if (userSide == Side.RED) "换执黑" else "换执红",
                    onClick = { onSwitchSide(userSide.opponent) },
                )
                ToolButton(
                    YiJieIcons.Restart,
                    "重头考",
                    onClick = {
                        fsrsAdded = false
                        elapsedOffsetMs = 0L
                        startedAt = System.currentTimeMillis()
                        finishedAt = 0L
                        pendingCheckpoint = null
                        coursesVm.clearTreeQuizCheckpoint(lesson.id, userSide, mode)
                        snap = engine.restart().snapshot
                    },
                )
                ToolButton(YiJieIcons.Back, "工作台", onClick = onExit)
            }
        },
    )

    // 未完断点恢复弹窗
    pendingCheckpoint?.let { cp ->
        val sideLabel = if (userSide == Side.RED) "执红" else "执黑"
        val modeTag = if (mode == TreeQuizMode.USER_GOOD_ONLY) "（只考正着）" else ""
        AlertDialog(
            onDismissRequest = {
                coursesVm.clearTreeQuizCheckpoint(lesson.id, userSide, mode)
                pendingCheckpoint = null
            },
            title = { Text("发现未完进度 · 第${lesson.number}讲") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "上次$sideLabel$modeTag 已默通 ${cp.passedVarIds.size}/${snap.totalTestableCount} 变（已用时 ${OpeningLogic.durationText(cp.elapsedMs)}），是否从上次断点继续？",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (engine.restoreCheckpoint(cp)) {
                            elapsedOffsetMs = cp.elapsedMs
                            startedAt = System.currentTimeMillis()
                            snap = engine.snapshot()
                        }
                        pendingCheckpoint = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = Color.White),
                ) {
                    Text("继续上次进度（${cp.passedVarIds.size}/${snap.totalTestableCount}）→", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        coursesVm.clearTreeQuizCheckpoint(lesson.id, userSide, mode)
                        pendingCheckpoint = null
                    },
                ) {
                    Text("重头新考")
                }
            },
        )
    }

    // 顶栏 k/N ▾ 零剧透「本轮通关清单」BottomSheet
    if (showChecklistSheet) {
        val entries = remember(snap) { LessonTreeQuizEngine.buildChecklistEntries(snap) }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showChecklistSheet = false },
            sheetState = sheetState,
            sheetMaxWidth = adaptive.sheetMaxWidthDp.dp,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "本轮通关清单 · 第${lesson.number}讲",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                        )
                        // 4C-P3-3：精炼为单行防 411dp 屏末尾孤字折行
                        Text(
                            "已默通可直达精读；未默通严格打码防剧透",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StatusPill(
                        text = "${snap.passedCount}/${snap.totalTestableCount}",
                        color = if (snap.passedCount >= snap.totalTestableCount) emerald else indigo,
                    )
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = adaptive.sheetListMaxHeightDp.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(entries, key = { e -> if (e.isPassed) "p:${e.variation?.id}" else "u:${e.displayNumber}" }) { entry ->
                        val cardShape = RoundedCornerShape(14.dp)
                        if (entry.isPassed && entry.variation != null) {
                            val v = entry.variation
                            val nat = entry.sideNature ?: VariationNature.UNKNOWN
                            val natColor = variationNatureColor(nat)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(cardShape)
                                    .background(emerald.copy(alpha = 0.08f))
                                    .border(1.dp, emerald.copy(alpha = 0.35f), cardShape)
                                    .clickable(role = Role.Button) {
                                        showChecklistSheet = false
                                        onOpenVariationStudy(v)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(emerald.copy(alpha = 0.16f))
                                        .border(1.dp, emerald, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(YiJieIcons.Check, contentDescription = "已通关", tint = emerald, modifier = Modifier.size(15.dp))
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        v.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (nat != VariationNature.UNKNOWN) {
                                            StatusPill("${nat.badge}${nat.shortLabel}", color = natColor)
                                        }
                                        StatusPill(
                                            if (entry.hadWrong) "有误通关" else "零错通关 ✓",
                                            color = if (entry.hadWrong) amber else emerald,
                                        )
                                    }
                                }
                                Text("去精读 ›", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = indigo)
                            }
                        } else {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(cardShape)
                                    .background(scheme.surfaceVariant.copy(alpha = 0.35f))
                                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), cardShape)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(scheme.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("🔒", fontSize = 12.sp)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "待解锁变招 #${entry.displayNumber}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurfaceVariant,
                                    )
                                    Text(
                                        "默通本路后揭晓标题与精讲",
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun stepQualityToBoardBadge(quality: StepQuality): MoveBadge = when (quality) {
    StepQuality.GOOD, StepQuality.PRINCIPLE, StepQuality.BALANCED -> MoveBadge.GOOD
    StepQuality.SHARP -> MoveBadge.STRIKE
    StepQuality.CAUTION -> MoveBadge.INACCURACY
    StepQuality.MISTAKE -> MoveBadge.BLUNDER
}

@Composable
private fun ActiveQuizCards(
    snap: TreeQuizSnapshot,
    crimson: Color,
    emerald: Color,
    amber: Color,
    indigo: Color,
    onUndoUserMove: () -> Unit,
    onConfirmReplay: () -> Unit,
    onHint: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var shownAnySpecial = false
    val fb = snap.feedback

    // 1. 直跳分叉口轻提示（零剧透）
    snap.forkJumpBanner?.let { banner ->
        shownAnySpecial = true
        val text = when {
            banner.isUserTurn -> "已跳回第 ${banner.roundNumber} 回合分叉口，本步还剩 ${banner.remainingBranches} 路未默"
            banner.opponentMoveChinese != null -> "已跳回第 ${banner.roundNumber} 回合分叉口 · 对手改走「${banner.opponentMoveChinese}」"
            else -> "已跳回第 ${banner.roundNumber} 回合分叉口，对手即将改走另一路应法…"
        }
        QuizInfoCard(
            accent = indigo,
            title = "直达未默分叉口",
            body = text,
        )
    }

    // 2. 重走本轮已默通分支：绝不判错，引导改走另一路并提供「就重练这路」
    if (snap.phase == QuizPhase.ALREADY_PASSED_PROMPT && fb is QuizFeedback.AlreadyPassedBranch) {
        shownAnySpecial = true
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(indigo.copy(alpha = 0.10f))
                .border(1.dp, indigo.copy(alpha = 0.42f), shape)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "这路本轮已默通（不计错）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = indigo,
            )
            Text(
                "「${fb.attemptedChinese}」方向本轮已默通，试试本步另一路变招（还剩 ${fb.remainingBranches} 路未默）；也可直接点击下方重练这路。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = scheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onConfirmReplay,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("就重练这路", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onHint,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("提示未默一路", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // 2.5 Cycle 4C 落子后四档即时判性卡片（持久保留至下次落子/悔步，不因对手 440ms 应着而消失）
    val verdict = snap.lastUserMoveVerdict
    if (verdict != null && snap.phase != QuizPhase.ALREADY_PASSED_PROMPT) {
        val q = verdict.quality
        val isWarning = q.isWarning
        val showNonWarning = !isWarning && verdict.wasFork && fb !is QuizFeedback.WrongMove && fb !is QuizFeedback.HintShown
        if (isWarning) {
            shownAnySpecial = true
            val accent = if (q == StepQuality.MISTAKE) crimson else amber
            val title = if (q == StepQuality.MISTAKE) {
                "❌ 警告：反例·败着 · 「${verdict.chinese}」"
            } else {
                "⚠️ 警告：误区·陷阱 · 「${verdict.chinese}」"
            }
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(accent.copy(alpha = 0.12f))
                    .border(1.2.dp, accent.copy(alpha = 0.52f), shape)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.weight(1f),
                    )
                    if (verdict.stepNote?.source == StepNoteSource.ORIGINAL_VOICE) {
                        StatusPill("黄丹青原声", color = accent)
                    }
                }
                Text(
                    verdict.stepNote?.summary?.takeIf { it.isNotBlank() }
                        ?: "这步是本讲反例/陷阱演示（不判错），可继续看对手如何反击，或悔一步改走正着。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = scheme.onSurface,
                )
                if (snap.canUndoUserMove) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onUndoUserMove,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(YiJieIcons.Undo, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("悔一步改走正着", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
                        }
                        Text(
                            "不计错 · 也可继续演完反击",
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else if (showNonWarning) {
            shownAnySpecial = true
            val accent = if (q == StepQuality.GOOD || q == StepQuality.PRINCIPLE) emerald else indigo
            val title = when (q) {
                StepQuality.GOOD, StepQuality.PRINCIPLE -> "${q.icon} 正着分支 · 「${verdict.chinese}」"
                StepQuality.SHARP -> "${q.icon} 激斗·对攻 · 「${verdict.chinese}」"
                StepQuality.BALANCED -> "${q.icon} 均势·平稳 · 「${verdict.chinese}」"
                else -> "${q.icon} ${q.label} · 「${verdict.chinese}」"
            }
            val shape = RoundedCornerShape(14.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(accent.copy(alpha = 0.09f))
                    .border(1.dp, accent.copy(alpha = 0.36f), shape)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.weight(1f),
                    )
                    if (verdict.stepNote?.source == StepNoteSource.ORIGINAL_VOICE) {
                        StatusPill("黄丹青原声", color = accent)
                    }
                }
                verdict.stepNote?.summary?.takeIf { it.isNotBlank() }?.let { noteText ->
                    Text(
                        noteText,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    // 3. 步入纯反例 / 陷阱子树温和提示（避免与上方我方警示 Verdict 卡片重复叠加）
    val showLegacyCaution = snap.cautionNotice != null &&
        (!snap.cautionNotice.byUser || snap.lastUserMoveVerdict?.quality?.isWarning != true)
    if (showLegacyCaution) {
        val notice = snap.cautionNotice!!
        shownAnySpecial = true
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(amber.copy(alpha = 0.12f))
                .border(1.dp, amber.copy(alpha = 0.48f), shape)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "⚠️ ${notice.headline}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = amber,
                    modifier = Modifier.weight(1f),
                )
                if (notice.byUser && notice.stepNote?.source == StepNoteSource.ORIGINAL_VOICE) {
                    StatusPill("黄丹青原声", color = amber)
                }
            }
            if (notice.byUser && notice.stepNote != null) {
                Text(
                    notice.stepNote.summary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = scheme.onSurface,
                )
            }
        }
    }

    // 4. 短变招前缀顺带默通
    if (fb is QuizFeedback.ShortVariationPassed && fb.variations.isNotEmpty()) {
        shownAnySpecial = true
        val titles = fb.variations.joinToString("、") { "「${it.title}」" }
        QuizInfoCard(
            accent = emerald,
            title = "✓ 已顺带默通短变招",
            body = "已自动记通 $titles，请继续深水延续。",
        )
    }

    // 5. ply == 0 对称起手善意方位提示（绝不判错）
    if (fb is QuizFeedback.SymmetricStartHint) {
        shownAnySpecial = true
        QuizInfoCard(
            accent = indigo,
            title = "方位提示（不计错）",
            body = "本讲按课程右侧方位起手（如「${fb.courseChinese}」），请走箭头对应一侧以便精准对照左右变招。",
        )
    }

    // 6. 课外错招反馈（仅画 1 条推荐未默分支箭头 + 揭晓当步原声棋理）
    if (fb is QuizFeedback.WrongMove) {
        shownAnySpecial = true
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(crimson.copy(alpha = 0.10f))
                .border(1.dp, crimson.copy(alpha = 0.45f), shape)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "这步不在本讲范围内 · 推荐走「${fb.expectedChinese}」",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = crimson,
                    modifier = Modifier.weight(1f),
                )
                if (fb.stepNote?.source == StepNoteSource.ORIGINAL_VOICE) {
                    StatusPill("黄丹青原声", color = crimson)
                }
            }
            Text(
                fb.stepNote?.summary ?: "请按棋盘上的推荐箭头走出本讲变招继续默写。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = scheme.onSurface,
            )
        }
    }

    // 7. 求提示反馈（仅画 1 条推荐未默分支箭头）
    if (fb is QuizFeedback.HintShown) {
        shownAnySpecial = true
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(amber.copy(alpha = 0.10f))
                .border(1.dp, amber.copy(alpha = 0.42f), shape)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "提示 · 推荐走「${fb.expectedChinese}」",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = amber,
                    modifier = Modifier.weight(1f),
                )
                if (fb.stepNote?.source == StepNoteSource.ORIGINAL_VOICE) {
                    StatusPill("黄丹青原声", color = amber)
                }
            }
            Text(
                fb.stepNote?.summary ?: "棋盘箭头已标出本步优先未默的课程变招，请按箭头落子。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = scheme.onSurface,
            )
        }
    }

    // 8. 默认零剧透等待引导卡片
    if (!shownAnySpecial) {
        val sideLabel = if (snap.userSide == Side.RED) "红" else "黑"
        QuizInfoCard(
            accent = if (snap.phase == QuizPhase.OPPONENT_TURN) indigo else emerald,
            title = if (snap.phase == QuizPhase.OPPONENT_TURN) "对手应着中…" else "全讲全局默写 · 执$sideLabel",
            body = if (snap.phase == QuizPhase.OPPONENT_TURN) {
                "对手将按本讲课程自动走出尚未默通的应法。"
            } else {
                "走中本讲当前局面的任意有效变招都会自动识别并顺畅推进，不必拘泥单一分支顺序。"
            },
        )
    }
}

@Composable
private fun VariationFinishedCard(
    snap: TreeQuizSnapshot,
    emerald: Color,
    crimson: Color,
    indigo: Color,
    onNextFork: () -> Unit,
    onStudyVariation: (CourseVariation) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val fb = snap.feedback as? QuizFeedback.VariationCompleted
    val primaryVar = fb?.variations?.firstOrNull() ?: snap.lastMatchedVars.firstOrNull()
    val nature = remember(primaryVar?.explanation, snap.userSide) {
        VariationNature.parseForSide(primaryVar?.explanation, snap.userSide)
    }
    val natColor = variationNatureColor(nature)
    val gist = remember(primaryVar?.explanation) { VariationNature.gistText(primaryVar?.explanation) }
    val cleanQuote = remember(primaryVar?.quote) {
        primaryVar?.quote?.takeIf { it.isNotBlank() }?.let { CourseTranscriptSanitizer.sanitize(it) }.orEmpty()
    }
    val remainingCount = (snap.totalTestableCount - snap.passedCount).coerceAtLeast(0)
    val ctaFg = if (crimson.luminance() > 0.52f) Color(0xFF1F120E) else Color.White
    val shape = RoundedCornerShape(18.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.96f))
            .border(1.dp, emerald.copy(alpha = 0.50f), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusPill(
                text = if (fb?.wasReplay == true) "本路重练完成" else "✓ 本变默通 (${snap.passedCount}/${snap.totalTestableCount})",
                color = emerald,
            )
            if (primaryVar != null && nature != VariationNature.UNKNOWN) {
                StatusPill("${nature.badge}${nature.shortLabel}", color = natColor)
            }
            Spacer(Modifier.weight(1f))
            if (fb?.lastMoveNote?.source == StepNoteSource.ORIGINAL_VOICE) {
                StatusPill("黄丹青原声", color = crimson)
            }
        }

        if (primaryVar != null) {
            Text(
                primaryVar.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (fb?.endedByOpponentMoveChinese != null) {
            Text(
                "对手应以「${fb.endedByOpponentMoveChinese}」，本路变招演示完成。",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = indigo,
            )
        }

        val summaryText = fb?.lastMoveNote?.summary?.takeIf { it.isNotBlank() }
            ?: gist.takeIf { it.isNotBlank() }
            ?: cleanQuote.takeIf { it.isNotBlank() }
        if (!summaryText.isNullOrBlank()) {
            Text(
                summaryText,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Button(
            onClick = onNextFork,
            colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(YiJieIcons.Play, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "考下一路未默变招（还剩 $remainingCount 变）→",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (primaryVar != null) {
            OutlinedButton(
                onClick = { onStudyVariation(primaryVar) },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("去棋盘精读本变详解 ›", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun GroupFinishedCard(
    snap: TreeQuizSnapshot,
    emerald: Color,
    crimson: Color,
    onNextGroup: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ctaFg = if (crimson.luminance() > 0.52f) Color(0xFF1F120E) else Color.White
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.96f))
            .border(1.dp, emerald.copy(alpha = 0.55f), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatusPill("第 ${snap.treeIndex + 1}/${snap.forest.trees.size} 组局面已全通 ✓", color = emerald)
        Text(
            "本组所有可考变招已全部默通（累计 ${snap.passedCount}/${snap.totalTestableCount} 变），点击进入本讲下一组初始局面。",
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = scheme.onSurface,
        )
        Button(
            onClick = onNextGroup,
            colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "进入本讲下一组局面（第 ${snap.treeIndex + 2}/${snap.forest.trees.size} 组）→",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AllPassedSummaryCard(
    lesson: CourseLesson,
    lessonVars: List<CourseVariation>,
    snap: TreeQuizSnapshot,
    elapsedMs: Long,
    fsrsAdded: Boolean,
    collecting: Boolean,
    emerald: Color,
    crimson: Color,
    indigo: Color,
    onAddFsrs: () -> Unit,
    onSwitchSide: () -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val sideLabel = if (snap.userSide == Side.RED) "红" else "黑"
    val oppLabel = if (snap.userSide == Side.RED) "黑" else "红"
    val btnFg = if (emerald.luminance() > 0.52f) Color(0xFF1F120E) else Color.White

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.96f))
            .border(1.2.dp, emerald.copy(alpha = 0.60f), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusPill("🎉 第${lesson.number}讲全局默写通关！", color = emerald)
            Spacer(Modifier.weight(1f))
            Text(
                "用时 ${OpeningLogic.durationText(elapsedMs)}",
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("本轮默通", "${snap.passedCount}/${snap.totalTestableCount} 变", emerald, Modifier.weight(1f))
            MetricBox("失误次数", "${snap.totalWrongCount} 次", if (snap.totalWrongCount == 0) emerald else crimson, Modifier.weight(1f))
            MetricBox("使用提示", "${snap.hintCount} 次", indigo, Modifier.weight(1f))
        }

        if (snap.mode == TreeQuizMode.USER_GOOD_ONLY && snap.filteredBadVarCount > 0) {
            Text(
                "本轮为「只考我方正着」模式，已默通全部 ${snap.totalTestableCount} 条我方正着变招（已略 ${snap.filteredBadVarCount} 条我方反例/陷阱演示）；单讲全满需在「全讲全量」模式下补全剩余反例。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = scheme.onSurfaceVariant,
            )
        }

        if (snap.skippedOnePlyCount > 0) {
            Text(
                "注：执$sideLabel 已自动跳过 ${snap.skippedOnePlyCount} 条仅红方单步演示；切换执$oppLabel 可默写全讲 ${lessonVars.size} 变。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = scheme.onSurfaceVariant,
            )
        }

        // 非污染 FSRS 可选入口：仅由用户主动确认收入错步变招（或全讲巩固）
        OutlinedButton(
            onClick = onAddFsrs,
            enabled = !fsrsAdded && !collecting,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val label = when {
                fsrsAdded -> "✓ 已收入 FSRS 抗遗忘复习"
                collecting -> "正在收入 FSRS 复习…"
                snap.wrongVarIds.isNotEmpty() -> "将本讲错步变招（${snap.wrongVarIds.size} 变）收入 FSRS 复习"
                else -> "全通零失误！可选将本讲收入 FSRS 巩固"
            }
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onSwitchSide,
                colors = ButtonDefaults.buttonColors(containerColor = emerald, contentColor = btnFg),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("换执${oppLabel}再考", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            OutlinedButton(
                onClick = onRestart,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("再默一遍", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            OutlinedButton(
                onClick = onExit,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("返回工作台", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        Text(label, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun QuizInfoCard(accent: Color, title: String, body: String) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accent.copy(alpha = 0.09f))
            .border(1.dp, accent.copy(alpha = 0.36f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accent)
        Text(body, fontSize = 13.sp, lineHeight = 19.sp, color = scheme.onSurface)
    }
}
