package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.components.ProModePill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.redSideAccent

private data class ActiveSprint(
    val line: BookLine,
    val courseVar: CourseVariation?,
    val initialPly: Int = 0,
)

/**
 * 「骨架速背」二级页（DEC-014 去重）：
 * 聚焦七大开局体系的通用骨架导读与逐步默写，移除此前与 [课程] 重复的 655 条《布局一点通》列表及步数过滤器；
 * 顶部提供直达 [课程] 书院的一键入口。
 */
@Composable
internal fun LearnPane(
    model: OpeningsModel,
    page: OpeningsPage.Learn,
    onBack: () -> Unit,
    onOpenTree: (OpeningsPage.Tree) -> Unit,
) {
    val kb = model.kb
    val nav = LocalAppNavigator.current
    if (kb == null) {
        Column(Modifier.fillMaxSize()) {
            PaneHeader("骨架速背", null, onBack)
            LoadingBox(model.loadError?.let { "谱库载入失败：$it" } ?: "正在载入开局谱库…")
        }
        return
    }
    var systemId by remember(page) { mutableStateOf(page.systemId) }
    var side by remember(page) { mutableStateOf(page.side) }
    var active by remember(page) { mutableStateOf<ActiveSprint?>(null) }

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

    val proMode = LocalAppPreferences.current.proMode
    Column(Modifier.fillMaxSize()) {
        PaneHeader(
            title = "骨架速背",
            subtitle = "七大体系通用骨架 · 3~5 分钟掌握主干",
            onBack = onBack,
        ) {
            SmallAction(
                "去课程",
                onClick = { nav.open(NavRequest.Course()) },
                icon = YiJieIcons.Courses,
                color = redSideAccent(),
            )
            Spacer(Modifier.width(6.dp))
            ProModePill(
                proMode = proMode,
                onToggle = { model.launch { model.graph.settings.update { it.copy(proMode = !it.proMode) } } },
            )
        }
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

internal fun formatVideoSec(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val r = s % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, r) else String.format("%d:%02d", m, r)
}
