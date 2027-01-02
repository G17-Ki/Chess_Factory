package com.yijie.xiangqi.ui.screens.courses

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseSeries
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.screens.study.StudyIcons
import com.yijie.xiangqi.ui.screens.study.StudyViewModel
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent

/**
 * 第 2 层：某课程系列的全部讲次目录（例如黄丹青《布局一点通》全部 48 讲）。
 * 严守 DEC-014：完全体开放，无任何入门/深水步数过滤器，也不按段位隐藏任何讲次或变招。
 */
@Composable
internal fun CourseCatalogPane(
    series: CourseSeries,
    vm: CoursesViewModel,
    studyVm: StudyViewModel,
    settings: Settings,
    onPickVideoFolder: () -> Unit,
    onRescanVideos: () -> Unit,
    onOpenLesson: (CourseLesson) -> Unit,
    onBack: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val adaptive = LocalAdaptiveLayout.current
    val chapterAccent = redSideAccent()
    val emerald = if (scheme.surface.luminance() > 0.5f) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val lessons = vm.lessonsFor(series.id)
    val allVars = vm.varsForSeries(series.id)
    val chapters = remember(lessons) {
        lessons.sortedBy { it.seq }.map { it.chapter }.filter { it.isNotBlank() }.distinct()
    }
    val chapterCounts = remember(lessons) { lessons.groupingBy { it.chapter }.eachCount() }
    val stats = remember(lessons, allVars, settings.learnedCourseVars, settings.watchedLessons) {
        CourseProgressLogic.computeSeriesStats(lessons, allVars, settings.learnedCourseVars, settings.watchedLessons)
    }
    val filtered = remember(lessons, vm.catalogQuery, vm.catalogChapter) {
        CourseProgressLogic.filterLessons(lessons, vm.catalogQuery, vm.catalogChapter)
    }
    val grouped = remember(filtered) { filtered.groupBy { it.chapter }.toList() }
    val matchedVideos = remember(lessons, studyVm.videos) { lessons.count { studyVm.videoFor(it) != null } }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = series.title,
            subtitle = "${series.lecturer} · ${lessons.size} 讲 · ${allVars.size} 变例 · 全部开放",
            onBack = onBack,
        ) {
            CompactVideoPill(
                matched = matchedVideos,
                total = lessons.size,
                scanning = studyVm.videoScanning,
                folderChosen = settings.courseFolderUri != null,
                onClick = if (matchedVideos > 0) onRescanVideos else onPickVideoFolder,
                onLongOrChange = onPickVideoFolder,
            )
        }

        AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 1080.dp) {
            Column(Modifier.fillMaxSize()) {
                // 顶部紧凑进度条 + 本地视频状态提示（不抢占首屏目录展示空间）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { stats.varFraction },
                        modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(50)),
                        color = emerald,
                        trackColor = scheme.onSurface.copy(alpha = 0.10f),
                        drawStopIndicator = {},
                    )
                    Text(
                        "已学 ${stats.learnedVarCount}/${stats.variationCount} 变 · ${stats.completedLessonCount}/${stats.lessonCount} 讲",
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                studyVm.videoFolderError?.let { err ->
                    Text(
                        err,
                        fontSize = 11.sp,
                        color = scheme.error,
                        maxLines = 2,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }

                // 单行讲次搜索框
                OutlinedTextField(
                    value = vm.catalogQuery,
                    onValueChange = { vm.catalogQuery = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = { Icon(StudyIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    placeholder = { Text("搜索讲次、布局或章节（如 08、屏风马）", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = {
                        if (vm.catalogQuery.isNotEmpty()) {
                            TextButton(onClick = { vm.catalogQuery = "" }) { Text("清除", fontSize = 12.sp) }
                        }
                    },
                )

                // 8 卷横向快速定位（无任何段位或步数过滤）
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    item("ch-all") {
                        FilterChip(
                            selected = vm.catalogChapter == null,
                            onClick = { vm.catalogChapter = null },
                            label = { Text("全部(${lessons.size})", fontSize = 12.sp) },
                        )
                    }
                    items(chapters, key = { it }) { ch ->
                        val count = chapterCounts[ch] ?: 0
                        FilterChip(
                            selected = vm.catalogChapter == ch,
                            onClick = { vm.catalogChapter = if (vm.catalogChapter == ch) null else ch },
                            label = { Text("$ch($count)", fontSize = 12.sp) },
                        )
                    }
                }

                val cols = adaptive.catalogColumns.coerceAtLeast(1)
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 18.dp),
                ) {
                    if (filtered.isEmpty()) {
                        item("empty") {
                            Text(
                                "未找到匹配「${vm.catalogQuery}」的讲次，清空关键词即可浏览全部 ${lessons.size} 讲。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                    grouped.forEach { (chapter, list) ->
                        val chapterIndex = chapters.indexOf(chapter).coerceAtLeast(0)
                        item(key = "header-$chapter") {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "第${chapterIndex + 1}卷 · $chapter",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = chapterAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text("${list.size} 讲", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                            }
                        }
                        if (cols <= 1) {
                            items(list, key = { it.id }) { lesson ->
                                val lVars = vm.varsForLesson(lesson.id)
                                val progress = CourseProgressLogic.lessonProgress(lesson, lVars, settings.learnedCourseVars, settings.watchedLessons)
                                val maxPly = lVars.maxOfOrNull { it.line.moves.size } ?: 0
                                val isLast = settings.lastLessonId == lesson.id
                                CatalogLessonRow(
                                    lesson = lesson,
                                    progress = progress,
                                    maxPly = maxPly,
                                    isLast = isLast,
                                    hasVideo = studyVm.videoFor(lesson) != null,
                                    onClick = { onOpenLesson(lesson) },
                                )
                            }
                        } else {
                            items(list.chunked(cols), key = { chunk -> "row-${chunk.first().id}" }) { rowLessons ->
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    rowLessons.forEach { lesson ->
                                        val lVars = vm.varsForLesson(lesson.id)
                                        val progress = CourseProgressLogic.lessonProgress(lesson, lVars, settings.learnedCourseVars, settings.watchedLessons)
                                        val maxPly = lVars.maxOfOrNull { it.line.moves.size } ?: 0
                                        val isLast = settings.lastLessonId == lesson.id
                                        CatalogLessonRow(
                                            lesson = lesson,
                                            progress = progress,
                                            maxPly = maxPly,
                                            isLast = isLast,
                                            hasVideo = studyVm.videoFor(lesson) != null,
                                            onClick = { onOpenLesson(lesson) },
                                            modifier = Modifier.weight(1f),
                                            outerPadding = false,
                                        )
                                    }
                                    repeat(cols - rowLessons.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactVideoPill(
    matched: Int,
    total: Int,
    scanning: Boolean,
    folderChosen: Boolean,
    onClick: () -> Unit,
    onLongOrChange: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val emerald = if (scheme.surface.luminance() > 0.5f) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val shape = RoundedCornerShape(50)
    val active = matched > 0
    val label = when {
        scanning -> "扫描中…"
        matched > 0 -> "视频 $matched/$total"
        folderChosen -> "重选视频"
        else -> "关联视频"
    }
    Box(
        Modifier
            .clip(shape)
            .background(if (active) emerald.copy(alpha = 0.14f) else scheme.surfaceContainerHigh)
            .border(1.dp, if (active) emerald.copy(alpha = 0.55f) else scheme.outlineVariant.copy(alpha = 0.7f), shape)
            .clickable(role = Role.Button, onClick = if (active) onLongOrChange else onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) emerald else scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun CatalogLessonRow(
    lesson: CourseLesson,
    progress: LessonProgress,
    maxPly: Int,
    isLast: Boolean,
    hasVideo: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    outerPadding: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val emerald = if (scheme.surface.luminance() > 0.5f) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val shape = RoundedCornerShape(16.dp)
    val isPrinciple = progress.total == 0

    Row(
        modifier
            .fillMaxWidth()
            .then(if (outerPadding) Modifier.padding(horizontal = 12.dp, vertical = 3.dp) else Modifier)
            .clip(shape)
            .background(
                when {
                    isLast -> crimson.copy(alpha = 0.08f)
                    else -> scheme.surfaceContainer.copy(alpha = 0.90f)
                },
            )
            .border(
                1.dp,
                when {
                    isLast -> crimson.copy(alpha = 0.45f)
                    progress.isCompleted -> emerald.copy(alpha = 0.35f)
                    else -> scheme.outlineVariant.copy(alpha = 0.45f)
                },
                shape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 讲次号圆章（通关亮翡翠勾）
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    when {
                        progress.isCompleted -> emerald.copy(alpha = 0.16f)
                        isLast -> crimson.copy(alpha = 0.14f)
                        else -> scheme.surfaceContainerHighest
                    },
                )
                .border(
                    1.dp,
                    when {
                        progress.isCompleted -> emerald
                        isLast -> crimson
                        else -> scheme.outlineVariant
                    },
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (progress.isCompleted) {
                Icon(YiJieIcons.Check, contentDescription = "已通关", tint = emerald, modifier = Modifier.size(18.dp))
            } else {
                Text(
                    lesson.number,
                    fontSize = if (lesson.number.length > 2) 11.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isLast) crimson else scheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "第${lesson.number}讲 · ${lesson.title}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isLast) {
                    Text(
                        "上次",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = crimson,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(crimson.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            val metaText = buildString {
                if (isPrinciple) {
                    append("原理课 · 布局三大原则")
                } else {
                    append("已学 ${progress.learned}/${progress.total} 变")
                    if (maxPly > 0) append(" · 最深 ${maxPly} 步")
                }
                if (hasVideo) append(" · 视频 ✓")
            }
            Text(
                metaText,
                fontSize = 12.sp,
                color = if (progress.isCompleted) emerald else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!isPrinciple && progress.learned > 0 && !progress.isCompleted) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)),
                    color = emerald,
                    trackColor = scheme.onSurface.copy(alpha = 0.10f),
                    drawStopIndicator = {},
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text("›", fontSize = 18.sp, color = scheme.onSurfaceVariant)
    }
}
