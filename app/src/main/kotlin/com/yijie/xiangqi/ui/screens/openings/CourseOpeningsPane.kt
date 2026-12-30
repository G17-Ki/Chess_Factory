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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.components.ProModePill
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.redSideAccent

private enum class CourseDepthFilter(val label: String) {
    INTRO("入门 ≤15步"),
    ALL("全部"),
    DEEP("深水 ≥16步"),
}

private const val BATCH_CONFIRM_THRESHOLD = 20

private data class ActiveSprint(
    val line: BookLine,
    val courseVar: CourseVariation?,
    val initialPly: Int = 0,
)

/**
 * 统一的「学谱与速背」二级页：顶部两段切换《布局一点通》与《通用骨架》，
 * 默认落在《布局一点通》，彻底消灭重复入口与列表页双底栏。
 */
@Composable
internal fun LearnPane(
    model: OpeningsModel,
    page: OpeningsPage.Learn,
    onBack: () -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
) {
    val kb = model.kb
    if (kb == null) {
        Column(Modifier.fillMaxSize()) {
            PaneHeader("学谱与速背", null, onBack)
            LoadingBox(model.loadError?.let { "谱库载入失败：$it" } ?: "正在载入开局谱库…")
        }
        return
    }
    var mode by remember(page) { mutableStateOf(page.mode) }
    var systemId by remember(page) { mutableStateOf(page.systemId) }
    var side by remember(page) { mutableStateOf(page.side) }
    var active by remember(page) { mutableStateOf<ActiveSprint?>(null) }
    var consumedInitial by remember(page) { mutableStateOf(false) }

    LaunchedEffect(page.initialCourseVarId, model.courseVars) {
        val targetId = page.initialCourseVarId
        if (!consumedInitial && targetId != null && model.courseVars.isNotEmpty()) {
            val found = model.courseVars.firstOrNull { it.id == targetId }
            if (found != null) {
                consumedInitial = true
                mode = LearnMode.COURSE
                systemId = found.line.systemId
                side = found.line.userSide
                active = ActiveSprint(found.line, found, initialPly = 0)
            }
        }
    }

    val running = active
    if (running != null) {
        val lessonVars = remember(model.courseVars, running.courseVar?.lessonId) {
            running.courseVar?.let { cv -> model.courseVars.filter { it.lessonId == cv.lessonId } }.orEmpty()
        }
        SprintSession(
            model = model,
            kb = kb,
            line = running.line,
            side = side,
            courseVar = running.courseVar,
            initialPly = running.initialPly,
            lessonVars = lessonVars,
            onSwitchCourseVar = { newVar, keepPly ->
                active = ActiveSprint(newVar.line, newVar, initialPly = keepPly)
            },
            onExit = { active = null },
            onOpenTree = onOpenTree,
        )
        return
    }

    val skeletonTotal = remember(model.systems) { model.systems.sumOf { it.skeletons.size } }
    var collecting by remember { mutableStateOf(false) }
    val proMode = LocalAppPreferences.current.proMode

    Column(Modifier.fillMaxSize()) {
        PaneHeader(
            title = "学谱与速背",
            subtitle = if (mode == LearnMode.COURSE) {
                "布局一点通 · 导读默写 / 直达视频"
            } else {
                "通用骨架 · 3~5 分钟掌握主干"
            },
            onBack = onBack,
        ) {
            if (collecting) {
                StatusPill("收录中…", color = OpeningColors.Ochre)
                Spacer(Modifier.width(6.dp))
            }
            ProModePill(
                proMode = proMode,
                onToggle = { model.launch { model.graph.settings.update { it.copy(proMode = !it.proMode) } } },
            )
        }
        LearnModeSwitcher(
            mode = mode,
            courseCount = model.courseVars.size,
            skeletonCount = skeletonTotal,
            onSelect = { mode = it },
        )
        if (mode == LearnMode.COURSE) {
            CourseOpeningsContent(
                model = model,
                systemId = systemId,
                onSystemChange = { systemId = it },
                side = side,
                onSideChange = { side = it },
                collecting = collecting,
                onCollectingChange = { collecting = it },
                onStartSprint = { active = ActiveSprint(it.line, it) },
                onOpenTree = onOpenTree,
                modifier = Modifier.weight(1f),
            )
        } else {
            SkeletonSprintContent(
                model = model,
                systemId = systemId,
                onSystemChange = { systemId = it },
                side = side,
                onSideChange = { side = it },
                onStartSprint = { line, cv -> active = ActiveSprint(line, cv) },
                onOpenTree = onOpenTree,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LearnModeSwitcher(
    mode: LearnMode,
    courseCount: Int,
    skeletonCount: Int,
    onSelect: (LearnMode) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val tabLum = 0.299f * crimson.red + 0.587f * crimson.green + 0.114f * crimson.blue
    val activeFg = if (tabLum > 0.55f) Color(0xFF1A1612) else Color.White
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(shape)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.85f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), shape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val tabs = listOf(
            LearnMode.COURSE to "布局一点通 ($courseCount)",
            LearnMode.SKELETON to "通用骨架 ($skeletonCount)",
        )
        tabs.forEach { (m, label) ->
            val on = mode == m
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (on) crimson else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(m) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) activeFg else scheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CourseOpeningsContent(
    model: OpeningsModel,
    systemId: String?,
    onSystemChange: (String?) -> Unit,
    side: Side,
    onSideChange: (Side) -> Unit,
    collecting: Boolean,
    onCollectingChange: (Boolean) -> Unit,
    onStartSprint: (CourseVariation) -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
    modifier: Modifier = Modifier,
) {
    val nav = LocalAppNavigator.current
    val listState = rememberLazyListState()
    val defaultBeginner = model.settings.trainingRank <= Rank.L6
    var depthFilter by remember(model.settings.trainingRank) {
        mutableStateOf(if (defaultBeginner) CourseDepthFilter.INTRO else CourseDepthFilter.ALL)
    }
    var videoOnly by remember { mutableStateOf(false) }
    var pendingCollect by remember { mutableStateOf<Pair<String, List<CourseVariation>>?>(null) }
    val hasUnverified = remember(model.courseVars) { model.courseVars.any { it.verification != "video" } }

    val lessonMap = remember(model.courseLessons) { model.courseLessons.associateBy { it.id } }
    val systemCounts = remember(model.courseVars) { model.courseVars.groupingBy { it.line.systemId }.eachCount() }
    val baseFiltered = remember(model.courseVars, systemId, videoOnly) {
        model.courseVars.filter { v ->
            (systemId == null || v.line.systemId == systemId) &&
                (!videoOnly || v.verification == "video")
        }
    }
    val depthCounts = remember(baseFiltered) {
        mapOf(
            CourseDepthFilter.INTRO to baseFiltered.count { it.line.moves.size <= 15 },
            CourseDepthFilter.ALL to baseFiltered.size,
            CourseDepthFilter.DEEP to baseFiltered.count { it.line.moves.size >= 16 },
        )
    }
    val filtered = remember(baseFiltered, depthFilter) {
        baseFiltered.filter { v ->
            val plies = v.line.moves.size
            when (depthFilter) {
                CourseDepthFilter.INTRO -> plies <= 15
                CourseDepthFilter.ALL -> true
                CourseDepthFilter.DEEP -> plies >= 16
            }
        }
    }
    val grouped = remember(filtered, lessonMap) {
        filtered.groupBy { it.lessonId }.entries.mapNotNull { (lid, list) ->
            val l = lessonMap[lid] ?: return@mapNotNull null
            l to list
        }.sortedBy { it.first.seq }
    }
    val sideStr = OpeningLogic.sideValue(side)
    fun progressOf(v: CourseVariation) =
        OpeningLogic.progressOf(model.cards.lineCards(v.line.id).filter { it.userSide == sideStr && !it.mirrored })

    fun collectBatch(label: String, list: List<CourseVariation>) {
        if (collecting || list.isEmpty()) return
        model.launch {
            onCollectingChange(true)
            try {
                val rank = model.settings.trainingRank
                var addedCards = 0
                for (v in list) addedCards += model.graph.training.addLine(v.line, side, rank, withMirror = false)
                val sideText = if (side == Side.RED) "红" else "黑"
                model.toast(
                    if (addedCards > 0) "已收录「$label」${list.size} 变（执$sideText），+$addedCards 卡（日限 ${model.settings.dailyNewCardLimit} 新卡）"
                    else "「$label」（执$sideText）已全部在武器库中",
                )
            } finally {
                onCollectingChange(false)
            }
        }
    }

    fun requestCollectBatch(label: String, list: List<CourseVariation>) {
        if (collecting || list.isEmpty()) return
        if (list.size >= BATCH_CONFIRM_THRESHOLD) pendingCollect = label to list
        else collectBatch(label, list)
    }

    val trainable = remember(filtered) { filtered.filter { it.line.moves.size > 2 }.ifEmpty { filtered } }
    val nextVar = trainable.firstOrNull { !progressOf(it).isMastered } ?: trainable.firstOrNull()
    val crimson = redSideAccent()
    val proMode = LocalAppPreferences.current.proMode
    var showExtraFilters by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth()) {
        ChipRow(Modifier.padding(vertical = 3.dp)) {
            SmallAction(
                "全部(${model.courseVars.size})",
                onClick = { onSystemChange(null) },
                filled = systemId == null,
                color = crimson,
            )
            model.systems.forEach { s ->
                val cnt = systemCounts[s.system.id] ?: 0
                if (cnt > 0) {
                    SmallAction(
                        "${s.system.name}($cnt)",
                        onClick = { onSystemChange(s.system.id) },
                        filled = systemId == s.system.id,
                        color = crimson,
                    )
                }
            }
        }
        if (proMode || showExtraFilters) {
            ChipRow(Modifier.padding(vertical = 2.dp)) {
                CourseDepthFilter.entries.forEach { df ->
                    val cnt = depthCounts[df] ?: 0
                    SmallAction(
                        "${df.label}($cnt)",
                        onClick = { depthFilter = df },
                        filled = depthFilter == df,
                        color = OpeningColors.Ochre,
                    )
                }
                if (hasUnverified) {
                    SmallAction(
                        if (videoOnly) "仅视频已核 ✓" else "视频已核",
                        onClick = { videoOnly = !videoOnly },
                        filled = videoOnly,
                        color = OpeningColors.Pine,
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PillChoice(listOf("执红", "执黑"), if (side == Side.RED) 0 else 1, { onSideChange(if (it == 0) Side.RED else Side.BLACK) })
            if (!proMode) {
                SmallAction(
                    if (showExtraFilters) "收起" else depthFilter.label.substringBefore(" "),
                    onClick = { showExtraFilters = !showExtraFilters },
                    filled = showExtraFilters || videoOnly || depthFilter != CourseDepthFilter.INTRO,
                    color = OpeningColors.Ochre,
                )
            }
            Spacer(Modifier.weight(1f))
            SmallAction(
                "速背下一条",
                onClick = { nextVar?.let(onStartSprint) },
                icon = OpeningIcons.Skeleton,
                color = crimson,
                enabled = nextVar != null,
                filled = true,
            )
            SmallAction(
                "收本筛(${filtered.size})",
                onClick = {
                    val label = systemId?.let { model.system(it)?.system?.name } ?: "本筛课程"
                    requestCollectBatch(label, filtered)
                },
                icon = OpeningIcons.Collect,
                color = OpeningColors.Pine,
                enabled = filtered.isNotEmpty() && !collecting,
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            if (grouped.isEmpty()) {
                item {
                    NoteBlock(
                        null,
                        "当前筛选条件下暂无变化，可切回「全部」查看本体系所有深水变化。",
                        accent = OpeningColors.Ochre,
                    )
                }
            }
            grouped.forEach { (lesson, vars) ->
                item(key = "lh-${lesson.id}") {
                    LessonGroupHeader(
                        lesson = lesson,
                        count = vars.size,
                        maxPly = vars.maxOf { it.line.moves.size },
                        enabled = !collecting,
                        onCollectLesson = { requestCollectBatch("第${lesson.number}讲 ${lesson.title}", vars) },
                        onOpenVideo = { nav.open(NavRequest.Study(lessonId = lesson.id, variationId = vars.first().id, autoSeek = true)) },
                    )
                }
                items(vars, key = { "cv-${it.id}" }) { v ->
                    CourseVariationRow(
                        v = v,
                        progress = progressOf(v),
                        onSprint = { onStartSprint(v) },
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
            item { Spacer(Modifier.height(14.dp)) }
        }
    }

    pendingCollect?.let { (label, list) ->
        val sideText = if (side == Side.RED) "红" else "黑"
        AlertDialog(
            onDismissRequest = { pendingCollect = null },
            title = { Text("确认批量收录 ${list.size} 条变化？") },
            text = {
                Text(
                    "将把「$label」的 ${list.size} 条变化（执$sideText）加入武器库并生成 FSRS 复习卡。\n\n" +
                        "受每日新卡上限（当前 ${model.settings.dailyNewCardLimit} 张/天）保护，新卡会按天分批释放，不会一次爆仓。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingCollect = null
                    collectBatch(label, list)
                }) { Text("确认收录", color = OpeningColors.Pine, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingCollect = null }) { Text("取消") }
            },
        )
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
    val isDemo = line.moves.size <= 2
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
            Text(
                if (isDemo) "${line.moves.size} 步 · 演示" else "${line.moves.size} 步",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isDemo) OpeningColors.Indigo else redSideAccent(),
            )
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
            SmallAction(
                if (isDemo) "看演示" else "导读默写",
                onClick = onSprint,
                icon = OpeningIcons.Skeleton,
                color = if (isDemo) OpeningColors.Indigo else redSideAccent(),
                filled = !isDemo,
            )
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
