package com.yijie.xiangqi.ui.screens.openings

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily

/** 开局首页的「课程深谱」入口卡片。 */
@Composable
internal fun CourseOpeningsBanner(
    lessonsCount: Int,
    variationCount: Int,
    maxPly: Int,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val accent = OpeningColors.Vermilion
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accent.copy(alpha = 0.09f))
            .border(1.dp, accent.copy(alpha = 0.42f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(YiJieIcons.Study, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("课程深谱 · 布局一点通", fontFamily = BrandKaiFamily, fontSize = 17.sp, color = scheme.onSurface)
                Spacer(Modifier.width(8.dp))
                StatusPill("最深 $maxPly 步", color = OpeningColors.Pine)
            }
            Text(
                "$lessonsCount 讲 · $variationCount 条深水变化 · 导读默写 / 一键收录 / 直达视频",
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 课程深谱专页：将黄丹青《布局一点通》47 讲 655 条视频逐帧核验变化按开局体系与讲次组织，
 * 支持至 60 步完整导读/默写（直接接入 FSRS）、一键收录整讲、跳转变例星图与对应视频时间点。
 */
@Composable
internal fun CourseOpeningsPane(
    model: OpeningsModel,
    page: OpeningsPage.CourseLines,
    onBack: () -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
) {
    val kb = model.kb
    if (kb == null) {
        Column(Modifier.fillMaxSize()) {
            PaneHeader("课程深谱 · 布局一点通", null, onBack)
            LoadingBox(model.loadError?.let { "谱库载入失败：$it" } ?: "正在载入课程深谱…")
        }
        return
    }
    val nav = LocalAppNavigator.current
    val listState = rememberLazyListState()
    var systemId by remember(page) { mutableStateOf(page.systemId) }
    var side by remember(page) { mutableStateOf(page.side) }
    var videoOnly by remember { mutableStateOf(false) }
    var deepOnly by remember { mutableStateOf(false) }
    var active by remember(page) { mutableStateOf<CourseVariation?>(null) }
    var collecting by remember { mutableStateOf(false) }

    val running = active
    if (running != null) {
        SprintSession(
            model = model,
            kb = kb,
            line = running.line,
            side = side,
            courseVar = running,
            onExit = { active = null },
            onOpenTree = onOpenTree,
        )
        return
    }

    val lessonMap = remember(model.courseLessons) { model.courseLessons.associateBy { it.id } }
    val systemCounts = remember(model.courseVars) { model.courseVars.groupingBy { it.line.systemId }.eachCount() }
    val filtered = remember(model.courseVars, systemId, videoOnly, deepOnly) {
        model.courseVars.filter { v ->
            (systemId == null || v.line.systemId == systemId) &&
                (!videoOnly || v.verification == "video") &&
                (!deepOnly || v.line.moves.size >= 16)
        }
    }
    val grouped = remember(filtered, lessonMap) {
        filtered.groupBy { it.lessonId }.entries.mapNotNull { (lid, list) ->
            val l = lessonMap[lid] ?: return@mapNotNull null
            l to list
        }.sortedBy { it.first.seq }
    }
    val maxPly = filtered.maxOfOrNull { it.line.moves.size } ?: 0
    val sideStr = OpeningLogic.sideValue(side)
    fun progressOf(v: CourseVariation) =
        OpeningLogic.progressOf(model.cards.lineCards(v.line.id).filter { it.userSide == sideStr && !it.mirrored })

    fun collectBatch(label: String, list: List<CourseVariation>) {
        if (collecting || list.isEmpty()) return
        model.launch {
            collecting = true
            try {
                val rank = model.settings.trainingRank
                var addedCards = 0
                for (v in list) addedCards += model.graph.training.addLine(v.line, side, rank, withMirror = false)
                val sideText = if (side == Side.RED) "红" else "黑"
                model.toast(
                    if (addedCards > 0) "已收录「$label」${list.size} 条深谱（执$sideText），新增 $addedCards 张复习卡"
                    else "「$label」（执$sideText）已全部在武器库中",
                )
            } finally {
                collecting = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        PaneHeader(
            "课程深谱 · 布局一点通",
            "${grouped.size} 讲 · ${filtered.size} 条深水变化 · 最深 $maxPly 步",
            onBack,
        ) {
            if (collecting) StatusPill("收录中…", color = OpeningColors.Ochre)
        }
        ChipRow(Modifier.padding(vertical = 4.dp)) {
            SmallAction(
                "全部(${model.courseVars.size})",
                onClick = { systemId = null },
                filled = systemId == null,
                color = OpeningColors.Vermilion,
            )
            model.systems.forEach { s ->
                val cnt = systemCounts[s.system.id] ?: 0
                if (cnt > 0) {
                    SmallAction(
                        "${s.system.name}($cnt)",
                        onClick = { systemId = s.system.id },
                        filled = systemId == s.system.id,
                        color = OpeningColors.Vermilion,
                    )
                }
            }
        }
        ChipRow(Modifier.padding(vertical = 2.dp)) {
            SmallAction(
                if (deepOnly) "深水 ≥16步 ✓" else "深水 ≥16步",
                onClick = { deepOnly = !deepOnly },
                filled = deepOnly,
                color = OpeningColors.Ochre,
            )
            SmallAction(
                if (videoOnly) "仅视频已核 ✓" else "视频已核",
                onClick = { videoOnly = !videoOnly },
                filled = videoOnly,
                color = OpeningColors.Pine,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillChoice(listOf("执红", "执黑"), if (side == Side.RED) 0 else 1, { side = if (it == 0) Side.RED else Side.BLACK })
            Spacer(Modifier.weight(1f))
            HeatLegend()
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            if (grouped.isEmpty()) {
                item { NoteBlock(null, "当前筛选条件下暂无课程变化，请切换体系或取消“仅视频已核”。", accent = OpeningColors.Ochre) }
            }
            grouped.forEach { (lesson, vars) ->
                item(key = "lh-${lesson.id}") {
                    LessonGroupHeader(
                        lesson = lesson,
                        count = vars.size,
                        maxPly = vars.maxOf { it.line.moves.size },
                        enabled = !collecting,
                        onCollectLesson = { collectBatch("第${lesson.number}讲 ${lesson.title}", vars) },
                        onOpenVideo = { nav.open(NavRequest.Study(lessonId = lesson.id, variationId = vars.first().id, autoSeek = true)) },
                    )
                }
                items(vars, key = { "cv-${it.id}" }) { v ->
                    CourseVariationRow(
                        v = v,
                        progress = progressOf(v),
                        onSprint = { active = v },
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
            }
            item { Spacer(Modifier.height(10.dp)) }
        }
        ToolBar(Modifier.padding(bottom = 6.dp)) {
            val next = filtered.firstOrNull { !progressOf(it).isMastered } ?: filtered.firstOrNull()
            ToolButton(OpeningIcons.Skeleton, "速背下一条", onClick = { next?.let { active = it } }, enabled = next != null)
            ToolButton(
                OpeningIcons.Collect,
                "收录本筛",
                onClick = {
                    val label = systemId?.let { model.system(it)?.system?.name } ?: "全部课程"
                    collectBatch(label, filtered)
                },
                enabled = filtered.isNotEmpty() && !collecting,
            )
            ToolButton(YiJieIcons.Flip, if (side == Side.RED) "改执黑" else "改执红", onClick = { side = side.opponent })
        }
    }
}

@Composable
private fun LessonGroupHeader(
    lesson: CourseLesson,
    count: Int,
    maxPly: Int,
    enabled: Boolean,
    onCollectLesson: () -> Unit,
    onOpenVideo: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "第${lesson.number}讲 · ${lesson.title}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${lesson.chapter} · $count 条变化 · 最深 $maxPly 步",
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        SmallAction("看视频", onClick = onOpenVideo, icon = YiJieIcons.Play, color = OpeningColors.Indigo)
        Spacer(Modifier.width(6.dp))
        SmallAction("收全讲", onClick = onCollectLesson, icon = OpeningIcons.Collect, color = OpeningColors.Pine, enabled = enabled)
    }
}

@Composable
internal fun CourseVariationRow(
    v: CourseVariation,
    progress: LineProgress,
    onSprint: () -> Unit,
    onVideo: () -> Unit,
    onTree: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val line = v.line
    val previewStart = (v.branchPly - 1).coerceIn(0, (line.chinese.size - 1).coerceAtLeast(0))
    val snippet = buildString {
        if (previewStart > 0) append("… ")
        append(line.chinese.drop(previewStart).take(6).joinToString(" "))
        if (previewStart + 6 < line.chinese.size) append(" …")
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.88f))
            .clickable(role = Role.Button, onClick = onSprint)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeatDot(
                when {
                    progress.total == 0 -> MasteryHeat.UNSEEN
                    progress.isMastered -> MasteryHeat.SOLID
                    progress.started -> MasteryHeat.LEARNING
                    else -> MasteryHeat.NEW
                },
                size = 11.dp,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                v.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Text("${line.moves.size} 步", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = OpeningColors.Vermilion)
        }
        Row(
            Modifier.padding(start = 19.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val verColor = when (v.verification) {
                "video" -> OpeningColors.Pine
                "transcript" -> OpeningColors.Indigo
                else -> OpeningColors.Ochre
            }
            Text(v.verificationLabel, fontSize = 11.sp, color = verColor, fontWeight = FontWeight.Medium)
            if (v.branchPly > 0) Text("· 第${v.branchPly}步分支", fontSize = 11.sp, color = scheme.onSurfaceVariant)
            v.startSec?.let { Text("· ${formatVideoSec(it)}", fontSize = 11.sp, color = scheme.onSurfaceVariant) }
        }
        if (snippet.isNotBlank()) {
            Text(
                snippet,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 19.dp, top = 2.dp),
            )
        }
        if (progress.total > 0) {
            Spacer(Modifier.height(4.dp))
            ThinProgress(progress.fraction, Modifier.padding(start = 19.dp), height = 4.dp)
        }
        Row(
            Modifier.padding(start = 19.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SmallAction("导读默写", onClick = onSprint, icon = OpeningIcons.Skeleton, color = OpeningColors.Vermilion, filled = true)
            SmallAction("视频", onClick = onVideo, icon = YiJieIcons.Play, color = OpeningColors.Indigo)
            SmallAction("星图", onClick = onTree, icon = OpeningIcons.Tree, color = OpeningColors.Pine)
        }
    }
}

internal fun formatVideoSec(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val r = s % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, r) else String.format("%d:%02d", m, r)
}
