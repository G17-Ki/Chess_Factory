package com.yijie.xiangqi.ui.screens.openings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.LocalOpenBoardEditor
import com.yijie.xiangqi.ui.LocalOpenImportHub
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.screens.editor.BoardEditorSeed
import com.yijie.xiangqi.ui.screens.editor.EditorMode
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.ConsumeNavRequests
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 学谱与速背二级页的两种模式：课程深谱（默认）｜ 通用骨架。 */
enum class LearnMode { COURSE, SKELETON }

/** 开局 Tab 内的子页面（简单返回栈）。 */
sealed interface OpeningsPage {
    data object Home : OpeningsPage

    /** 变例星图：从 [startFen] 走 [moves]，光标停在 [cursor]。[preferMirror] 决定左右手记谱（炮二平五 / 炮八平五）。 */
    data class Tree(
        val startFen: String = Position.START_FEN,
        val moves: List<Move> = emptyList(),
        val cursor: Int = moves.size,
        val preferMirror: Boolean = true,
        val orientation: Side = Side.RED,
    ) : OpeningsPage

    /** 合并后的学谱与速背：顶部在《布局一点通》与《通用骨架》间切换。 */
    data class Learn(
        val systemId: String? = null,
        val side: Side = Side.RED,
        val mode: LearnMode = LearnMode.COURSE,
        val initialCourseVarId: String? = null,
    ) : OpeningsPage

    data class Drill(val scope: DrillScope) : OpeningsPage

    data object Repertoire : OpeningsPage
}

@Composable
fun OpeningsScreen(modifier: Modifier = Modifier) {
    val model = rememberOpeningsModel()
    val stack = remember { mutableStateListOf<OpeningsPage>(OpeningsPage.Home) }
    val page = stack.last()
    fun push(p: OpeningsPage) {
        if (stack.last() != p) stack.add(p)
    }
    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    BackHandler(enabled = stack.size > 1) { pop() }

    ConsumeNavRequests(AppTab.OPENINGS) { req ->
        if (req !is NavRequest.Opening) return@ConsumeNavRequests
        if (!req.courseVarId.isNullOrBlank()) {
            stack.clear()
            stack.add(OpeningsPage.Home)
            stack.add(
                OpeningsPage.Learn(
                    mode = LearnMode.COURSE,
                    initialCourseVarId = req.courseVarId,
                ),
            )
            return@ConsumeNavRequests
        }
        model.launch {
            var fen = req.startFen
            var moves = req.moves.mapNotNull { Move.parseOrNull(it) }
            var side = Side.RED
            val lineId = req.lineId
            if (lineId != null) {
                val line = withContext(Dispatchers.IO) { model.graph.knowledge().line(lineId) }
                if (line == null) {
                    model.toast("谱库中找不到这条线（#$lineId）")
                } else {
                    side = line.userSide
                    if (moves.isEmpty()) {
                        fen = line.startFen
                        moves = line.moves
                    }
                }
            }
            val legal = OpeningLogic.legalPrefix(fen, moves)
            if (legal.size < moves.size) model.toast("第 ${legal.size + 1} 步起不合法，已定位到合法部分")
            stack.clear()
            stack.add(OpeningsPage.Home)
            stack.add(
                OpeningsPage.Tree(
                    startFen = fen,
                    moves = legal,
                    cursor = (req.cursor ?: legal.size).coerceIn(0, legal.size),
                    preferMirror = OpeningLogic.inferPreferMirror(fen, legal),
                    orientation = side,
                ),
            )
        }
    }

    Box(modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState !is OpeningsPage.Home
                (slideInHorizontally(tween(220)) { w -> if (forward) w / 6 else -w / 6 } + fadeIn(tween(220)))
                    .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(220)) { w -> if (forward) -w / 8 else w / 8 })
            },
            contentKey = { it::class },
            modifier = Modifier.fillMaxSize(),
            label = "openings-page",
        ) { p ->
            when (p) {
                OpeningsPage.Home -> OpeningsHome(model, onOpen = ::push)
                is OpeningsPage.Tree -> OpeningTreePane(model, p, onBack = ::pop)
                is OpeningsPage.Learn -> LearnPane(model, p, onBack = ::pop, onOpenTree = ::push)
                is OpeningsPage.Drill -> DrillPane(model, p, onBack = ::pop, onOpenTree = ::push)
                OpeningsPage.Repertoire -> RepertoirePane(
                    model,
                    onBack = ::pop,
                    onOpenTree = ::push,
                    onDrill = { push(OpeningsPage.Drill(it)) },
                )
            }
        }
        MessageBar(model.message, model::dismissMessage, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}

/* ------------------------------------------------------------------ 首页 */

@Composable
private fun OpeningsHome(model: OpeningsModel, onOpen: (OpeningsPage) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val nav = LocalAppNavigator.current
    val due = model.openingDue()
    val totalNew = model.openingNew()
    val todayNewAvail = model.todayNewOpeningAvailable()
    val learnedNew = model.learnedNewOpeningToday
    val dailyLimit = model.settings.dailyNewCardLimit
    val done = model.today?.reviews ?: 0
    val goal = model.settings.dailyGoal.coerceAtLeast(1)
    val puzzlesToday = model.today?.puzzles ?: 0
    val gamesToday = model.today?.games ?: 0
    val nextLesson = model.nextUnwatchedLesson()
    val playableCount = model.playableLessons().size
    val watchedCount = model.watchedLessonsCount()
    val learnedLessonToday = model.settings.lastLessonWatchedDay == java.time.LocalDate.now().toEpochDay()
    val activeRepertoire = model.repertoire.count { !it.pruned }
    val rankSide = Side.RED
    val crimson = redSideAccent()
    val proMode = LocalAppPreferences.current.proMode
    val openImportHub = LocalOpenImportHub.current
    val openBoardEditor = LocalOpenBoardEditor.current

    Column(Modifier.fillMaxSize()) {
        PaneHeader(
            title = "开局背谱",
            subtitle = if (proMode) "七大体系 · 课程速背 · FSRS 盲背" else "七大体系 · 课程速背 · 抗遗忘盲背",
            onBack = null,
        ) {
            StatusPill(
                if (model.streak > 0) "连续 ${model.streak} 天" else "今日开练",
                color = crimson,
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item {
                TodayPlanCard(
                    due = due,
                    totalNew = totalNew,
                    todayNewAvail = todayNewAvail,
                    learnedNew = learnedNew,
                    dailyLimit = dailyLimit,
                    reviewsDone = done,
                    reviewGoal = goal,
                    hasAnyCards = model.openingTotal() > 0,
                    nextLesson = nextLesson,
                    watchedCount = watchedCount,
                    totalLessons = playableCount,
                    learnedLessonToday = learnedLessonToday,
                    puzzlesToday = puzzlesToday,
                    gamesToday = gamesToday,
                    onReview = {
                        if (model.openingTotal() == 0) onOpen(OpeningsPage.Learn(mode = LearnMode.COURSE))
                        else onOpen(OpeningsPage.Drill(DrillScope.Due))
                    },
                    onLesson = {
                        if (nextLesson != null) {
                            nav.open(NavRequest.Study(lessonId = nextLesson.id))
                        } else {
                            onOpen(OpeningsPage.Learn(mode = LearnMode.COURSE))
                        }
                    },
                    onPuzzles = { nav.open(NavRequest.SparSection(1)) },
                    onSpar = { nav.open(NavRequest.SparSection(0)) },
                )
            }
            item {
                Column(
                    Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MainEntryCard(
                            icon = OpeningIcons.Skeleton,
                            title = "学谱与速背",
                            subtitle = if (model.courseVars.isNotEmpty()) "${playableCount}讲${model.courseVars.size}变 · 导读默写" else "骨架导读 · 逐步默写",
                            color = crimson,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Learn(side = rankSide, mode = LearnMode.COURSE)) },
                        )
                        MainEntryCard(
                            icon = YiJieIcons.Blind,
                            title = if (proMode) "FSRS 盲背" else "抗遗忘盲背",
                            subtitle = when {
                                due > 0 && (totalNew > 0 || learnedNew > 0) -> "开局到期 $due · 新卡 $learnedNew/$dailyLimit"
                                due > 0 -> "开局到期 $due 张"
                                todayNewAvail > 0 -> "新卡 $learnedNew/$dailyLimit · 可学 $todayNewAvail"
                                model.openingTotal() > 0 && (totalNew > 0 || learnedNew > 0) -> "今日已清 · 新卡 $learnedNew/$dailyLimit"
                                model.openingTotal() > 0 -> "今日开局已清"
                                else -> "先收谱线开启记忆"
                            },
                            color = OpeningColors.Indigo,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Drill(DrillScope.Due)) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CompactUtilityCard(
                            icon = OpeningIcons.Tree,
                            title = "变例星图",
                            detail = "胜率与延伸",
                            color = OpeningColors.Pine,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Tree()) },
                        )
                        CompactUtilityCard(
                            icon = OpeningIcons.Collect,
                            title = "我的武器库",
                            detail = "${activeRepertoire}谱 · ${model.weapons.size}武器",
                            color = OpeningColors.Ochre,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Repertoire) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CompactUtilityCard(
                            icon = YiJieIcons.Import,
                            title = "导局抓漏",
                            detail = "UBB / 链接 / PGN",
                            color = OpeningColors.Indigo,
                            modifier = Modifier.weight(1f),
                            onClick = { openImportHub() },
                        )
                        CompactUtilityCard(
                            icon = YiJieIcons.Traps,
                            title = "摆盘查飞刀",
                            detail = "走3步破野路子",
                            color = crimson,
                            modifier = Modifier.weight(1f),
                            onClick = { openBoardEditor(BoardEditorSeed(startMode = EditorMode.WALK_OPENING)) },
                        )
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("开局体系", fontFamily = BrandKaiFamily, fontSize = 19.sp, color = scheme.onBackground, modifier = Modifier.weight(1f))
                    Text("点行学谱 · 右侧星图", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            }
            when {
                model.loadError != null -> item {
                    NoteBlock("谱库载入失败", model.loadError ?: "", accent = crimson)
                }
                model.systems.isEmpty() -> item { LoadingBox("正在载入开局谱库…", Modifier.height(160.dp)) }
                else -> items(model.systems, key = { it.system.id }) { s ->
                    SystemRow(
                        summary = s,
                        mastered = s.skeletons.count { l -> skeletonMastered(model, l.id) },
                        onLearn = {
                            onOpen(
                                OpeningsPage.Learn(
                                    systemId = s.system.id,
                                    side = rankSide,
                                    mode = if (s.courseVars.isNotEmpty()) LearnMode.COURSE else LearnMode.SKELETON,
                                ),
                            )
                        },
                        onTree = { onOpen(OpeningsPage.Tree(s.startFen, s.trunk, preferMirror = true)) },
                    )
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
        }
    }
}

/** 任一执方（非镜像卡）已掌握该骨架即算掌握。 */
private fun skeletonMastered(model: OpeningsModel, lineId: Long): Boolean =
    model.cards.lineCards(lineId)
        .filter { !it.mirrored }
        .groupBy { it.userSide }
        .values
        .any { OpeningLogic.progressOf(it).isMastered }

private data class PlanStep(
    val title: String,
    val detail: String,
    val done: Boolean,
    val ctaLabel: String,
    val onClick: () -> Unit,
)

@Composable
private fun TodayPlanCard(
    due: Int,
    totalNew: Int,
    todayNewAvail: Int,
    learnedNew: Int,
    dailyLimit: Int,
    reviewsDone: Int,
    reviewGoal: Int,
    hasAnyCards: Boolean,
    nextLesson: com.yijie.xiangqi.data.knowledge.CourseLesson?,
    watchedCount: Int,
    totalLessons: Int,
    learnedLessonToday: Boolean,
    puzzlesToday: Int,
    gamesToday: Int,
    onReview: () -> Unit,
    onLesson: () -> Unit,
    onPuzzles: () -> Unit,
    onSpar: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val shape = RoundedCornerShape(22.dp)
    val pendingReview = due + todayNewAvail
    val reviewDone = (hasAnyCards && pendingReview == 0) || reviewsDone >= reviewGoal
    val lessonDone = totalLessons > 0 && (watchedCount >= totalLessons || learnedLessonToday)
    val puzzlesDone = puzzlesToday >= 3
    val gameDone = gamesToday >= 1

    val steps = listOf(
        PlanStep(
            title = "清复习",
            detail = when {
                !hasAnyCards -> "去收首条谱"
                reviewDone -> "已练 $reviewsDone 张"
                due > 0 && todayNewAvail > 0 -> "开局到期 $due · 新 $todayNewAvail"
                due > 0 -> "开局到期 $due 张"
                totalNew > 0 || learnedNew > 0 -> "新卡 $learnedNew/$dailyLimit"
                else -> "今日已清"
            },
            done = reviewDone,
            ctaLabel = when {
                !hasAnyCards -> "开始第 1 步：去学第一条布局谱"
                due > 0 -> "开始第 1 步：清空 $due 张开局复习"
                else -> "开始第 1 步：盲背 $todayNewAvail 张新卡"
            },
            onClick = onReview,
        ),
        PlanStep(
            title = "学新课",
            detail = when {
                nextLesson == null -> "布局一点通"
                watchedCount >= totalLessons && totalLessons > 0 -> "$totalLessons 讲已全学"
                else -> "第${nextLesson.number}讲 · $watchedCount/$totalLessons"
            },
            done = lessonDone,
            ctaLabel = nextLesson?.let { "开始第 2 步：看第${it.number}讲视频" } ?: "开始第 2 步：学《布局一点通》",
            onClick = onLesson,
        ),
        PlanStep(
            title = "练算力",
            detail = "战术 $puzzlesToday/3 题",
            done = puzzlesDone,
            ctaLabel = "开始第 3 步：练 ${(3 - puzzlesToday).coerceAtLeast(1)} 道战术题",
            onClick = onPuzzles,
        ),
        PlanStep(
            title = "打一局",
            detail = if (gameDone) "已打 $gamesToday 局" else "实战 0/1 局",
            done = gameDone,
            ctaLabel = "开始第 4 步：打 1 局陪练",
            onClick = onSpar,
        ),
    )

    val completedCount = steps.count { it.done }
    val nextStep = steps.firstOrNull { !it.done }
    val primaryLabel = nextStep?.ctaLabel ?: "今日 4 步已完成 · 继续盲背巩固"
    val primaryAction = nextStep?.onClick ?: onReview

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.94f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "今日 20 分钟练棋",
                fontFamily = BrandKaiFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                "$completedCount / 4",
                color = if (completedCount == 4) OpeningColors.Pine else crimson,
            )
        }
        Spacer(Modifier.height(8.dp))
        ThinProgress(
            completedCount / 4f,
            Modifier.fillMaxWidth(),
            color = if (completedCount == 4) OpeningColors.Pine else OpeningColors.Ochre,
            height = 5.dp,
        )
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanStepTile(1, steps[0], Modifier.weight(1f))
                PlanStepTile(2, steps[1], Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanStepTile(3, steps[2], Modifier.weight(1f))
                PlanStepTile(4, steps[3], Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        val ctaColor = if (completedCount == 4) OpeningColors.Pine else crimson
        val ctaLum = 0.299f * ctaColor.red + 0.587f * ctaColor.green + 0.114f * ctaColor.blue
        val ctaFg = if (ctaLum > 0.55f) Color(0xFF1A1612) else Color.White
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ctaColor)
                .clickable(role = Role.Button, onClick = primaryAction)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(YiJieIcons.Play, contentDescription = null, tint = ctaFg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                primaryLabel,
                color = ctaFg,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun PlanStepTile(index: Int, step: PlanStep, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val shape = RoundedCornerShape(12.dp)
    val accent = if (step.done) OpeningColors.Pine else scheme.outlineVariant
    Row(
        modifier
            .clip(shape)
            .background(if (step.done) OpeningColors.Pine.copy(alpha = 0.09f) else scheme.surface.copy(alpha = 0.72f))
            .border(1.dp, accent.copy(alpha = if (step.done) 0.4f else 0.45f), shape)
            .clickable(role = Role.Button, onClick = step.onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (step.done) OpeningColors.Pine else crimson.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (step.done) "✓" else "$index",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (step.done) Color.White else crimson,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                step.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
            )
            Text(
                step.detail,
                fontSize = 11.sp,
                color = if (step.done) OpeningColors.Pine else scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MainEntryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .background(color.copy(alpha = 0.09f))
            .border(1.dp, color.copy(alpha = 0.38f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(title, fontFamily = BrandKaiFamily, fontSize = 17.sp, color = scheme.onSurface, maxLines = 1)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompactUtilityCard(
    icon: ImageVector,
    title: String,
    detail: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.9f))
            .border(1.dp, color.copy(alpha = 0.3f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 1)
            Text(detail, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun SystemRow(summary: SystemSummary, mastered: Int, onLearn: () -> Unit, onTree: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val total = summary.skeletons.size
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.9f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), shape)
            .clickable(role = Role.Button, onClick = onLearn)
            .padding(start = 14.dp, top = 11.dp, bottom = 11.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    summary.system.name,
                    fontFamily = BrandKaiFamily,
                    fontSize = 17.sp,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                Text(OpeningLogic.gamesText(summary.system.games), fontSize = 11.sp, color = scheme.onSurfaceVariant)
            }
            if (summary.system.blurb.isNotBlank()) {
                Text(summary.system.blurb, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            ThinProgress(if (total == 0) 0f else mastered.toFloat() / total, Modifier.fillMaxWidth(), color = OpeningColors.Pine)
            Spacer(Modifier.height(4.dp))
            Text(
                buildString {
                    if (summary.courseVars.isNotEmpty()) append("课程 ${summary.courseVars.size} 变 · ")
                    append("骨架 $mastered/$total")
                },
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Box(
            Modifier.padding(start = 6.dp).size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onTree),
            contentAlignment = Alignment.Center,
        ) {
            Icon(OpeningIcons.Tree, contentDescription = "${summary.system.name}星图", tint = OpeningColors.Pine)
        }
    }
}
