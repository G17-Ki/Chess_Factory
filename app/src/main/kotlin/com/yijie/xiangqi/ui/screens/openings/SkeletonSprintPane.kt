package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.data.user.CardSources
import com.yijie.xiangqi.data.user.ReviewItem
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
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
)

/** 速背一条线最多导读的半回合数（支持课程 25~32 步深水变化）。 */
internal const val SPRINT_MAX_PLIES = 40

internal fun sprintPlies(line: BookLine): Int = line.moves.size.coerceAtMost(SPRINT_MAX_PLIES)

internal fun buildPlyInfos(kb: KnowledgeBase, line: BookLine): List<PlyInfo> {
    val start = Fen.parse(line.startFen, strict = false)
    val moves = OpeningLogic.legalPrefix(line.startFen, line.moves.take(sprintPlies(line)))
    val record = GameRecord.of(start, moves)
    return moves.mapIndexed { i, m ->
        val before = record.positionAt(i)
        val after = record.positionAt(i + 1)
        val lookBefore = kb.graph.lookup(before)
        val bm = lookBefore?.moves?.firstOrNull { OpeningLogic.canonicalMove(before, it.move) == OpeningLogic.canonicalMove(before, m) }
        val evalBeforeRed = lookBefore?.evalCpRed
        val evalAfterRed = kb.graph.lookup(after)?.evalCpRed
        val sign = if (before.sideToMove == Side.RED) 1 else -1
        val ex = MotifExplainer.explain(
            before, m,
            EngineContext(evalBeforeCp = evalBeforeRed?.let { it * sign }, evalAfterCp = evalAfterRed?.let { it * sign }),
        )
        PlyInfo(
            chinese = record.notation[i],
            games = bm?.games ?: 0,
            pct = bm?.pct,
            name = bm?.name,
            evalRedAfter = evalAfterRed,
            headline = ex.headline,
            text = ex.text,
        )
    }
}

/**
 * 骨架速背：按体系列出骨架主干（6 条左右）与按实战频次排序的枝叶变例；
 * 掌握骨架（FSRS 稳定度 ≥ 2 天）后逐层解锁更深的变例。
 */
@Composable
internal fun SkeletonSprintPane(
    model: OpeningsModel,
    page: OpeningsPage.Sprint,
    onBack: () -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
    onOpenCourse: (String?, Side) -> Unit = { _, _ -> },
) {
    var systemId by remember(page) { mutableStateOf(page.systemId) }
    var side by remember(page) { mutableStateOf(page.side) }
    var active by remember(page) { mutableStateOf<Pair<BookLine, CourseVariation?>?>(null) }
    val listState = rememberLazyListState()
    val summary = model.system(systemId) ?: model.systems.firstOrNull()
    val kb = model.kb
    if (kb == null || summary == null) {
        Column(Modifier.fillMaxSize()) {
            PaneHeader("骨架速背", null, onBack)
            LoadingBox(model.loadError?.let { "谱库载入失败：$it" } ?: "正在载入开局谱库…")
        }
        return
    }
    val running = active
    if (running != null) {
        SprintSession(model, kb, running.first, side, courseVar = running.second, onExit = { active = null }, onOpenTree = onOpenTree)
        return
    }
    val nav = LocalAppNavigator.current
    val sideStr = OpeningLogic.sideValue(side)
    fun progress(l: BookLine) = OpeningLogic.progressOf(model.cards.lineCards(l.id).filter { it.userSide == sideStr && !it.mirrored })
    val mastered = summary.skeletons.count { progress(it).isMastered }
    val unlocked = OpeningLogic.unlockedCount(mastered, summary.skeletons.size, summary.deeper.size)
    val shownDeeper = summary.deeper.take((unlocked + 8).coerceAtMost(summary.deeper.size))
    val featuredCourse = remember(summary.courseVars) {
        summary.courseVars
            .sortedWith(compareByDescending<CourseVariation> { it.verification == "video" }.thenByDescending { it.line.moves.size })
            .take(5)
    }

    Column(Modifier.fillMaxSize()) {
        PaneHeader("骨架速背 · ${summary.system.name}", "骨架已掌握 $mastered/${summary.skeletons.size} · 枝叶已解锁 $unlocked/${summary.deeper.size}", onBack)
        ChipRow(Modifier.padding(vertical = 4.dp)) {
            model.systems.forEach { s ->
                SmallAction(s.system.name, onClick = { systemId = s.system.id }, filled = s.system.id == summary.system.id, color = OpeningColors.Vermilion)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("我执", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
                    PillChoice(listOf("红方", "黑方"), if (side == Side.RED) 0 else 1, { side = if (it == 0) Side.RED else Side.BLACK })
                    Spacer(Modifier.weight(1f))
                    HeatLegend()
                }
            }
            if (summary.system.blurb.isNotBlank()) item { NoteBlock("体系要旨", summary.system.blurb, accent = OpeningColors.Indigo) }
            item { SectionLabel("主干骨架", "3~5 分钟导读 + 默写，掌握后解锁枝叶") }
            items(summary.skeletons, key = { "s${it.id}" }) { l ->
                SprintLineRow(l, progress(l), locked = false, onClick = { active = l to null })
            }
            if (summary.courseVars.isNotEmpty()) {
                item {
                    SectionLabel(
                        "课程深谱 · 布局一点通（${summary.courseVars.size} 条）",
                        "免解锁 · 最深 ${summary.courseVars.maxOf { it.line.moves.size }} 步",
                    )
                }
                items(featuredCourse, key = { "cv${it.id}" }) { v ->
                    CourseVariationRow(
                        v = v,
                        progress = progress(v.line),
                        onSprint = { active = v.line to v },
                        onVideo = { nav.open(NavRequest.Study(lessonId = v.lessonId, variationId = v.id, autoSeek = true)) },
                        onTree = {
                            onOpenTree(
                                OpeningsPage.Tree(
                                    startFen = v.line.startFen,
                                    moves = v.line.moves,
                                    cursor = v.line.moves.size,
                                    preferMirror = OpeningLogic.inferPreferMirror(v.line.startFen, v.line.moves),
                                    orientation = side,
                                ),
                            )
                        },
                    )
                }
                if (summary.courseVars.size > featuredCourse.size) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                            SmallAction(
                                "查看本体系全部 ${summary.courseVars.size} 条课程深谱 ›",
                                onClick = { onOpenCourse(summary.system.id, side) },
                                color = OpeningColors.Vermilion,
                            )
                        }
                    }
                }
            }
            item {
                SectionLabel(
                    "枝叶变例 · 按实战频次解锁",
                    if (unlocked >= summary.deeper.size) "已全部解锁" else "每掌握 1 条骨架解锁 ${OpeningLogic.UNLOCK_PER_SKELETON} 条",
                )
            }
            if (summary.deeper.isEmpty()) item { NoteBlock(null, "此体系暂无更深的谱线。", accent = OpeningColors.Ochre) }
            items(shownDeeper.withIndex().toList(), key = { "d${it.value.id}" }) { (i, l) ->
                SprintLineRow(l, progress(l), locked = i >= unlocked, onClick = { if (i < unlocked) active = l to null else model.toast("先掌握更多骨架以解锁此变例") })
            }
            if (shownDeeper.size < summary.deeper.size) {
                item {
                    Text(
                        "…另有 ${summary.deeper.size - shownDeeper.size} 条更冷门的变例，逐步解锁",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
        ToolBar(Modifier.padding(bottom = 6.dp)) {
            val next = summary.skeletons.firstOrNull { !progress(it).isMastered } ?: summary.skeletons.firstOrNull()
            ToolButton(OpeningIcons.Skeleton, "速背下一条", onClick = { next?.let { active = it to null } }, enabled = next != null)
            ToolButton(OpeningIcons.Tree, "体系星图", onClick = {
                onOpenTree(OpeningsPage.Tree(summary.startFen, summary.trunk, preferMirror = true, orientation = side))
            })
            if (summary.courseVars.isNotEmpty()) {
                ToolButton(YiJieIcons.Study, "课程深谱", onClick = { onOpenCourse(summary.system.id, side) })
            }
            ToolButton(YiJieIcons.Flip, if (side == Side.RED) "改执黑" else "改执红", onClick = { side = side.opponent })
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

@Composable
private fun SprintLineRow(line: BookLine, progress: LineProgress, locked: Boolean, onClick: () -> Unit) {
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
                Text(line.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Text(kindLabel(line.kind), fontSize = 11.sp, color = OpeningColors.Indigo)
            }
            Text(
                line.chinese.take(6).joinToString(" ") + if (line.chinese.size > 6) " …" else "",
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

/** 一次速背：导读（逐步讲解战略意图与课程原注）→ 默写（对手自动应着）→ 记入 FSRS。 */
@Composable
internal fun SprintSession(
    model: OpeningsModel,
    kb: KnowledgeBase,
    line: BookLine,
    side: Side,
    courseVar: CourseVariation? = null,
    onExit: () -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
) {
    val feedback = LocalGameFeedback.current
    val navigator = LocalAppNavigator.current
    val start = remember(line) { Fen.parse(line.startFen, strict = false) }
    val moves = remember(line) { OpeningLogic.legalPrefix(line.startFen, line.moves.take(sprintPlies(line))) }
    val record = remember(line) { GameRecord.of(start, moves) }
    val infos by produceState<List<PlyInfo>?>(null, line) { value = withContext(Dispatchers.Default) { buildPlyInfos(kb, line) } }
    var phase by remember(line) { mutableStateOf(SprintPhase.LEARN) }
    var ply by remember(line) { mutableIntStateOf(0) }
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
        }
    }
    // 完成后写入 FSRS（建卡 + 逐卡判分），据此推进掌握度与解锁
    LaunchedEffect(phase) {
        if (phase != SprintPhase.DONE || saved != null) return@LaunchedEffect
        model.launch {
            val training = model.graph.training
            training.addLine(line, side, model.settings.trainingRank, withMirror = false)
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
            model.toast("「${line.name}」速背完成，$n 张卡已排入复习")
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

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val boardMax = maxHeight * 0.45f
        Column(Modifier.fillMaxSize()) {
            PaneHeader(
                courseVar?.title ?: line.name,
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
                        onClick = { navigator.open(NavRequest.Study(lessonId = courseVar.lessonId, variationId = courseVar.id, autoSeek = true)) },
                        icon = YiJieIcons.Play,
                        color = OpeningColors.Indigo,
                    )
                } else {
                    StatusPill(
                        "${OpeningLogic.durationText(elapsed)} / 3–5′",
                        color = if (elapsed > 5 * 60_000) OpeningColors.Vermilion else OpeningColors.Pine,
                    )
                }
            }
            BoardWithSidebar(maxBoardHeight = boardMax) { m ->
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
                        if (i !in firstPlayed) firstPlayed[i] = mv
                        if (mv == expect) {
                            feedback.move(pos, mv)
                            feedback.success()
                            latency[i] = System.currentTimeMillis() - readyAt
                            lastGood = i
                            quizPly++
                        } else {
                            feedback.error()
                            retries[i] = (retries[i] ?: 0) + 1
                            if (i !in wrongAt) wrongAt += i
                            hint = true
                            hinted += i
                        }
                    },
                )
            }
            MoveListStrip(
                labels = record.notation.take(shownPly),
                currentPly = shownPly,
                onSelectPly = { if (phase == SprintPhase.LEARN) ply = it },
            )
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                when (phase) {
                    SprintPhase.LEARN -> LearnNotes(line, infos, ply, model.system(line.systemId)?.system?.blurb, courseVar)
                    SprintPhase.QUIZ -> QuizNotes(hint, moves.getOrNull(quizPly)?.let { record.notation[quizPly] }, wrongAt.isNotEmpty() && hint)
                    SprintPhase.DONE -> DoneNotes(line, userPlies, wrongAt.toSet(), record, elapsed, saved)
                }
            }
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
                            if (quizPly < moves.size && record.positionAt(quizPly).sideToMove == side) { hint = true; hinted += quizPly }
                        })
                        ToolButton(YiJieIcons.Restart, "重新默写", onClick = {
                            quizPly = 0; wrongAt.clear(); firstPlayed.clear(); retries.clear(); hinted.clear(); latency.clear(); lastGood = null
                        })
                        ToolButton(OpeningIcons.Skeleton, "回看导读", onClick = { phase = SprintPhase.LEARN; ply = quizPly })
                    }
                    SprintPhase.DONE -> {
                        ToolButton(YiJieIcons.Restart, "再默一遍", onClick = {
                            quizPly = 0; wrongAt.clear(); firstPlayed.clear(); retries.clear(); hinted.clear(); latency.clear(); lastGood = null
                            saved = null; phase = SprintPhase.QUIZ
                        })
                        ToolButton(OpeningIcons.Tree, "星图细看", onClick = { onOpenTree(OpeningsPage.Tree(line.startFen, moves, preferMirror = true, orientation = side)) })
                        ToolButton(YiJieIcons.Check, "返回列表", onClick = onExit)
                    }
                }
            }
        }
    }
}

@Composable
private fun LearnNotes(line: BookLine, infos: List<PlyInfo>?, ply: Int, blurb: String?, courseVar: CourseVariation? = null) {
    if (ply == 0) {
        val intro = courseVar?.explanation?.takeIf { it.isNotBlank() } ?: line.explanation?.takeIf { it.isNotBlank() } ?: blurb?.takeIf { it.isNotBlank() }
        val header = if (courseVar != null) "课程导读 · 全线 ${sprintPlies(line)} 步（${courseVar.verificationLabel}）" else "导读"
        NoteBlock(header, intro ?: "本线共 ${sprintPlies(line)} 个半回合。逐步点「下一步」或「自动」浏览，每着都附战略意图；看完点「开始默写」。", accent = OpeningColors.Indigo)
        courseVar?.quote?.takeIf { it.isNotBlank() }?.let { q ->
            NoteBlock("黄老师原话", q, accent = OpeningColors.Vermilion)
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
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${(ply + 1) / 2}. ${if (ply % 2 == 0) "… " else ""}${info.chinese}", fontFamily = BrandKaiFamily, fontSize = 22.sp, color = if (ply % 2 == 1) palette.redInk else MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(10.dp))
        if (info.pct != null && info.games > 0) StatusPill("${OpeningLogic.pctText(info.pct)} · ${OpeningLogic.gamesText(info.games)}", color = OpeningColors.Ochre)
        else if (courseVar != null) StatusPill("课程深谱", color = OpeningColors.Pine)
        Spacer(Modifier.width(6.dp))
        StatusPill("红${OpeningLogic.evalText(info.evalRedAfter)}", color = OpeningColors.Indigo)
    }
    if (!info.name.isNullOrBlank()) {
        Text("定式：${info.name}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp))
    }
    line.comments.getOrNull(ply - 1)?.takeIf { it.isNotBlank() }?.let { comment ->
        NoteBlock("黄老师注解", comment, accent = OpeningColors.Vermilion)
    }
    NoteBlock("战略意图 · ${info.headline}", info.text, accent = OpeningColors.Pine)
    if (ply == 1 && !line.explanation.isNullOrBlank()) NoteBlock("布局要旨", line.explanation!!, accent = OpeningColors.Indigo)
}

@Composable
private fun QuizNotes(hint: Boolean, expected: String?, wrong: Boolean) {
    when {
        expected == null -> Unit
        wrong -> NoteBlock("走错了", "正着是「$expected」（棋盘上的箭头）。请走出正着继续。", accent = OpeningColors.Vermilion)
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
            accent = OpeningColors.Vermilion,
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
