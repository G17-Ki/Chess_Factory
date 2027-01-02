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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.LocalOpenBoardEditor
import com.yijie.xiangqi.ui.LocalOpenImportHub
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.MasteryProfileChip
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.screens.editor.BoardEditorSeed
import com.yijie.xiangqi.ui.screens.editor.EditorMode
import com.yijie.xiangqi.ui.screens.traps.TrapRole
import com.yijie.xiangqi.ui.screens.traps.cleanTrapTitle
import com.yijie.xiangqi.ui.screens.traps.starsText
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.ConsumeNavRequests
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

    /** 通用骨架速背（七大开局体系主干导读与默写）。 */
    data class Learn(
        val systemId: String? = null,
        val side: Side = Side.RED,
    ) : OpeningsPage

    data class Drill(val scope: DrillScope) : OpeningsPage

    data object Repertoire : OpeningsPage

    data class RevengeDuel(val mistake: MistakeEntity) : OpeningsPage

    data class DailyTrapDuel(val pick: DailyTrapPick) : OpeningsPage
}

@Composable
fun OpeningsScreen(modifier: Modifier = Modifier) {
    val model = rememberOpeningsModel()
    val nav = LocalAppNavigator.current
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
            val found = model.courseVars.firstOrNull { it.id == req.courseVarId }
            if (found != null) {
                nav.open(NavRequest.Course(lessonId = found.lessonId, variationId = found.id))
            } else {
                nav.open(NavRequest.Course())
            }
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
                is OpeningsPage.RevengeDuel -> RevengeDuelPane(
                    model = model,
                    initialMistake = p.mistake,
                    onBack = ::pop,
                    onOpenNextRevenge = { next ->
                        if (stack.size > 1) stack[stack.lastIndex] = OpeningsPage.RevengeDuel(next)
                        else push(OpeningsPage.RevengeDuel(next))
                    },
                    onOpenDailyTrap = {
                        val todayDay = java.time.LocalDate.now().toEpochDay()
                        val pick = DailyTrapSelector.pick(
                            traps = model.highDamageTraps,
                            epochDay = todayDay,
                            tier = model.settings.effectiveDailyTrapTier,
                            recentEntries = model.settings.recentDailyTraps,
                            solvedTodayId = if (model.settings.dailyTrapSolvedDay == todayDay) model.settings.dailyTrapSolvedId else null,
                        )
                        if (pick != null) {
                            if (stack.size > 1) stack[stack.lastIndex] = OpeningsPage.DailyTrapDuel(pick)
                            else push(OpeningsPage.DailyTrapDuel(pick))
                        } else {
                            pop()
                        }
                    },
                )
                is OpeningsPage.DailyTrapDuel -> DailyTrapDuelPane(
                    model = model,
                    pick = p.pick,
                    onBack = ::pop,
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
    val adaptive = LocalAdaptiveLayout.current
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
    val prefs = LocalAppPreferences.current
    val proMode = prefs.proMode
    val openImportHub = LocalOpenImportHub.current
    val openBoardEditor = LocalOpenBoardEditor.current
    val epochDay = remember { java.time.LocalDate.now().toEpochDay() }
    val selectedTier = model.settings.effectiveDailyTrapTier
    val orderedRevenge = remember(model.openMistakes) {
        RevengeMistakePicker.pickOrdered(model.openMistakes, System.currentTimeMillis())
    }
    val topRevenge = orderedRevenge.firstOrNull()
    val dailyTrap = remember(model.highDamageTraps, epochDay, selectedTier, model.settings.recentDailyTraps, model.settings.dailyTrapSolvedDay, model.settings.dailyTrapSolvedId) {
        DailyTrapSelector.pick(
            traps = model.highDamageTraps,
            epochDay = epochDay,
            tier = selectedTier,
            recentEntries = model.settings.recentDailyTraps,
            solvedTodayId = if (model.settings.dailyTrapSolvedDay == epochDay) model.settings.dailyTrapSolvedId else null,
        )
    }
    val dailyTrapSolvedToday = dailyTrap != null &&
        model.settings.dailyTrapSolvedDay == epochDay &&
        model.settings.dailyTrapSolvedId == dailyTrap.trap.id
    val streakAtRisk = DailyDuelLogic.isStreakAtRisk(model.streak, model.today)
    var shareDailyPoster by remember { mutableStateOf<SharePosterPayload?>(null) }

    Column(Modifier.fillMaxSize()) {
        PaneHeader(
            title = "开局背谱",
            subtitle = if (proMode) "七大体系 · 骨架速背 · FSRS 盲背" else "七大体系 · 骨架速背 · 抗遗忘盲背",
            onBack = null,
        ) {
            StatusPill(
                when {
                    streakAtRisk -> "连续 ${model.streak} 天 · 保火种"
                    model.streak > 0 -> "连续 ${model.streak} 天"
                    else -> "今日开练"
                },
                color = if (streakAtRisk) Color(0xFFD97706) else crimson,
            )
            Spacer(Modifier.width(5.dp))
            MasteryProfileChip()
        }
        val cols = adaptive.listColumns.coerceAtLeast(1)
        AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 880.dp) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                DailyDuelCard(
                    revengeMistake = topRevenge,
                    revengeCount = orderedRevenge.size,
                    dailyTrap = dailyTrap,
                    dailyTrapSolvedToday = dailyTrapSolvedToday,
                    selectedTier = selectedTier,
                    onSelectTier = model::setDailyTrapTier,
                    streak = model.streak,
                    streakAtRisk = streakAtRisk,
                    tone = prefs.coachTone,
                    proMode = proMode,
                    due = due,
                    todayNewAvail = todayNewAvail,
                    reviewsDone = done,
                    reviewGoal = goal,
                    hasAnyCards = model.openingTotal() > 0,
                    nextLesson = nextLesson,
                    watchedCount = watchedCount,
                    totalLessons = playableCount,
                    learnedLessonToday = learnedLessonToday,
                    puzzlesToday = puzzlesToday,
                    gamesToday = gamesToday,
                    onStartRevenge = { onOpen(OpeningsPage.RevengeDuel(it)) },
                    onStartDailyTrap = { onOpen(OpeningsPage.DailyTrapDuel(it)) },
                    onShareDailyTrap = { pick ->
                        val challengePos = runCatching { Fen.parse(pick.challengeFen, strict = false) }.getOrNull() ?: return@DailyDuelCard
                        val setupPos = runCatching { Fen.parse(pick.trap.setupFen, strict = false) }.getOrNull() ?: challengePos
                        val expected = pick.expectedMove
                        if (!challengePos.isLegal(expected)) return@DailyDuelCard
                        val after = challengePos.copy().also { it.makeMove(expected) }
                        val baitCn = if (setupPos.isLegal(pick.trap.bait)) Notation.toChinese(setupPos, pick.trap.bait) else null
                        val safeCn = pick.trap.safeMove?.takeIf { setupPos.isLegal(it) }?.let { Notation.toChinese(setupPos, it) }
                        val baitPos = setupPos.copy().also { if (it.isLegal(pick.trap.bait)) it.makeMove(pick.trap.bait) }
                        val refCn = if (baitPos.isLegal(pick.trap.refutation)) Notation.toChinese(baitPos, pick.trap.refutation) else null
                        val expectedCn = Notation.toChinese(challengePos, expected)
                        val quote = if (pick.role == TrapRole.COUNTER) {
                            val verb = if (runCatching { pick.trap.baitCaptures }.getOrDefault(false)) "贪吃" else "误走"
                            if (prefs.coachTone == com.yijie.xiangqi.training.explain.CoachTone.DIRECT) {
                                "看破诱饵！稳走「$expectedCn」彻底化解暗箭，一旦$verb「${baitCn.orEmpty()}」就会吃「${refCn.orEmpty()}」重锤。"
                            } else {
                                "准确识破对手诱饵，以「$expectedCn」稳健化解「${baitCn.orEmpty()}」背后的反击陷阱。"
                            }
                        } else {
                            CoachNarrator.narrateTrap(
                                rawExplanation = pick.trap.explanation,
                                baitCn = baitCn,
                                safeCn = safeCn,
                                refutationCn = refCn,
                                cpDrop = pick.trap.cpDrop,
                                safeTab = false,
                                tone = prefs.coachTone,
                                proMode = proMode,
                                baitCaptures = runCatching { pick.trap.baitCaptures }.getOrDefault(false),
                            ).hook
                        }
                        shareDailyPoster = SharePosterPayload.fromStrike(
                            title = "今日一刀 · ${cleanTrapTitle(pick.trap.name)}",
                            subtitle = "${pick.tier.label} · ${pick.role.tag} · ${starsText(pick.trap.stars)}",
                            sealTitle = "今日已破",
                            sealSubtitle = pick.tier.label,
                            position = after,
                            orientation = pick.userSide,
                            fatalMove = expected,
                            badge = MoveBadge.STRIKE,
                            tags = listOf(
                                pick.tier.label,
                                pick.role.tag,
                                CoachNarrator.cpToShortLoss(pick.trap.cpDrop, pick.trap.cpDrop >= 1200),
                            ),
                            coachQuote = quote,
                            beforePosition = challengePos,
                        )
                    },
                    onReview = {
                        if (model.openingTotal() == 0) onOpen(OpeningsPage.Learn())
                        else onOpen(OpeningsPage.Drill(DrillScope.Due))
                    },
                    onLesson = {
                        if (nextLesson != null) {
                            nav.open(NavRequest.Course(lessonId = nextLesson.id, openLessonDetail = true))
                        } else {
                            nav.open(NavRequest.Course())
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
                            title = "骨架速背",
                            subtitle = "七大体系主干 · 导读默写",
                            color = crimson,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Learn(side = rankSide)) },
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
                cols <= 1 -> items(model.systems, key = { it.system.id }) { s ->
                    SystemRow(
                        summary = s,
                        mastered = s.skeletons.count { l -> skeletonMastered(model, l.id) },
                        onLearn = {
                            onOpen(
                                OpeningsPage.Learn(
                                    systemId = s.system.id,
                                    side = rankSide,
                                ),
                            )
                        },
                        onTree = { onOpen(OpeningsPage.Tree(s.startFen, s.trunk, preferMirror = true)) },
                    )
                }
                else -> items(model.systems.chunked(cols), key = { row -> "sys-${row.first().system.id}" }) { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { s ->
                            SystemRow(
                                summary = s,
                                mastered = s.skeletons.count { l -> skeletonMastered(model, l.id) },
                                onLearn = {
                                    onOpen(
                                        OpeningsPage.Learn(
                                            systemId = s.system.id,
                                            side = rankSide,
                                        ),
                                    )
                                },
                                onTree = { onOpen(OpeningsPage.Tree(s.startFen, s.trunk, preferMirror = true)) },
                                modifier = Modifier.weight(1f),
                                outerPadding = false,
                            )
                        }
                        repeat(cols - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
        }
        }
    }
    shareDailyPoster?.let { payload ->
        SharePosterSheet(payload = payload, onDismiss = { shareDailyPoster = null })
    }
}

/** 任一执方（非镜像卡）已掌握该骨架即算掌握。 */
private fun skeletonMastered(model: OpeningsModel, lineId: Long): Boolean =
    model.cards.lineCards(lineId)
        .filter { !it.mirrored }
        .groupBy { it.userSide }
        .values
        .any { OpeningLogic.progressOf(it).isMastered }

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
private fun SystemRow(
    summary: SystemSummary,
    mastered: Int,
    onLearn: () -> Unit,
    onTree: () -> Unit,
    modifier: Modifier = Modifier,
    outerPadding: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val total = summary.skeletons.size
    Row(
        modifier
            .fillMaxWidth()
            .then(if (outerPadding) Modifier.padding(horizontal = 14.dp, vertical = 4.dp) else Modifier)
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
