package com.yijie.xiangqi.ui.screens.courses

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.db.SqlDb
import com.yijie.xiangqi.data.db.SqlRow
import com.yijie.xiangqi.data.db.SqlType
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.training.explain.StepQuality
import com.yijie.xiangqi.ui.screens.study.VariationNature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sqlite.SQLiteConfig
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Types

class LessonTreeQuizEngineTest {

    private fun makeVar(
        id: String,
        lessonId: String = "C08",
        title: String = "变招 $id",
        ucis: List<String>,
        sort: Int,
        explanation: String = "✅ 正招主线：测试要旨",
        startFen: String = Position.START_FEN,
        comments: List<String?> = List(ucis.size) { "【原声精讲】第${it + 1}步要点" },
    ): CourseVariation {
        val moves = ucis.map { Move.parse(it) }
        val line = BookLine(
            id = sort.toLong(),
            systemId = "zhongpao",
            name = title,
            startFen = startFen,
            moves = moves,
            chinese = List(moves.size) { "着${it + 1}" },
            kind = LineKinds.COURSE,
            source = "course",
            games = 0,
            parentId = null,
            comments = comments,
            preset = null,
            explanation = explanation,
        )
        return CourseVariation(
            id = id,
            lessonId = lessonId,
            line = line,
            parentId = null,
            title = title,
            startSec = 60 * sort,
            endSec = 60 * sort + 30,
            quote = "黄老师原话",
            explanation = explanation,
            sort = sort,
            branchPly = 0,
            verification = "video",
        )
    }

    private fun sampleLesson(id: String = "C08", seq: Int = 7, title: String = "中炮进三兵对屏风马") = CourseLesson(
        id = id,
        course = "布局一点通",
        seq = seq,
        chapter = "中炮对屏风马",
        title = title,
        subtitle = null,
        videoKey = id.removePrefix("C"),
        notes = "## 核心\n- 讲义",
        variationCount = 12,
    )

    // 1. 多分支自动识别：在用户分叉口走非第一条变例（V2）也完全正确并顺滑推进
    @Test fun multiBranchAutoRecognition() {
        val v1 = makeVar("V1", ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9", "i0h0", "b9b5"), sort = 1)
        val v2 = makeVar("V2", ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9", "b0c2", "h7i7"), sort = 2)
        val engine = LessonTreeQuizEngine(listOf(v1, v2), Side.RED)

        assertEquals(QuizPhase.USER_TURN, engine.snapshot().phase)
        assertFalse(engine.submitUserMove(Move.parse("h2e2")).isError)
        assertEquals(QuizPhase.OPPONENT_TURN, engine.snapshot().phase)
        assertEquals(Move.parse("b9c7"), engine.stepOpponentMove().moved)

        assertFalse(engine.submitUserMove(Move.parse("h0g2")).isError)
        assertEquals(Move.parse("a9b9"), engine.stepOpponentMove().moved)

        // 分叉口直接走 V2 的 b0c2（非 V1 的 i0h0），应自动识别为 V2 且 0 错
        val rBranch = engine.submitUserMove(Move.parse("b0c2"))
        assertFalse(rBranch.isError)
        assertEquals(0, rBranch.snapshot.totalWrongCount)
        assertEquals(QuizPhase.OPPONENT_TURN, rBranch.snapshot.phase)

        val rEnd = engine.stepOpponentMove()
        assertEquals(listOf("V2"), rEnd.newlyPassedVarIds)
        assertEquals(QuizPhase.VARIATION_FINISHED, rEnd.snapshot.phase)
        assertEquals(setOf("V2"), rEnd.snapshot.sessionPassedVarIds)
    }

    // 2. 课外错招计错、记入 wrongVarIds，且唯一推荐箭头严格优先非反例分支（!isPureBadSubtree）
    @Test fun offBookWrongMovePrioritizesNonBadArrow() {
        val badEarly = makeVar(
            "V_BAD",
            ucis = listOf("h2e2", "b9c7", "i0i1", "a9b9"),
            sort = 1,
            explanation = "❌ 反例误区：过早亮车失先",
        )
        val goodLater = makeVar(
            "V_GOOD",
            ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"),
            sort = 2,
            explanation = "✅ 正招主线：稳健跳正马",
        )
        val engine = LessonTreeQuizEngine(listOf(badEarly, goodLater), Side.RED)
        engine.submitUserMove(Move.parse("h2e2"))
        engine.stepOpponentMove()

        // 走一着合法但不在树中的棋：a0a1
        val wrong = engine.submitUserMove(Move.parse("a0a1"))
        assertTrue(wrong.isError)
        assertEquals(1, wrong.snapshot.totalWrongCount)
        assertEquals(1, wrong.snapshot.stepWrongCount)
        // 虽然 badEarly 的 sort=1 更小，推荐箭头必须优先指向 goodLater 的 h0g2！
        assertEquals(Move.parse("h0g2"), wrong.snapshot.hintArrow)
        assertTrue("V_GOOD" in wrong.snapshot.wrongVarIds)
        assertTrue(wrong.snapshot.feedback is QuizFeedback.WrongMove)
        val fb = wrong.snapshot.feedback as QuizFeedback.WrongMove
        assertEquals(Move.parse("h0g2"), fb.expectedMove)
        assertNotNull(fb.stepNote)
    }

    // 3. 对手确定性优先未默分支 + 分叉下直接叶子平滑收尾
    @Test fun deterministicOpponentUnpassedFirstAndDirectLeaf() {
        // 第 2 步对手有两个应法：sort=1（长线 4 步）与 sort=2（2 步直接叶子！）
        val vLong = makeVar("V_LONG", ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"), sort = 1)
        val vDirectLeaf = makeVar("V_LEAF", ucis = listOf("h2e2", "h7e7"), sort = 2)
        val engine = LessonTreeQuizEngine(listOf(vLong, vDirectLeaf), Side.RED)

        engine.submitUserMove(Move.parse("h2e2"))
        // 对手确定性优先选 sort 最小的 V_LONG (b9c7)
        val opp1 = engine.stepOpponentMove()
        assertEquals(Move.parse("b9c7"), opp1.moved)
        assertEquals(QuizPhase.USER_TURN, opp1.snapshot.phase)

        engine.submitUserMove(Move.parse("h0g2"))
        val end1 = engine.stepOpponentMove()
        assertEquals(listOf("V_LONG"), end1.newlyPassedVarIds)
        assertEquals(QuizPhase.VARIATION_FINISHED, end1.snapshot.phase)

        // 直跳最近未默分叉口（第 1 步后，轮对手）
        val jump = engine.jumpToNextUnfinishedFork()
        assertEquals(1, jump.snapshot.path.size)
        assertEquals(QuizPhase.OPPONENT_TURN, jump.snapshot.phase)
        assertNotNull(jump.snapshot.forkJumpBanner)
        assertFalse(jump.snapshot.forkJumpBanner!!.isUserTurn)

        // 对手改走未默的 V_LEAF (h7e7)，直接落叶子通关！
        val end2 = engine.stepOpponentMove()
        assertEquals(Move.parse("h7e7"), end2.moved)
        assertEquals(listOf("V_LEAF"), end2.newlyPassedVarIds)
        assertEquals(QuizPhase.LESSON_ALL_PASSED, end2.snapshot.phase)
        assertEquals(setOf("V_LONG", "V_LEAF"), end2.snapshot.sessionPassedVarIds)
        assertNotNull(end2.snapshot.forkJumpBanner?.opponentMoveChinese)
    }

    // 4. 自底向上直跳用户分叉口跳过公共前缀
    @Test fun jumpToNextUnfinishedForkSkipsSharedPrefixForUserFork() {
        val v1 = makeVar("V1", ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9", "i0h0", "b9b5"), sort = 1)
        val v2 = makeVar("V2", ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9", "b0c2", "h7i7"), sort = 2)
        val engine = LessonTreeQuizEngine(listOf(v1, v2), Side.RED)

        // 走完 V1
        engine.submitUserMove(Move.parse("h2e2"))
        engine.stepOpponentMove()
        engine.submitUserMove(Move.parse("h0g2"))
        engine.stepOpponentMove()
        engine.submitUserMove(Move.parse("i0h0"))
        engine.stepOpponentMove()
        assertEquals(QuizPhase.VARIATION_FINISHED, engine.snapshot().phase)

        // 点「考下一路未默变招」应直跳 ply=4（跳过前 4 步公共开局！）
        val jumped = engine.jumpToNextUnfinishedFork()
        assertEquals(4, jumped.snapshot.path.size)
        assertEquals(QuizPhase.USER_TURN, jumped.snapshot.phase)
        val banner = jumped.snapshot.forkJumpBanner
        assertNotNull(banner)
        assertEquals(4, banner!!.forkPly)
        assertTrue(banner.isUserTurn)
        assertEquals(1, banner.remainingBranches)
    }

    // 5. 踩入 ❌反例 / ⚠️陷阱 子树绝不判错：我方踩入带原声摘要，对手踩入零剧透无 stepNote
    @Test fun badSubtreeCautionNonErrorForBothSides() {
        val userMistake = makeVar(
            "V_USER_BAD",
            ucis = listOf("h2e2", "b9c7", "i0i1", "a9b9"),
            sort = 1,
            explanation = "❌ 反例：红方过早出车中计",
        )
        val oppMistake = makeVar(
            "V_OPP_BAD",
            ucis = listOf("h2e2", "h7e7", "h0g2", "b9c7"),
            sort = 2,
            explanation = "⚠️ 陷阱：黑方顺炮失误",
        )
        val normal = makeVar(
            "V_OK",
            ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"),
            sort = 3,
            explanation = "✅ 正招主线",
        )

        // 执红：主动踩入 userMistake（i0i1）
        val redEngine = LessonTreeQuizEngine(listOf(userMistake, normal), Side.RED)
        redEngine.submitUserMove(Move.parse("h2e2"))
        redEngine.stepOpponentMove()
        val intoBad = redEngine.submitUserMove(Move.parse("i0i1"))
        assertFalse(intoBad.isError)
        assertEquals(0, intoBad.snapshot.totalWrongCount)
        assertNotNull(intoBad.snapshot.cautionNotice)
        assertTrue(intoBad.snapshot.cautionNotice!!.byUser)
        assertEquals(VariationNature.MISTAKE, intoBad.snapshot.cautionNotice!!.nature)
        assertNotNull(intoBad.snapshot.cautionNotice!!.stepNote)
        val refutation = redEngine.stepOpponentMove()
        assertEquals(listOf("V_USER_BAD"), refutation.newlyPassedVarIds)

        // 执红：对手从混合节点步入 oppMistake（h7e7，sort=2 < normal.sort=3 确定性先走）
        val oppBadEngine = LessonTreeQuizEngine(listOf(oppMistake, normal), Side.RED)
        oppBadEngine.submitUserMove(Move.parse("h2e2"))
        val oppStep = oppBadEngine.stepOpponentMove()
        assertNotNull(oppStep.snapshot.cautionNotice)
        assertFalse(oppStep.snapshot.cautionNotice!!.byUser)
        assertNull(oppStep.snapshot.cautionNotice!!.stepNote) // 零剧透！
        assertEquals(QuizPhase.USER_TURN, oppStep.snapshot.phase)
    }

    // 6. 重走本轮已默通分支：绝不判错、停在分叉口、支持直接改走另一路或点「就重练这路」
    @Test fun alreadyPassedBranchPromptDirectSwitchAndReplayConfirm() {
        val v1 = makeVar("V1", ucis = listOf("h2e2", "b9c7", "i0i1", "a9b9"), sort = 1)
        val v2 = makeVar("V2", ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"), sort = 2)
        val engine = LessonTreeQuizEngine(listOf(v1, v2), Side.RED)

        // 默通 V1
        engine.submitUserMove(Move.parse("h2e2"))
        engine.stepOpponentMove()
        engine.submitUserMove(Move.parse("i0i1"))
        engine.stepOpponentMove()
        engine.jumpToNextUnfinishedFork()
        assertEquals(2, engine.snapshot().path.size)

        // 在分叉口再走一次已通的 i0i1：不计错、停在 ply=2、进 ALREADY_PASSED_PROMPT
        val repeat = engine.submitUserMove(Move.parse("i0i1"))
        assertFalse(repeat.isError)
        assertEquals(0, repeat.snapshot.totalWrongCount)
        assertEquals(QuizPhase.ALREADY_PASSED_PROMPT, repeat.snapshot.phase)
        assertEquals(2, repeat.snapshot.path.size)
        assertEquals(Move.parse("i0i1"), repeat.snapshot.alreadyPassedMove)

        // 点击「就重练这路」：进入重练态，走完 V1 后仍可跳回未默分叉口
        val replayStart = engine.confirmReplayCompletedBranch()
        assertTrue(replayStart.snapshot.replayingCompletedBranch)
        assertEquals(QuizPhase.OPPONENT_TURN, replayStart.snapshot.phase)
        val replayEnd = engine.stepOpponentMove()
        assertTrue(replayEnd.newlyPassedVarIds.isEmpty())
        assertEquals(QuizPhase.VARIATION_FINISHED, replayEnd.snapshot.phase)
        assertTrue((replayEnd.snapshot.feedback as QuizFeedback.VariationCompleted).wasReplay)

        // 跳回分叉口，再次触碰 i0i1，然后直接改走未默的 h0g2 无需先关提示条
        engine.jumpToNextUnfinishedFork()
        engine.submitUserMove(Move.parse("i0i1"))
        assertEquals(QuizPhase.ALREADY_PASSED_PROMPT, engine.snapshot().phase)
        val switchDirectly = engine.submitUserMove(Move.parse("h0g2"))
        assertFalse(switchDirectly.isError)
        assertEquals(QuizPhase.OPPONENT_TURN, switchDirectly.snapshot.phase)
        val allDone = engine.stepOpponentMove()
        assertEquals(QuizPhase.LESSON_ALL_PASSED, allDone.snapshot.phase)
    }

    // 7. C03 单步红方演示过滤：执红全考，执黑过滤且精准汇报 skippedOnePlyCount
    @Test fun onePlyRedOnlyDemoFilteringForBlackSide() {
        val onePly = makeVar("V_1PLY", lessonId = "C03", ucis = listOf("h2e2"), sort = 1)
        val twoPly = makeVar("V_2PLY", lessonId = "C03", ucis = listOf("h2e2", "b9c7"), sort = 2)

        assertEquals(2 to 0, LessonTreeQuizEngine.countTestable(listOf(onePly, twoPly), Side.RED))
        assertEquals(1 to 1, LessonTreeQuizEngine.countTestable(listOf(onePly, twoPly), Side.BLACK))

        val blackEngine = LessonTreeQuizEngine(listOf(onePly, twoPly), Side.BLACK)
        assertEquals(1, blackEngine.snapshot().totalTestableCount)
        assertEquals(1, blackEngine.snapshot().skippedOnePlyCount)
        assertEquals(QuizPhase.OPPONENT_TURN, blackEngine.snapshot().phase)
        blackEngine.stepOpponentMove()
        val done = blackEngine.submitUserMove(Move.parse("b9c7"))
        assertEquals(QuizPhase.LESSON_ALL_PASSED, done.snapshot.phase)
        assertEquals(setOf("V_2PLY"), done.snapshot.sessionPassedVarIds)
    }

    // 8. ply==0 对称初盘唯一善意方位引导例外 vs 树内镜像冲突绝不折叠（保留 46 处真变招）
    @Test fun symmetricStartPly0HintVsInTreeExactUciNoFold() {
        val v = makeVar("V1", ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"), sort = 1)
        val engine = LessonTreeQuizEngine(listOf(v), Side.RED)

        // ply == 0 走对称炮八平五 b2e2：不计错，给 SymmetricStartHint + 推荐箭头 h2e2
        val sym = engine.submitUserMove(Move.parse("b2e2"))
        assertFalse(sym.isError)
        assertEquals(0, sym.snapshot.totalWrongCount)
        assertEquals(Move.parse("h2e2"), sym.snapshot.hintArrow)
        assertTrue(sym.snapshot.feedback is QuizFeedback.SymmetricStartHint)

        // 按引导走 h2e2 -> 对手 b9c7 -> 现在在 ply==2，树内只有 h0g2（马二进三）
        engine.submitUserMove(Move.parse("h2e2"))
        engine.stepOpponentMove()

        // 走镜像招 b0c2（马八进七）：树内绝不做全局镜像折叠，必须判错！
        val innerMirror = engine.submitUserMove(Move.parse("b0c2"))
        assertTrue(innerMirror.isError)
        assertEquals(1, innerMirror.snapshot.totalWrongCount)
        assertTrue(innerMirror.snapshot.feedback is QuizFeedback.WrongMove)
        assertEquals(Move.parse("h0g2"), innerMirror.snapshot.hintArrow)

        // 非 START_FEN 的自定义局面在 ply==0 也绝不触发对称初盘引导
        val customPos = Fen.parse(Position.START_FEN, strict = false).apply { makeMove(Move.parse("h2e2")) }
        val customFen = Fen.format(customPos) // 轮黑走，非对称局面
        val customVar = makeVar("VC", ucis = listOf("b9c7", "h0g2"), sort = 1, startFen = customFen)
        val customEngine = LessonTreeQuizEngine(listOf(customVar), Side.BLACK)
        val wrongCustom = customEngine.submitUserMove(Move.parse("h9g7"))
        assertTrue(wrongCustom.isError)
        assertTrue(wrongCustom.snapshot.feedback is QuizFeedback.WrongMove)
    }

    // 9. 多 startFen 分组（GROUP_FINISHED -> advanceToNextGroup）与严格前缀嵌套
    @Test fun multiStartFenGroupsAndPrefixNesting() {
        val posAfterRed = Fen.parse(Position.START_FEN, strict = false).apply {
            makeMove(Move.parse("h2e2"))
            makeMove(Move.parse("b9c7"))
        }
        val fen2 = Fen.format(posAfterRed)

        val shortVar = makeVar("V_SHORT", ucis = listOf("h2e2", "b9c7"), sort = 1)
        val longVar = makeVar("V_LONG", ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"), sort = 2)
        val group2Var = makeVar("V_G2", ucis = listOf("b0c2", "a9b9"), sort = 3, startFen = fen2)

        val engine = LessonTreeQuizEngine(listOf(shortVar, longVar, group2Var), Side.RED)
        assertEquals(2, engine.forest.trees.size)
        assertEquals(3, engine.forest.totalTestableCount)

        // 走过第 1-2 步：V_SHORT 顺带记通，不打断继续走 V_LONG
        engine.submitUserMove(Move.parse("h2e2"))
        val mid = engine.stepOpponentMove()
        assertEquals(listOf("V_SHORT"), mid.newlyPassedVarIds)
        assertEquals(QuizPhase.USER_TURN, mid.snapshot.phase)
        assertTrue(mid.snapshot.feedback is QuizFeedback.ShortVariationPassed)

        // 走完 V_LONG：第 1 组全部通关，进入 GROUP_FINISHED
        engine.submitUserMove(Move.parse("h0g2"))
        val g1Done = engine.stepOpponentMove()
        assertEquals(listOf("V_LONG"), g1Done.newlyPassedVarIds)
        assertEquals(QuizPhase.GROUP_FINISHED, g1Done.snapshot.phase)
        assertTrue(g1Done.snapshot.hasNextGroup)

        // 切入第 2 组并走完 -> LESSON_ALL_PASSED
        val g2Start = engine.advanceToNextGroup()
        assertEquals(1, g2Start.snapshot.treeIndex)
        assertEquals(QuizPhase.USER_TURN, g2Start.snapshot.phase)
        engine.submitUserMove(Move.parse("b0c2"))
        val allDone = engine.stepOpponentMove()
        assertEquals(QuizPhase.LESSON_ALL_PASSED, allDone.snapshot.phase)
        assertEquals(setOf("V_SHORT", "V_LONG", "V_G2"), allDone.snapshot.sessionPassedVarIds)
    }

    // 10. 顶栏零剧透格式化与单变默写兄弟变招防误判保护
    @Test fun zeroSpoilerHeaderFormattersAndSiblingProtection() {
        val lesson = sampleLesson("C08", 7, "中炮进三兵对屏风马")
        val title = LessonTreeQuizEngine.formatQuizHeaderTitle(lesson, Side.RED)
        val sub = LessonTreeQuizEngine.formatQuizHeaderSubtitle(
            passedCount = 3,
            totalTestableCount = 12,
            skippedOnePlyCount = 4,
            groupIndex = 0,
            groupCount = 1,
        )
        assertEquals("第08讲 · 全讲默写", title)
        assertEquals("本轮 3/12 变 · 已略 4 条红方单步", sub)
        assertFalse(title.contains("炮") || title.contains("马") || title.contains("✅") || title.contains("⚠️"))
        assertFalse(sub.contains("炮") || sub.contains("马") || sub.contains("✅") || sub.contains("⚠️"))

        val v1 = makeVar("V1", ucis = listOf("h2e2", "b9c7", "i0h0", "i9h9"), sort = 1)
        val v2 = makeVar("V2", ucis = listOf("h2e2", "b9c7", "h0g2", "i9h9"), sort = 2)
        val prefix = listOf(Move.parse("h2e2"), Move.parse("b9c7"))
        // 命中兄弟变招 h0g2 -> 返回 V2（绝不判错）
        val match = LessonTreeQuizEngine.findSiblingVariationMatch(v1, listOf(v1, v2), prefix, Move.parse("h0g2"))
        assertEquals("V2", match?.id)
        // 走正着 i0h0 -> null
        assertNull(LessonTreeQuizEngine.findSiblingVariationMatch(v1, listOf(v1, v2), prefix, Move.parse("i0h0")))
        // 走课外错着 a0a1 -> null
        assertNull(LessonTreeQuizEngine.findSiblingVariationMatch(v1, listOf(v1, v2), prefix, Move.parse("a0a1")))
    }

    // 11. 真实 xiangqi_knowledge.db 全量 47 讲 × 红黑双视角 = 94 轮端到端自动通关冒烟测试！
    @Test fun realKnowledgeDbAll47LessonsBothSidesAutoCompletionSmokeTest() {
        val repoRoot = System.getProperty("yijie.repoRoot") ?: File(".").absolutePath
        val dbFile = File(repoRoot, "core-data/src/main/assets/xiangqi_knowledge.db")
        assertTrue("Expected real knowledge db at ${dbFile.absolutePath}", dbFile.isFile)

        ReadOnlyJdbcSqlDb.open(dbFile).use { sqlDb ->
            val kb = KnowledgeBase(sqlDb)
            val lessons = kb.courseLessons()
            assertEquals("Expected 48 course lessons", 48, lessons.size)

            var playableLessons = 0
            var totalRuns = 0
            var totalPassedAcrossRuns = 0

            for (lesson in lessons) {
                val vars = kb.courseVariations(lesson.id)
                if (lesson.id == "C02") {
                    assertTrue("C02 principle lesson should have 0 variations", vars.isEmpty())
                    val emptyRed = LessonTreeQuizEngine(vars, Side.RED)
                    assertEquals(0, emptyRed.snapshot().totalTestableCount)
                    assertEquals(QuizPhase.LESSON_ALL_PASSED, emptyRed.snapshot().phase)
                    continue
                }
                assertTrue("Lesson ${lesson.id} should have >= 1 variation", vars.isNotEmpty())
                playableLessons++

                for (side in listOf(Side.RED, Side.BLACK)) {
                    val expectedTestable = vars.filter { LessonTreeQuizEngine.hasMoveForSide(it, side) }
                    if (lesson.id == "C03") {
                        if (side == Side.RED) {
                            assertEquals("C03 RED testable", 13, expectedTestable.size)
                        } else {
                            assertEquals("C03 BLACK testable", 9, expectedTestable.size)
                        }
                    } else {
                        assertEquals("${lesson.id} $side should be 100% testable", vars.size, expectedTestable.size)
                    }

                    val engine = LessonTreeQuizEngine(vars, side)
                    assertEquals(expectedTestable.size, engine.forest.totalTestableCount)
                    if (lesson.id == "C03" && side == Side.BLACK) {
                        assertEquals(4, engine.forest.skippedOnePlyCount)
                    }

                    // 自动化全程打通本讲全部可考变招（带严格步数上限，零死循环/零异常验证）
                    var steps = 0
                    val maxSteps = (expectedTestable.size * 80).coerceAtLeast(200)
                    while (engine.snapshot().phase != QuizPhase.LESSON_ALL_PASSED) {
                        steps++
                        assertTrue(
                            "Infinite loop guard tripped on ${lesson.id} ($side) at phase=${engine.snapshot().phase} passed=${engine.snapshot().passedCount}/${engine.snapshot().totalTestableCount}",
                            steps <= maxSteps,
                        )
                        val snap = engine.snapshot()
                        when (snap.phase) {
                            QuizPhase.OPPONENT_TURN -> {
                                engine.stepOpponentMove()
                            }
                            QuizPhase.USER_TURN -> {
                                // 选一条仍有未默变例的子边走下去
                                val nextEntry = snap.currentNode.children.entries.firstOrNull { (_, child) ->
                                    child.subtreeVarIds.any { it !in snap.sessionPassedVarIds }
                                }
                                assertNotNull(
                                    "USER_TURN at ${lesson.id} ($side) ply=${snap.currentNode.ply} must have unpassed child",
                                    nextEntry,
                                )
                                val res = engine.submitUserMove(nextEntry!!.key)
                                assertFalse("Valid tree move must not error on ${lesson.id} ($side)", res.isError)
                            }
                            QuizPhase.VARIATION_FINISHED -> {
                                engine.jumpToNextUnfinishedFork()
                            }
                            QuizPhase.GROUP_FINISHED -> {
                                engine.advanceToNextGroup()
                            }
                            QuizPhase.ALREADY_PASSED_PROMPT -> {
                                error("Automated unpassed walker should not hit ALREADY_PASSED_PROMPT on ${lesson.id} ($side)")
                            }
                            QuizPhase.LESSON_ALL_PASSED -> break
                        }
                    }

                    val finalSnap = engine.snapshot()
                    assertEquals(QuizPhase.LESSON_ALL_PASSED, finalSnap.phase)
                    assertEquals(
                        "${lesson.id} ($side) passed count mismatch",
                        expectedTestable.size,
                        finalSnap.passedCount,
                    )
                    assertEquals(
                        "${lesson.id} ($side) passed set mismatch",
                        expectedTestable.map { it.id }.toSet(),
                        finalSnap.sessionPassedVarIds,
                    )
                    assertEquals(0, finalSnap.totalWrongCount)

                    totalRuns++
                    totalPassedAcrossRuns += finalSnap.passedCount
                }
            }

            assertEquals("Expected 47 playable lessons", 47, playableLessons)
            assertEquals("Expected 47 * 2 = 94 complete real-DB quiz sessions", 94, totalRuns)
            assertEquals("Expected 655 (RED) + 651 (BLACK) = 1306 passed variation runs", 1306, totalPassedAcrossRuns)
        }
    }

    // 12. Cycle 4C 四档即时判性：踩入 ⚠️/❌ 生成警示 verdict，且绝不因对手 440ms 自动应着而清空
    @Test fun fourTierUserMoveVerdictPersistsAcrossOpponentReply() {
        val vGood = makeVar(
            "V_GOOD",
            ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"),
            sort = 1,
            explanation = "✅ 正招主线｜稳健跳正马",
            comments = listOf("[原声|✅] 中炮开局。", "[原声|✅] 屏风马护卒。", "[原声|✅] 正马稳健。", "[原声|✅] 出直车。"),
        )
        val vTrap = makeVar(
            "V_TRAP",
            ucis = listOf("h2e2", "b9c7", "i0i1", "a9b9", "h0g2", "h9g7"),
            sort = 2,
            explanation = "❌ 红过早抬横车陷阱 / ✅ 黑反先好棋｜红方失先",
            comments = listOf("[原声|✅] 中炮开局。", "[原声|✅] 屏风马。", "[原声|❌] 抬横车过早，黑抢先反击。", "[原声|✅] 黑亮直车抓先手。", "[原声|⚠️] 补马偏缓。", "[原声|✅] 黑出子舒畅。"),
        )
        val engine = LessonTreeQuizEngine(listOf(vGood, vTrap), Side.RED)

        // 落子前严格零剧透：无 verdict
        assertNull(engine.snapshot().lastUserMoveVerdict)

        engine.submitUserMove(Move.parse("h2e2"))
        assertEquals(StepQuality.GOOD, engine.snapshot().lastUserMoveVerdict?.quality)
        engine.stepOpponentMove()
        // 对手应着后 lastUserMoveVerdict 依然保留，不闪退
        assertEquals(StepQuality.GOOD, engine.snapshot().lastUserMoveVerdict?.quality)

        // 步入 ❌ 陷阱步 i0i1
        val rBad = engine.submitUserMove(Move.parse("i0i1"))
        assertFalse(rBad.isError)
        assertEquals(0, rBad.snapshot.totalWrongCount)
        val v = rBad.snapshot.lastUserMoveVerdict
        assertNotNull(v)
        assertEquals(StepQuality.MISTAKE, v!!.quality)
        assertTrue(v.wasFork)
        assertEquals(3, v.ply)

        // 对手应着后，警示 verdict 依然持久保留，方便用户从容阅读并点「悔一步改走正着」
        val rOpp = engine.stepOpponentMove()
        assertEquals(StepQuality.MISTAKE, rOpp.snapshot.lastUserMoveVerdict?.quality)
        assertEquals(3, rOpp.snapshot.lastUserMoveVerdict?.ply)
        assertTrue(rOpp.snapshot.canUndoUserMove)
    }

    // 13. Cycle 4C 「只考我方正着」模式精确过滤：剔除我方踩陷阱线，100% 保留对手踩陷阱我方反杀线
    @Test fun userGoodOnlyFilteringRetainsOpponentTrapLines() {
        val vBothGood = makeVar(
            "V_BOTH_GOOD",
            ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"),
            sort = 1,
            explanation = "✅ 正招主线｜双方正着",
            comments = listOf("[原声|✅] 中炮。", "[原声|✅] 马8进7。", "[原声|✅] 马二进三。", "[原声|✅] 车9平8。"),
        )
        val vRedTrapBlackGood = makeVar(
            "V_RED_TRAP",
            ucis = listOf("h2e2", "b9c7", "i0i1", "a9b9"),
            sort = 2,
            explanation = "❌ 红贪攻陷阱 / ✅ 黑反杀好棋｜红方失势",
            comments = listOf("[原声|✅] 中炮。", "[原声|✅] 马8进7。", "[原声|❌] 红抬横车大漏！", "[原声|✅] 黑直车反先。"),
        )
        val all = listOf(vBothGood, vRedTrapBlackGood)

        assertTrue(LessonTreeQuizEngine.isUserGoodVariation(vBothGood, Side.RED))
        assertTrue(LessonTreeQuizEngine.isUserGoodVariation(vBothGood, Side.BLACK))
        assertFalse(LessonTreeQuizEngine.isUserGoodVariation(vRedTrapBlackGood, Side.RED))
        assertTrue("对手红踩陷阱、黑反杀必须保留给执黑正着模式！", LessonTreeQuizEngine.isUserGoodVariation(vRedTrapBlackGood, Side.BLACK))

        assertEquals(1, LessonTreeQuizEngine.countGoodOnly(all, Side.RED))
        assertEquals(2, LessonTreeQuizEngine.countGoodOnly(all, Side.BLACK))

        val redGood = LessonTreeQuizEngine(all, Side.RED, TreeQuizMode.USER_GOOD_ONLY)
        assertEquals(1, redGood.snapshot().totalTestableCount)
        assertEquals(1, redGood.snapshot().filteredBadVarCount)

        val blackGood = LessonTreeQuizEngine(all, Side.BLACK, TreeQuizMode.USER_GOOD_ONLY)
        assertEquals(2, blackGood.snapshot().totalTestableCount)
        assertEquals(0, blackGood.snapshot().filteredBadVarCount)

        // 0 条正着线时安全退化为 0 变（UI 层做置灰与切边兜底）
        val zeroEngine = LessonTreeQuizEngine(listOf(vRedTrapBlackGood), Side.RED, TreeQuizMode.USER_GOOD_ONLY)
        assertEquals(0, zeroEngine.snapshot().totalTestableCount)
        assertEquals(QuizPhase.LESSON_ALL_PASSED, zeroEngine.snapshot().phase)
    }

    // 14. Cycle 4C 无损悔一步 & 步数条点击任意历史步回退（绝不扣已默通数或增错次，递增 rewindNonce）
    @Test fun losslessUndoAndRewindToPlyPreservePassedAndErrors() {
        val v1 = makeVar(
            "V1",
            ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"),
            sort = 1,
            comments = listOf("[原声|✅] 1", "[原声|✅] 2", "[原声|✅] 3", "[原声|✅] 4"),
        )
        val v2 = makeVar(
            "V2",
            ucis = listOf("h2e2", "b9c7", "i0i1", "a9b9", "h0g2", "h9g7"),
            sort = 2,
            comments = listOf("[原声|✅] 1", "[原声|✅] 2", "[原声|❌] 3", "[原声|✅] 4", "[原声|✅] 5", "[原声|✅] 6"),
        )
        val engine = LessonTreeQuizEngine(listOf(v1, v2), Side.RED)
        // 先默通 V1
        engine.submitUserMove(Move.parse("h2e2"))
        engine.stepOpponentMove()
        engine.submitUserMove(Move.parse("h0g2"))
        engine.stepOpponentMove()
        assertEquals(setOf("V1"), engine.snapshot().sessionPassedVarIds)
        engine.jumpToNextUnfinishedFork()

        // 在 ply=2 走入 V2 的 ❌ 步 i0i1 -> OPPONENT_TURN
        engine.submitUserMove(Move.parse("i0i1"))
        val nonceBefore = engine.snapshot().rewindNonce
        assertEquals(3, engine.snapshot().path.size)
        assertTrue(engine.snapshot().canUndoUserMove)

        // 1) 在对手未应着时悔一步：退 1 步直回 ply=2 我方回合
        val undo1 = engine.undoLastUserMove()
        assertEquals(2, undo1.snapshot.path.size)
        assertEquals(QuizPhase.USER_TURN, undo1.snapshot.phase)
        assertEquals(setOf("V1"), undo1.snapshot.sessionPassedVarIds)
        assertEquals(0, undo1.snapshot.totalWrongCount)
        assertTrue(undo1.snapshot.rewindNonce > nonceBefore)
        assertNull(undo1.snapshot.lastUserMoveVerdict)

        // 2) 再次走 i0i1 并等对手应着后悔一步：退 2 步直回 ply=2 我方回合
        engine.submitUserMove(Move.parse("i0i1"))
        engine.stepOpponentMove()
        assertEquals(4, engine.snapshot().path.size)
        val undo2 = engine.undoLastUserMove()
        assertEquals(2, undo2.snapshot.path.size)
        assertEquals(QuizPhase.USER_TURN, undo2.snapshot.phase)

        // 3) 点击步数条历史步 ply=0 回退到初盘，且不可前跳超过 path.size
        val rw0 = engine.rewindToPly(0)
        assertEquals(0, rw0.snapshot.path.size)
        assertEquals(QuizPhase.USER_TURN, rw0.snapshot.phase)
        assertEquals(setOf("V1"), rw0.snapshot.sessionPassedVarIds)
        val noopForward = engine.rewindToPly(3)
        assertEquals(0, noopForward.snapshot.path.size)
    }

    // 15. Cycle 4C 单变切全讲前缀续考（4B-P3-2）+ 大讲断点编解码与恢复
    @Test fun restorePrefixAndCheckpointCodecAndRestore() {
        val v1 = makeVar(
            "V1",
            ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"),
            sort = 1,
            comments = listOf("[原声|✅] 1", "[原声|✅] 2", "[原声|✅] 3", "[原声|✅] 4"),
        )
        val v2 = makeVar(
            "V2",
            ucis = listOf("h2e2", "b9c7", "i0i1", "a9b9", "h0g2", "h9g7"),
            sort = 2,
            comments = listOf("[原声|✅] 1", "[原声|✅] 2", "[原声|⚠️] 3偏缓", "[原声|✅] 4", "[原声|✅] 5", "[原声|✅] 6"),
        )
        // A. 单变切全讲前缀续考（带最后一步 ⚠️ 判性）
        val prefixEngine = LessonTreeQuizEngine(listOf(v1, v2), Side.RED)
        val prefRes = prefixEngine.restorePrefix(listOf(Move.parse("h2e2"), Move.parse("b9c7"), Move.parse("i0i1")))
        assertEquals(3, prefRes.snapshot.path.size)
        assertEquals(QuizPhase.OPPONENT_TURN, prefRes.snapshot.phase)
        assertEquals(StepQuality.CAUTION, prefRes.snapshot.lastUserMoveVerdict?.quality)

        // B. 断点导出、JSON 编解码（含上限 10 条与损坏容错）与叶节点恢复自动跳分叉口
        val e1 = LessonTreeQuizEngine(listOf(v1, v2), Side.RED)
        e1.submitUserMove(Move.parse("h2e2"))
        e1.stepOpponentMove()
        e1.submitUserMove(Move.parse("h0g2"))
        e1.stepOpponentMove()
        assertEquals(QuizPhase.VARIATION_FINISHED, e1.snapshot().phase)
        val cp = e1.exportCheckpoint("C08", elapsedMs = 45_000L, nowMs = 1_700_000_000_000L)
        assertNotNull(cp)

        var raw = TreeQuizCheckpoint.upsert("", cp!!)
        val found = TreeQuizCheckpoint.find(raw, "C08", Side.RED, TreeQuizMode.ALL)
        assertEquals(cp, found)
        assertTrue(TreeQuizCheckpoint.decodeList("not-json").isEmpty())

        // 超过 10 条自动裁剪保留最新 10 条
        for (k in 1..12) {
            raw = TreeQuizCheckpoint.upsert(raw, cp.copy(lessonId = "C${10 + k}", updatedAtMs = 1_700_000_000_000L + k))
        }
        assertEquals(TreeQuizCheckpoint.MAX_STORED, TreeQuizCheckpoint.decodeList(raw).size)

        // 恢复在叶节点保存的断点：自动直跳 ply=2 分叉口准备考 V2！
        val e2 = LessonTreeQuizEngine(listOf(v1, v2), Side.RED)
        assertTrue(e2.restoreCheckpoint(cp))
        assertEquals(setOf("V1"), e2.snapshot().sessionPassedVarIds)
        assertEquals(2, e2.snapshot().path.size)
        assertEquals(QuizPhase.USER_TURN, e2.snapshot().phase)
    }

    // 16. Cycle 4C 零剧透通关清单 + 4B-P3-1 横幅清理 + 单变兄弟变招详细定性
    @Test fun zeroSpoilerChecklistAndP3Fixes() {
        val v1 = makeVar(
            "V1",
            title = "中炮正着变化",
            ucis = listOf("h2e2", "b9c7", "h0g2", "a9b9"),
            sort = 1,
            explanation = "✅ 正招主线｜稳健",
            comments = listOf("[原声|✅] 1", "[原声|✅] 2", "[原声|✅] 3", "[原声|✅] 4"),
        )
        val v2 = makeVar(
            "V2",
            title = "保密未通陷阱变化",
            ucis = listOf("h2e2", "b9c7", "i0i1", "a9b9"),
            sort = 2,
            explanation = "❌ 红陷阱 / ✅ 黑反先｜失势",
            comments = listOf("[原声|✅] 1", "[原声|✅] 2", "[原声|❌] 抬横车中计！", "[原声|✅] 黑抢先。"),
        )
        val engine = LessonTreeQuizEngine(listOf(v1, v2), Side.RED)
        // 通关前：全部条目严格打码，不传出 variation 和 sideNature
        val before = LessonTreeQuizEngine.buildChecklistEntries(engine.snapshot())
        assertEquals(2, before.size)
        assertTrue(before.all { !it.isPassed && it.variation == null && it.sideNature == null })

        // 默通 V1 后跳回分叉口：1 条揭晓、1 条严格打码
        engine.submitUserMove(Move.parse("h2e2"))
        engine.stepOpponentMove()
        engine.submitUserMove(Move.parse("h0g2"))
        engine.stepOpponentMove()
        engine.jumpToNextUnfinishedFork()
        val mid = LessonTreeQuizEngine.buildChecklistEntries(engine.snapshot())
        assertEquals(1, mid.count { it.isPassed })
        assertEquals("V1", mid.first { it.isPassed }.variation?.id)
        assertEquals(VariationNature.MAIN, mid.first { it.isPassed }.sideNature)
        assertNull(mid.first { !it.isPassed }.variation)
        assertNull(mid.first { !it.isPassed }.sideNature)

        // 4B-P3-1：直跳分叉口后重走已通分支 h0g2 -> 进入 ALREADY_PASSED_PROMPT 时 forkJumpBanner 必为 null
        assertNotNull(engine.snapshot().forkJumpBanner)
        val rep = engine.submitUserMove(Move.parse("h0g2"))
        assertEquals(QuizPhase.ALREADY_PASSED_PROMPT, rep.snapshot.phase)
        assertNull("4B-P3-1: ALREADY_PASSED_PROMPT 时必须清空 forkJumpBanner 防止冲突双卡", rep.snapshot.forkJumpBanner)

        // 单变兄弟变招详细定性
        val sibling = LessonTreeQuizEngine.findSiblingVariationMatchDetail(
            currentVar = v1,
            lessonVars = listOf(v1, v2),
            playedPrefix = listOf(Move.parse("h2e2"), Move.parse("b9c7")),
            attemptedMove = Move.parse("i0i1"),
        )
        assertNotNull(sibling)
        assertEquals("V2", sibling!!.variation.id)
        assertEquals(StepQuality.MISTAKE, sibling.quality)
        assertEquals("抬横车中计！", sibling.stepNote?.summary)
    }

    // 17. Cycle 4C 真实数据库 47 讲 × 红黑 × (全量 / 只考我方正着) = 188 轮自动化端到端通关冒烟测试！
    @Test fun realKnowledgeDbAll47LessonsBothSidesAndBothModes188RunSmokeTest() {
        val repoRoot = System.getProperty("yijie.repoRoot") ?: File(".").absolutePath
        val dbFile = File(repoRoot, "core-data/src/main/assets/xiangqi_knowledge.db")
        assertTrue("Expected real knowledge db at ${dbFile.absolutePath}", dbFile.isFile)

        ReadOnlyJdbcSqlDb.open(dbFile).use { sqlDb ->
            val kb = KnowledgeBase(sqlDb)
            val lessons = kb.courseLessons().filter { it.id != "C02" }
            assertEquals(47, lessons.size)

            // 重点核验 HDQ-C08-10 在正着模式下的执方过滤
            val c08Vars = kb.courseVariations("C08")
            val c08_10 = c08Vars.first { it.id == "HDQ-C08-10" }
            assertFalse("C08-10 执红踩陷阱应在只考正着模式被筛去", LessonTreeQuizEngine.isUserGoodVariation(c08_10, Side.RED))
            assertTrue("C08-10 执黑反杀应在只考正着模式保留", LessonTreeQuizEngine.isUserGoodVariation(c08_10, Side.BLACK))

            // 核验 0 条正着线边界讲次（C18/C20/C33 执黑）安全退化不崩溃
            for (zeroBlackId in listOf("C18", "C20", "C33")) {
                val lv = kb.courseVariations(zeroBlackId)
                assertEquals("$zeroBlackId 执黑只考正着应为 0", 0, LessonTreeQuizEngine.countGoodOnly(lv, Side.BLACK))
                assertTrue("$zeroBlackId 执红只考正着应 > 0", LessonTreeQuizEngine.countGoodOnly(lv, Side.RED) > 0)
            }

            var totalSessions = 0
            for (lesson in lessons) {
                val vars = kb.courseVariations(lesson.id)
                for (side in listOf(Side.RED, Side.BLACK)) {
                    for (mode in listOf(TreeQuizMode.ALL, TreeQuizMode.USER_GOOD_ONLY)) {
                        val engine = LessonTreeQuizEngine(vars, side, mode)
                        val (expectedCount, _) = LessonTreeQuizEngine.countTestable(vars, side, mode)
                        assertEquals("${lesson.id} $side $mode count", expectedCount, engine.forest.totalTestableCount)

                        var steps = 0
                        val maxSteps = (expectedCount * 80).coerceAtLeast(50)
                        while (engine.snapshot().phase != QuizPhase.LESSON_ALL_PASSED) {
                            steps++
                            assertTrue("Loop guard on ${lesson.id} $side $mode", steps <= maxSteps)
                            val snap = engine.snapshot()
                            when (snap.phase) {
                                QuizPhase.OPPONENT_TURN -> engine.stepOpponentMove()
                                QuizPhase.USER_TURN -> {
                                    val nextEntry = snap.currentNode.children.entries.firstOrNull { (_, child) ->
                                        child.subtreeVarIds.any { it !in snap.sessionPassedVarIds }
                                    }
                                    assertNotNull("${lesson.id} $side $mode must have unpassed child", nextEntry)
                                    val res = engine.submitUserMove(nextEntry!!.key)
                                    assertFalse(res.isError)
                                    assertNotNull("Every valid user move must produce a StepQuality verdict", res.snapshot.lastUserMoveVerdict)
                                }
                                QuizPhase.VARIATION_FINISHED -> engine.jumpToNextUnfinishedFork()
                                QuizPhase.GROUP_FINISHED -> engine.advanceToNextGroup()
                                QuizPhase.ALREADY_PASSED_PROMPT -> error("Unexpected ALREADY_PASSED_PROMPT")
                                QuizPhase.LESSON_ALL_PASSED -> break
                            }
                        }
                        assertEquals(expectedCount, engine.snapshot().passedCount)
                        assertEquals(0, engine.snapshot().totalWrongCount)
                        totalSessions++
                    }
                }
            }
            assertEquals("Expected 47 * 2 * 2 = 188 sessions", 188, totalSessions)
        }
    }

    /** 仅测试用只读 JDBC [SqlDb] 适配器，直接读取真实 `xiangqi_knowledge.db`。 */
    private class ReadOnlyJdbcSqlDb(private val conn: Connection) : SqlDb {
        override fun <T> query(sql: String, args: List<Any?>, map: (SqlRow) -> T): List<T> =
            conn.prepareStatement(sql).use { st ->
                args.forEachIndexed { idx, a ->
                    val p = idx + 1
                    when (a) {
                        null -> st.setNull(p, Types.NULL)
                        is Long -> st.setLong(p, a)
                        is Int -> st.setLong(p, a.toLong())
                        is Short -> st.setLong(p, a.toLong())
                        is Boolean -> st.setLong(p, if (a) 1 else 0)
                        is Double -> st.setDouble(p, a)
                        is Float -> st.setDouble(p, a.toDouble())
                        is ByteArray -> st.setBytes(p, a)
                        else -> st.setString(p, a.toString())
                    }
                }
                st.executeQuery().use { rs ->
                    val row = Row(rs)
                    val out = ArrayList<T>()
                    while (rs.next()) out += map(row)
                    out
                }
            }

        override fun close() = conn.close()

        private class Row(private val rs: ResultSet) : SqlRow {
            override fun type(i: Int): SqlType = when (val o = rs.getObject(i + 1)) {
                null -> SqlType.NULL
                is Int, is Long, is Short, is Byte -> SqlType.INTEGER
                is Double, is Float -> SqlType.REAL
                is ByteArray -> SqlType.BLOB
                else -> if (o is Number) SqlType.REAL else SqlType.TEXT
            }
            override fun long(i: Int): Long = rs.getLong(i + 1)
            override fun double(i: Int): Double = rs.getDouble(i + 1)
            override fun string(i: Int): String? = rs.getString(i + 1)
            override fun blob(i: Int): ByteArray? = rs.getBytes(i + 1)
        }

        companion object {
            fun open(file: File): ReadOnlyJdbcSqlDb = ReadOnlyJdbcSqlDb(
                DriverManager.getConnection(
                    "jdbc:sqlite:${file.absolutePath}",
                    SQLiteConfig().apply { setReadOnly(true) }.toProperties(),
                ),
            )
        }
    }
}
