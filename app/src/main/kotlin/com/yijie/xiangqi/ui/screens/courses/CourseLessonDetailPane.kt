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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.window.DialogProperties
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseSeries
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.screens.study.CourseNotes
import com.yijie.xiangqi.ui.screens.study.NoteBlockView
import com.yijie.xiangqi.ui.screens.study.StudyViewModel
import com.yijie.xiangqi.ui.screens.study.VariationNature
import com.yijie.xiangqi.ui.screens.study.variationNatureColor
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent

private const val COLLECT_CONFIRM_THRESHOLD = 20

/**
 * 第 3 层：单讲全变招通关工作台（核心价值承载页）。
 * - 0 变例原理讲（如 `C02 布局三大原则`）：专属清爽心法讲义 + 视频联动 + 标记已学 + 进入下一讲；
 * - 常规多变招讲（如 `C08` 12 变 / `C09` 14 变）：全部变招按原课顺序 100% 展示，零步数/段位隐藏，
 *   顶部单讲总览 + 主 CTA「一键连学本讲全部变招 / 续学下一未学变招 (k/N) → / 🎉 全讲已通关」+「全讲收录盲背」。
 */
@Composable
internal fun CourseLessonDetailPane(
    series: CourseSeries,
    lesson: CourseLesson,
    vm: CoursesViewModel,
    studyVm: StudyViewModel,
    settings: Settings,
    onPickVideoFolder: () -> Unit,
    onOpenStudy: (variation: CourseVariation?, autoSeek: Boolean, openVideo: Boolean) -> Unit,
    onStartTreeQuiz: (Side, TreeQuizMode) -> Unit,
    onOpenNextLesson: (CourseLesson) -> Unit,
    onBack: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val adaptive = LocalAdaptiveLayout.current
    val isLight = scheme.surface.luminance() > 0.5f
    val crimson = redSideAccent()
    val emerald = if (isLight) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val indigo = if (isLight) Color(0xFF215B91) else Color(0xFF2F69A3)
    val vars = vm.varsForLesson(lesson.id)
    val lessons = vm.lessonsFor(series.id)
    val nextLesson = remember(lessons, lesson.id) { CourseProgressLogic.nextLesson(lessons, lesson.id) }
    val progress = CourseProgressLogic.lessonProgress(lesson, vars, settings.learnedCourseVars, settings.watchedLessons)
    val hasVideo = studyVm.videoFor(lesson) != null
    val isPrincipleOnly = vars.isEmpty()

    if (isPrincipleOnly) {
        PrincipleLessonDetail(
            lesson = lesson,
            watched = progress.isCompleted,
            hasVideo = hasVideo,
            nextLesson = nextLesson,
            onToggleWatched = { vm.setLessonWatched(lesson.id, !progress.isCompleted) },
            onPickVideoFolder = onPickVideoFolder,
            onPlayVideo = { onOpenStudy(null, false, true) },
            onOpenFreeBoard = { onOpenStudy(null, false, false) },
            onOpenNextLesson = onOpenNextLesson,
            onBack = onBack,
        )
        return
    }

    val nextUnlearned = remember(vars, settings.learnedCourseVars) {
        CourseProgressLogic.nextUnlearnedVariation(vars, settings.learnedCourseVars)
    }
    val blocks = remember(lesson.id) { CourseNotes.parse(lesson.notes) }
    var notesExpanded by rememberSaveable(lesson.id) { mutableStateOf(false) }
    var showTreeQuizSideDialog by remember { mutableStateOf(false) }
    var showCollectSideDialog by remember { mutableStateOf(false) }
    var pendingConfirmSide by remember { mutableStateOf<Side?>(null) }
    val (redTestable, redSkipped) = remember(vars) { LessonTreeQuizEngine.countTestable(vars, Side.RED) }
    val (blackTestable, blackSkipped) = remember(vars) { LessonTreeQuizEngine.countTestable(vars, Side.BLACK) }
    val redGoodOnly = remember(vars) { LessonTreeQuizEngine.countGoodOnly(vars, Side.RED) }
    val blackGoodOnly = remember(vars) { LessonTreeQuizEngine.countGoodOnly(vars, Side.BLACK) }
    val defaultQuizSide = remember(vars) { LessonTreeQuizEngine.defaultQuizSide(vars) }
    var selectedQuizMode by remember(lesson.id) { mutableStateOf(TreeQuizMode.ALL) }
    val btnFg = if (crimson.luminance() > 0.52f) Color(0xFF1F120E) else Color.White

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "第${lesson.number}讲 · ${lesson.title}",
            subtitle = "${lesson.chapter} · 全部 ${vars.size} 条变招",
            onBack = onBack,
        ) {
            StatusPill(
                text = if (progress.isCompleted) "已通关 ✓" else "已学 ${progress.learned}/${progress.total}",
                color = if (progress.isCompleted) emerald else crimson,
            )
        }

        val cols = adaptive.listColumns.coerceAtLeast(1)
        AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 1080.dp) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                // 顶部单讲总览卡
                item("overview") {
                    AdaptiveCenteredBox(maxWidth = 880.dp) {
                        val shape = RoundedCornerShape(20.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .clip(shape)
                                .background(scheme.surfaceContainer.copy(alpha = 0.95f))
                                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), shape)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // 进度条 + 视频状态
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        if (progress.isCompleted) {
                                            "本讲全部 ${progress.total} 条变招已通关"
                                        } else {
                                            "单讲通关进度：已学 ${progress.learned}/${progress.total} 变"
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (progress.isCompleted) emerald else scheme.onSurface,
                                    )
                                    LinearProgressIndicator(
                                        progress = { progress.fraction },
                                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                                        color = emerald,
                                        trackColor = scheme.onSurface.copy(alpha = 0.10f),
                                        drawStopIndicator = {},
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                if (hasVideo) {
                                    StatusPill(
                                        "▶ 视频就绪",
                                        color = emerald,
                                        modifier = Modifier.clickable { onOpenStudy(nextUnlearned?.second ?: vars.first(), true, true) },
                                    )
                                } else {
                                    StatusPill(
                                        "关联视频",
                                        color = scheme.primary,
                                        modifier = Modifier.clickable(onClick = onPickVideoFolder),
                                    )
                                }
                            }

                            // 讲义要点预览（可展开全文）
                            if (blocks.isNotEmpty()) {
                                val preview = if (notesExpanded) blocks else blocks.take(3)
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(scheme.surfaceVariant.copy(alpha = 0.35f))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    preview.forEach { NoteBlockView(it) }
                                    if (blocks.size > 3) {
                                        Text(
                                            if (notesExpanded) "收起讲义 ▲" else "展开本讲完整讲义（共 ${blocks.size} 段）▾",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = crimson,
                                            modifier = Modifier
                                                .padding(top = 4.dp)
                                                .clickable { notesExpanded = !notesExpanded },
                                        )
                                    }
                                }
                            }

                            // 主 CTA：一键连学 / 续学下一未学变招 / 全讲通关重刷
                            val (ctaText, ctaTarget, ctaColor) = when {
                                progress.learned == 0 -> Triple(
                                    "一键连学本讲全部 ${vars.size} 条变招 →",
                                    vars.first(),
                                    crimson,
                                )
                                nextUnlearned != null -> Triple(
                                    "续学下一未学变招（第 ${nextUnlearned.first + 1}/${vars.size} 变）→",
                                    nextUnlearned.second,
                                    crimson,
                                )
                                else -> Triple(
                                    "🎉 全讲 ${vars.size} 变已通关 · 重新连刷",
                                    vars.first(),
                                    emerald,
                                )
                            }
                            val activeBtnFg = if (ctaColor.luminance() > 0.52f) Color(0xFF1F120E) else Color.White
                            Button(
                                onClick = { onOpenStudy(ctaTarget, false, false) },
                                colors = ButtonDefaults.buttonColors(containerColor = ctaColor, contentColor = activeBtnFg),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(YiJieIcons.Play, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(ctaText, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }

                            // Cycle 4B 核心主入口：全讲变招树全局默写（DEC-015）
                            Button(
                                onClick = {
                                    selectedQuizMode = TreeQuizMode.ALL
                                    showTreeQuizSideDialog = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = indigo, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(YiJieIcons.Blind, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "全讲全局默写 · 全 ${vars.size} 变",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // 辅助行：全讲收录盲背 + 下一讲直达
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = { showCollectSideDialog = true },
                                    enabled = !vm.collecting,
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        if (vm.collecting) "正在收录…" else "全讲收录盲背 (${vars.size})",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                                if (nextLesson != null) {
                                    OutlinedButton(
                                        onClick = { onOpenNextLesson(nextLesson) },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            "下一讲：第${nextLesson.number}讲 ›",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item("vars-header") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "本讲全部变招（${vars.size} 条 · 原课顺序）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text("点任意行进棋盘", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                    }
                }

                // 严守 DEC-014：100% 展示全部变招，绝不做步数或段位隐藏
                if (cols <= 1) {
                    itemsIndexed(vars, key = { _, v -> v.id }) { idx, v ->
                        val learned = v.id in settings.learnedCourseVars
                        val isLast = v.id == settings.lastCourseVarId
                        LessonVariationCard(
                            index = idx,
                            variation = v,
                            learned = learned,
                            isLast = isLast,
                            onClick = { onOpenStudy(v, false, false) },
                        )
                    }
                } else {
                    val indexed = vars.mapIndexed { idx, v -> idx to v }
                    items(indexed.chunked(cols), key = { row -> "vrow-${row.first().second.id}" }) { row ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { (idx, v) ->
                                val learned = v.id in settings.learnedCourseVars
                                val isLast = v.id == settings.lastCourseVarId
                                LessonVariationCard(
                                    index = idx,
                                    variation = v,
                                    learned = learned,
                                    isLast = isLast,
                                    onClick = { onOpenStudy(v, false, false) },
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
            }
        }
    }

    if (showTreeQuizSideDialog) {
        val isGoodOnly = selectedQuizMode == TreeQuizMode.USER_GOOD_ONLY
        val redCount = if (isGoodOnly) redGoodOnly else redTestable
        val blackCount = if (isGoodOnly) blackGoodOnly else blackTestable
        val shortLand = adaptive.isShortHeight
        val redTitle = if (isGoodOnly) "执红只考正着（$redCount/$redTestable 变）" else "执红全局默写（$redCount 变）"
        val redSub = when {
            isGoodOnly && redCount == 0 -> "本讲该方均为反例警示，请用全量模式"
            isGoodOnly -> "已滤去 ${redTestable - redCount} 条我方反例/陷阱 · 保留全部我方正着与反杀"
            redSkipped > 0 -> "已略 $redSkipped 条单步演示 · 执红视角开考"
            else -> "本讲全部 $redCount 条变招完整开考"
        }
        val blackTitle = if (isGoodOnly) "执黑只考正着（$blackCount/$blackTestable 变）" else "执黑全局默写（$blackCount 变）"
        val blackSub = when {
            isGoodOnly && blackCount == 0 -> "本讲该方均为反例警示，请用全量模式"
            isGoodOnly -> "已滤去 ${blackTestable - blackCount} 条我方反例/陷阱 · 保留全部我方正着与反杀"
            blackSkipped > 0 -> "已略 $blackSkipped 条红方单步演示 · 执黑视角开考"
            else -> "本讲全部 $blackCount 条变招完整开考"
        }
        AlertDialog(
            onDismissRequest = { showTreeQuizSideDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = !shortLand),
            modifier = if (shortLand) Modifier.widthIn(max = 580.dp).fillMaxWidth(0.90f) else Modifier,
            title = {
                Text(
                    "全讲全局默写 · 第${lesson.number}讲",
                    fontSize = if (shortLand) 18.sp else 22.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(if (shortLand) 6.dp else 10.dp),
                ) {
                    // Cycle 4C 模式切换胶囊：默认「全讲全量（含反例）」，可选「只考我方正着」
                    val pillIndigo = if (isLight) Color(0xFF215B91) else Color(0xFF6AB0F3)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuizModeTogglePill(
                            label = "全讲全量（含反例）",
                            selected = !isGoodOnly,
                            accent = pillIndigo,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedQuizMode = TreeQuizMode.ALL },
                        )
                        QuizModeTogglePill(
                            label = "只考我方正着",
                            selected = isGoodOnly,
                            accent = emerald,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedQuizMode = TreeQuizMode.USER_GOOD_ONLY },
                        )
                    }
                    Text(
                        if (!isGoodOnly) {
                            if (shortLand) {
                                "按本讲变招树自由默写：自动跟随你的变招，对手轮考未默应法，一键直跳下一未默分叉口。"
                            } else {
                                "按本讲完整变招树自由默写：走到分叉口，你走哪路变招就自动跟哪路；对手自动轮考未默应法，走完一路一键直跳下一未默分叉口。"
                            }
                        } else {
                            if (shortLand) {
                                "只考我方正着与实战反杀线，自动剔除需我方主动踩陷阱/反例的演示线。"
                            } else {
                                "只考我方正着（100% 保留对手踩陷阱、我方精准反杀的实战必考线），自动剔除需我方主动踩陷阱/反例的演示线。"
                            }
                        },
                        fontSize = if (shortLand) 11.sp else 12.sp,
                        lineHeight = if (shortLand) 15.sp else 18.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    if (shortLand) {
                        // 5-P3-1：手机横屏矮屏态红/黑双卡左右并排，首屏同框免盲滚
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QuizSideChoiceCard(
                                title = redTitle,
                                subtitle = redSub,
                                recommended = defaultQuizSide == Side.RED,
                                accent = crimson,
                                enabled = redCount > 0,
                                compact = true,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onClick = {
                                    showTreeQuizSideDialog = false
                                    onStartTreeQuiz(Side.RED, selectedQuizMode)
                                },
                            )
                            QuizSideChoiceCard(
                                title = blackTitle,
                                subtitle = blackSub,
                                recommended = defaultQuizSide == Side.BLACK,
                                accent = indigo,
                                enabled = blackCount > 0,
                                compact = true,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onClick = {
                                    showTreeQuizSideDialog = false
                                    onStartTreeQuiz(Side.BLACK, selectedQuizMode)
                                },
                            )
                        }
                    } else {
                        QuizSideChoiceCard(
                            title = redTitle,
                            subtitle = redSub,
                            recommended = defaultQuizSide == Side.RED,
                            accent = crimson,
                            enabled = redCount > 0,
                            onClick = {
                                showTreeQuizSideDialog = false
                                onStartTreeQuiz(Side.RED, selectedQuizMode)
                            },
                        )
                        QuizSideChoiceCard(
                            title = blackTitle,
                            subtitle = blackSub,
                            recommended = defaultQuizSide == Side.BLACK,
                            accent = indigo,
                            enabled = blackCount > 0,
                            onClick = {
                                showTreeQuizSideDialog = false
                                onStartTreeQuiz(Side.BLACK, selectedQuizMode)
                            },
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showTreeQuizSideDialog = false }) { Text("取消") }
            },
        )
    }

    if (showCollectSideDialog) {
        AlertDialog(
            onDismissRequest = { showCollectSideDialog = false },
            title = { Text("全讲收录盲背 · 第${lesson.number}讲") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "选择你想作为哪一方进行 FSRS 抗遗忘盲背（共 ${vars.size} 条变招；受每日新卡上限 ${settings.dailyNewCardLimit} 张保护，不会爆仓）。",
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        showCollectSideDialog = false
                        if (vars.size >= COLLECT_CONFIRM_THRESHOLD) pendingConfirmSide = Side.RED
                        else vm.collectLessonToRepertoire(lesson, vars, Side.RED)
                    }) { Text("执红收录", color = crimson, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = {
                        showCollectSideDialog = false
                        if (vars.size >= COLLECT_CONFIRM_THRESHOLD) pendingConfirmSide = Side.BLACK
                        else vm.collectLessonToRepertoire(lesson, vars, Side.BLACK)
                    }) { Text("执黑收录", fontWeight = FontWeight.Bold) }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCollectSideDialog = false }) { Text("取消") }
            },
        )
    }

    pendingConfirmSide?.let { side ->
        val sideText = if (side == Side.RED) "红" else "黑"
        AlertDialog(
            onDismissRequest = { pendingConfirmSide = null },
            title = { Text("确认批量收录 ${vars.size} 条变化？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "将把「第${lesson.number}讲 · ${lesson.title}」的全部 ${vars.size} 条变化（执$sideText）加入武器库并生成复习卡。\n\n" +
                            "受每日新卡上限（当前 ${settings.dailyNewCardLimit} 张/天）保护，新卡会按天分批释放，不会一次爆仓。",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingConfirmSide = null
                    vm.collectLessonToRepertoire(lesson, vars, side)
                }) { Text("确认收录", color = emerald, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmSide = null }) { Text("取消") }
            },
        )
    }
}

/** `C02 布局三大原则` 等 0 变例原理讲专属清爽视图：心法讲义 + 视频联动 + 标记已学 + 顺滑进下一讲。 */
@Composable
private fun PrincipleLessonDetail(
    lesson: CourseLesson,
    watched: Boolean,
    hasVideo: Boolean,
    nextLesson: CourseLesson?,
    onToggleWatched: () -> Unit,
    onPickVideoFolder: () -> Unit,
    onPlayVideo: () -> Unit,
    onOpenFreeBoard: () -> Unit,
    onOpenNextLesson: (CourseLesson) -> Unit,
    onBack: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val emerald = if (scheme.surface.luminance() > 0.5f) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val blocks = remember(lesson.id) { CourseNotes.parse(lesson.notes) }
    val btnFg = if (crimson.luminance() > 0.52f) Color(0xFF1F120E) else Color.White

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "第${lesson.number}讲 · ${lesson.title}",
            subtitle = "${lesson.chapter} · 原理心法课",
            onBack = onBack,
        ) {
            StatusPill(
                text = if (watched) "已学 ✓" else "原理课",
                color = if (watched) emerald else scheme.tertiary,
            )
        }
        AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 840.dp) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("hero") {
                val shape = RoundedCornerShape(20.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(scheme.surfaceContainer.copy(alpha = 0.95f))
                        .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), shape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill("原理精讲 · 无固定定式变招", color = scheme.tertiary)
                        Spacer(Modifier.weight(1f))
                        if (hasVideo) {
                            StatusPill("▶ 播放视频", color = emerald, modifier = Modifier.clickable(onClick = onPlayVideo))
                        } else {
                            StatusPill("关联视频", color = scheme.primary, modifier = Modifier.clickable(onClick = onPickVideoFolder))
                        }
                    }
                    Text(
                        "本讲为整套《布局一点通》的总纲心法，先建立全局出子、子力协调与先手效率三大原则，后续 47 讲 655 条变招皆由此推演。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onToggleWatched,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                if (watched) "✓ 已标记学完" else "标记本讲已学",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (watched) emerald else scheme.onSurface,
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenFreeBoard,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("打开自由摆盘", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (nextLesson != null) {
                        Button(
                            onClick = { onOpenNextLesson(nextLesson) },
                            colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = btnFg),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "进入第 ${nextLesson.number} 讲：${nextLesson.title} →",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            item("notes") {
                val shape = RoundedCornerShape(20.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(scheme.surfaceContainer.copy(alpha = 0.92f))
                        .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), shape)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "核心讲义 · 布局三大原则",
                        fontFamily = BrandKaiFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = crimson,
                    )
                    HorizontalDivider(
                        color = scheme.outlineVariant.copy(alpha = 0.45f),
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                    if (blocks.isEmpty()) {
                        Text("本讲暂无文字讲义，可直接关联本地视频或进入下一讲学习。", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    } else {
                        blocks.forEach { NoteBlockView(it) }
                    }
                }
            }
            item("tail") { Spacer(Modifier.height(14.dp)) }
        }
        }
    }
}

@Composable
private fun LessonVariationCard(
    index: Int,
    variation: CourseVariation,
    learned: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    outerPadding: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val emerald = if (scheme.surface.luminance() > 0.5f) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val nature = remember(variation.explanation) { VariationNature.parse(variation.explanation) }
    val natColor = variationNatureColor(nature)
    val gist = remember(variation.explanation, variation.line.chinese) {
        VariationNature.gistText(variation.explanation).ifBlank {
            val start = (variation.branchPly - 1).coerceIn(0, (variation.line.chinese.size - 1).coerceAtLeast(0))
            buildString {
                if (start > 0) append("… ")
                append(variation.line.chinese.drop(start).take(6).joinToString(" "))
                if (start + 6 < variation.line.chinese.size) append(" …")
            }
        }
    }
    val shape = RoundedCornerShape(16.dp)

    Row(
        modifier
            .fillMaxWidth()
            .then(if (outerPadding) Modifier.padding(horizontal = 12.dp, vertical = 3.dp) else Modifier)
            .clip(shape)
            .background(
                when {
                    isLast -> crimson.copy(alpha = 0.08f)
                    learned -> emerald.copy(alpha = 0.06f)
                    else -> scheme.surfaceContainer.copy(alpha = 0.90f)
                },
            )
            .border(
                1.dp,
                when {
                    isLast -> crimson.copy(alpha = 0.45f)
                    learned -> emerald.copy(alpha = 0.35f)
                    else -> scheme.outlineVariant.copy(alpha = 0.45f)
                },
                shape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 序号圆章 / 已学翡翠勾
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(if (learned) emerald.copy(alpha = 0.16f) else scheme.surfaceContainerHighest)
                .border(1.dp, if (learned) emerald else scheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (learned) {
                Icon(YiJieIcons.Check, contentDescription = "已学", tint = emerald, modifier = Modifier.size(16.dp))
            } else {
                Text(
                    "%02d".format(index + 1),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    variation.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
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
                if (nature != VariationNature.UNKNOWN) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(natColor.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            "${nature.badge}${nature.shortLabel}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = natColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            val meta = buildString {
                append("${variation.line.moves.size} 步")
                if (variation.branchPly > 0) append(" · 第${variation.branchPly + 1}步分支")
                variation.startSec?.let { append(" · ${CourseNotes.time(it)}") }
                append(" · ${variation.verificationLabel}")
            }
            Text(meta, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (gist.isNotBlank()) {
                Text(gist, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(6.dp))
        Text("›", fontSize = 16.sp, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun QuizSideChoiceCard(
    title: String,
    subtitle: String,
    recommended: Boolean,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (enabled) accent.copy(alpha = if (recommended) 0.14f else 0.08f) else scheme.surfaceVariant.copy(alpha = 0.35f))
            .border(
                width = if (recommended && enabled) 1.5.dp else 1.dp,
                color = if (enabled) accent.copy(alpha = if (recommended) 0.55f else 0.32f) else scheme.outlineVariant.copy(alpha = 0.4f),
                shape = shape,
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)) {
                Text(
                    title,
                    fontSize = if (compact) 13.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (recommended && enabled) {
                    StatusPill(
                        "推荐",
                        color = accent,
                        horizontalPadding = if (compact) 6.dp else 10.dp,
                        verticalPadding = if (compact) 2.dp else 4.dp,
                    )
                }
            }
            Text(
                subtitle,
                fontSize = if (compact) 11.sp else 12.sp,
                lineHeight = if (compact) 15.sp else 17.sp,
                color = scheme.onSurfaceVariant,
                maxLines = if (compact) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // Cycle 5 (4C-P3-2): 0 正着禁用卡片彻底隐藏右侧「›」箭头，视觉上无误导性可点暗示
        if (enabled) {
            Text("›", fontSize = if (compact) 16.sp else 18.sp, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
internal fun QuizModeTogglePill(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else scheme.surfaceVariant.copy(alpha = 0.42f))
            .border(
                width = if (selected) 1.4.dp else 1.dp,
                color = if (selected) accent else scheme.outlineVariant.copy(alpha = 0.45f),
                shape = shape,
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
