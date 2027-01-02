package com.yijie.xiangqi.ui.screens.courses

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.data.knowledge.CourseSeries
import com.yijie.xiangqi.data.knowledge.CourseSeriesCatalog
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.MasteryProfileChip
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent

/**
 * 第 1 层：多讲师平级课程书院首页（冷启动默认落点）。
 * - 黄丹青《布局一点通》与大境象棋《大境象棋体系课》严格平级并列；
 * - 全部讲次与全部变招完全体开放，绝不做段位或步数过滤；
 * - 底部仅在有待清复仇错题或未破今日一刀时展示克制的 1 行轻量快捷条，不堆叠重型卡片。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseHubPane(
    vm: CoursesViewModel,
    settings: Settings,
    openMistakeCount: Int,
    dailyTrapSolvedToday: Boolean,
    onOpenCatalog: (CourseSeries) -> Unit,
    onResume: (CourseSeries, CourseResumeTarget) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val nav = LocalAppNavigator.current
    val adaptive = LocalAdaptiveLayout.current
    val compactShort = adaptive.isShortHeight
    val cols = adaptive.hubColumns.coerceAtLeast(1)
    val narrowTwoCol = cols == 2 && adaptive.contentWidthDp < 780
    var previewSeries by remember { mutableStateOf<CourseSeries?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("课程书院", "名师体系精讲 · 全变招完整开放") {
            MasteryProfileChip()
        }
        AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 1080.dp) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = if (compactShort) 3.dp else 6.dp),
                verticalArrangement = Arrangement.spacedBy(if (compactShort) 8.dp else 12.dp),
            ) {
                if (vm.loadError != null) {
                    item("err") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(scheme.errorContainer.copy(alpha = 0.6f))
                                .padding(14.dp),
                        ) {
                            Text("课程数据载入失败：${vm.loadError}", color = scheme.error, fontSize = 13.sp)
                        }
                    }
                }
                if (cols >= 2) {
                    items(CourseSeriesCatalog.all.chunked(cols), key = { row -> row.joinToString("-") { it.id } }) { rowSeries ->
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(if (narrowTwoCol) 10.dp else 12.dp),
                        ) {
                            rowSeries.forEach { series ->
                                val lessons = vm.lessonsFor(series.id)
                                val vars = vm.varsForSeries(series.id)
                                val stats = remember(lessons, vars, settings.learnedCourseVars, settings.watchedLessons) {
                                    CourseProgressLogic.computeSeriesStats(lessons, vars, settings.learnedCourseVars, settings.watchedLessons)
                                }
                                val resumeTarget = remember(lessons, vars, settings.lastLessonId, settings.lastCourseVarId, settings.learnedCourseVars, settings.watchedLessons) {
                                    CourseProgressLogic.resolveResumeTarget(lessons, vars, settings)
                                }
                                LecturerSeriesCard(
                                    series = series,
                                    stats = stats,
                                    loading = vm.loading && series.isAvailable && lessons.isEmpty(),
                                    resumeTarget = resumeTarget,
                                    onClickCard = {
                                        if (series.isAvailable) onOpenCatalog(series) else previewSeries = series
                                    },
                                    onPrimaryAction = {
                                        if (series.isAvailable) {
                                            if (resumeTarget != null) onResume(series, resumeTarget) else onOpenCatalog(series)
                                        } else {
                                            previewSeries = series
                                        }
                                    },
                                    onOpenCatalog = { onOpenCatalog(series) },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    alignBottom = true,
                                    compactShort = compactShort,
                                    narrowTwoCol = narrowTwoCol,
                                )
                            }
                            repeat(cols - rowSeries.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    items(CourseSeriesCatalog.all, key = { it.id }) { series ->
                        val lessons = vm.lessonsFor(series.id)
                        val vars = vm.varsForSeries(series.id)
                        val stats = remember(lessons, vars, settings.learnedCourseVars, settings.watchedLessons) {
                            CourseProgressLogic.computeSeriesStats(lessons, vars, settings.learnedCourseVars, settings.watchedLessons)
                        }
                        val resumeTarget = remember(lessons, vars, settings.lastLessonId, settings.lastCourseVarId, settings.learnedCourseVars, settings.watchedLessons) {
                            CourseProgressLogic.resolveResumeTarget(lessons, vars, settings)
                        }
                        LecturerSeriesCard(
                            series = series,
                            stats = stats,
                            loading = vm.loading && series.isAvailable && lessons.isEmpty(),
                            resumeTarget = resumeTarget,
                            onClickCard = {
                                if (series.isAvailable) onOpenCatalog(series) else previewSeries = series
                            },
                            onPrimaryAction = {
                                if (series.isAvailable) {
                                    if (resumeTarget != null) onResume(series, resumeTarget) else onOpenCatalog(series)
                                } else {
                                    previewSeries = series
                                }
                            },
                            onOpenCatalog = { onOpenCatalog(series) },
                        )
                    }
                }
                if (openMistakeCount > 0 || !dailyTrapSolvedToday) {
                    item("daily-shortcut") {
                        AdaptiveCenteredBox(maxWidth = 840.dp) {
                            DailyShortcutBar(
                                openMistakeCount = openMistakeCount,
                                dailyTrapSolvedToday = dailyTrapSolvedToday,
                                onGoOpenings = { nav.select(AppTab.OPENINGS) },
                            )
                        }
                    }
                }
                item("tail") { Spacer(Modifier.height(8.dp)) }
            }
        }
    }

    val upcoming = previewSeries
    if (upcoming != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { previewSeries = null },
            sheetState = sheetState,
            sheetMaxWidth = adaptive.sheetMaxWidthDp.dp,
        ) {
            UpcomingCourseSheet(
                series = upcoming,
                maxHeightDp = adaptive.sheetMaxHeightDp,
                onDismiss = { previewSeries = null },
            )
        }
    }
}

@Composable
private fun LecturerSeriesCard(
    series: CourseSeries,
    stats: CourseSeriesStats,
    loading: Boolean,
    resumeTarget: CourseResumeTarget?,
    onClickCard: () -> Unit,
    onPrimaryAction: () -> Unit,
    onOpenCatalog: () -> Unit,
    modifier: Modifier = Modifier,
    alignBottom: Boolean = false,
    compactShort: Boolean = false,
    narrowTwoCol: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val crimson = redSideAccent()
    val emerald = if (scheme.surface.luminance() > 0.5f) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val amber = if (scheme.surface.luminance() > 0.5f) Color(0xFFB36B00) else Color(0xFFF0B44C)
    val shape = RoundedCornerShape(if (compactShort) 18.dp else 22.dp)
    val sealAccent = if (series.isAvailable) ink else Color(0xFF3E6A58)
    val btnFg = if (crimson.luminance() > 0.52f) Color(0xFF1F120E) else Color.White

    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.95f))
            .border(
                width = 1.dp,
                color = if (series.isAvailable) ink.copy(alpha = 0.42f) else scheme.outlineVariant.copy(alpha = 0.65f),
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onClickCard)
            .padding(
                horizontal = when {
                    compactShort -> 12.dp
                    narrowTwoCol -> 13.dp
                    else -> 16.dp
                },
                vertical = if (compactShort) 10.dp else 16.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(if (compactShort) 6.dp else 10.dp),
    ) {
        // 顶排：讲师方印 + 讲师与课名 + 上线状态胶囊（双卡严格平级等权）
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compactShort || narrowTwoCol) 9.dp else 12.dp),
        ) {
            val sealSize = when {
                compactShort -> 40.dp
                narrowTwoCol -> 42.dp
                else -> 48.dp
            }
            Box(
                Modifier
                    .size(sealSize)
                    .clip(RoundedCornerShape(if (compactShort) 10.dp else 12.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(sealAccent, sealAccent.copy(alpha = 0.80f)),
                        ),
                    )
                    .border(1.5.dp, Color(0xFFF3D9B0).copy(alpha = 0.78f), RoundedCornerShape(if (compactShort) 10.dp else 12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    series.sealLabel,
                    color = Color(0xFFFFF3E0),
                    fontFamily = BrandKaiFamily,
                    fontSize = if (compactShort || narrowTwoCol) 13.sp else 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compactShort) 2.dp else 3.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (narrowTwoCol) 4.dp else 6.dp),
                ) {
                    Text(
                        series.lecturer,
                        fontSize = if (narrowTwoCol) 11.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (series.isAvailable) crimson else emerald,
                        maxLines = 1,
                    )
                    Text("·", fontSize = if (narrowTwoCol) 11.sp else 12.sp, color = scheme.onSurfaceVariant)
                    Text(
                        series.lecturerTitle,
                        fontSize = if (narrowTwoCol) 10.sp else 11.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    StatusPill(
                        text = if (series.isAvailable) (if (narrowTwoCol) "已上线" else "完全体 · 已上线") else "即将上线",
                        color = if (series.isAvailable) emerald else amber,
                        horizontalPadding = if (compactShort || narrowTwoCol) 7.dp else 10.dp,
                        verticalPadding = if (compactShort) 2.dp else 4.dp,
                    )
                }
                Text(
                    series.title,
                    fontFamily = BrandKaiFamily,
                    fontSize = when {
                        compactShort -> 18.sp
                        narrowTwoCol -> 19.sp
                        else -> 22.sp
                    },
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 体量与简介
        if (series.isAvailable) {
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text("正在读取全套课程数据…", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = if (compactShort) 4.dp else 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${stats.lessonCount} 讲 · ${stats.chapterCount} 卷 · ${stats.variationCount} 变例 · ${CourseProgressLogic.formatCommaNumber(stats.totalPlies)} 步",
                        fontSize = if (compactShort || narrowTwoCol) 11.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceVariant.copy(alpha = 0.40f))
                    .padding(horizontal = 10.dp, vertical = if (compactShort) 4.dp else 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (narrowTwoCol) "大局观与实战体系 · 完整原声全变招规划中" else "大局观与实战体系 · 完整原声逐着全变招规划中",
                    fontSize = if (compactShort || narrowTwoCol) 11.sp else 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Text(
            series.tagline,
            fontSize = if (compactShort) 12.sp else 13.sp,
            lineHeight = if (compactShort) 16.sp else 19.sp,
            color = scheme.onSurfaceVariant,
            maxLines = if (compactShort) 2 else 3,
            overflow = TextOverflow.Ellipsis,
        )

        if (alignBottom) Spacer(Modifier.weight(1f))
        if (series.isAvailable && !loading) {
            // 变例级实时进度条
            Column(verticalArrangement = Arrangement.spacedBy(if (compactShort) 3.dp else 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已学 ${stats.learnedVarCount}/${stats.variationCount} 变例",
                        fontSize = if (compactShort) 11.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (stats.learnedVarCount > 0) emerald else scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "通关 ${stats.completedLessonCount}/${stats.lessonCount} 讲",
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                LinearProgressIndicator(
                    progress = { stats.varFraction },
                    modifier = Modifier.fillMaxWidth().height(if (compactShort) 5.dp else 6.dp).clip(RoundedCornerShape(50)),
                    color = emerald,
                    trackColor = scheme.onSurface.copy(alpha = 0.10f),
                    drawStopIndicator = {},
                )
            }

            // 行动区：一键续学主按钮 + 全部讲次目录次按钮
            val primaryLabel = when {
                narrowTwoCol -> resumeTarget?.compactCtaLabel ?: "进入课程 →"
                else -> resumeTarget?.ctaLabel ?: "进入全部课程 →"
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (narrowTwoCol) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onPrimaryAction,
                    colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = btnFg),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(
                        horizontal = if (narrowTwoCol || compactShort) 10.dp else 12.dp,
                        vertical = if (compactShort) 6.dp else 10.dp,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = if (compactShort) 34.dp else 40.dp),
                ) {
                    Text(
                        primaryLabel,
                        fontSize = if (narrowTwoCol || compactShort) 12.sp else 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onOpenCatalog,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(
                        horizontal = if (narrowTwoCol || compactShort) 9.dp else 12.dp,
                        vertical = if (compactShort) 6.dp else 10.dp,
                    ),
                    modifier = Modifier.heightIn(min = if (compactShort) 34.dp else 40.dp),
                ) {
                    Text(
                        "全部 ${stats.lessonCount} 讲",
                        fontSize = if (narrowTwoCol || compactShort) 11.5.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        } else if (!series.isAvailable) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onPrimaryAction,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(
                        horizontal = if (compactShort) 12.dp else 14.dp,
                        vertical = if (compactShort) 6.dp else 8.dp,
                    ),
                    modifier = Modifier.heightIn(min = if (compactShort) 34.dp else 38.dp),
                ) {
                    Text("查看课程预告 ›", fontSize = if (compactShort) 12.sp else 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** 底部克制 1 行今日快捷条：不抢课程主角，仅在有待清复仇错题或今日一刀未破时轻提示。 */
@Composable
private fun DailyShortcutBar(
    openMistakeCount: Int,
    dailyTrapSolvedToday: Boolean,
    onGoOpenings: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val shape = RoundedCornerShape(14.dp)
    val text = when {
        openMistakeCount > 0 -> "今日还有 $openMistakeCount 道复仇错题待清"
        !dailyTrapSolvedToday -> "今日一刀待接招 · 30 秒练一把"
        else -> return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.86f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), shape)
            .clickable(role = Role.Button, onClick = onGoOpenings)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(YiJieIcons.Decisive, contentDescription = null, tint = crimson, modifier = Modifier.size(16.dp))
        Text(
            text,
            fontSize = 12.sp,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "去开局 ›",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = crimson,
            maxLines = 1,
        )
    }
}

@Composable
private fun UpcomingCourseSheet(
    series: CourseSeries,
    maxHeightDp: Int,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val amber = if (scheme.surface.luminance() > 0.5f) Color(0xFFB36B00) else Color(0xFFF0B44C)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(series.lecturer, fontSize = 12.sp, color = amber, fontWeight = FontWeight.SemiBold)
                Text(series.title, fontFamily = BrandKaiFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            }
            StatusPill("筹备中 · 即将上线", color = amber)
        }
        Text(series.tagline, fontSize = 14.sp, lineHeight = 20.sp, color = scheme.onSurfaceVariant)
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
        Text("规划内容亮点", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        series.plannedTopics.forEach { topic ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Text("•", color = amber, fontWeight = FontWeight.Bold)
                Text(topic, fontSize = 13.sp, lineHeight = 19.sp, color = scheme.onSurface)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("知道了", fontWeight = FontWeight.Bold) }
        }
    }
}
