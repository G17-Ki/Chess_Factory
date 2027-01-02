package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.data.user.CardSources
import com.yijie.xiangqi.data.user.ReviewItem
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.explain.AnchoredNote
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.training.explain.CourseNotesAnchor
import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.training.explain.CourseTranscriptSanitizer
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.StepNoteSource
import com.yijie.xiangqi.training.explain.StepQuality
import com.yijie.xiangqi.ui.screens.study.CourseBranchOption
import com.yijie.xiangqi.ui.screens.study.CourseBranchTree
import com.yijie.xiangqi.ui.screens.study.ForkOptionChip
import com.yijie.xiangqi.ui.screens.study.PlyBranchSnapshot
import com.yijie.xiangqi.ui.screens.study.VariationNature
import com.yijie.xiangqi.ui.screens.study.variationNatureColor
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.screens.courses.CourseProgressLogic
import com.yijie.xiangqi.ui.screens.courses.LessonTreeQuizEngine
import com.yijie.xiangqi.ui.screens.courses.SiblingMatchResult
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 速背中一步的导读信息。 */
internal data class PlyInfo(
    val chinese: String,
    val games: Int,
    val pct: Double?,
    val name: String?,
    val evalRedAfter: Int?,
    val headline: String,
    val text: String,
    val anchoredNote: AnchoredNote? = null,
)

/** 速背一条线最多导读的半回合数（支持课程 25~32 步深水变化）。 */
internal const val SPRINT_MAX_PLIES = 60

internal fun sprintPlies(line: BookLine): Int = line.moves.size.coerceAtMost(SPRINT_MAX_PLIES)

internal fun buildPlyInfos(
    kb: KnowledgeBase,
    line: BookLine,
    tone: CoachTone = CoachTone.DIRECT,
    proMode: Boolean = false,
    courseVar: CourseVariation? = null,
): List<PlyInfo> {
    val start = Fen.parse(line.startFen, strict = false)
    val moves = OpeningLogic.legalPrefix(line.startFen, line.moves.take(sprintPlies(line)))
    val record = GameRecord.of(start, moves)
    val anchored = courseVar?.let { cv ->
        val notes = kb.courseLesson(cv.lessonId)?.notes
        CourseNotesAnchor.anchor(notes, record.notation, branchPly = cv.branchPly, startSide = start.sideToMove)
    }.orEmpty()
    return moves.mapIndexed { i, m ->
        val before = record.positionAt(i)
        val after = record.positionAt(i + 1)
        val lookBefore = kb.graph.lookup(before)
        val bm = lookBefore?.moves?.firstOrNull { OpeningLogic.canonicalMove(before, it.move) == OpeningLogic.canonicalMove(before, m) }
        val evalBeforeRed = lookBefore?.evalCpRed
        val evalAfterRed = kb.graph.lookup(after)?.evalCpRed
        val sign = if (before.sideToMove == Side.RED) 1 else -1
        val note = anchored[i + 1]
        val comment = CoachNarrator.narrateMove(
            before = before,
            move = m,
            badge = null,
            ctx = EngineContext(
                evalBeforeCp = evalBeforeRed?.let { it * sign },
                evalAfterCp = evalAfterRed?.let { it * sign },
                plannedMoves = moves.subList(i + 1, minOf(i + 6, moves.size)),
                ply = i + 1,
                anchoredNote = note?.text,
            ),
            tone = tone,
            proMode = proMode,
        )
        PlyInfo(
            chinese = record.notation[i],
            games = bm?.games ?: 0,
            pct = bm?.pct,
            name = bm?.name,
            evalRedAfter = evalAfterRed,
            headline = comment.headline,
            text = comment.body,
            anchoredNote = note,
        )
    }
}

/**
 * 通用骨架内容区（嵌入在统一的「学谱与速背」二级页内）：
 * 按体系列出主干骨架与按实战频次解锁的枝叶变例，无重复底部工具条。
 */
@Composable
internal fun SkeletonSprintContent(
    model: OpeningsModel,
    systemId: String?,
    onSystemChange: (String?) -> Unit,
    side: Side,
    onSideChange: (Side) -> Unit,
    onStartSprint: (BookLine, CourseVariation?) -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val summary = model.system(systemId) ?: model.systems.firstOrNull()
    if (summary == null) {
        LoadingBox(model.loadError?.let { "谱库载入失败：$it" } ?: "正在载入开局谱库…", modifier)
        return
    }
    val sideStr = OpeningLogic.sideValue(side)
    fun progress(l: BookLine) = OpeningLogic.progressOf(model.cards.lineCards(l.id).filter { it.userSide == sideStr && !it.mirrored })
    val mastered = summary.skeletons.count { progress(it).isMastered }
    val unlocked = OpeningLogic.unlockedCount(mastered, summary.skeletons.size, summary.deeper.size)
    val shownDeeper = summary.deeper.take((unlocked + 8).coerceAtMost(summary.deeper.size))
    val nextSkeleton = summary.skeletons.firstOrNull { !progress(it).isMastered } ?: summary.skeletons.firstOrNull()

    AdaptiveCenteredBox(modifier.fillMaxWidth(), maxWidth = 880.dp) {
    Column(Modifier.fillMaxSize()) {
        val redAccent = redSideAccent()
        ChipRow(Modifier.padding(vertical = 3.dp)) {
            model.systems.forEach { s ->
                SmallAction(
                    s.system.name,
                    onClick = { onSystemChange(s.system.id) },
                    filled = s.system.id == summary.system.id,
                    color = redAccent,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PillChoice(listOf("执红", "执黑"), if (side == Side.RED) 0 else 1, { onSideChange(if (it == 0) Side.RED else Side.BLACK) })
            Spacer(Modifier.weight(1f))
            SmallAction(
                "速背下一条",
                onClick = { nextSkeleton?.let { onStartSprint(it, null) } },
                icon = OpeningIcons.Skeleton,
                color = redAccent,
                enabled = nextSkeleton != null,
                filled = true,
            )
            SmallAction(
                "星图",
                onClick = { onOpenTree(OpeningsPage.Tree(summary.startFen, summary.trunk, preferMirror = true, orientation = side)) },
                icon = OpeningIcons.Tree,
                color = OpeningColors.Pine,
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "骨架 $mastered/${summary.skeletons.size} · 枝叶解锁 $unlocked/${summary.deeper.size}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    HeatLegend()
                }
            }
            if (summary.system.blurb.isNotBlank()) item { NoteBlock("体系要旨", summary.system.blurb, accent = OpeningColors.Indigo) }
            item { SectionLabel("主干骨架", "3~5 分钟导读 + 默写，掌握后解锁枝叶") }
            items(summary.skeletons, key = { "s${it.id}" }) { l ->
                val snippet = remember(summary.skeletons, l.id) { branchMoveSnippet(l, summary.skeletons) }
                SprintLineRow(l, snippet, progress(l), locked = false, onClick = { onStartSprint(l, null) })
            }
            item {
                SectionLabel(
                    "枝叶变例 · 按实战频次解锁",
                    if (unlocked >= summary.deeper.size) "已全部解锁" else "每掌握 1 条骨架解锁 ${OpeningLogic.UNLOCK_PER_SKELETON} 条",
                )
            }
            if (summary.deeper.isEmpty()) item { NoteBlock(null, "此体系暂无更深的谱线。", accent = OpeningColors.Ochre) }
            items(shownDeeper.withIndex().toList(), key = { "d${it.value.id}" }) { (i, l) ->
                val snippet = remember(shownDeeper, l.id) { branchMoveSnippet(l, shownDeeper) }
                SprintLineRow(
                    l,
                    snippet,
                    progress(l),
                    locked = i >= unlocked,
                    onClick = { if (i < unlocked) onStartSprint(l, null) else model.toast("先掌握更多骨架以解锁此变例") },
                )
            }
            if (shownDeeper.size < summary.deeper.size) {
                item {
                    Text(
                        "…另有 ${summary.deeper.size - shownDeeper.size} 条更冷门的变例，逐步解锁",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
        }
    }
    }
}

@Composable
private fun SectionLabel(title: String, hint: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (hint != null) Text(hint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 同体系多条骨架共享前几步时，定位当前谱线与最相近兄弟线的分叉步，
 * 直接从分叉处附近展示后续着法，让多张卡的差异一眼可辨。
 */
internal fun branchMoveSnippet(line: BookLine, siblings: List<BookLine>, maxShown: Int = 6): String {
    val ch = line.chinese
    if (ch.isEmpty()) return ""
    val maxShared = siblings
        .asSequence()
        .filter { it.id != line.id }
        .maxOfOrNull { other ->
            var k = 0
            val n = minOf(ch.size, other.chinese.size)
            while (k < n && ch[k] == other.chinese[k]) k++
            k
        } ?: 0
    val start = if (maxShared >= 3 && maxShared < ch.size) {
        (maxShared - 1).coerceIn(0, (ch.size - maxShown).coerceAtLeast(0))
    } else {
        0
    }
    return buildString {
        if (start > 0) append("…第${start / 2 + 1}回合 ")
        append(ch.drop(start).take(maxShown).joinToString(" "))
        if (start + maxShown < ch.size) append(" …")
    }
}

@Composable
private fun SprintLineRow(line: BookLine, moveSnippet: String, progress: LineProgress, locked: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.88f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .alpha(if (locked) 0.5f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (locked) {
            Icon(OpeningIcons.Lock, contentDescription = "未解锁", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        } else {
            HeatDot(
                when {
                    progress.total == 0 -> MasteryHeat.UNSEEN
                    progress.isMastered -> MasteryHeat.SOLID
                    progress.started -> MasteryHeat.LEARNING
                    else -> MasteryHeat.NEW
                },
                size = 12.dp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(line.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Text(kindLabel(line.kind), fontSize = 11.sp, color = OpeningColors.Indigo)
            }
            Text(
                moveSnippet,
                fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (progress.total > 0) {
                Spacer(Modifier.height(4.dp))
                ThinProgress(progress.fraction, height = 4.dp)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text("${sprintPlies(line)} 步", fontSize = 12.sp, color = scheme.onSurfaceVariant)
            if (line.games > 0) Text(OpeningLogic.gamesText(line.games), fontSize = 11.sp, color = OpeningColors.Ochre)
        }
    }
}

internal fun kindLabel(kind: String) = when (kind) {
    LineKinds.SKELETON -> "骨架"
    LineKinds.SECTION -> "分段"
    LineKinds.COURSE -> "课程"
    LineKinds.MAINLINE -> "主线"
    LineKinds.PRESET -> "套餐"
    else -> kind
}

private enum class SprintPhase { LEARN, QUIZ, DONE }

/** 一次速背（开局 Tab 便捷包装，委托通用 [SprintSession]）。 */
@Composable
internal fun SprintSession(
    model: OpeningsModel,
    kb: KnowledgeBase,
    line: BookLine,
    side: Side,
    courseVar: CourseVariation? = null,
    initialPly: Int = 0,
    lessonVars: List<CourseVariation> = emptyList(),
    onSwitchCourseVar: ((CourseVariation, Int) -> Unit)? = null,
    onOpenTreeQuiz: ((Side, List<String>) -> Unit)? = null,
    onQuizCompleted: (() -> Unit)? = null,
    onExit: () -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
) = SprintSession(
    graph = model.graph,
    trainingRank = model.settings.trainingRank,
    kb = kb,
    line = line,
    side = side,
    courseVar = courseVar,
    initialPly = initialPly,
    lessonVars = lessonVars,
    blurb = model.system(line.systemId)?.system?.blurb,
    onSwitchCourseVar = onSwitchCourseVar,
    onOpenTreeQuiz = onOpenTreeQuiz,
    onQuizCompleted = onQuizCompleted,
    onToast = model::toast,
    onExit = onExit,
    onOpenTree = onOpenTree,
)

/** 一次速背：导读（逐步讲解战略意图与课程原注）→ 默写（对手自动应着）→ 记入 FSRS；[课程] 与 [开局] 双端复用。 */
@Composable
internal fun SprintSession(
    graph: DataGraph,
    trainingRank: Rank,
    kb: KnowledgeBase,
    line: BookLine,
    side: Side,
    courseVar: CourseVariation? = null,
    initialPly: Int = 0,
    lessonVars: List<CourseVariation> = emptyList(),
    blurb: String? = null,
    onSwitchCourseVar: ((CourseVariation, Int) -> Unit)? = null,
    onOpenTreeQuiz: ((Side, List<String>) -> Unit)? = null,
    onQuizCompleted: (() -> Unit)? = null,
    onToast: (String) -> Unit = {},
    onExit: () -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
) {
    val feedback = LocalGameFeedback.current
    val navigator = LocalAppNavigator.current
    val prefs = LocalAppPreferences.current
    val scope = rememberCoroutineScope()
    val start = remember(line) { Fen.parse(line.startFen, strict = false) }
    val moves = remember(line) { OpeningLogic.legalPrefix(line.startFen, line.moves.take(sprintPlies(line))) }
    val record = remember(line) { GameRecord.of(start, moves) }
    val infos by produceState<List<PlyInfo>?>(null, line, prefs.coachTone, prefs.proMode, courseVar) {
        value = withContext(Dispatchers.Default) { buildPlyInfos(kb, line, prefs.coachTone, prefs.proMode, courseVar) }
    }
    var phase by remember(line) { mutableStateOf(SprintPhase.LEARN) }
    var ply by remember(line, initialPly) { mutableIntStateOf(initialPly.coerceIn(0, moves.size)) }
    val branchTree = remember(lessonVars) { CourseBranchTree(lessonVars) }
    val branchCounts = remember(branchTree, courseVar, phase) {
        if (phase == SprintPhase.LEARN && courseVar != null) branchTree.branchCountByPly(courseVar) else emptyMap()
    }
    val branchSnapshot = remember(branchTree, courseVar, ply, phase) {
        if (phase == SprintPhase.LEARN && courseVar != null) branchTree.snapshot(courseVar, ply) else null
    }
    var autoPlay by remember(line) { mutableStateOf(false) }
    val startedAt = remember(line) { System.currentTimeMillis() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(phase) {
        while (isActive && phase != SprintPhase.DONE) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    // 默写状态
    var quizPly by remember(line) { mutableIntStateOf(0) }
    val wrongAt = remember(line) { mutableStateListOf<Int>() }
    val firstPlayed = remember(line) { HashMap<Int, Move>() }
    val retries = remember(line) { HashMap<Int, Int>() }
    val hinted = remember(line) { HashSet<Int>() }
    val latency = remember(line) { HashMap<Int, Long>() }
    var readyAt by remember(line) { mutableLongStateOf(0L) }
    var hint by remember(line) { mutableStateOf(false) }
    var siblingMatch by remember(line) { mutableStateOf<Pair<String, SiblingMatchResult>?>(null) }
    var siblingAttemptedMove by remember(line) { mutableStateOf<Move?>(null) }
    var lastGood by remember(line) { mutableStateOf<Int?>(null) }
    var finishedMs by remember(line) { mutableLongStateOf(0L) }
    var saved by remember(line) { mutableStateOf<String?>(null) }

    LaunchedEffect(autoPlay, ply, phase) {
        if (autoPlay && phase == SprintPhase.LEARN) {
            delay(2600)
            if (ply < moves.size) {
                feedback.move(record.positionAt(ply), moves[ply])
                ply++
            } else {
                autoPlay = false
            }
        }
    }
    // 默写：对手着法自动走出；轮到用户时开始计时
    LaunchedEffect(phase, quizPly) {
        if (phase != SprintPhase.QUIZ) return@LaunchedEffect
        if (quizPly >= moves.size) {
            finishedMs = System.currentTimeMillis()
            phase = SprintPhase.DONE
            return@LaunchedEffect
        }
        val pos = record.positionAt(quizPly)
        if (pos.sideToMove != side) {
            delay(if (quizPly == 0) 500 else 650)
            feedback.move(pos, moves[quizPly])
            quizPly++
        } else {
            readyAt = System.currentTimeMillis()
            hint = false
            siblingMatch = null
            siblingAttemptedMove = null
        }
    }
    // 完成后写入 FSRS（建卡 + 逐卡判分），据此推进掌握度与解锁，同时回调课程变例进度同步
    LaunchedEffect(phase) {
        if (phase != SprintPhase.DONE || saved != null) return@LaunchedEffect
        scope.launch {
            runCatching {
                val training = graph.training
                training.addLine(line, side, trainingRank, withMirror = false)
                val sideStr = OpeningLogic.sideValue(side)
                val cards = training.observeCardsOfKind(CardKind.OPENING).first()
                    .filter { it.source == CardSources.LINE && it.sourceId == line.id && it.userSide == sideStr && !it.mirrored }
                    .associateBy { it.step }
                var n = 0
                for (i in moves.indices) {
                    val played = firstPlayed[i] ?: continue
                    val card = cards[i] ?: continue
                    training.submit(
                        ReviewItem(card, card.fen, card.acceptedMoves, false, 0.0),
                        playedMove = played.uci,
                        latencyMs = latency[i] ?: 0L,
                        retries = retries[i] ?: 0,
                        usedHint = i in hinted,
                        timedOut = false,
                        cpLoss = null,
                        engineAccepted = false,
                    )
                    n++
                }
                saved = "已记入 FSRS：$n 张卡"
                onQuizCompleted?.invoke()
                onToast("「${line.name}」速背完成，$n 张卡已排入复习")
            }.onFailure {
                onToast("记录失败：${it.message}")
            }
        }
    }

    val userPlies = moves.indices.filter { record.positionAt(it).sideToMove == side }
    val elapsed = ((if (phase == SprintPhase.DONE) finishedMs else now) - startedAt).coerceAtLeast(0)
    val shownPly = when (phase) {
        SprintPhase.LEARN -> ply
        SprintPhase.QUIZ -> quizPly
        SprintPhase.DONE -> moves.size
    }
    val pos = record.positionAt(shownPly)

    val adaptive = LocalAdaptiveLayout.current
    AdaptiveBoardScaffold(
        header = {
            PaneHeader(
                CourseProgressLogic.formatSprintHeaderTitle(
                    isQuiz = phase == SprintPhase.QUIZ,
                    courseVar = courseVar,
                    lessonVars = lessonVars,
                    lineName = line.name,
                    side = side,
                ),
                when (phase) {
                    SprintPhase.LEARN -> "导读 ${ply}/${moves.size} · ${courseVar?.let { "第${it.lessonId.removePrefix("C")}讲" } ?: kindLabel(line.kind)} · 我执${if (side == Side.RED) "红" else "黑"}"
                    SprintPhase.QUIZ -> "默写 · 第 ${userPlies.count { it < quizPly } + 1}/${userPlies.size} 着 · 错 ${wrongAt.size}"
                    SprintPhase.DONE -> "完成 · 一次走对 ${userPlies.size - wrongAt.distinct().size}/${userPlies.size}"
                },
                onExit,
            ) {
                if (courseVar != null) {
                    SmallAction(
                        "看视频",
                        onClick = { navigator.open(NavRequest.Course(lessonId = courseVar.lessonId, variationId = courseVar.id, autoSeek = true)) },
                        icon = YiJieIcons.Play,
                        color = OpeningColors.Indigo,
                    )
                } else {
                    StatusPill(
                        "${OpeningLogic.durationText(elapsed)} / 3–5′",
                        color = if (elapsed > 5 * 60_000) redSideAccent() else OpeningColors.Pine,
                    )
                }
            }
        },
        board = { maxBoard ->
            BoardWithSidebar(maxBoardHeight = maxBoard) { m ->
                val arrows = when {
                    phase == SprintPhase.LEARN && ply < moves.size -> listOf(BoardArrow(moves[ply], ArrowKind.SECONDARY))
                    phase == SprintPhase.QUIZ && hint && quizPly < moves.size -> listOf(BoardArrow(moves[quizPly], ArrowKind.PRIMARY))
                    else -> emptyList()
                }
                val badges = lastGood?.takeIf { phase == SprintPhase.QUIZ && it == quizPly - 1 }?.let { listOf(BoardBadge(moves[it].to, MoveBadge.GOOD)) }.orEmpty()
                XiangqiBoard(
                    position = pos,
                    modifier = m,
                    orientation = side,
                    lastMove = record.lastMoveAt(shownPly),
                    arrows = arrows,
                    badges = badges,
                    selectableSide = if (phase == SprintPhase.QUIZ) side else null,
                    interactive = phase == SprintPhase.QUIZ && quizPly < moves.size && pos.sideToMove == side,
                    state = rememberBoardState(),
                    onSwipe = if (phase == SprintPhase.LEARN) { d -> ply = (ply + d).coerceIn(0, moves.size) } else null,
                    onIllegalMove = { feedback.error() },
                    onMove = { mv ->
                        val expect = moves[quizPly]
                        val i = quizPly
                        if (mv == expect) {
                            if (i !in firstPlayed) firstPlayed[i] = mv
                            siblingMatch = null
                            siblingAttemptedMove = null
                            feedback.move(pos, mv)
                            feedback.success()
                            latency[i] = System.currentTimeMillis() - readyAt
                            lastGood = i
                            quizPly++
                        } else {
                            val sibling = LessonTreeQuizEngine.findSiblingVariationMatchDetail(
                                currentVar = courseVar,
                                lessonVars = lessonVars,
                                playedPrefix = moves.take(quizPly),
                                attemptedMove = mv,
                            )
                            if (sibling != null) {
                                // Cycle 4B/4C（DEC-015/016）：单变默写命中同讲另一路有效兄弟变招，绝不判错，并附单步性质与原声点评
                                siblingMatch = Notation.toChinese(pos, mv) to sibling
                                siblingAttemptedMove = mv
                                if (sibling.quality.isWarning) feedback.warning()
                            } else {
                                if (i !in firstPlayed) firstPlayed[i] = mv
                                siblingMatch = null
                                siblingAttemptedMove = null
                                feedback.error()
                                retries[i] = (retries[i] ?: 0) + 1
                                if (i !in wrongAt) wrongAt += i
                                hint = true
                                hinted += i
                            }
                        }
                    },
                )
            }
        },
        body = {
            MoveListStrip(
                labels = record.notation.take(shownPly),
                currentPly = shownPly,
                onSelectPly = { if (phase == SprintPhase.LEARN) ply = it },
                branchCounts = if (phase == SprintPhase.LEARN) branchCounts else emptyMap(),
            )
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                when (phase) {
                    SprintPhase.LEARN -> LearnNotes(
                        line = line,
                        infos = infos,
                        ply = ply,
                        blurb = blurb,
                        courseVar = courseVar,
                        proMode = prefs.proMode,
                        branchSnapshot = branchSnapshot,
                        onSwitchSibling = onSwitchCourseVar?.let { cb ->
                            { opt: CourseBranchOption -> cb(opt.representative, ply) }
                        },
                        onSwitchNextBranch = onSwitchCourseVar?.let { cb ->
                            { opt: CourseBranchOption ->
                                if (opt.representative.id == courseVar?.id) {
                                    ply = (ply + 1).coerceAtMost(moves.size)
                                } else {
                                    cb(opt.representative, (ply + 1).coerceAtMost(opt.representative.line.moves.size))
                                }
                            }
                        },
                    )
                    SprintPhase.QUIZ -> QuizNotes(
                        hint = hint,
                        expected = moves.getOrNull(quizPly)?.let { record.notation[quizPly] },
                        wrong = wrongAt.isNotEmpty() && hint,
                        siblingMatch = siblingMatch,
                        onOpenTreeQuiz = onOpenTreeQuiz?.let { cb ->
                            {
                                val prefix = buildList {
                                    addAll(moves.take(quizPly).map { it.uci })
                                    siblingAttemptedMove?.let { add(it.uci) }
                                }
                                cb(side, prefix)
                            }
                        },
                    )
                    SprintPhase.DONE -> DoneNotes(line, userPlies, wrongAt.toSet(), record, elapsed, saved)
                }
            }
        },
        footer = {
            ToolBar(Modifier.padding(bottom = 6.dp)) {
                when (phase) {
                    SprintPhase.LEARN -> {
                        ToolButton(YiJieIcons.Prev, "上一步", onClick = { autoPlay = false; ply = (ply - 1).coerceAtLeast(0) }, enabled = ply > 0)
                        ToolButton(if (autoPlay) YiJieIcons.Pause else YiJieIcons.Play, if (autoPlay) "暂停" else "自动", onClick = { autoPlay = !autoPlay })
                        ToolButton(YiJieIcons.Next, "下一步", onClick = {
                            autoPlay = false
                            if (ply < moves.size) { feedback.move(record.positionAt(ply), moves[ply]); ply++ }
                        }, enabled = ply < moves.size)
                        ToolButton(YiJieIcons.Blind, "开始默写", onClick = { autoPlay = false; quizPly = 0; phase = SprintPhase.QUIZ }, selected = ply >= moves.size)
                    }
                    SprintPhase.QUIZ -> {
                        ToolButton(YiJieIcons.Hint, "提示", onClick = {
                            if (quizPly < moves.size && record.positionAt(quizPly).sideToMove == side) {
                                siblingMatch = null
                                siblingAttemptedMove = null
                                hint = true
                                hinted += quizPly
                            }
                        })
                        ToolButton(YiJieIcons.Restart, "重新默写", onClick = {
                            quizPly = 0; wrongAt.clear(); firstPlayed.clear(); retries.clear(); hinted.clear(); latency.clear(); lastGood = null; siblingMatch = null; siblingAttemptedMove = null; hint = false
                        })
                        ToolButton(OpeningIcons.Skeleton, "回看导读", onClick = { phase = SprintPhase.LEARN; ply = quizPly; siblingMatch = null; siblingAttemptedMove = null })
                    }
                    SprintPhase.DONE -> {
                        ToolButton(YiJieIcons.Restart, "再默一遍", onClick = {
                            quizPly = 0; wrongAt.clear(); firstPlayed.clear(); retries.clear(); hinted.clear(); latency.clear(); lastGood = null; siblingMatch = null; siblingAttemptedMove = null; hint = false
                            saved = null; phase = SprintPhase.QUIZ
                        })
                        ToolButton(OpeningIcons.Tree, "星图细看", onClick = { onOpenTree(OpeningsPage.Tree(line.startFen, moves, preferMirror = true, orientation = side)) })
                        ToolButton(YiJieIcons.Check, "返回列表", onClick = onExit)
                    }
                }
            }
        },
        singlePaneBoardHeightProvider = { viewportH ->
            adaptive.singlePaneStudyBoardBudgetDp(viewportH.value, 0.52f, 210f, 380f).dp
        },
        scrollableSinglePane = false,
        scrollableTwoPaneBody = false,
    )
}

@Composable
private fun LearnNotes(
    line: BookLine,
    infos: List<PlyInfo>?,
    ply: Int,
    blurb: String?,
    courseVar: CourseVariation? = null,
    proMode: Boolean = false,
    branchSnapshot: PlyBranchSnapshot? = null,
    onSwitchSibling: ((CourseBranchOption) -> Unit)? = null,
    onSwitchNextBranch: ((CourseBranchOption) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    if (ply == 0) {
        val nature = remember(courseVar?.explanation) { VariationNature.parse(courseVar?.explanation) }
        val courseGist = remember(courseVar?.explanation) { VariationNature.gistText(courseVar?.explanation) }
        val intro = courseGist.takeIf { it.isNotBlank() } ?: line.explanation?.takeIf { it.isNotBlank() } ?: blurb?.takeIf { it.isNotBlank() }
        val header = if (courseVar != null) {
            val natTag = if (nature != VariationNature.UNKNOWN) "${nature.badge} ${nature.shortLabel} · " else ""
            "${natTag}全线 ${sprintPlies(line)} 步（${courseVar.verificationLabel}）"
        } else {
            "导读"
        }
        NoteBlock(header, intro ?: "本线共 ${sprintPlies(line)} 个半回合。逐步点「下一步」或「自动」浏览，每着都附战略意图；看完点「开始默写」。", accent = if (nature != VariationNature.UNKNOWN) variationNatureColor(nature) else OpeningColors.Indigo)
        if (branchSnapshot != null && branchSnapshot.nextBranches.size >= 2 && onSwitchNextBranch != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill("开局 ${branchSnapshot.nextBranches.size} 变", color = crimson)
                branchSnapshot.nextBranches.forEach { opt ->
                    ForkOptionChip(opt = opt, onClick = { onSwitchNextBranch(opt) })
                }
            }
        }
        courseVar?.quote?.takeIf { it.isNotBlank() }?.let { q ->
            val cleaned = remember(q) { CourseTranscriptSanitizer.sanitize(q) }
            if (cleaned.isNotBlank()) NoteBlock("黄老师原话", cleaned, accent = crimson)
        }
        if (intro != null) NoteBlock(null, "逐步浏览后点「开始默写」：对手着法自动走出，你凭记忆走出己方每一着。", accent = OpeningColors.Pine)
        return
    }
    val info = infos?.getOrNull(ply - 1)
    if (info == null) {
        LoadingBox("正在生成讲解…", Modifier.height(80.dp))
        return
    }
    val palette = LocalBoardPalette.current
    val stepNote = remember(line.id, ply) { CourseStepNote.parse(line.comments.getOrNull(ply - 1)) }
    val useAuthoritative = courseVar != null && stepNote != null && stepNote.source != StepNoteSource.PLAIN
    val siblings = branchSnapshot?.siblingsAtPly.orEmpty()

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "${(ply + 1) / 2}. ${if (ply % 2 == 0) "… " else ""}${info.chinese}",
            fontFamily = BrandKaiFamily,
            fontSize = 22.sp,
            color = if (ply % 2 == 1) crimson else scheme.onSurface,
        )
        if (useAuthoritative) {
            val isVoice = stepNote!!.source == StepNoteSource.ORIGINAL_VOICE
            StatusPill(if (isVoice) "黄丹青原声" else "开局承接", color = if (isVoice) crimson else OpeningColors.Pine)
        } else if (info.pct != null && info.games > 0) {
            StatusPill("${OpeningLogic.pctText(info.pct)} · ${OpeningLogic.gamesText(info.games)}", color = OpeningColors.Ochre)
        } else if (courseVar != null) {
            StatusPill("课程深谱", color = OpeningColors.Pine)
        }
        if (courseVar != null && siblings.size >= 2) {
            StatusPill("本步 ${siblings.size} 变", color = scheme.primary)
        }
        if (proMode && info.evalRedAfter != null) {
            StatusPill("红${OpeningLogic.evalText(info.evalRedAfter)}", color = OpeningColors.Indigo)
        }
    }
    if (courseVar != null && siblings.size >= 2 && onSwitchSibling != null) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            siblings.forEach { opt ->
                ForkOptionChip(opt = opt, onClick = { onSwitchSibling(opt) })
            }
        }
    }
    if (!info.name.isNullOrBlank()) {
        Text("定式：${info.name}", fontSize = 12.sp, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp))
    }
    if (useAuthoritative) {
        val note = stepNote!!
        val isVoice = note.source == StepNoteSource.ORIGINAL_VOICE
        val accent = if (isVoice) crimson else OpeningColors.Pine
        val detail = note.detail?.takeIf { it.isNotBlank() && it != note.summary }
        var expandDetail by remember(line.id, ply, proMode) { mutableStateOf(proMode) }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(accent.copy(alpha = 0.08f))
                .border(1.dp, accent.copy(alpha = 0.32f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                if (isVoice) "黄丹青原声精讲" else "开局承接要点",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
            Text(
                note.summary,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
            )
            if (detail != null) {
                Text(
                    if (expandDetail) "收起详细棋理与后续步骤 ▴" else "展开详细棋理与后续步骤 ▾",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { expandDetail = !expandDetail }
                        .padding(vertical = 2.dp),
                )
                if (expandDetail) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface,
                        lineHeight = 20.sp,
                    )
                }
            }
        }
    } else {
        line.comments.getOrNull(ply - 1)?.takeIf { it.isNotBlank() }?.let { comment ->
            NoteBlock("黄老师注解", comment, accent = crimson)
        }
        NoteBlock(info.headline, info.text, accent = OpeningColors.Pine)
        info.anchoredNote?.let { note ->
            val noteTitle = if (note.heading.isNotBlank()) "黄老师讲义要点 · ${note.heading}" else "黄老师讲义要点"
            NoteBlock(noteTitle, note.text, accent = crimson)
        }
        if (ply == 1 && !line.explanation.isNullOrBlank()) NoteBlock("布局要旨", line.explanation!!, accent = OpeningColors.Indigo)
    }
}

@Composable
private fun QuizNotes(
    hint: Boolean,
    expected: String?,
    wrong: Boolean,
    siblingMatch: Pair<String, SiblingMatchResult>? = null,
    onOpenTreeQuiz: (() -> Unit)? = null,
) {
    when {
        expected == null -> Unit
        siblingMatch != null -> {
            val scheme = MaterialTheme.colorScheme
            val (chinese, detail) = siblingMatch
            val q = detail.quality
            val accent = when (q) {
                StepQuality.MISTAKE -> redSideAccent()
                StepQuality.CAUTION -> OpeningColors.Ochre
                StepQuality.GOOD, StepQuality.PRINCIPLE -> OpeningColors.Pine
                else -> OpeningColors.Indigo
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.11f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${q.icon} 兄弟变招 · ${q.label}（不计错）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.weight(1f),
                    )
                    if (detail.stepNote?.source == StepNoteSource.ORIGINAL_VOICE) {
                        StatusPill("黄丹青原声", color = accent)
                    }
                }
                Text(
                    "「$chinese」是本讲另一路变招（${q.icon} ${q.label}），不计错！",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 19.sp,
                    color = scheme.onSurface,
                )
                detail.stepNote?.summary?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(
                        note,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onOpenTreeQuiz != null) {
                    OutlinedButton(
                        onClick = onOpenTreeQuiz,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text("切换全讲全局默写 →", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        wrong -> NoteBlock("走错了", "正着是「$expected」（棋盘上的箭头）。请走出正着继续。", accent = redSideAccent())
        hint -> NoteBlock("提示", "箭头所示即本线着法「$expected」。用过提示的步会以「困难」记分。", accent = OpeningColors.Ochre)
        else -> NoteBlock("默写", "凭记忆走出本线的己方着法；对手着法会自动走出。", accent = OpeningColors.Indigo)
    }
}

@Composable
private fun DoneNotes(line: BookLine, userPlies: List<Int>, wrong: Set<Int>, record: GameRecord, elapsed: Long, saved: String?) {
    val good = userPlies.size - wrong.size
    NoteBlock(
        if (wrong.isEmpty()) "全对！" else "完成",
        "「${line.name}」默写 ${userPlies.size} 着，一次走对 $good 着，用时 ${OpeningLogic.durationText(elapsed)}。" +
            (saved?.let { "\n$it。" } ?: "\n正在写入复习计划…"),
        accent = if (wrong.isEmpty()) OpeningColors.Pine else OpeningColors.Ochre,
    )
    if (wrong.isNotEmpty()) {
        NoteBlock(
            "需加强",
            wrong.sorted().joinToString("、") { "第${(it + 2) / 2}回合 ${record.notation[it]}" } + "：已按「重来」记分，会更早出现在盲背中。",
            accent = redSideAccent(),
        )
    }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("全线：", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(record.notation.joinToString(" "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(4.dp))
    Text(
        "提示：掌握（稳定度 ≥ 2 天）的骨架越多，解锁的枝叶变例越深。",
        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Normal,
        modifier = Modifier.padding(horizontal = 18.dp),
    )
}
