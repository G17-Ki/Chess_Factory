package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.data.user.CardSources
import com.yijie.xiangqi.data.user.MasterySnapshot
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.data.user.ReviewItem
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.LocalOpenImportHub
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.screens.spar.PuzzleLogic
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val PineGreen = Color(0xFF3C8D5A)
private val OchreGold = Color(0xFFC2872C)
private val SlateBlue = Color(0xFF4B6B8A)

/**
 * Tab 5「跨盘实战涨棋体检与趋势卡」（位于 HeroCard 正下方）：
 * - 零引擎二次复盘（< 30ms 纯 Kotlin 聚合 `user_games.analysis_json`）；
 * - 严格防污染：仅统计个人陪练/考核与显性认领的外部导入对局，名局库/课程/打谱零混入；
 * - 三档优雅冷启动（0 盘 / 1~2 盘 / >=3 盘）；
 * - 4 个看得见的涨棋指标 + Top 2 大白话弱点 + 一键「3 分钟专治此弱点（6 题）」+ 新中式「涨棋体检战报图」。
 */
@Composable
internal fun GrowthCheckupCard(
    snapshot: MasterySnapshot,
    settings: Settings?,
    onDrill: (DrillRequest) -> Unit,
) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val openImportHub = LocalOpenImportHub.current
    val prefs = LocalAppPreferences.current
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()

    val personalGames by remember { graph.mastery.observePersonalAnalyzedGames(20) }.collectAsState(emptyList())
    val openMistakes by remember { graph.training.observeOpenMistakes() }.collectAsState(emptyList())
    var sharePayload by remember { mutableStateOf<SharePosterPayload?>(null) }

    val insights by produceState<GrowthInsights?>(null, personalGames, openMistakes) {
        value = withContext(Dispatchers.Default) {
            val kb = runCatching { graph.knowledge() }.getOrNull()
            val sysNames = kb?.let { runCatching { it.systems().associate { s -> s.id to s.name } }.getOrNull() }.orEmpty()
            GrowthInsightsAggregator.aggregate(
                games = personalGames,
                openMistakes = openMistakes,
                openingLookup = kb?.let { it.graph::lookup },
                systemNameResolver = { id -> sysNames[id] },
            )
        }
    }

    val data = insights ?: return
    val rank = settings?.trainingRank ?: snapshot.currentRank

    SectionCard("跨盘实战涨棋体检") {
        when (data.stage) {
            GrowthStage.EMPTY -> {
                Text(
                    "还没有你的实战涨棋档案",
                    fontFamily = BrandKaiFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Caption(data.coachSummary(prefs.coachTone, prefs.proMode))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InkButton("去打一局陪练", Modifier.weight(1f)) {
                        nav.open(NavRequest.SparSection(0))
                    }
                    InkButton("导局抓漏", Modifier.weight(1f), primary = false) {
                        openImportHub()
                    }
                }
            }
            GrowthStage.EARLY, GrowthStage.READY -> {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusPill(
                            if (data.stage == GrowthStage.EARLY) "首检 · ${data.totalGames} 盘" else "近 ${data.totalGames} 盘实战",
                            color = crimson,
                        )
                        if (data.stage == GrowthStage.EARLY) {
                            StatusPill("差 ${3 - data.totalGames} 盘看走势", color = OchreGold)
                        } else if (data.blunderDeltaPct != null && data.blunderDeltaPct <= -15) {
                            StatusPill("大漏 ↓${-data.blunderDeltaPct}%", color = PineGreen)
                        }
                    }
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(crimson.copy(alpha = 0.12f))
                            .border(1.dp, crimson.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) {
                                sharePayload = SharePosterPayload.fromGrowthInsights(
                                    insights = data,
                                    currentRank = snapshot.currentRank,
                                    tone = prefs.coachTone,
                                    proMode = prefs.proMode,
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(YiJieIcons.Share, contentDescription = null, tint = crimson, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "晒体检图",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = crimson,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    data.coachSummary(prefs.coachTone, prefs.proMode),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    lineHeight = 20.sp,
                )

                Spacer(Modifier.height(10.dp))
                // 维度 ① & ②：场均大漏对比 + 开局存活回合深度
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val blunderDelta = data.blunderDeltaPct
                    val blunderHeadline = if (data.blundersEarlier != null) {
                        "${GrowthInsights.format1(data.blundersEarlier)} → ${GrowthInsights.format1(data.blundersRecent)}"
                    } else {
                        "${GrowthInsights.format1(data.blundersRecent)} 次/局"
                    }
                    val blunderSub = when {
                        blunderDelta != null && blunderDelta < 0 -> "场均大漏 ↓${-blunderDelta}%"
                        blunderDelta != null && blunderDelta > 0 -> "场均大漏 ↑${blunderDelta}%"
                        prefs.proMode -> "场均大漏（总误 ${GrowthInsights.format1(data.errorsRecent)}）"
                        else -> "场均大漏"
                    }
                    MetricTile(
                        value = blunderHeadline,
                        label = blunderSub,
                        accent = if ((blunderDelta != null && blunderDelta < 0) || data.blundersRecent < 0.5) PineGreen else crimson,
                        modifier = Modifier.weight(1f),
                    )

                    val openRecent = data.openingRoundsRecent
                    val openEarlier = data.openingRoundsEarlier
                    val openHeadline = when {
                        openEarlier != null && openRecent != null -> {
                            val d = (openRecent - openEarlier).roundToInt()
                            val sign = if (d > 0) " (+$d)" else if (d < 0) " ($d)" else ""
                            "第${openEarlier.roundToInt()}→${openRecent.roundToInt()}回$sign"
                        }
                        openRecent != null -> "第 ${openRecent.roundToInt()} 回合"
                        else -> "精准 ${data.accuracyRecent.roundToInt()}%"
                    }
                    val openSub = when {
                        prefs.proMode && !data.topOffBookSystemName.isNullOrBlank() -> "开局存活 · ${data.topOffBookSystemName}"
                        openRecent != null -> "开局存活深度"
                        else -> "平均精准度"
                    }
                    MetricTile(
                        value = openHeadline,
                        label = openSub,
                        accent = if (openEarlier != null && openRecent != null && openRecent >= openEarlier) PineGreen else OchreGold,
                        modifier = Modifier.weight(1f),
                    )
                }

                // 维度 ③：精准度水墨趋势折线（>= 3 盘呈现走势图；Pro 附带 ACPL 对比）
                if (data.stage == GrowthStage.READY && data.accuracySeries.size >= 3) {
                    Spacer(Modifier.height(10.dp))
                    AccuracySparklineBox(
                        points = data.accuracySeries,
                        acplEarlier = data.acplEarlier,
                        acplRecent = data.acplRecent,
                        proMode = prefs.proMode,
                        accent = crimson,
                    )
                }

                // 维度 ④：开局 / 中局 / 残局失分分布条
                if (data.phaseDistribution.total > 0) {
                    Spacer(Modifier.height(10.dp))
                    PhaseDistributionStrip(data.phaseDistribution, crimson)
                }

                // Top 2 大白话弱点 + 一键「3 分钟专治此弱点（6 题）」
                if (data.topWeaknesses.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(scheme.surface.copy(alpha = 0.72f))
                            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("你的头号失分弱点", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                        data.topWeaknesses.forEachIndexed { idx, w ->
                            WeaknessRow(index = idx, summary = w, crimson = crimson)
                        }
                        val top = data.topWeaknesses.first()
                        Caption(top.bucket.advice(prefs.coachTone))
                        InkButton("3 分钟专治「${top.bucket.shortLabel}」（6 题）", Modifier.fillMaxWidth()) {
                            onDrill(
                                DrillRequest("弱点专治 · ${top.bucket.shortLabel}") {
                                    buildRemedialDrill(
                                        graph = graph,
                                        bucket = top.bucket,
                                        openMistakes = openMistakes,
                                        rank = rank,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    sharePayload?.let { payload ->
        SharePosterSheet(payload = payload, onDismiss = { sharePayload = null })
    }
}

@Composable
private fun MetricTile(value: String, label: String, accent: Color, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            value,
            fontFamily = BrandKaiFamily,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            fontSize = 11.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AccuracySparklineBox(
    points: List<AccuracyPoint>,
    acplEarlier: Int?,
    acplRecent: Int,
    proMode: Boolean,
    accent: Color,
) {
    val scheme = MaterialTheme.colorScheme
    val firstAcc = points.first().accuracy.roundToInt()
    val lastAcc = points.last().accuracy.roundToInt()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surface.copy(alpha = 0.72f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("近期精准度走势", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, modifier = Modifier.weight(1f))
            Text(
                buildString {
                    append("$firstAcc% → $lastAcc%")
                    if (proMode && acplEarlier != null) append(" · ACPL $acplEarlier→$acplRecent")
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (lastAcc >= firstAcc) PineGreen else accent,
            )
        }
        Spacer(Modifier.height(6.dp))
        val guideColor = scheme.outlineVariant.copy(alpha = 0.55f)
        val dotFill = scheme.surface
        Canvas(Modifier.fillMaxWidth().height(56.dp)) {
            val w = size.width
            val h = size.height
            if (points.size < 2 || w <= 4f || h <= 4f) return@Canvas
            val padX = 8f
            val padY = 6f
            val minV = 35f
            val maxV = 100f
            fun xAt(i: Int) = padX + (i.toFloat() / (points.size - 1)) * (w - padX * 2)
            fun yAt(v: Float) = h - padY - (((v.coerceIn(minV, maxV) - minV) / (maxV - minV)) * (h - padY * 2))

            // 75% 基准线
            val y75 = yAt(75f)
            drawLine(guideColor, Offset(padX, y75), Offset(w - padX, y75), strokeWidth = 1.2f)

            val line = Path()
            val area = Path()
            points.forEachIndexed { i, pt ->
                val x = xAt(i)
                val y = yAt(pt.accuracy.toFloat())
                if (i == 0) {
                    line.moveTo(x, y)
                    area.moveTo(x, h - padY)
                    area.lineTo(x, y)
                } else {
                    line.lineTo(x, y)
                    area.lineTo(x, y)
                }
            }
            area.lineTo(xAt(points.lastIndex), h - padY)
            area.close()

            drawPath(area, Brush.verticalGradient(listOf(accent.copy(alpha = 0.24f), Color.Transparent), padY, h))
            drawPath(line, accent, style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            points.forEachIndexed { i, pt ->
                val c = Offset(xAt(i), yAt(pt.accuracy.toFloat()))
                val isLast = i == points.lastIndex
                drawCircle(dotFill, radius = if (isLast) 5.5f else 3.8f, center = c)
                drawCircle(accent, radius = if (isLast) 3.8f else 2.5f, center = c)
            }
        }
    }
}

@Composable
private fun PhaseDistributionStrip(dist: PhaseDistribution, crimson: Color) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("失分阶段分布", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, modifier = Modifier.weight(1f))
            Text("开局 ${dist.openingPct}% · 中局 ${dist.middlegamePct}% · 残局 ${dist.endgamePct}%", fontSize = 11.sp, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(5.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(scheme.surfaceVariant),
        ) {
            if (dist.openingErrors > 0) Box(Modifier.weight(dist.openingErrors.toFloat()).height(8.dp).background(crimson))
            if (dist.middlegameErrors > 0) Box(Modifier.weight(dist.middlegameErrors.toFloat()).height(8.dp).background(OchreGold))
            if (dist.endgameErrors > 0) Box(Modifier.weight(dist.endgameErrors.toFloat()).height(8.dp).background(SlateBlue))
        }
    }
}

@Composable
private fun WeaknessRow(index: Int, summary: WeaknessSummary, crimson: Color) {
    val scheme = MaterialTheme.colorScheme
    val accent = if (index == 0) crimson else OchreGold
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("${index + 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
        }
        Text(
            summary.bucket.title,
            fontSize = 13.sp,
            fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Medium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("${summary.sharePct}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
    }
}

/**
 * 组装「3 分钟专治此弱点（6 题）」练习队列：
 * 优先抽取该弱点桶下最多 3 道个人未解实战错题，再用知识库对应 [PuzzleTheme] 的战术题补足至 6 题（零引擎等待、提交直接计入 FSRS）。
 */
internal suspend fun buildRemedialDrill(
    graph: DataGraph,
    bucket: WeaknessBucket,
    openMistakes: List<MistakeEntity>,
    rank: Rank,
    targetCount: Int = 6,
): List<ReviewItem> = withContext(Dispatchers.IO) {
    val out = ArrayList<ReviewItem>(targetCount)
    val seenFens = HashSet<String>()

    // 1. 优先个人实战/识盘/摆盘未解错题（最多 3 题）
    val personalMatches = openMistakes
        .filter { !it.resolved && MistakeOrigins.isCombatRevenge(it.origin) && !it.best.isNullOrBlank() }
        .filter { GrowthInsightsAggregator.classifyMistake(it) == bucket }
        .sortedByDescending { it.cpLoss }
        .take(3)
    for (m in personalMatches) {
        val item = runCatching { graph.training.mistakeReviewItem(m) }.getOrNull() ?: continue
        if (seenFens.add(item.fen)) out += item
    }

    // 2. 用知识库对应专题战术题补足至 targetCount 题
    val remaining = targetCount - out.size
    if (remaining > 0) {
        val kb = runCatching { graph.knowledge() }.getOrNull()
        if (kb != null) {
            val pool = kb.puzzles(limit = 320)
            val primary = ArrayList<com.yijie.xiangqi.data.knowledge.Puzzle>()
            val secondary = ArrayList<com.yijie.xiangqi.data.knowledge.Puzzle>()
            val fallback = ArrayList<com.yijie.xiangqi.data.knowledge.Puzzle>()
            for (p in pool) {
                if (p.fen in seenFens) continue
                val themes = PuzzleLogic.themesOf(p)
                when {
                    bucket.primaryTheme in themes -> primary += p
                    bucket.secondaryTheme != null && bucket.secondaryTheme in themes -> secondary += p
                    else -> fallback += p
                }
            }
            val chosen = (primary.shuffled() + secondary.shuffled() + fallback.shuffled()).take(remaining)
            if (chosen.isNotEmpty()) {
                runCatching { graph.training.addPuzzles(chosen, rank) }
                for (p in chosen) {
                    val item = runCatching { graph.training.reviewItemFor(CardSources.PUZZLE, p.id) }.getOrNull() ?: continue
                    if (seenFens.add(item.fen)) out += item
                    if (out.size >= targetCount) break
                }
            }
        }
    }
    out
}
