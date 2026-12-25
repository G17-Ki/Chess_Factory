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
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.ConsumeNavRequests
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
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

    data class Sprint(val systemId: String? = null, val side: Side = Side.RED) : OpeningsPage

    /** 课程深谱：黄丹青《布局一点通》47 讲 655 条视频逐帧核验变化，可按体系筛选、导读默写、收录或直达视频。 */
    data class CourseLines(val systemId: String? = null, val side: Side = Side.RED) : OpeningsPage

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
                is OpeningsPage.Sprint -> SkeletonSprintPane(
                    model, p, onBack = ::pop, onOpenTree = ::push,
                    onOpenCourse = { sysId, s -> push(OpeningsPage.CourseLines(sysId, s)) },
                )
                is OpeningsPage.CourseLines -> CourseOpeningsPane(model, p, onBack = ::pop, onOpenTree = ::push)
                is OpeningsPage.Drill -> DrillPane(model, p, onBack = ::pop, onOpenTree = ::push)
                OpeningsPage.Repertoire -> RepertoirePane(
                    model,
                    onBack = ::pop,
                    onOpenTree = ::push,
                    onDrill = { push(OpeningsPage.Drill(it)) },
                )
            }
        }
        MessageBar(model.message, model::dismissMessage, Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp))
    }
}

/* ------------------------------------------------------------------ 首页 */

@Composable
private fun OpeningsHome(model: OpeningsModel, onOpen: (OpeningsPage) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val due = model.openingDue()
    val fresh = model.openingNew()
    val goal = model.settings.dailyGoal.coerceAtLeast(1)
    val done = model.today?.reviews ?: 0
    val correct = model.today?.correct ?: 0
    val rankSide = Side.RED

    Column(Modifier.fillMaxSize()) {
        PaneHeader(
            title = "开局背谱",
            subtitle = "七大体系 · 骨架速背 · FSRS 盲背 · 变例星图",
            onBack = null,
        ) {
            StatusPill(if (model.streak > 0) "连续 ${model.streak} 天" else "今日开练", color = OpeningColors.Vermilion)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item {
                TodayCard(
                    due = due,
                    fresh = fresh,
                    allDue = model.allDue,
                    done = done,
                    correct = correct,
                    goal = goal,
                    onDrill = { onOpen(OpeningsPage.Drill(DrillScope.Due)) },
                )
            }
            item {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        EntryCard(
                            icon = OpeningIcons.Skeleton,
                            title = "骨架速背",
                            text = "3~5 分钟导读主干，默写后按频次解锁枝叶",
                            color = OpeningColors.Vermilion,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Sprint(model.systems.firstOrNull()?.system?.id, rankSide)) },
                        )
                        EntryCard(
                            icon = YiJieIcons.Blind,
                            title = "FSRS 盲背",
                            text = when {
                                due + fresh > 0 -> "到期 $due · 新卡 $fresh，错步即讲即练"
                                model.openingTotal() > 0 -> "今日已清 · 共 ${model.openingTotal()} 张卡，明日再来"
                                else -> "暂无卡片，先在武器库启用套餐"
                            },
                            color = OpeningColors.Indigo,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Drill(DrillScope.Due)) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        EntryCard(
                            icon = OpeningIcons.Tree,
                            title = "变例星图",
                            text = "定式名 · 实战占比 · 评分 · 掌握热力，云库延伸",
                            color = OpeningColors.Pine,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Tree()) },
                        )
                        EntryCard(
                            icon = OpeningIcons.Collect,
                            title = "我的武器库",
                            text = "${model.repertoire.count { !it.pruned }} 条谱线 · ${model.weapons.size} 把秘密武器",
                            color = OpeningColors.Ochre,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(OpeningsPage.Repertoire) },
                        )
                    }
                    if (model.courseVars.isNotEmpty()) {
                        CourseOpeningsBanner(
                            lessonsCount = model.courseLessons.count { it.variationCount > 0 },
                            variationCount = model.courseVars.size,
                            maxPly = model.maxCoursePly(),
                            onClick = { onOpen(OpeningsPage.CourseLines(side = rankSide)) },
                        )
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("开局体系", fontFamily = BrandKaiFamily, fontSize = 19.sp, color = scheme.onBackground, modifier = Modifier.weight(1f))
                    Text("点按速背 · 右侧看星图", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            }
            when {
                model.loadError != null -> item {
                    NoteBlock("谱库载入失败", model.loadError ?: "", accent = OpeningColors.Vermilion)
                }
                model.systems.isEmpty() -> item { LoadingBox("正在载入开局谱库…", Modifier.height(160.dp)) }
                else -> items(model.systems, key = { it.system.id }) { s ->
                    SystemRow(
                        summary = s,
                        mastered = s.skeletons.count { l -> skeletonMastered(model, l.id) },
                        onSprint = { onOpen(OpeningsPage.Sprint(s.system.id, rankSide)) },
                        onTree = { onOpen(OpeningsPage.Tree(s.startFen, s.trunk, preferMirror = true)) },
                    )
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
        ToolBar(Modifier.padding(bottom = 6.dp)) {
            ToolButton(YiJieIcons.Blind, if (due > 0) "盲背 $due" else "盲背", onClick = { onOpen(OpeningsPage.Drill(DrillScope.Due)) })
            ToolButton(OpeningIcons.Skeleton, "速背", onClick = { onOpen(OpeningsPage.Sprint(model.systems.firstOrNull()?.system?.id, rankSide)) })
            ToolButton(OpeningIcons.Tree, "星图", onClick = { onOpen(OpeningsPage.Tree()) })
            ToolButton(OpeningIcons.Collect, "武器库", onClick = { onOpen(OpeningsPage.Repertoire) })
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

@Composable
private fun TodayCard(
    due: Int,
    fresh: Int,
    allDue: Int,
    done: Int,
    correct: Int,
    goal: Int,
    onDrill: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.92f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(role = Role.Button, onClick = onDrill)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("今日待复习", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$due", fontFamily = BrandKaiFamily, fontSize = 40.sp, color = OpeningColors.Vermilion, fontWeight = FontWeight.Bold)
                    Text(" 张开局卡", fontSize = 14.sp, color = scheme.onSurface, modifier = Modifier.padding(bottom = 8.dp))
                }
                Text(
                    "新卡 $fresh · 全部到期 $allDue",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("每日目标", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                Text("$done / $goal", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                Text(
                    if (done > 0) "正确率 ${correct * 100 / done}%" else "今天还没练",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        ThinProgress(done.toFloat() / goal, Modifier.fillMaxWidth(), color = if (done >= goal) OpeningColors.Pine else OpeningColors.Ochre, height = 6.dp)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (done >= goal) "今日目标已达成，可继续巩固。" else "点此开始盲背：走错即显示对手反击与正着讲解。",
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            SmallAction("开始", onClick = onDrill, icon = YiJieIcons.Play, color = OpeningColors.Vermilion, filled = true)
        }
    }
}

@Composable
private fun EntryCard(
    icon: ImageVector,
    title: String,
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .background(color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = 0.35f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(title, fontFamily = BrandKaiFamily, fontSize = 17.sp, color = scheme.onSurface, maxLines = 1)
        }
        Spacer(Modifier.height(6.dp))
        Text(text, fontSize = 12.sp, lineHeight = 16.sp, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun SystemRow(summary: SystemSummary, mastered: Int, onSprint: () -> Unit, onTree: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val total = summary.skeletons.size
    val unlocked = OpeningLogic.unlockedCount(mastered, total, summary.deeper.size)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.9f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), shape)
            .clickable(role = Role.Button, onClick = onSprint)
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(summary.system.name, fontFamily = BrandKaiFamily, fontSize = 17.sp, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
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
                    append("骨架 $mastered/$total · 枝叶 $unlocked/${summary.deeper.size}")
                    if (summary.courseVars.isNotEmpty()) append(" · 课程深谱 ${summary.courseVars.size}")
                    else append(" · 共 ${summary.totalLines} 条")
                },
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
