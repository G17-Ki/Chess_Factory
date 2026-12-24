package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.data.testutil.FakeCardDao
import com.yijie.xiangqi.data.testutil.FakeDailyStatDao
import com.yijie.xiangqi.data.testutil.FakeMistakeDao
import com.yijie.xiangqi.data.testutil.FakeRepertoireDao
import com.yijie.xiangqi.data.testutil.FakeReviewLogDao
import com.yijie.xiangqi.data.testutil.FakeUserGameDao
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.fsrs.CardKind
import kotlinx.coroutines.test.runTest
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.time.ZoneOffset

/** 进阶实战新增的仓库接口：按来源取作答项、一键收入错题。 */
class SparTrainingRepositoryTest {
    companion object {
        lateinit var kb: KnowledgeBase
        @BeforeClass @JvmStatic fun open() { kb = KnowledgeBase(JdbcSqlDb.openResourceCopy("knowledge_fixture.db")) }
        @AfterClass @JvmStatic fun close() { kb.close() }
    }

    private var nowMs = 1_700_000_000_000L
    private val clock = DayClock(ZoneOffset.UTC) { nowMs }
    private val cards = FakeCardDao()
    private val logs = FakeReviewLogDao()
    private val mistakes = FakeMistakeDao()
    private val daily = FakeDailyStatDao()
    private val training = TrainingRepository(
        cards, logs, FakeRepertoireDao(), FakeUserGameDao(), mistakes, daily, Transactor.DIRECT, { kb }, ReviewScheduler(), clock,
    )

    @Test fun reviewItemForPuzzleAndEndgameFeedsFsrs() = runTest {
        val puzzle = kb.puzzles(PuzzleKinds.TACTIC).first()
        assertNull(training.reviewItemFor(CardSources.PUZZLE, puzzle.id))
        training.addPuzzles(listOf(puzzle), Rank.L6)
        val item = training.reviewItemFor(CardSources.PUZZLE, puzzle.id)
        assertNotNull(item)
        assertEquals(CardKind.TACTIC, item!!.kind)
        assertEquals(puzzle.solution.first(), item.expectedMove)
        val o = training.submit(item, puzzle.solution.first().uci, latencyMs = 3_000)
        assertTrue(o.correct)
        assertEquals(1, logs.all().size)

        val endgame = kb.endgames().first { it.pv.isNotEmpty() }
        training.addEndgames(listOf(endgame), Rank.L6)
        val e = training.reviewItemFor(CardSources.ENDGAME, endgame.id)!!
        assertEquals(CardKind.ENDGAME, e.kind)
        // 引擎判定通关（engineAccepted）即记为答对，计入残局掌握度
        val passed = training.submit(e, null, latencyMs = 60_000, engineAccepted = true)
        assertTrue(!passed.correct) // 未提交着法 = 未作答
        val passed2 = training.submit(e, endgame.pv.first().uci, latencyMs = 60_000, engineAccepted = true)
        assertTrue(passed2.correct)
        assertEquals(listOf(e.card.id), logs.cardsEverCorrect(CardKind.ENDGAME.name))
    }

    @Test fun addMistakeCardsCreatesOnceAndCountsRepeats() = runTest {
        val start = Fen.parse("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR w - - 0 1", strict = false)
        val legal = start.legalMoves()
        val played = legal.first { it.uci == "h2e2" }
        val best = legal.first { it.uci == "b0c2" }
        val m = MistakeEntity(
            fen = Fen.format(start), positionKey = start.canonicalKey, played = played.uci, best = best.uci,
            cpLoss = 120, winDrop = 0.2, origin = "game", gameId = 7, ply = 1, createdAt = nowMs, lastAt = nowMs,
        )
        val noBest = m.copy(played = "b2e2", best = null)

        val r1 = training.addMistakeCards(listOf(m, noBest))
        assertEquals(MistakeCardsResult(created = 1, existing = 0, skipped = 1), r1)
        assertEquals(1, cards.all().count { it.cardKind == CardKind.MISTAKE })
        val card = cards.all().single { it.cardKind == CardKind.MISTAKE }
        assertEquals(best.uci, card.expectedMove)
        assertEquals(card.id, mistakes.all().single { it.played == played.uci }.cardId)

        val r2 = training.addMistakeCards(listOf(m))
        assertEquals(0, r2.created)
        assertEquals(1, r2.existing)
        assertEquals(1, cards.all().count { it.cardKind == CardKind.MISTAKE })
        assertEquals(2, mistakes.all().single { it.played == played.uci }.count)
    }
}
