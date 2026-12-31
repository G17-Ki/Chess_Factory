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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CourseTranscriptSanitizer
import com.yijie.xiangqi.training.explain.StepNoteSource
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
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
@Composable
internal fun CourseTreeQuizPane(
    lesson: CourseLesson,
    lessonVars: List<CourseVariation>,
    userSide: Side,
    launchToken: Int,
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

    val engine = remember(lesson.id, userSide, launchToken, lessonVars.size) {
        LessonTreeQuizEngine(lessonVars, userSide)
    }
    var snap by remember(engine) { mutableStateOf(engine.snapshot()) }
    var lastGoodPly by remember(engine) { mutableStateOf<Int?>(null) }
    var startedAt by remember(engine) { mutableLongStateOf(System.currentTimeMillis()) }
    var nowMs by remember(engine) { mutableLongStateOf(System.currentTimeMillis()) }
    var finishedAt by remember(engine) { mutableLongStateOf(0L) }
    var fsrsAdded by remember(engine) { mutableStateOf(false) }

    val boardState = rememberBoardState()
    val noteScroll = rememberScrollState()

    LaunchedEffect(engine, snap.phase) {
        if (snap.phase == QuizPhase.LESSON_ALL_PASSED && finishedAt == 0L) {
            finishedAt = System.currentTimeMillis()
        }
        while (isActive && snap.phase != QuizPhase.LESSON_ALL_PASSED) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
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

    // 对手自动应着（420~480ms 节奏停顿，含分叉直跳后对手改走另一路的平滑落子）
    LaunchedEffect(engine, snap.phase, snap.path.size, snap.treeIndex) {
        if (snap.phase != QuizPhase.OPPONENT_TURN) return@LaunchedEffect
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
        }
        snap = res.snapshot
    }

    LaunchedEffect(snap.phase, snap.feedback) {
        noteScroll.scrollTo(0)
    }

    val elapsedMs = ((if (snap.phase == QuizPhase.LESSON_ALL_PASSED && finishedAt > 0L) finishedAt else nowMs) - startedAt).coerceAtLeast(0L)
    val fraction = if (snap.totalTestableCount <= 0) 1f else (snap.passedCount.toFloat() / snap.totalTestableCount).coerceIn(0f, 1f)
    val isWaitingInput = snap.phase == QuizPhase.USER_TURN || snap.phase == QuizPhase.ALREADY_PASSED_PROMPT
    val isFinishedCard = snap.phase == QuizPhase.VARIATION_FINISHED || snap.phase == QuizPhase.GROUP_FINISHED || snap.phase == QuizPhase.LESSON_ALL_PASSED

    Column(Modifier.fillMaxSize()) {
        // 顶栏严格零剧透：绝不含变例名、目标招法名或性质徽标
        ScreenHeader(
            title = LessonTreeQuizEngine.formatQuizHeaderTitle(lesson, userSide),
            subtitle = LessonTreeQuizEngine.formatQuizHeaderSubtitle(
                passedCount = snap.passedCount,
                totalTestableCount = snap.totalTestableCount,
                skippedOnePlyCount = snap.skippedOnePlyCount,
                groupIndex = snap.treeIndex,
                groupCount = snap.forest.trees.size,
            ),
            onBack = onExit,
        ) {
            StatusPill(
                text = if (userSide == Side.RED) "执红 ⇄" else "执黑 ⇄",
                color = if (userSide == Side.RED) crimson else indigo,
                modifier = Modifier.clickable(role = Role.Button) {
                    onSwitchSide(userSide.opponent)
                },
            )
            Spacer(Modifier.width(4.dp))
            StatusPill(
                text = "${snap.passedCount}/${snap.totalTestableCount}",
                color = if (snap.phase == QuizPhase.LESSON_ALL_PASSED) emerald else scheme.tertiary,
            )
        }

        // 顶部细进度条
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(50)),
            color = emerald,
            trackColor = scheme.onSurface.copy(alpha = 0.10f),
            drawStopIndicator = {},
        )

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val boardMax = if (isFinishedCard) {
                (maxHeight * 0.42f).coerceIn(190.dp, 260.dp)
            } else {
                (maxHeight * 0.49f).coerceIn(220.dp, 310.dp)
            }
            Column(Modifier.fillMaxSize()) {
                BoardWithSidebar(maxBoardHeight = boardMax) { m ->
                    val arrows = listOfNotNull(snap.hintArrow?.let { BoardArrow(it, ArrowKind.PRIMARY) })
                    val badges = lastGoodPly?.takeIf { it == snap.path.size && !isFinishedCard }
                        ?.let { snap.lastMove?.let { mv -> listOf(BoardBadge(mv.to, MoveBadge.GOOD)) } }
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
                                    lastGoodPly = null
                                    feedback.error()
                                }
                                res.moved != null -> {
                                    feedback.move(prevPos, res.moved)
                                    feedback.success()
                                    lastGoodPly = res.snapshot.path.size
                                    if (res.newlyPassedVarIds.isNotEmpty()) {
                                        persistNewlyPassed(
                                            res.newlyPassedVarIds,
                                            hadWrong = res.snapshot.stepWrongCount > 0,
                                            usedHint = false,
                                        )
                                    }
                                }
                                else -> {
                                    // 善意提示（对称起手或已默通分支）：绝不报刺耳错误音效
                                    lastGoodPly = null
                                }
                            }
                            snap = res.snapshot
                        },
                    )
                }

                // 步数条：仅展示已走步，严格隐藏分叉角标与未来步
                MoveListStrip(
                    labels = snap.notation,
                    currentPly = snap.notation.size,
                    onSelectPly = {},
                    branchCounts = emptyMap(),
                )

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(noteScroll)
                        .padding(horizontal = 14.dp, vertical = 4.dp),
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
                                lastGoodPly = null
                                fsrsAdded = false
                                startedAt = System.currentTimeMillis()
                                finishedAt = 0L
                                snap = engine.restart().snapshot
                            },
                            onExit = onExit,
                        )
                        QuizPhase.GROUP_FINISHED -> GroupFinishedCard(
                            snap = snap,
                            emerald = emerald,
                            crimson = crimson,
                            onNextGroup = {
                                lastGoodPly = null
                                snap = engine.advanceToNextGroup().snapshot
                            },
                        )
                        QuizPhase.VARIATION_FINISHED -> VariationFinishedCard(
                            snap = snap,
                            emerald = emerald,
                            crimson = crimson,
                            indigo = indigo,
                            onNextFork = {
                                lastGoodPly = null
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
                            onConfirmReplay = {
                                val prevPos = snap.currentPosition
                                val res = engine.confirmReplayCompletedBranch()
                                res.moved?.let { feedback.move(prevPos, it) }
                                lastGoodPly = res.snapshot.path.size
                                snap = res.snapshot
                            },
                            onHint = { snap = engine.requestHint().snapshot },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        // 底部精简工具栏
        ToolBar(Modifier.padding(bottom = 6.dp)) {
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
                    lastGoodPly = null
                    fsrsAdded = false
                    startedAt = System.currentTimeMillis()
                    finishedAt = 0L
                    snap = engine.restart().snapshot
                },
            )
            ToolButton(YiJieIcons.Back, "工作台", onClick = onExit)
        }
    }
}

@Composable
private fun ActiveQuizCards(
    snap: TreeQuizSnapshot,
    crimson: Color,
    emerald: Color,
    amber: Color,
    indigo: Color,
    onConfirmReplay: () -> Unit,
    onHint: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var shownAnySpecial = false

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
    val fb = snap.feedback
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

    // 3. 步入纯反例 / 陷阱子树温和提示（绝不红叉判错）
    snap.cautionNotice?.let { notice ->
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
    val nature = remember(primaryVar?.explanation) { VariationNature.parse(primaryVar?.explanation) }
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
