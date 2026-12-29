package com.yijie.xiangqi.ui.screens.spar

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Puzzle
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.ui.share.SharePosterPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 连杀排雷生存赛（DEC-010 选项 A）纯 JVM 状态机单测：
 * 1. 3 档节奏切换（3分快闪 180s / 5分标准 300s / 无限时3命 null）；
 * 2. 公平停表红线：WAITING_FIRST_MOVE、OPPONENT_AUTO_MOVE、WRONG_FEEDBACK、SOLVED_TRANSITION 期间 0ms 流失；
 * 3. 象棋校准连击加时：5连 +8s / 12连 +12s / 20连 +15s / 30连 +15s；
 * 4. 错着扣命（3->2->1->0）、计时档 -5s、记录绊脚石与三命耗尽结束；
 * 5. 50% 左右镜像规则 100% 合法；
 * 6. 6 阶称号与连杀战报分享图载荷口径清晰。
 */
class SurvivalRushEngineTest {

    // 2 步简单杀法/组合测试局面（以开局合法着法构造可控测试题）
    private fun sampleOneStepItem(id: Long, rating: Int = 1150): SurvivalItem = SurvivalItem(
        uid = "p:$id",
        sourceId = id,
        kind = SurvivalItemKind.PUZZLE,
        fen = Position.START_FEN,
        solverSide = Side.RED,
        solution = listOf(Move.parse("h2e2")),
        rating = rating,
        title = "中炮抢先 #$id",
        subtitle = "1步战术",
        explanation = "中炮直取中路。",
        mirrored = false,
    )

    private fun sampleTwoStepItem(id: Long, rating: Int = 1350): SurvivalItem = SurvivalItem(
        uid = "p:$id",
        sourceId = id,
        kind = SurvivalItemKind.PUZZLE,
        fen = Position.START_FEN,
        solverSide = Side.RED,
        solution = listOf(Move.parse("h2e2"), Move.parse("h9g7"), Move.parse("h0g2")),
        rating = rating,
        title = "中炮连贯 #$id",
        subtitle = "2步组合",
        explanation = "先架中炮再跳正马。",
        mirrored = false,
    )

    @Test fun allThreePresetsInitializeExpectedClockAndWaitForFirstMove() {
        val item = sampleOneStepItem(1)

        val std = SurvivalRushEngine.startSession(SurvivalPreset.STANDARD_5M, SurvivalTheme.MIXED, item)
        assertEquals(300_000L, std.remainingMs)
        assertEquals(3, std.lives)
        assertEquals(SurvivalPhase.WAITING_FIRST_MOVE, std.phase)
        assertFalse("首手落子前必须冻结停表", std.clockRunning)

        val blitz = SurvivalRushEngine.startSession(SurvivalPreset.BLITZ_3M, SurvivalTheme.MATE_ONLY, item)
        assertEquals(180_000L, blitz.remainingMs)
        assertFalse(blitz.clockRunning)

        val endless = SurvivalRushEngine.startSession(SurvivalPreset.ENDLESS_3LIVES, SurvivalTheme.TRAP_ONLY, item)
        assertEquals(0L, endless.remainingMs)
        assertFalse("无限时档位永不走表", endless.clockRunning)
    }

    @Test fun fairClockFreezeStealsZeroMillisecondsDuringAllPauseWindows() {
        val item2 = sampleTwoStepItem(10)
        var s = SurvivalRushEngine.startSession(SurvivalPreset.STANDARD_5M, SurvivalTheme.MIXED, item2)

        // 1. WAITING_FIRST_MOVE 冻结：模拟过了 5000ms，余时必须纹丝不动
        s = SurvivalRushEngine.tick(s, 5_000L)
        assertEquals(300_000L, s.remainingMs)

        // 2. 走出第 1 步正确着 → 进入 OPPONENT_AUTO_MOVE（220ms 对手应着期），必须冻结
        val (sAfterMove1, fb1) = SurvivalRushEngine.submitMove(s, Move.parse("h2e2"))
        assertEquals(SurvivalMoveFeedback.CORRECT_STEP, fb1)
        assertEquals(SurvivalPhase.OPPONENT_AUTO_MOVE, sAfterMove1.phase)
        assertFalse("对手 220ms 自动应着期间必须停表", sAfterMove1.clockRunning)
        s = SurvivalRushEngine.tick(sAfterMove1, 220L)
        assertEquals(300_000L, s.remainingMs)

        // 3. 对手应着完成 → 进入 PLAYING，此时才正常走表
        val replyRes = SurvivalRushEngine.applyOpponentReply(s)
        assertNotNull(replyRes)
        s = replyRes!!.first
        assertEquals(SurvivalPhase.PLAYING, s.phase)
        assertTrue(s.clockRunning)
        s = SurvivalRushEngine.tick(s, 1_500L)
        assertEquals(298_500L, s.remainingMs)

        // 4. 走出第 2 步完成本题 → 进入 SOLVED_TRANSITION，必须停表
        val (sSolved, fb2) = SurvivalRushEngine.submitMove(s, Move.parse("h0g2"))
        assertEquals(SurvivalMoveFeedback.ITEM_SOLVED, fb2)
        assertEquals(SurvivalPhase.SOLVED_TRANSITION, sSolved.phase)
        assertFalse("切题过渡期必须停表", sSolved.clockRunning)
        s = SurvivalRushEngine.tick(sSolved, 220L)
        assertEquals(298_500L, s.remainingMs)

        // 5. 切入下一题后故意走错 → 扣 5s 且进入 WRONG_FEEDBACK（0.65s 红箭头期），期间 0ms 流失
        s = SurvivalRushEngine.advanceAfterTransition(s, sampleOneStepItem(11))
        assertEquals(SurvivalPhase.PLAYING, s.phase)
        val (sWrong, fbWrong) = SurvivalRushEngine.submitMove(s, Move.parse("b2e2"))
        assertEquals(SurvivalMoveFeedback.WRONG, fbWrong)
        assertEquals(SurvivalPhase.WRONG_FEEDBACK, sWrong.phase)
        assertEquals(293_500L, sWrong.remainingMs)
        assertFalse("0.65s 红箭头提示期必须停表", sWrong.clockRunning)
        s = SurvivalRushEngine.tick(sWrong, 650L)
        assertEquals(293_500L, s.remainingMs)
    }

    @Test fun streakTimeBonusesFireAt5_12_20_30AndEndlessNeverAddsTime() {
        assertEquals(0, SurvivalRushState.streakBonusSec(4))
        assertEquals(8, SurvivalRushState.streakBonusSec(5))
        assertEquals(0, SurvivalRushState.streakBonusSec(11))
        assertEquals(12, SurvivalRushState.streakBonusSec(12))
        assertEquals(15, SurvivalRushState.streakBonusSec(20))
        assertEquals(0, SurvivalRushState.streakBonusSec(25))
        assertEquals(15, SurvivalRushState.streakBonusSec(30))
        assertEquals(15, SurvivalRushState.streakBonusSec(40))

        // 实战连走 5 题，第 5 步触发 +8s（300s -> 308s）
        var s = SurvivalRushEngine.startSession(SurvivalPreset.STANDARD_5M, SurvivalTheme.MIXED, sampleOneStepItem(1))
        for (i in 1..5) {
            val (next, fb) = SurvivalRushEngine.submitMove(s, Move.parse("h2e2"))
            if (i == 5) {
                assertEquals(SurvivalMoveFeedback.ITEM_SOLVED_WITH_BONUS, fb)
                assertEquals(308_000L, next.remainingMs)
                assertEquals(8, next.lastTimeDeltaSec)
            }
            s = SurvivalRushEngine.advanceAfterTransition(next, sampleOneStepItem(i.toLong() + 10))
        }
        assertEquals(5, s.solvedCount)
        assertEquals(5, s.streak)

        // 无限时 3 命档第 5 连击不加钟表时间
        var endless = SurvivalRushEngine.startSession(SurvivalPreset.ENDLESS_3LIVES, SurvivalTheme.MIXED, sampleOneStepItem(1))
        for (i in 1..5) {
            val (next, _) = SurvivalRushEngine.submitMove(endless, Move.parse("h2e2"))
            endless = SurvivalRushEngine.advanceAfterTransition(next, sampleOneStepItem(i.toLong() + 20))
        }
        assertEquals(0L, endless.remainingMs)
        assertEquals(5, endless.maxStreak)
    }

    @Test fun threeWrongMovesExhaustLivesRecordMissesAndEndRun() {
        var s = SurvivalRushEngine.startSession(SurvivalPreset.BLITZ_3M, SurvivalTheme.MIXED, sampleOneStepItem(1))
        for (i in 1..3) {
            val (wrongState, fb) = SurvivalRushEngine.submitMove(s, Move.parse("b2e2"))
            assertEquals(SurvivalMoveFeedback.WRONG, fb)
            assertEquals(3 - i, wrongState.lives)
            assertEquals(0, wrongState.streak)
            s = SurvivalRushEngine.advanceAfterTransition(wrongState, sampleOneStepItem(i.toLong() + 100))
        }
        assertEquals(SurvivalPhase.FINISHED, s.phase)
        assertEquals(SurvivalEndReason.OUT_OF_LIVES, s.endReason)
        assertEquals(3, s.misses.size)
        assertEquals(165_000L, s.remainingMs) // 180s - 3*5s
    }

    @Test fun mirrorTransformPreservesFullRuleLegalityAndPoolFilterRejectsAmbiguousPuzzles() {
        val ambiguous = Puzzle(
            id = 1, fen = Position.START_FEN, solution = listOf(Move.parse("h2e2")),
            kind = PuzzleKinds.TACTIC, themes = emptyList(), rating = 1200,
            gapCp = 120, mate = null, title = "多解歧义题", source = "test", explanation = "",
        )
        val sharp = Puzzle(
            id = 2, fen = Position.START_FEN, solution = listOf(Move.parse("h2e2"), Move.parse("h9g7"), Move.parse("h0g2")),
            kind = PuzzleKinds.MATE, themes = listOf("绝杀"), rating = 1320,
            gapCp = 350, mate = 3, title = "杀法题", source = "test", explanation = "",
        )
        val lowTrap = Trap(
            id = 1, systemId = null, name = "弱飞刀", setup = emptyList(), setupFen = Position.START_FEN,
            bait = Move.parse("h2e2"), refutation = Move.parse("h9g7"), followup = emptyList(),
            safeMove = Move.parse("b2e2"), safePlan = emptyList(), trapper = Side.BLACK,
            cpDrop = 300, gapCp = 250, baitPct = 0.2, evalSetupCp = 0, evalAfterCp = -300,
            frequencies = listOf(0.1, 0.1, 0.1, 0.1, 0.1), explanation = "", source = "test",
        )
        val highTrap = lowTrap.copy(id = 2, name = "高伤飞刀", cpDrop = 750)

        val pool = SurvivalRushEngine.buildBasePool(listOf(ambiguous, sharp), listOf(lowTrap, highTrap), SurvivalTheme.MIXED)
        assertTrue("歧义题 (gapCp<200 & mate==null) 必须剔除", pool.none { it.uid == "p:1" })
        assertTrue("低伤飞刀 (cpDrop<450) 必须剔除", pool.none { it.sourceId == 1L && it.kind != SurvivalItemKind.PUZZLE })
        assertTrue("无歧义杀法题应入选", pool.any { it.uid == "p:2" })
        assertTrue("高伤飞刀反杀与躲坑应同时入选", pool.any { it.uid == "tr:2" } && pool.any { it.uid == "ts:2" })

        for (item in pool) {
            val mirrored = SurvivalRushEngine.maybeMirror(item, mirror = true)
            assertTrue(mirrored.mirrored)
            val pos = Fen.parse(mirrored.fen, strict = false)
            for (m in mirrored.solution) {
                assertTrue("镜像后着法必须 100% 合法: ${m.uci}", pos.isLegal(m))
                pos.makeMove(m)
            }
        }
    }

    @Test fun sixTitleTiersAndSharePosterPayloadCarryClearPresetLabel() {
        assertEquals("初试锋芒", SurvivalTitle.forSolved(0).name)
        assertEquals("崭露头角", SurvivalTitle.forSolved(8).name)
        assertEquals("快刀斩麻", SurvivalTitle.forSolved(15).name)
        assertEquals("连营破阵", SurvivalTitle.forSolved(22).name)
        assertEquals("杀法宗师", SurvivalTitle.forSolved(30).name)
        assertEquals("弈林绝尘", SurvivalTitle.forSolved(40).name)

        var s = SurvivalRushEngine.startSession(SurvivalPreset.STANDARD_5M, SurvivalTheme.MIXED, sampleOneStepItem(1, rating = 1650))
        val (solved, _) = SurvivalRushEngine.submitMove(s, Move.parse("h2e2"))
        s = SurvivalRushEngine.quit(solved).copy(isNewRecord = true)
        val payload = SharePosterPayload.fromSurvivalRush(s)
        assertEquals("弈阶 · 连杀排雷战报", payload.kicker)
        assertTrue(payload.title.contains("5分标准"))
        assertEquals("初试锋芒", payload.sealTitle)
        assertTrue(payload.sealSubtitle.contains("5分标准"))
        assertTrue(payload.tags.any { it.contains("5分标准") })
    }

    @Test fun poolSelectionHandlesSmallPoolWithoutRunningDryUntilExhausted() {
        val pool = (1L..10L).map { sampleOneStepItem(it, rating = 1100 + it.toInt() * 90) }
        val used = HashSet<String>()
        val rng = Random(42)
        for (idx in 0 until 10) {
            val pick = SurvivalRushEngine.pickNextItem(pool, used, idx, SurvivalTheme.MIXED, rng)
            assertNotNull("第 $idx 题不应提前断档", pick)
            used += pick!!.uid
        }
        assertEquals(10, used.size)
    }

    @Test fun mateStepsFormatAndPoolSubtitleNeverDivideByTwo() {
        assertEquals("2步杀", SurvivalRushEngine.formatMateSteps(2))
        assertEquals("3步杀", SurvivalRushEngine.formatMateSteps(3))
        assertEquals("6步杀", SurvivalRushEngine.formatMateSteps(6))
        assertEquals(null, SurvivalRushEngine.formatMateSteps(null))
        assertEquals(null, SurvivalRushEngine.formatMateSteps(0))

        val puzzles = listOf(2, 3, 6).mapIndexed { i, mate ->
            Puzzle(
                id = (i + 1).toLong(),
                fen = Position.START_FEN,
                solution = listOf(Move.parse("h2e2")),
                kind = PuzzleKinds.MATE,
                themes = listOf("绝杀"),
                rating = 1200 + mate * 80,
                gapCp = 400,
                mate = mate,
                title = "${mate}步绝杀",
                source = "test",
                explanation = "",
            )
        }
        val pool = SurvivalRushEngine.buildBasePool(puzzles, emptyList(), SurvivalTheme.MATE_ONLY)
        assertEquals(3, pool.size)
        val byMate = pool.associateBy { it.mate }
        assertTrue("mate=2 必须显示 2步杀: ${byMate[2]?.subtitle}", byMate[2]!!.subtitle.contains("2步杀"))
        assertTrue("mate=3 必须显示 3步杀: ${byMate[3]?.subtitle}", byMate[3]!!.subtitle.contains("3步杀"))
        assertTrue("mate=6 必须显示 6步杀: ${byMate[6]?.subtitle}", byMate[6]!!.subtitle.contains("6步杀"))
    }

    @Test fun displayQuestionNumberStaysSteadyDuringFeedbackTransitions() {
        val q1 = sampleOneStepItem(1, rating = 1100)
        val q2 = sampleOneStepItem(2, rating = 1150)

        val start = SurvivalRushEngine.startSession(SurvivalPreset.STANDARD_5M, SurvivalTheme.MIXED, q1)
        assertEquals(1, start.displayQuestionNumber)

        val (wrongState, _) = SurvivalRushEngine.submitMove(start, Move.parse("a3a4"))
        assertEquals(SurvivalPhase.WRONG_FEEDBACK, wrongState.phase)
        assertEquals("判错停顿期间题号应停留在第 1 题", 1, wrongState.displayQuestionNumber)

        val afterWrong = SurvivalRushEngine.advanceAfterTransition(wrongState, q2)
        assertEquals(2, afterWrong.displayQuestionNumber)

        val (solvedState, _) = SurvivalRushEngine.submitMove(afterWrong, Move.parse("h2e2"))
        assertEquals(SurvivalPhase.SOLVED_TRANSITION, solvedState.phase)
        assertEquals("过题过渡期间题号应停留在第 2 题", 2, solvedState.displayQuestionNumber)
    }
}
