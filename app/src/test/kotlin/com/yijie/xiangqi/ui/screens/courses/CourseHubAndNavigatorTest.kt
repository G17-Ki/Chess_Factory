package com.yijie.xiangqi.ui.screens.courses

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseSeriesCatalog
import com.yijie.xiangqi.data.knowledge.CourseSeriesStatus
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.ui.nav.AppNavigator
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.MasterySection
import com.yijie.xiangqi.ui.nav.NavRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseHubAndNavigatorTest {

    private fun sampleLesson(id: String, seq: Int, chapter: String, title: String, varCount: Int) = CourseLesson(
        id = id,
        course = "布局一点通",
        seq = seq,
        chapter = chapter,
        title = title,
        subtitle = null,
        videoKey = id.removePrefix("C"),
        notes = "## 要点\n- 测试讲义",
        variationCount = varCount,
    )

    private fun sampleVar(id: String, lessonId: String, title: String, plies: Int, sort: Int): CourseVariation {
        val moves = List(plies) { if (it % 2 == 0) Move.parse("h2e2") else Move.parse("b9c7") }
        val line = BookLine(
            id = sort.toLong(),
            systemId = "zhongpao",
            name = title,
            startFen = Position.START_FEN,
            moves = moves,
            chinese = List(plies) { "着${it + 1}" },
            kind = LineKinds.COURSE,
            source = "course",
            games = 0,
            parentId = null,
            comments = List(plies) { null },
            preset = null,
            explanation = "✅ 正招主线：测试摘要",
        )
        return CourseVariation(
            id = id,
            lessonId = lessonId,
            line = line,
            parentId = null,
            title = title,
            startSec = 60 * sort,
            endSec = 60 * sort + 50,
            quote = "原话",
            explanation = "✅ 正招主线：测试摘要",
            sort = sort,
            branchPly = if (sort == 1) 0 else 4,
            verification = "video",
        )
    }

    @Test fun bottomTabsMatchDec014TwoCharOrderAndCoursesDefault() {
        assertEquals(
            listOf("课程", "开局", "飞刀", "打谱", "实战"),
            AppTab.entries.map { it.label },
        )
        assertEquals(AppTab.COURSES, AppTab.entries.first())
        val nav = AppNavigator()
        assertEquals(AppTab.COURSES, nav.tab)
        assertFalse(nav.masteryOverlay)
    }

    @Test fun navigatorSaveRestoreByNameHandlesLegacyAndUnknownSafely() {
        assertEquals(AppTab.TRAPS, AppNavigator.fromSavedTabName("TRAPS").tab)
        assertEquals(AppTab.STUDY, AppNavigator.fromSavedTabName("STUDY").tab)
        assertEquals(AppTab.COURSES, AppNavigator.fromSavedTabName("MASTERY").tab)
        assertEquals(AppTab.COURSES, AppNavigator.fromSavedTabName(null).tab)
        assertEquals(AppTab.COURSES, AppNavigator.fromSavedTabName("UNKNOWN_ENUM").tab)
    }

    @Test fun masteryOverlayOpensOnRequestAndAutoDismissesOnBusinessJump() {
        val nav = AppNavigator(AppTab.OPENINGS)
        nav.open(NavRequest.Mastery(MasterySection.MISTAKES))
        assertTrue(nav.masteryOverlay)
        assertEquals(AppTab.OPENINGS, nav.tab)
        val req = nav.consumeMastery()
        assertNotNull(req)
        assertEquals(MasterySection.MISTAKES, req!!.section)
        assertNull(nav.consumeMastery())

        // 从段位成长页内点业务跳转自动关闭浮层
        nav.select(AppTab.TRAPS)
        assertFalse(nav.masteryOverlay)
        assertEquals(AppTab.TRAPS, nav.tab)

        // open(NavRequest.Course) 同样自动关闭浮层并切换至课程 Tab
        nav.openMastery(MasterySection.SETTINGS, settingsTab = "TRAINING")
        assertTrue(nav.masteryOverlay)
        nav.open(NavRequest.Course(lessonId = "C08", variationId = "V2", autoSeek = true))
        assertFalse(nav.masteryOverlay)
        assertEquals(AppTab.COURSES, nav.tab)
        val cReq = nav.consume(AppTab.COURSES) as? NavRequest.Course
        assertNotNull(cReq)
        assertEquals("C08", cReq!!.lessonId)
        assertEquals("V2", cReq.variationId)
        assertTrue(cReq.autoSeek)
    }

    @Test fun legacyStudyLessonRequestDefensivelyRedirectsToCourses() {
        val nav = AppNavigator(AppTab.STUDY)
        nav.open(NavRequest.Study(lessonId = "C09", variationId = "HDQ-C09-03", autoSeek = true))
        assertEquals(AppTab.COURSES, nav.tab)
        assertNull(nav.consume(AppTab.STUDY))
        val redirected = nav.consume(AppTab.COURSES) as? NavRequest.Course
        assertNotNull(redirected)
        assertEquals("C09", redirected!!.lessonId)
        assertEquals("HDQ-C09-03", redirected.variationId)
        assertTrue(redirected.autoSeek)
    }

    @Test fun courseSeriesCatalogHasTwoEqualPeerLecturers() {
        val all = CourseSeriesCatalog.all
        assertEquals(2, all.size)
        assertEquals(CourseSeriesCatalog.HDQ_BUJU_ID, all[0].id)
        assertEquals(CourseSeriesStatus.AVAILABLE, all[0].status)
        assertEquals(CourseSeriesCatalog.DAJING_ID, all[1].id)
        assertEquals(CourseSeriesStatus.COMING_SOON, all[1].status)
        assertEquals("大境象棋", all[1].lecturer)
    }

    @Test fun variationCompletionAutoMarksLessonWatchedAtFullCount() {
        val c08 = sampleLesson("C08", 7, "中炮对屏风马", "屏风马正着", 3)
        val vars = listOf(
            sampleVar("V1", "C08", "变例1", 10, 1),
            sampleVar("V2", "C08", "变例2", 24, 2),
            sampleVar("V3", "C08", "变例3", 32, 3),
        )
        var settings = Settings(trainingRank = Rank.L5)

        // 严守 DEC-014：无论业5还是业9，全部 3 条变招（含 24/32 步深水变）均完整计入
        val initProg = CourseProgressLogic.lessonProgress(c08, vars, settings.learnedCourseVars, settings.watchedLessons)
        assertEquals(0, initProg.learned)
        assertEquals(3, initProg.total)
        assertFalse(initProg.isCompleted)

        // 学完前 2 变：已学 2/3，尚未自动标全讲已学
        settings = CourseProgressLogic.markVariationLearned(c08, vars, "V1", settings, todayEpochDay = 21_000L)
        settings = CourseProgressLogic.markVariationLearned(c08, vars, "V2", settings, todayEpochDay = 21_000L)
        assertEquals(setOf("V1", "V2"), settings.learnedCourseVars)
        assertEquals("C08", settings.lastLessonId)
        assertEquals("V2", settings.lastCourseVarId)
        assertFalse("C08" in settings.watchedLessons)

        // 下一变招推荐 V3 (index 2)
        val next = CourseProgressLogic.nextContinuationVariation(vars, "V2", settings.learnedCourseVars)
        assertNotNull(next)
        assertEquals(2, next!!.first)
        assertEquals("V3", next.second.id)

        // 学完第 3 变：自动标记本讲 watchedLessons + lastLessonWatchedDay
        settings = CourseProgressLogic.markVariationLearned(c08, vars, "V3", settings, todayEpochDay = 21_000L)
        assertTrue("C08" in settings.watchedLessons)
        assertEquals(21_000L, settings.lastLessonWatchedDay)
        val doneProg = CourseProgressLogic.lessonProgress(c08, vars, settings.learnedCourseVars, settings.watchedLessons)
        assertTrue(doneProg.isCompleted)
        assertNull(CourseProgressLogic.nextUnlearnedVariation(vars, settings.learnedCourseVars))
        assertNull(CourseProgressLogic.nextContinuationVariation(vars, "V3", settings.learnedCourseVars))
    }

    @Test fun resumeTargetNeverHardcodesNonExistentLesson01AndTracksLastVar() {
        val c02 = sampleLesson("C02", 1, "布局总纲", "布局三大原则", 0)
        val c08 = sampleLesson("C08", 7, "中炮对屏风马", "屏风马正着", 2)
        val vars = listOf(
            sampleVar("V1", "C08", "变例1", 12, 1),
            sampleVar("V2", "C08", "变例2", 26, 2),
        )
        val lessons = listOf(c02, c08)

        // 无学习历史：落到真实首讲 C02，绝不硬编码第 01 讲
        val fresh = CourseProgressLogic.resolveResumeTarget(lessons, vars, Settings())!!
        assertFalse(fresh.hasHistory)
        assertEquals("C02", fresh.lesson.id)
        assertEquals("开始学习：从第02讲开始 →", fresh.ctaLabel)
        assertFalse(fresh.ctaLabel.contains("第01讲") || fresh.ctaLabel.contains("第 01 讲"))

        // 刚学完 V1 时，继续学习自动衔接下一未学变例 V2（2/2）
        val advanced = CourseProgressLogic.resolveResumeTarget(
            lessons,
            vars,
            Settings(lastLessonId = "C08", lastCourseVarId = "V1", learnedCourseVars = setOf("V1")),
        )!!
        assertTrue(advanced.hasHistory)
        assertEquals("C08", advanced.lesson.id)
        assertEquals("V2", advanced.variation?.id)
        assertEquals("继续学习：第08讲 · 变例 2/2 →", advanced.ctaLabel)

        // 有正在学习中的变例记录：精准定位至该变例
        val resumed = CourseProgressLogic.resolveResumeTarget(
            lessons,
            vars,
            Settings(lastLessonId = "C08", lastCourseVarId = "V2", learnedCourseVars = setOf("V1")),
        )!!
        assertTrue(resumed.hasHistory)
        assertEquals("C08", resumed.lesson.id)
        assertEquals("V2", resumed.variation?.id)
        assertEquals("继续学习：第08讲 · 变例 2/2 →", resumed.ctaLabel)
    }

    @Test fun guessTitleFixesCycle3cP3PrefixBug() {
        val c08 = sampleLesson("C08", 7, "中炮对屏风马", "屏风马正着", 12)
        val c22b = sampleLesson("C22.2", 22, "中炮对屏风马", "五九炮下", 8)
        assertEquals("第08讲 · 猜招打谱", CourseProgressLogic.formatGuessTitle(c08))
        assertFalse(CourseProgressLogic.formatGuessTitle(c08).contains("第C"))
        assertEquals("第22.2讲 · 猜招打谱", CourseProgressLogic.formatGuessTitle(c22b))
    }

    @Test fun guessAndSprintQuizHeadersNeverLeakVariationMoves() {
        val c08 = sampleLesson("C08", 7, "中炮对屏风马", "急进中兵定势剖析", 2)
        val v1 = sampleVar("HDQ-C08-01", "C08", "主线 · 炮二平五 马8进7（18步）", 18, 1)
        val v2 = sampleVar("HDQ-C08-02", "C08", "第8回合 炮7平5（马八进七）", 23, 2)
        val vars = listOf(v1, v2)

        // 1. 猜招态副标题绝不包含变例招法名（如 炮7平5 / 马八进七）
        val guessSub = CourseProgressLogic.formatCourseStudySubtitle(
            guessOn = true,
            loading = null,
            lesson = c08,
            curVar = v2,
            varIndex = 1,
            totalVars = vars.size,
        )
        assertEquals("第08讲 · 变例 2/2（猜招隐藏招法名）", guessSub)
        assertFalse(guessSub.contains("炮7平5"))
        assertFalse(guessSub.contains("马八进七"))

        // 退出猜招后恢复变例完整标题
        val normalSub = CourseProgressLogic.formatCourseStudySubtitle(
            guessOn = false,
            loading = null,
            lesson = c08,
            curVar = v2,
            varIndex = 1,
            totalVars = vars.size,
        )
        assertEquals("变例 2/2 · 第8回合 炮7平5（马八进七）", normalSub)

        // 打谱台猜招态副标题同样不泄露
        val studyGuessSub = CourseProgressLogic.formatStudySubtitle(
            guessOn = true,
            loading = null,
            lesson = c08,
            gameSubtitle = "第8回合 炮7平5（马八进七）",
        )
        assertFalse(studyGuessSub.contains("炮7平5"))

        // 2. 本变默写 QUIZ 态顶栏主标题绝不包含变例招法名，离开 QUIZ 自动恢复
        val quizCourseTitle = CourseProgressLogic.formatSprintHeaderTitle(
            isQuiz = true,
            courseVar = v2,
            lessonVars = vars,
            lineName = v2.line.name,
            side = Side.BLACK,
        )
        assertEquals("第08讲 · 变例 2/2 默写", quizCourseTitle)
        assertFalse(quizCourseTitle.contains("炮7平5"))
        assertFalse(quizCourseTitle.contains("马八进七"))

        val learnCourseTitle = CourseProgressLogic.formatSprintHeaderTitle(
            isQuiz = false,
            courseVar = v2,
            lessonVars = vars,
            lineName = v2.line.name,
            side = Side.BLACK,
        )
        assertEquals(v2.title, learnCourseTitle)

        // 通用骨架默写 QUIZ 态同样隐藏招法线名
        val quizSkeletonTitle = CourseProgressLogic.formatSprintHeaderTitle(
            isQuiz = true,
            courseVar = null,
            lessonVars = emptyList(),
            lineName = "顺炮直车对横车 炮二平五 炮8平5",
            side = Side.RED,
        )
        assertEquals("骨架默写 · 执红", quizSkeletonTitle)
        assertFalse(quizSkeletonTitle.contains("炮二平五"))
        assertEquals(
            "顺炮直车对横车 炮二平五 炮8平5",
            CourseProgressLogic.formatSprintHeaderTitle(
                isQuiz = false,
                courseVar = null,
                lessonVars = emptyList(),
                lineName = "顺炮直车对横车 炮二平五 炮8平5",
                side = Side.RED,
            ),
        )
    }

    @Test fun lessonSearchAndChapterFilterNeverHideCompleteCourse() {
        val lessons = listOf(
            sampleLesson("C02", 1, "布局总纲", "布局三大原则", 0),
            sampleLesson("C08", 7, "中炮对屏风马", "中炮过河车对屏风马", 12),
            sampleLesson("C09", 8, "中炮对屏风马", "中炮急进中兵", 14),
        )
        assertEquals(3, CourseProgressLogic.filterLessons(lessons, "", null).size)
        assertEquals(listOf("C08"), CourseProgressLogic.filterLessons(lessons, "08", null).map { it.id })
        assertEquals(listOf("C08", "C09"), CourseProgressLogic.filterLessons(lessons, "", "中炮对屏风马").map { it.id })
        assertEquals(listOf("C09"), CourseProgressLogic.filterLessons(lessons, "急进", "中炮对屏风马").map { it.id })
    }

    @Test fun narrowTwoColCompactCtaLabelKeepsTrailingArrow() {
        val c08 = sampleLesson("C08", 7, "中炮对屏风马", "急进中兵定势剖析", 12)
        val v7 = sampleVar("HDQ-C08-07", "C08", "第11回合 马3退4（兵五进一）", 26, 7)
        val resumeVar = CourseResumeTarget(c08, v7, variationIndex = 6, totalVarsInLesson = 12, hasHistory = true)
        assertEquals("续学 第08讲 · 7/12 →", resumeVar.compactCtaLabel)
        assertTrue(resumeVar.compactCtaLabel.endsWith("→"))

        val c02 = sampleLesson("C02", 1, "布局原理", "布局三大原则", 0)
        val fresh = CourseResumeTarget(c02, null, variationIndex = -1, totalVarsInLesson = 0, hasHistory = false)
        assertEquals("开练 第02讲 →", fresh.compactCtaLabel)
        val resumePrinciple = CourseResumeTarget(c02, null, variationIndex = -1, totalVarsInLesson = 0, hasHistory = true)
        assertEquals("续学 第02讲 →", resumePrinciple.compactCtaLabel)
    }
}
