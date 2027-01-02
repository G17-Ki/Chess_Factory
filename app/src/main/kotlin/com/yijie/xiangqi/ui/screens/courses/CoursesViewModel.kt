package com.yijie.xiangqi.ui.screens.courses

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseSeries
import com.yijie.xiangqi.data.knowledge.CourseSeriesCatalog
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.user.CardSources
import com.yijie.xiangqi.data.user.ReviewItem
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.ui.screens.openings.OpeningLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** `[课程]` 顶层 Tab 内 4 层主路径 + 课内全讲全局默写 / 单变默写栈节点（切换底部 Tab 完整保留）。 */
sealed interface CoursePage {
    data object Hub : CoursePage
    data class Catalog(val seriesId: String) : CoursePage
    data class LessonDetail(val seriesId: String, val lessonId: String) : CoursePage
    data class StudyBoard(
        val seriesId: String,
        val lessonId: String,
        val variationId: String? = null,
        val autoSeek: Boolean = false,
        val openVideo: Boolean = false,
        val launchToken: Int = 0,
    ) : CoursePage
    data class TreeQuiz(
        val seriesId: String,
        val lessonId: String,
        val side: Side = Side.RED,
        val mode: TreeQuizMode = TreeQuizMode.ALL,
        val initialPathUci: List<String> = emptyList(),
        val launchToken: Int = 0,
    ) : CoursePage
    data class SprintQuiz(
        val seriesId: String,
        val lessonId: String,
        val variation: CourseVariation,
        val side: Side = Side.RED,
        val initialPly: Int = 0,
    ) : CoursePage
}

/**
 * `[课程]` 书院 ViewModel：管理全套讲师系列、48 讲 / 655 变例运行时数据、4 层导航栈与变例级通关持久化。
 */
class CoursesViewModel(val graph: DataGraph) : ViewModel() {

    val stack = mutableStateListOf<CoursePage>(CoursePage.Hub)
    val currentPage: CoursePage get() = stack.last()

    var kb by mutableStateOf<KnowledgeBase?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set

    var lessonsBySeries by mutableStateOf<Map<String, List<CourseLesson>>>(emptyMap())
        private set
    var varsBySeries by mutableStateOf<Map<String, List<CourseVariation>>>(emptyMap())
        private set
    var varsByLesson by mutableStateOf<Map<String, List<CourseVariation>>>(emptyMap())
        private set

    // 目录页筛选记忆（从单讲返回目录保持搜索词与卷次状态）
    var catalogQuery by mutableStateOf("")
    var catalogChapter by mutableStateOf<String?>(null)

    var collecting by mutableStateOf(false)
        private set
    var toast by mutableStateOf<String?>(null)
        private set
    private var toastJob: Job? = null
    private var launchSeq = 0
    /** 已应用到 StudyViewModel 的最近一次 StudyBoard launchToken（防止屏幕旋转或配置变更重建时重复 openLesson 重置当前步数）。 */
    var lastAppliedStudyLaunchToken: Int = -1

    init {
        loadAll()
    }

    fun showToast(msg: String) {
        toast = msg
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(3200)
            toast = null
        }
    }

    fun dismissToast() {
        toastJob?.cancel()
        toast = null
    }

    fun loadAll() {
        viewModelScope.launch {
            loading = true
            try {
                val base = graph.knowledge()
                val loaded = withContext(Dispatchers.IO) {
                    val lMap = LinkedHashMap<String, List<CourseLesson>>()
                    val vMap = LinkedHashMap<String, List<CourseVariation>>()
                    val byLesson = LinkedHashMap<String, List<CourseVariation>>()
                    for (s in CourseSeriesCatalog.all) {
                        val key = s.dbCourseKey ?: continue
                        val lessons = base.courseLessons(key)
                        val vars = base.courseVariationsByCourse(key)
                        lMap[s.id] = lessons
                        vMap[s.id] = vars
                        vars.groupBy { it.lessonId }.forEach { (lid, list) -> byLesson[lid] = list }
                    }
                    Triple(lMap, vMap, byLesson)
                }
                kb = base
                lessonsBySeries = loaded.first
                varsBySeries = loaded.second
                varsByLesson = loaded.third
                loadError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loadError = e.message ?: e.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }

    fun lessonsFor(seriesId: String): List<CourseLesson> = lessonsBySeries[seriesId].orEmpty()
    fun varsForSeries(seriesId: String): List<CourseVariation> = varsBySeries[seriesId].orEmpty()
    fun varsForLesson(lessonId: String): List<CourseVariation> = varsByLesson[lessonId].orEmpty()
    fun lessonById(seriesId: String, lessonId: String): CourseLesson? =
        lessonsBySeries[seriesId]?.firstOrNull { it.id == lessonId }
            ?: lessonsBySeries.values.asSequence().flatten().firstOrNull { it.id == lessonId }

    fun seriesForLesson(lessonId: String): CourseSeries {
        for (s in CourseSeriesCatalog.all) {
            if (lessonsBySeries[s.id]?.any { it.id == lessonId } == true) return s
        }
        return CourseSeriesCatalog.defaultAvailable()
    }

    // ------------------------------------------------------------------ 4 层导航栈

    fun openCatalog(seriesId: String) {
        if (currentPage is CoursePage.Catalog && (currentPage as CoursePage.Catalog).seriesId == seriesId) return
        stack.clear()
        stack.add(CoursePage.Hub)
        stack.add(CoursePage.Catalog(seriesId))
    }

    fun openLessonDetail(seriesId: String, lessonId: String) {
        // 确保返回栈结构清晰：Hub -> Catalog -> LessonDetail
        if (stack.none { it is CoursePage.Catalog && it.seriesId == seriesId }) {
            stack.clear()
            stack.add(CoursePage.Hub)
            stack.add(CoursePage.Catalog(seriesId))
        } else {
            while (stack.size > 2) stack.removeAt(stack.lastIndex)
        }
        stack.add(CoursePage.LessonDetail(seriesId, lessonId))
    }

    fun openStudyBoard(
        seriesId: String,
        lessonId: String,
        variationId: String? = null,
        autoSeek: Boolean = false,
        openVideo: Boolean = false,
    ) {
        // 保持 4 层层级：Hub -> Catalog -> LessonDetail -> StudyBoard，从棋盘返回恒定落回本讲工作台
        stack.clear()
        stack.add(CoursePage.Hub)
        stack.add(CoursePage.Catalog(seriesId))
        stack.add(CoursePage.LessonDetail(seriesId, lessonId))
        stack.add(
            CoursePage.StudyBoard(
                seriesId = seriesId,
                lessonId = lessonId,
                variationId = variationId,
                autoSeek = autoSeek,
                openVideo = openVideo,
                launchToken = ++launchSeq,
            ),
        )
        rememberCurrentPosition(lessonId, variationId)
    }

    /** 在棋盘页切换上一讲 / 下一讲时同步栈中的当前讲次，确保左上角返回始终回到当前讲的单讲工作台。 */
    fun syncStudyLesson(seriesId: String, lessonId: String, variationId: String?) {
        val top = stack.lastOrNull() as? CoursePage.StudyBoard ?: return
        if (top.lessonId != lessonId) {
            if (stack.size >= 3 && stack[stack.lastIndex - 1] is CoursePage.LessonDetail) {
                stack[stack.lastIndex - 1] = CoursePage.LessonDetail(seriesId, lessonId)
            }
            stack[stack.lastIndex] = top.copy(lessonId = lessonId, variationId = variationId)
        } else if (top.variationId != variationId) {
            stack[stack.lastIndex] = top.copy(variationId = variationId)
        }
        rememberCurrentPosition(lessonId, variationId)
    }

    fun openTreeQuiz(
        seriesId: String,
        lessonId: String,
        side: Side,
        mode: TreeQuizMode = TreeQuizMode.ALL,
        initialPathUci: List<String> = emptyList(),
    ) {
        val lessonVars = varsForLesson(lessonId)
        val effectiveMode = if (mode == TreeQuizMode.USER_GOOD_ONLY && LessonTreeQuizEngine.countGoodOnly(lessonVars, side) == 0) {
            showToast("该方均为反例警示，已自动切回全讲全量模式")
            TreeQuizMode.ALL
        } else {
            mode
        }
        val page = CoursePage.TreeQuiz(
            seriesId = seriesId,
            lessonId = lessonId,
            side = side,
            mode = effectiveMode,
            initialPathUci = initialPathUci,
            launchToken = ++launchSeq,
        )
        // 若当前已在单变默写，原地替换为全讲全局默写，避免返回时重新落回旧单变
        if (stack.lastOrNull() is CoursePage.SprintQuiz) {
            stack[stack.lastIndex] = page
        } else {
            stack.add(page)
        }
    }

    fun switchTreeQuizSide(newSide: Side) {
        val top = stack.lastOrNull() as? CoursePage.TreeQuiz ?: return
        val lessonVars = varsForLesson(top.lessonId)
        val nextMode = if (top.mode == TreeQuizMode.USER_GOOD_ONLY && LessonTreeQuizEngine.countGoodOnly(lessonVars, newSide) == 0) {
            showToast("该方均为反例警示，已自动切回全讲全量模式")
            TreeQuizMode.ALL
        } else {
            top.mode
        }
        stack[stack.lastIndex] = top.copy(
            side = newSide,
            mode = nextMode,
            initialPathUci = emptyList(),
            launchToken = ++launchSeq,
        )
    }

    fun saveTreeQuizCheckpoint(cp: TreeQuizCheckpoint) {
        viewModelScope.launch {
            runCatching {
                graph.settings.update { s ->
                    s.copy(courseTreeQuizCheckpoints = TreeQuizCheckpoint.upsert(s.courseTreeQuizCheckpoints, cp))
                }
            }
        }
    }

    fun clearTreeQuizCheckpoint(lessonId: String, side: Side, mode: TreeQuizMode) {
        viewModelScope.launch {
            runCatching {
                graph.settings.update { s ->
                    s.copy(courseTreeQuizCheckpoints = TreeQuizCheckpoint.remove(s.courseTreeQuizCheckpoints, lessonId, side, mode))
                }
            }
        }
    }

    fun openSprintQuiz(
        seriesId: String,
        lessonId: String,
        variation: CourseVariation,
        side: Side = variation.line.userSide,
        initialPly: Int = 0,
    ) {
        stack.add(CoursePage.SprintQuiz(seriesId, lessonId, variation, side, initialPly))
    }

    fun switchSprintVariation(newVar: CourseVariation, keepPly: Int) {
        val top = stack.lastOrNull() as? CoursePage.SprintQuiz ?: return
        stack[stack.lastIndex] = top.copy(variation = newVar, initialPly = keepPly)
    }

    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    // ------------------------------------------------------------------ 持久化进度与收录盲背

    fun rememberCurrentPosition(lessonId: String, varId: String?) {
        viewModelScope.launch {
            runCatching {
                graph.settings.update { s ->
                    s.copy(
                        lastLessonId = lessonId,
                        lastCourseVarId = varId ?: s.lastCourseVarId?.takeIf { existing ->
                            varsByLesson[lessonId]?.any { it.id == existing } == true
                        },
                    )
                }
            }
        }
    }

    fun markVariationLearned(lesson: CourseLesson, lessonVars: List<CourseVariation>, varId: String) {
        viewModelScope.launch {
            runCatching {
                val today = LocalDate.now().toEpochDay()
                var newlyCompletedLesson = false
                graph.settings.update { s ->
                    val alreadyWatched = lesson.id in s.watchedLessons
                    val next = CourseProgressLogic.markVariationLearned(lesson, lessonVars, varId, s, today)
                    newlyCompletedLesson = !alreadyWatched && lesson.id in next.watchedLessons
                    next
                }
                if (newlyCompletedLesson) {
                    showToast("🎉 第${lesson.number}讲全部 ${lessonVars.size} 变已通关！")
                }
            }
        }
    }

    fun toggleVariationLearned(lesson: CourseLesson, lessonVars: List<CourseVariation>, varId: String, learned: Boolean) {
        viewModelScope.launch {
            runCatching {
                val today = LocalDate.now().toEpochDay()
                if (learned) {
                    graph.settings.update { s ->
                        CourseProgressLogic.markVariationLearned(lesson, lessonVars, varId, s, today)
                    }
                } else {
                    graph.settings.update { s ->
                        s.copy(
                            learnedCourseVars = s.learnedCourseVars - varId,
                            watchedLessons = s.watchedLessons - lesson.id,
                        )
                    }
                }
            }
        }
    }

    fun setLessonWatched(lessonId: String, watched: Boolean) {
        viewModelScope.launch {
            runCatching {
                val today = LocalDate.now().toEpochDay()
                graph.settings.update { s ->
                    s.copy(
                        watchedLessons = if (watched) s.watchedLessons + lessonId else s.watchedLessons - lessonId,
                        lastLessonId = lessonId,
                        lastLessonWatchedDay = when {
                            watched -> today
                            s.lastLessonId == lessonId && s.lastLessonWatchedDay == today -> 0L
                            else -> s.lastLessonWatchedDay
                        },
                    )
                }
            }.onFailure { showToast("保存失败：${it.message}") }
        }
    }

    /**
     * 非污染 FSRS 策略（`SPEC-CYCLE4B-TREE-QUIZ`）：
     * 若本变招对应的 `line.id` 已在武器库存在开局卡，则静默回写复盘记录；绝不自动新建 26 变卡片污染每日队列。
     */
    fun silentSyncExistingRepertoireCards(
        variation: CourseVariation,
        side: Side,
        hadMistake: Boolean,
        usedHint: Boolean,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val sideStr = OpeningLogic.sideValue(side)
                val existing = graph.training.observeCardsOfKind(CardKind.OPENING).first()
                    .filter { it.source == CardSources.LINE && it.sourceId == variation.line.id && it.userSide == sideStr && !it.mirrored }
                if (existing.isEmpty()) return@runCatching
                for (card in existing) {
                    val expected = card.expectedMove
                    graph.training.submit(
                        ReviewItem(card, card.fen, card.acceptedMoves, false, 0.0),
                        playedMove = expected,
                        latencyMs = 1200L,
                        retries = if (hadMistake) 1 else 0,
                        usedHint = usedHint,
                        timedOut = false,
                        cpLoss = null,
                        engineAccepted = false,
                    )
                }
            }
        }
    }

    /** 全讲全局默写通关后，由用户主动点击收入 FSRS 的精选变招（默认仅错步变招，或全讲巩固）。 */
    fun collectVariationsToFsrs(lesson: CourseLesson, vars: List<CourseVariation>, side: Side, label: String) {
        if (collecting || vars.isEmpty()) return
        viewModelScope.launch {
            collecting = true
            try {
                val settings = graph.settings.current()
                val added = withContext(Dispatchers.IO) {
                    var n = 0
                    for (v in vars) n += graph.training.addLine(v.line, side, settings.trainingRank, withMirror = false)
                    n
                }
                val sideLabel = if (side == Side.RED) "红" else "黑"
                showToast(
                    if (added > 0) "已将第${lesson.number}讲 ${vars.size} 条$label（执$sideLabel）收入 FSRS，+$added 卡"
                    else "第${lesson.number}讲选定$label（执$sideLabel）已全部在武器库中",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast("收录失败：${e.message}")
            } finally {
                collecting = false
            }
        }
    }

    fun collectLessonToRepertoire(lesson: CourseLesson, vars: List<CourseVariation>, side: Side) {
        if (collecting || vars.isEmpty()) return
        viewModelScope.launch {
            collecting = true
            try {
                val settings = graph.settings.current()
                val added = withContext(Dispatchers.IO) {
                    var n = 0
                    for (v in vars) n += graph.training.addLine(v.line, side, settings.trainingRank, withMirror = false)
                    n
                }
                val sideLabel = if (side == Side.RED) "红" else "黑"
                showToast(
                    if (added > 0) "已收录第${lesson.number}讲 ${vars.size} 变（执$sideLabel），+$added 卡（日限 ${settings.dailyNewCardLimit} 新卡）"
                    else "第${lesson.number}讲（执$sideLabel）已全部在武器库中",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast("收录失败：${e.message}")
            } finally {
                collecting = false
            }
        }
    }
}
