package com.yijie.xiangqi.ui.screens.courses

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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.data.knowledge.CourseSeriesCatalog
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.ConsumeNavRequests
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.screens.openings.SprintSession
import com.yijie.xiangqi.ui.screens.study.StudyViewModel
import com.yijie.xiangqi.ui.screens.study.rememberCourseFolderPicker
import java.time.LocalDate

/**
 * 一级 Tab 1「课程」：多讲师平级课程书院（DEC-014）。
 * 4 层清晰无摩擦结构：
 * 1. CourseHubPane（黄丹青 & 大境象棋平级课程书院）
 * 2. CourseCatalogPane（全套 48 讲目录，无段位/步数过滤）
 * 3. CourseLessonDetailPane（单讲全变招通关工作台 + C02 原理讲专属视图）
 * 4. CourseStudyPane（棋盘逐着精讲 + 全变招连学衔接条 + 课内单变默写）
 */
@Composable
fun CoursesScreen(modifier: Modifier = Modifier) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val context = LocalContext.current
    val vm: CoursesViewModel = viewModel { CoursesViewModel(graph) }
    // 独立的 keyed StudyViewModel，与 [打谱] Tab 状态完全隔离，切换底部 Tab 双向零丢失
    val studyVm: StudyViewModel = viewModel(key = "course_study_vm") { StudyViewModel(graph) }
    val settings by graph.settings.settings.collectAsState(initial = Settings())
    val openMistakes by remember(graph) { graph.training.observeOpenMistakes() }.collectAsState(initial = emptyList())
    val todayEpochDay = remember { LocalDate.now().toEpochDay() }
    val dailyTrapSolvedToday = settings.dailyTrapSolvedDay == todayEpochDay && settings.dailyTrapSolvedId > 0L

    LaunchedEffect(settings.courseFolderUri) {
        studyVm.scanVideos(context, settings.courseFolderUri)
    }
    val pickVideoFolder = rememberCourseFolderPicker { studyVm.setCourseFolder(it) }

    BackHandler(enabled = vm.stack.size > 1) { vm.pop() }

    ConsumeNavRequests(AppTab.COURSES) { req ->
        if (req !is NavRequest.Course) return@ConsumeNavRequests
        val seriesId = CourseSeriesCatalog.byId(req.seriesId)?.takeIf { it.isAvailable }?.id
            ?: CourseSeriesCatalog.defaultAvailable().id
        when {
            req.lessonId != null && req.openLessonDetail -> vm.openLessonDetail(seriesId, req.lessonId)
            req.lessonId != null -> vm.openStudyBoard(
                seriesId = seriesId,
                lessonId = req.lessonId,
                variationId = req.variationId,
                autoSeek = req.autoSeek,
                openVideo = req.autoSeek,
            )
            else -> vm.openCatalog(seriesId)
        }
    }

    val page = vm.currentPage
    Box(modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState !is CoursePage.Hub
                (slideInHorizontally(tween(220)) { w -> if (forward) w / 6 else -w / 6 } + fadeIn(tween(200)))
                    .togetherWith(fadeOut(tween(150)) + slideOutHorizontally(tween(200)) { w -> if (forward) -w / 8 else w / 8 })
            },
            contentKey = { p ->
                when (p) {
                    CoursePage.Hub -> "hub"
                    is CoursePage.Catalog -> "cat:${p.seriesId}"
                    is CoursePage.LessonDetail -> "lesson:${p.seriesId}:${p.lessonId}"
                    is CoursePage.StudyBoard -> "study:${p.seriesId}"
                    is CoursePage.TreeQuiz -> "treequiz:${p.lessonId}:${p.side}:${p.mode}:${p.launchToken}"
                    is CoursePage.SprintQuiz -> "sprint:${p.variation.id}"
                }
            },
            modifier = Modifier.fillMaxSize(),
            label = "courses-page",
        ) { p ->
            when (p) {
                CoursePage.Hub -> CourseHubPane(
                    vm = vm,
                    settings = settings,
                    openMistakeCount = openMistakes.size,
                    dailyTrapSolvedToday = dailyTrapSolvedToday,
                    onOpenCatalog = { s -> vm.openCatalog(s.id) },
                    onResume = { s, target ->
                        if (target.hasHistory && target.variation != null) {
                            vm.openStudyBoard(s.id, target.lesson.id, target.variation.id)
                        } else {
                            vm.openLessonDetail(s.id, target.lesson.id)
                        }
                    },
                )
                is CoursePage.Catalog -> {
                    val series = CourseSeriesCatalog.byId(p.seriesId) ?: CourseSeriesCatalog.defaultAvailable()
                    CourseCatalogPane(
                        series = series,
                        vm = vm,
                        studyVm = studyVm,
                        settings = settings,
                        onPickVideoFolder = pickVideoFolder,
                        onRescanVideos = { studyVm.scanVideos(context, settings.courseFolderUri, force = true) },
                        onOpenLesson = { l -> vm.openLessonDetail(series.id, l.id) },
                        onBack = { vm.pop() },
                    )
                }
                is CoursePage.LessonDetail -> {
                    val series = CourseSeriesCatalog.byId(p.seriesId) ?: CourseSeriesCatalog.defaultAvailable()
                    val lesson = vm.lessonById(series.id, p.lessonId)
                    if (lesson != null) {
                        CourseLessonDetailPane(
                            series = series,
                            lesson = lesson,
                            vm = vm,
                            studyVm = studyVm,
                            settings = settings,
                            onPickVideoFolder = pickVideoFolder,
                            onOpenStudy = { variation, autoSeek, openVideo ->
                                vm.openStudyBoard(
                                    seriesId = series.id,
                                    lessonId = lesson.id,
                                    variationId = variation?.id,
                                    autoSeek = autoSeek,
                                    openVideo = openVideo,
                                )
                            },
                            onStartTreeQuiz = { side, mode ->
                                vm.openTreeQuiz(series.id, lesson.id, side, mode)
                            },
                            onOpenNextLesson = { nl -> vm.openLessonDetail(series.id, nl.id) },
                            onBack = { vm.pop() },
                        )
                    } else {
                        CourseCatalogPane(
                            series = series,
                            vm = vm,
                            studyVm = studyVm,
                            settings = settings,
                            onPickVideoFolder = pickVideoFolder,
                            onRescanVideos = { studyVm.scanVideos(context, settings.courseFolderUri, force = true) },
                            onOpenLesson = { l -> vm.openLessonDetail(series.id, l.id) },
                            onBack = { vm.pop() },
                        )
                    }
                }
                is CoursePage.StudyBoard -> CourseStudyPane(
                    page = p,
                    coursesVm = vm,
                    vm = studyVm,
                    settings = settings,
                    onPickVideoFolder = pickVideoFolder,
                    onStartTreeQuiz = { lessonId, side, mode ->
                        vm.openTreeQuiz(p.seriesId, lessonId, side, mode)
                    },
                    onStartSprint = { variation ->
                        vm.openSprintQuiz(p.seriesId, variation.lessonId, variation, side = variation.line.userSide)
                    },
                    onBack = { vm.pop() },
                )
                is CoursePage.TreeQuiz -> {
                    val lesson = vm.lessonById(p.seriesId, p.lessonId)
                    val lessonVars = vm.varsForLesson(p.lessonId)
                    if (lesson != null && lessonVars.isNotEmpty()) {
                        CourseTreeQuizPane(
                            lesson = lesson,
                            lessonVars = lessonVars,
                            userSide = p.side,
                            mode = p.mode,
                            initialPathUci = p.initialPathUci,
                            launchToken = p.launchToken,
                            settings = settings,
                            coursesVm = vm,
                            onSwitchSide = { newSide -> vm.switchTreeQuizSide(newSide) },
                            onOpenVariationStudy = { v ->
                                vm.openStudyBoard(
                                    seriesId = p.seriesId,
                                    lessonId = lesson.id,
                                    variationId = v.id,
                                    autoSeek = false,
                                    openVideo = false,
                                )
                            },
                            onExit = { vm.pop() },
                        )
                    } else {
                        vm.pop()
                    }
                }
                is CoursePage.SprintQuiz -> {
                    val kb = vm.kb
                    if (kb != null) {
                        val lessonVars = vm.varsForLesson(p.lessonId)
                        val lesson = vm.lessonById(p.seriesId, p.lessonId)
                        SprintSession(
                            graph = graph,
                            trainingRank = settings.trainingRank,
                            kb = kb,
                            line = p.variation.line,
                            side = p.side,
                            courseVar = p.variation,
                            initialPly = p.initialPly,
                            lessonVars = lessonVars,
                            onSwitchCourseVar = { newVar, keepPly -> vm.switchSprintVariation(newVar, keepPly) },
                            onOpenTreeQuiz = { side, initialPathUci ->
                                vm.openTreeQuiz(p.seriesId, p.lessonId, side, TreeQuizMode.ALL, initialPathUci)
                            },
                            onQuizCompleted = {
                                if (lesson != null) vm.markVariationLearned(lesson, lessonVars, p.variation.id)
                            },
                            onToast = vm::showToast,
                            onExit = { vm.pop() },
                            onOpenTree = { tree ->
                                nav.open(
                                    NavRequest.Opening(
                                        startFen = tree.startFen,
                                        moves = tree.moves.map { it.uci },
                                        cursor = tree.cursor,
                                    ),
                                )
                            },
                        )
                    } else {
                        vm.pop()
                    }
                }
            }
        }

        val toastMsg = vm.toast
        if (toastMsg != null) {
            val scheme = MaterialTheme.colorScheme
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .shadow(6.dp, shape)
                    .clip(shape)
                    .background(scheme.inverseSurface)
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), shape)
                    .clickable { vm.dismissToast() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(toastMsg, color = scheme.inverseOnSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
