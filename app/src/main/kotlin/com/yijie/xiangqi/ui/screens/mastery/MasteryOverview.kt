package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.data.user.DrillBatch
import com.yijie.xiangqi.data.user.MasterySnapshot
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.training.mastery.RankModel
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** 段位总览：认证段位、五维雷达、进阶路线、练习热力日历。 */
@Composable
internal fun MasteryOverview(
    snapshot: MasterySnapshot?,
    settings: Settings?,
    onOpenExams: () -> Unit,
    onOpenMistakes: () -> Unit,
    onDrill: (DrillRequest) -> Unit,
) {
    val graph = LocalDataGraph.current
    val due by remember { graph.training.observeDueCount() }.collectAsState(0)
    val fresh by remember { graph.training.observeNewCount() }.collectAsState(0)
    val today by remember { graph.training.observeToday() }.collectAsState(null)
    val mistakes by remember { graph.training.observeOpenMistakes() }.collectAsState(emptyList())
    val streak by produceState(0, today) { value = runCatching { graph.training.streak() }.getOrDefault(0) }
    val goal = settings?.dailyGoal ?: 30

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (snapshot == null) {
            Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Caption("正在根据复习记录与对局计算五维能力…")
                }
            }
            return@Column
        }
        HeroCard(snapshot, streak, today?.reviews ?: 0, goal, due, mistakes.size, onOpenExams, onOpenMistakes) {
            val s = settings
            val limit = goal.coerceIn(5, 200)
            val dailyNew = s?.dailyNewCardLimit ?: 15
            val mirror = s?.mirrorRandom ?: false
            onDrill(
                DrillRequest(
                    title = "今日复习",
                    loadBatch = { extraNew ->
                        graph.training.dueQueueWithQuota(
                            dailyNewLimit = dailyNew,
                            limit = limit,
                            mirrorRandom = mirror,
                            extraNew = extraNew,
                        )
                    },
                    load = { graph.training.dueQueueWithQuota(dailyNewLimit = dailyNew, limit = limit, mirrorRandom = mirror).items },
                ),
            )
        }
        GrowthCheckupCard(snapshot, settings, onDrill)
        RadarCard(snapshot, settings, onDrill)
        RoadmapCard(snapshot, onOpenExams)
        HeatmapCard(goal, streak, fresh)
        Spacer(Modifier.height(12.dp))
    }
}

/** 一次复习会话请求：标题 + 可选每日新卡配额加载器 + 常规题目加载器（放末位保留尾随 lambda 语法）。 */
internal class DrillRequest(
    val title: String,
    val loadBatch: (suspend (extraNew: Int) -> DrillBatch)? = null,
    val load: suspend () -> List<com.yijie.xiangqi.data.user.ReviewItem>,
)

@Composable
private fun HeroCard(
    s: MasterySnapshot,
    streak: Int,
    todayReviews: Int,
    goal: Int,
    due: Int,
    openMistakes: Int,
    onOpenExams: () -> Unit,
    onOpenMistakes: () -> Unit,
    onReview: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val next = s.currentRank.next
    val progress = MasteryLogic.progressTo(s.radar, next)
    SectionCard("当前段位") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RankSeal(MasteryLogic.sealLabel(s.currentRank), lit = true, size = 76.dp, fontSize = 24.sp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("认证 ${s.currentRank.label}", fontFamily = BrandKaiFamily, fontSize = 24.sp, color = scheme.onSurface)
                Caption("五维评估 ${s.radarRank.label} · 均分 ${s.radar.mean.roundToInt()}")
                Spacer(Modifier.height(8.dp))
                if (next != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("晋${next.label}", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                        Spacer(Modifier.width(8.dp))
                        ThinProgress(progress.toFloat(), Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text("${(progress * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    }
                } else {
                    Caption("已至业9，保持状态！")
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            StatBlock("$streak", "连续打卡(天)", Modifier.weight(1f))
            StatBlock("$todayReviews/$goal", "今日复习", Modifier.weight(1f), accent = if (todayReviews >= goal) Color(0xFF3C8D5A) else scheme.primary)
            StatBlock("$due", "全项到期", Modifier.weight(1f))
            StatBlock("$openMistakes", "未解错题", Modifier.weight(1f).clickable(onClick = onOpenMistakes))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InkButton(if (due > 0) "开始今日复习（$due）" else "练习新卡", Modifier.weight(1f), onClick = onReview)
            if (s.eligibleForExam && next != null) {
                InkButton("报名晋${next.label}考核", Modifier.weight(1f), primary = false, onClick = onOpenExams)
            }
        }
    }
}

@Composable
private fun RadarCard(s: MasterySnapshot, settings: Settings?, onDrill: (DrillRequest) -> Unit) {
    val next = s.currentRank.next
    val req = next?.let(RankModel::requirementFor)
    var selected by rememberSaveable { mutableStateOf<Dimension?>(null) }
    SectionCard("五维能力雷达") {
        RadarChart(
            radar = s.radar,
            target = req?.minScores,
            targetLabel = next?.label,
            selected = selected,
            onSelect = { selected = if (selected == it) null else it },
        )
        Caption("点按维度查看构成与提升方法", Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(8.dp))
        val statuses = if (req != null) MasteryLogic.dimStatus(s.radar, next) else Dimension.entries.map { MasteryLogic.DimStatus(it, s.radar[it], 0.0) }
        statuses.forEach { st ->
            DimensionRow(st, selected == st.dim, req != null) { selected = if (selected == st.dim) null else st.dim }
            if (selected == st.dim) DimensionDetail(st.dim, s, settings, onDrill)
        }
    }
}

@Composable
private fun DimensionRow(st: MasteryLogic.DimStatus, selected: Boolean, hasTarget: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) scheme.primary.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(st.dim.label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface, modifier = Modifier.width(72.dp))
        ThinProgress((st.score / 100.0).toFloat(), Modifier.weight(1f), color = if (!hasTarget || st.met) ink else scheme.tertiary, marker = if (hasTarget) (st.need / 100.0).toFloat() else null)
        Spacer(Modifier.width(8.dp))
        Text(
            if (!hasTarget) "${floor(st.score).toInt()}" else if (st.met) "${floor(st.score).toInt()} ✓" else "${floor(st.score).toInt()} 差${ceil(st.gap).toInt()}",
            style = MaterialTheme.typography.labelMedium,
            color = if (hasTarget && !st.met) scheme.tertiary else scheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
    }
}

@Composable
private fun DimensionDetail(d: Dimension, s: MasterySnapshot, settings: Settings?, onDrill: (DrillRequest) -> Unit) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val scope = rememberCoroutineScope()
    val i = s.inputs
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val rank = settings?.trainingRank ?: s.currentRank.next ?: Rank.L5
    val (desc, how) = when (d) {
        Dimension.OPENING -> "开局覆盖率 ${(i.openingCoverage * 100).roundToInt()}%（按实战遭遇率加权、只计已掌握卡片）" to "在「开局背谱」启用段位套餐并坚持复习。"
        Dimension.TRAPS -> "飞刀保持率 ${(i.trapRetention * 100).roundToInt()}% · 限时正确率 ${(i.trapTimedAccuracy * 100).roundToInt()}%" to "在「飞刀实验室」学习飞刀并做限时快反。"
        Dimension.MIDDLEGAME -> "战术表现分 ${i.tacticPerformance.roundToInt()} · 已做 ${i.tacticAttempts} 题（满 30 题后全额计分）" to "做战术题：按题目难度与对错计算表现分。"
        Dimension.ENDGAME -> "残局通过 ${i.endgamePassed} / ${i.endgameTotal}" to "逐个攻克知识库中的实用残局。"
        Dimension.REVIEW -> "近 ${i.recentAccuracies.size} 局复盘精准度 ${if (i.recentAccuracies.isEmpty()) "—" else "${i.recentAccuracies.average().roundToInt()}%"}" to "在「进阶实战」与陪练对局，赛后自动复盘计分。"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(12.dp),
    ) {
        Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Caption(how)
        msg?.let { Caption(it, color = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (d) {
                Dimension.OPENING -> InkButton("去开局背谱", primary = false) { nav.select(AppTab.OPENINGS) }
                Dimension.TRAPS -> InkButton("去飞刀实验室", primary = false) { nav.select(AppTab.TRAPS) }
                Dimension.REVIEW -> InkButton("去进阶实战", primary = false) { nav.select(AppTab.SPAR) }
                Dimension.MIDDLEGAME, Dimension.ENDGAME -> {
                    val kind = if (d == Dimension.MIDDLEGAME) CardKind.TACTIC else CardKind.ENDGAME
                    val title = if (d == Dimension.MIDDLEGAME) "战术专项" else "残局专项"
                    InkButton(title) {
                        onDrill(DrillRequest(title) { graph.training.drill(setOf(kind), limit = 20, mirrorRandom = settings?.mirrorRandom ?: false) })
                    }
                    InkButton(if (busy) "导入中…" else "从知识库加题", primary = false, enabled = !busy) {
                        busy = true
                        scope.launch {
                            val n = runCatching {
                                withContext(Dispatchers.IO) {
                                    val kb = graph.knowledge()
                                    if (kind == CardKind.TACTIC) {
                                        graph.training.addPuzzles(kb.puzzles(PuzzleKinds.TACTIC, limit = 120) + kb.puzzles(PuzzleKinds.MATE, limit = 60), rank)
                                    } else {
                                        graph.training.addEndgames(kb.endgames(), rank)
                                    }
                                }
                            }
                            msg = n.fold({ if (it > 0) "已加入 $it 道新题" else "知识库题目已全部加入" }, { "导入失败：${it.message}" })
                            busy = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoadmapCard(s: MasterySnapshot, onOpenExams: () -> Unit) {
    val graph = LocalDataGraph.current
    val exams by remember { graph.mastery.observeExams() }.collectAsState(emptyList())
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    SectionCard("阶梯进阶路线图") {
        Rank.entries.forEachIndexed { idx, r ->
            val state = MasteryLogic.stepState(r, s.currentRank, s.radarRank)
            val req = RankModel.requirementFor(r)
            val passedAt = exams.filter { it.passed == true && it.targetRank == r.name }.minOfOrNull { it.finishedAt ?: it.startedAt }
            Row(Modifier.fillMaxWidth()) {
                // 竖向连线 + 印章
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp)) {
                    RankSeal(MasteryLogic.sealLabel(r), lit = state == MasteryLogic.StepState.CERTIFIED, size = 44.dp, fontSize = 14.sp, tilt = -3f)
                    if (idx < Rank.entries.size - 1) {
                        Box(
                            Modifier
                                .width(2.dp)
                                .height(if (state == MasteryLogic.StepState.CURRENT_TARGET) 150.dp else 34.dp)
                                .background(if (state == MasteryLogic.StepState.CERTIFIED) ink.copy(alpha = 0.7f) else scheme.outlineVariant),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).padding(top = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.label, fontFamily = BrandKaiFamily, fontSize = 18.sp, color = scheme.onSurface, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(8.dp))
                        when (state) {
                            MasteryLogic.StepState.CERTIFIED -> StatusPill(if (r == Rank.L5) "起点" else "已认证", color = ink)
                            MasteryLogic.StepState.CURRENT_TARGET -> StatusPill(if (s.eligibleForExam) "可报名考核" else "当前目标", color = scheme.primary)
                            MasteryLogic.StepState.RADAR_REACHED -> StatusPill("能力已达", color = scheme.tertiary)
                            MasteryLogic.StepState.LOCKED -> StatusPill("未解锁", color = scheme.onSurfaceVariant)
                        }
                    }
                    if (passedAt != null) Caption("认证于 ${java.time.Instant.ofEpochMilli(passedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()}")
                    if (req == null) {
                        Caption("入门段位：完成五维训练即可向业6进发")
                    } else if (state == MasteryLogic.StepState.CURRENT_TARGET) {
                        Spacer(Modifier.height(4.dp))
                        MasteryLogic.dimStatus(s.radar, r).forEach { st ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                                Text(st.dim.label.take(2), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.width(30.dp))
                                ThinProgress(st.ratio.toFloat(), Modifier.weight(1f), color = if (st.met) ink else scheme.tertiary, height = 5.dp)
                                Text(
                                    if (st.met) "达标" else "差${ceil(st.gap).toInt()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (st.met) scheme.onSurfaceVariant else scheme.tertiary,
                                    modifier = Modifier.width(40.dp).padding(start = 6.dp),
                                )
                            }
                        }
                        Caption("考核：对阵${r.label}陪练 ${req.examGames} 局（红黑交替），积分 ≥ ${MasteryLogic.formatPoints(req.examPoints)}")
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (s.eligibleForExam) "前往考核 ›" else "查看考核规则 ›",
                            color = scheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpenExams).padding(vertical = 4.dp, horizontal = 2.dp),
                        )
                    } else {
                        Caption(Dimension.entries.joinToString("  ") { "${it.label.take(2)}${req.minScores[it]?.roundToInt() ?: 0}" } + " · 考核 ${req.examGames} 局 ≥${MasteryLogic.formatPoints(req.examPoints)}")
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatmapCard(goal: Int, streak: Int, fresh: Int) {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val weeks = 20
    val stats by remember { graph.training.observeHeatmap(weeks * 7 + 7) }.collectAsState(emptyList())
    val todayDay = remember { LocalDate.now().toEpochDay() }
    val grid = remember(stats, goal) { MasteryLogic.heatmap(stats, todayDay, goal, weeks) }
    val months = remember(grid) { MasteryLogic.monthLabels(grid) }
    var picked by remember { mutableStateOf<MasteryLogic.HeatCell?>(null) }
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val active = grid.flatten().count { !it.future && it.activity > 0 }
    val total = grid.flatten().filter { !it.future }.sumOf { it.reviews }

    SectionCard("每日练习热力日历") {
        Row {
            StatBlock("$streak", "连续天数", Modifier.weight(1f))
            StatBlock("$active", "${weeks} 周活跃天", Modifier.weight(1f))
            StatBlock("$total", "累计复习", Modifier.weight(1f))
            StatBlock("$fresh", "待学新卡", Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val labelW = 18.dp
            val gap = 3.dp
            val cell = ((maxWidth - labelW) / weeks) - gap
            Column {
                Row(Modifier.padding(start = labelW)) {
                    months.forEach { m ->
                        Box(Modifier.width(cell + gap)) {
                            if (m != null) Text(m, fontSize = 9.sp, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row {
                    Column(Modifier.width(labelW)) {
                        listOf("一", "", "三", "", "五", "", "日").forEach { l ->
                            Box(Modifier.height(cell + gap), contentAlignment = Alignment.CenterStart) {
                                Text(l, fontSize = 9.sp, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                    grid.forEach { col ->
                        Column {
                            col.forEach { c ->
                                val color = when {
                                    c.future -> Color.Transparent
                                    c.level == 0 -> scheme.surfaceVariant.copy(alpha = 0.55f)
                                    else -> ink.copy(alpha = listOf(0f, 0.28f, 0.5f, 0.75f, 1f)[c.level])
                                }
                                Box(
                                    Modifier
                                        .padding(end = gap, bottom = gap)
                                        .size(cell)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(color)
                                        .then(
                                            if (c.day == todayDay) Modifier.border(1.5.dp, scheme.primary, RoundedCornerShape(3.dp))
                                            else if (picked?.day == c.day) Modifier.border(1.5.dp, scheme.onSurface, RoundedCornerShape(3.dp))
                                            else Modifier,
                                        )
                                        .clickable(enabled = !c.future) { picked = c },
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val p = picked
            Text(
                if (p == null) "点按格子查看当天详情" else {
                    val d = LocalDate.ofEpochDay(p.day)
                    "${d.monthValue}月${d.dayOfMonth}日 · 复习 ${p.reviews} 题 · 对局 ${p.games} 盘" + if (p.activity >= goal) " · 达成目标" else ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text("少", fontSize = 9.sp, color = scheme.onSurfaceVariant)
            (0..4).forEach { l ->
                Box(
                    Modifier.padding(horizontal = 1.5.dp).size(9.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (l == 0) scheme.surfaceVariant.copy(alpha = 0.55f) else ink.copy(alpha = listOf(0f, 0.28f, 0.5f, 0.75f, 1f)[l])),
                )
            }
            Text("多", fontSize = 9.sp, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("每日目标", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                Caption("一盘对局按 5 题计入当日活跃度")
            }
            RoundIcon("−", enabled = goal > 5) { scope.launch { graph.settings.update { it.copy(dailyGoal = (it.dailyGoal - 5).coerceIn(5, 1000)) } } }
            Text("$goal 题", style = MaterialTheme.typography.titleMedium, color = scheme.primary, modifier = Modifier.padding(horizontal = 10.dp))
            RoundIcon("+", enabled = goal < 500) { scope.launch { graph.settings.update { it.copy(dailyGoal = (it.dailyGoal + 5).coerceIn(5, 1000)) } } }
        }
    }
}

@Composable
internal fun RoundIcon(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(scheme.surfaceVariant.copy(alpha = if (enabled) 0.6f else 0.25f))
            .border(1.dp, scheme.outlineVariant, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 18.sp, color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.4f), fontWeight = FontWeight.Bold)
    }
}
