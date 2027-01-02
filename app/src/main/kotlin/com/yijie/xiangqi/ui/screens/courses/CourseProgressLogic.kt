package com.yijie.xiangqi.ui.screens.courses

import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.settings.Settings

/** 单讲学习进度快照（支持多变招讲次与 0 变招原理讲）。 */
data class LessonProgress(
    val learned: Int,
    val total: Int,
    val isWatched: Boolean,
) {
    val isCompleted: Boolean get() = if (total > 0) learned >= total else isWatched
    val fraction: Float get() = if (total > 0) (learned.toFloat() / total).coerceIn(0f, 1f) else if (isWatched) 1f else 0f
}

/** 整个课程系列的运行时汇总统计。 */
data class CourseSeriesStats(
    val lessonCount: Int,
    val chapterCount: Int,
    val variationCount: Int,
    val totalPlies: Int,
    val learnedVarCount: Int,
    val completedLessonCount: Int,
) {
    val varFraction: Float get() = if (variationCount <= 0) 0f else (learnedVarCount.toFloat() / variationCount).coerceIn(0f, 1f)
}

/** 课程书院卡片的一键续学目标（永不硬编码不存在的讲次编号）。 */
data class CourseResumeTarget(
    val lesson: CourseLesson,
    val variation: CourseVariation?,
    /** 0-based index within the lesson; -1 when lesson has no variations (e.g. C02). */
    val variationIndex: Int,
    val totalVarsInLesson: Int,
    val hasHistory: Boolean,
) {
    val ctaLabel: String
        get() = when {
            !hasHistory -> "开始学习：从第${lesson.number}讲开始 →"
            variation != null && totalVarsInLesson > 0 ->
                "继续学习：第${lesson.number}讲 · 变例 ${variationIndex + 1}/$totalVarsInLesson →"
            else -> "继续学习：第${lesson.number}讲 · ${lesson.title} →"
        }

    /** 5-P3-4：窄双列（折叠屏竖展 720×840 / 平板竖屏 800×1280）精简主按钮文案，确保尾部 `→` 零省略完整露出。 */
    val compactCtaLabel: String
        get() = when {
            !hasHistory -> "开练 第${lesson.number}讲 →"
            variation != null && totalVarsInLesson > 0 ->
                "续学 第${lesson.number}讲 · ${variationIndex + 1}/$totalVarsInLesson →"
            else -> "续学 第${lesson.number}讲 →"
        }
}

/**
 * 课程进度、全变招连学与检索纯逻辑（无 Android/Compose 依赖，供 JVM 单测完整覆盖）。
 * 严守 DEC-014：不做任何段位/步数/变招数量裁剪。
 */
object CourseProgressLogic {

    /** 3C-P3-1：统一猜招标题格式（如 `第08讲 · 猜招打谱`，绝不再出现 `第C08讲`）。 */
    fun formatGuessTitle(lesson: CourseLesson): String = "第${lesson.number}讲 · 猜招打谱"

    /**
     * 4A-P2-1：课程棋盘研习页顶栏副标题（猜招态严格零剧透，绝不泄露变例招法名；退出猜招后恢复变例名）。
     */
    fun formatCourseStudySubtitle(
        guessOn: Boolean,
        loading: String?,
        lesson: CourseLesson?,
        curVar: CourseVariation?,
        varIndex: Int,
        totalVars: Int,
    ): String = when {
        loading != null -> loading
        guessOn -> when {
            lesson != null && varIndex >= 0 && totalVars > 0 ->
                "第${lesson.number}讲 · 变例 ${varIndex + 1}/$totalVars（猜招隐藏招法名）"
            lesson != null -> "${lesson.chapter} · ${lesson.title}"
            else -> "猜招打谱（隐藏招法名）"
        }
        curVar != null && totalVars > 0 ->
            "变例 ${varIndex.coerceAtLeast(0) + 1}/$totalVars · ${curVar.title}"
        lesson != null -> "${lesson.chapter} · 原理精讲"
        else -> "名师课程逐着研习"
    }

    /** 4A-P2-1：打谱台顶栏副标题（猜招态隐藏可能含变例招法名的副标题）。 */
    fun formatStudySubtitle(
        guessOn: Boolean,
        loading: String?,
        lesson: CourseLesson?,
        gameSubtitle: String?,
    ): String = when {
        loading != null -> loading
        guessOn -> lesson?.let { "${it.chapter} · 猜招隐藏招法名" } ?: "猜招打谱 · 隐藏招法名"
        else -> gameSubtitle ?: "我的棋谱 · 名局库 · 复盘分析"
    }

    /**
     * 4A-P2-1：速背/本变默写顶栏主标题（默写 QUIZ 阶段严格隐藏变例招法名与骨架线名，离开 QUIZ 自动恢复原名）。
     */
    fun formatSprintHeaderTitle(
        isQuiz: Boolean,
        courseVar: CourseVariation?,
        lessonVars: List<CourseVariation>,
        lineName: String,
        side: Side,
    ): String {
        if (!isQuiz) return courseVar?.title ?: lineName
        if (courseVar != null) {
            val num = courseVar.lessonId.removePrefix("C")
            val idx = lessonVars.indexOfFirst { it.id == courseVar.id }
            return if (idx >= 0 && lessonVars.isNotEmpty()) {
                "第${num}讲 · 变例 ${idx + 1}/${lessonVars.size} 默写"
            } else {
                "第${num}讲 · 单变默写"
            }
        }
        return "骨架默写 · 执${if (side == Side.RED) "红" else "黑"}"
    }

    fun lessonProgress(
        lesson: CourseLesson,
        lessonVars: List<CourseVariation>,
        learnedVars: Set<String>,
        watchedLessons: Set<String>,
    ): LessonProgress {
        val total = lessonVars.size
        val learned = if (total > 0) lessonVars.count { it.id in learnedVars } else 0
        val watched = lesson.id in watchedLessons || (total > 0 && learned >= total)
        return LessonProgress(learned = learned, total = total, isWatched = watched)
    }

    fun computeSeriesStats(
        lessons: List<CourseLesson>,
        allVars: List<CourseVariation>,
        learnedVars: Set<String>,
        watchedLessons: Set<String>,
    ): CourseSeriesStats {
        val varsByLesson = allVars.groupBy { it.lessonId }
        val chapters = lessons.map { it.chapter }.filter { it.isNotBlank() }.distinct().size
        val varIds = allVars.map { it.id }.toHashSet()
        val learnedCount = learnedVars.count { it in varIds }
        val completedLessons = lessons.count { l ->
            lessonProgress(l, varsByLesson[l.id].orEmpty(), learnedVars, watchedLessons).isCompleted
        }
        return CourseSeriesStats(
            lessonCount = lessons.size,
            chapterCount = chapters,
            variationCount = allVars.size,
            totalPlies = allVars.sumOf { it.line.moves.size },
            learnedVarCount = learnedCount,
            completedLessonCount = completedLessons,
        )
    }

    /** 查找本讲下一条未学变招（按原课顺序），全部已学时返回 null。 */
    fun nextUnlearnedVariation(
        lessonVars: List<CourseVariation>,
        learnedVars: Set<String>,
    ): Pair<Int, CourseVariation>? {
        val idx = lessonVars.indexOfFirst { it.id !in learnedVars }
        return if (idx >= 0) idx to lessonVars[idx] else null
    }

    /**
     * 课程棋盘末尾「下一变招」推荐策略：
     * 1. 优先返回当前变例之后紧邻的下一变招（顺着原课顺序连刷，体验最自然）；
     * 2. 若当前已是本讲最后一条变招，但本讲前序仍有未学变招，则循环推荐第一条未学变招；
     * 3. 若本讲全部变招已通关且已至末变，返回 null（由界面切换为「进入下一讲」）。
     */
    fun nextContinuationVariation(
        lessonVars: List<CourseVariation>,
        currentVarId: String?,
        learnedVars: Set<String>,
    ): Pair<Int, CourseVariation>? {
        if (lessonVars.isEmpty()) return null
        val curIdx = lessonVars.indexOfFirst { it.id == currentVarId }
        if (curIdx in 0 until lessonVars.lastIndex) {
            return (curIdx + 1) to lessonVars[curIdx + 1]
        }
        val unlearnedIdx = lessonVars.indexOfFirst { it.id !in learnedVars && it.id != currentVarId }
        return if (unlearnedIdx >= 0) unlearnedIdx to lessonVars[unlearnedIdx] else null
    }

    fun nextLesson(lessons: List<CourseLesson>, currentLessonId: String): CourseLesson? {
        val sorted = lessons.sortedBy { it.seq }
        val idx = sorted.indexOfFirst { it.id == currentLessonId }
        return if (idx in 0 until sorted.lastIndex) sorted[idx + 1] else null
    }

    /**
     * 标记某条变例已学完并刷新最近进度；当该讲 N/N 变招全部集齐时，自动将本讲写入 `watchedLessons` 与 `lastLessonWatchedDay`。
     */
    fun markVariationLearned(
        lesson: CourseLesson,
        lessonVars: List<CourseVariation>,
        varId: String,
        settings: Settings,
        todayEpochDay: Long,
    ): Settings {
        val updatedLearned = settings.learnedCourseVars + varId
        val allDone = lessonVars.isNotEmpty() && lessonVars.all { it.id in updatedLearned }
        val updatedWatched = if (allDone) settings.watchedLessons + lesson.id else settings.watchedLessons
        val updatedWatchedDay = if (allDone) todayEpochDay else settings.lastLessonWatchedDay
        return settings.copy(
            learnedCourseVars = updatedLearned,
            watchedLessons = updatedWatched,
            lastLessonId = lesson.id,
            lastCourseVarId = varId,
            lastLessonWatchedDay = updatedWatchedDay,
        )
    }

    /**
     * 解析某课程系列的断点续学目标：
     * - 有 `lastCourseVarId` 且属于本系列：直接定位至该讲该变例；
     * - 有 `lastLessonId` 且属于本系列：定位至该讲的首条未学变例（或首条变例 / 0 变原理讲）；
     * - 否则若有零散学习记录：定位至第一讲未通关课的首条未学变例；
     * - 全新用户无任何历史：稳妥回落到真实首讲（如 `C02`，绝不硬编码不存在的 `C01`）。
     */
    fun resolveResumeTarget(
        lessons: List<CourseLesson>,
        allVars: List<CourseVariation>,
        settings: Settings,
    ): CourseResumeTarget? {
        val ordered = lessons.sortedBy { it.seq }
        if (ordered.isEmpty()) return null
        val lessonById = ordered.associateBy { it.id }
        val varsByLesson = allVars.groupBy { it.lessonId }

        val lastVar = settings.lastCourseVarId?.let { id -> allVars.firstOrNull { it.id == id } }
        if (lastVar != null) {
            val l = lessonById[lastVar.lessonId]
            if (l != null) {
                val lVars = varsByLesson[l.id].orEmpty()
                if (lastVar.id in settings.learnedCourseVars) {
                    val nextInLesson = nextContinuationVariation(lVars, lastVar.id, settings.learnedCourseVars)
                    if (nextInLesson != null) {
                        return CourseResumeTarget(l, nextInLesson.second, nextInLesson.first, lVars.size, hasHistory = true)
                    }
                    val nextL = nextLesson(ordered, l.id)
                    if (nextL != null) {
                        val nextVars = varsByLesson[nextL.id].orEmpty()
                        val pick = nextUnlearnedVariation(nextVars, settings.learnedCourseVars)
                            ?: nextVars.firstOrNull()?.let { 0 to it }
                        return CourseResumeTarget(
                            lesson = nextL,
                            variation = pick?.second,
                            variationIndex = pick?.first ?: -1,
                            totalVarsInLesson = nextVars.size,
                            hasHistory = true,
                        )
                    }
                }
                val idx = lVars.indexOfFirst { it.id == lastVar.id }.coerceAtLeast(0)
                return CourseResumeTarget(l, lastVar, idx, lVars.size, hasHistory = true)
            }
        }

        val lastLesson = settings.lastLessonId?.let { lessonById[it] }
        if (lastLesson != null) {
            val lVars = varsByLesson[lastLesson.id].orEmpty()
            val pick = nextUnlearnedVariation(lVars, settings.learnedCourseVars) ?: lVars.firstOrNull()?.let { 0 to it }
            return CourseResumeTarget(
                lesson = lastLesson,
                variation = pick?.second,
                variationIndex = pick?.first ?: -1,
                totalVarsInLesson = lVars.size,
                hasHistory = true,
            )
        }

        val hasAnyProgress = ordered.any { l ->
            l.id in settings.watchedLessons || varsByLesson[l.id].orEmpty().any { it.id in settings.learnedCourseVars }
        }
        if (hasAnyProgress) {
            val firstIncomplete = ordered.firstOrNull { l ->
                !lessonProgress(l, varsByLesson[l.id].orEmpty(), settings.learnedCourseVars, settings.watchedLessons).isCompleted
            } ?: ordered.first()
            val lVars = varsByLesson[firstIncomplete.id].orEmpty()
            val pick = nextUnlearnedVariation(lVars, settings.learnedCourseVars) ?: lVars.firstOrNull()?.let { 0 to it }
            return CourseResumeTarget(
                lesson = firstIncomplete,
                variation = pick?.second,
                variationIndex = pick?.first ?: -1,
                totalVarsInLesson = lVars.size,
                hasHistory = true,
            )
        }

        val firstReal = ordered.first()
        val firstVars = varsByLesson[firstReal.id].orEmpty()
        return CourseResumeTarget(
            lesson = firstReal,
            variation = firstVars.firstOrNull(),
            variationIndex = if (firstVars.isNotEmpty()) 0 else -1,
            totalVarsInLesson = firstVars.size,
            hasHistory = false,
        )
    }

    /** 目录页讲次搜索与章节定位（仅按关键词与章节过滤，严禁任何段位或步数门槛隐藏课程）。 */
    fun filterLessons(
        lessons: List<CourseLesson>,
        query: String,
        chapter: String?,
    ): List<CourseLesson> {
        val q = query.trim().lowercase()
        val ordered = lessons.sortedBy { it.seq }
        return ordered.filter { l ->
            val chapterOk = chapter == null || l.chapter == chapter
            if (!chapterOk) return@filter false
            if (q.isEmpty()) return@filter true
            val hay = buildString {
                append("第").append(l.number).append("讲 ")
                append(l.id).append(' ')
                append(l.number).append(' ')
                append(l.title).append(' ')
                append(l.subtitle.orEmpty()).append(' ')
                append(l.chapter)
            }.lowercase()
            q.split(Regex("\\s+")).all { token -> token in hay }
        }
    }

    fun formatCommaNumber(n: Int): String = "%,d".format(n)
}
