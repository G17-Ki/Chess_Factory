package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.data.knowledge.KnowledgeBase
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.time.ZoneOffset

class TrapCardsTest {
    companion object {
        lateinit var kb: KnowledgeBase
        @BeforeClass @JvmStatic fun open() { kb = KnowledgeBase(JdbcSqlDb.openResourceCopy("knowledge_fixture.db")) }
        @AfterClass @JvmStatic fun close() { kb.close() }
    }

    private var nowMs = 1_700_000_000_000L
    private val cards = FakeCardDao()
    private val training = TrainingRepository(
        cards, FakeReviewLogDao(), FakeRepertoireDao(), FakeUserGameDao(), FakeMistakeDao(), FakeDailyStatDao(),
        Transactor.DIRECT, { kb }, ReviewScheduler(), DayClock(ZoneOffset.UTC) { nowMs },
    )

    @Test fun ensureTrapCardsIsIdempotentAndSubmittable() = runTest {
        val trap = kb.traps().first { it.safeMove != null }
        assertTrue(training.trapCards(trap.id).isEmpty())
        val cs = training.ensureTrapCards(trap, Rank.L7)
        assertEquals(2, cs.size)
        assertEquals(setOf(CardKind.TRAP, CardKind.COUNTER_TRAP), cs.map { it.cardKind }.toSet())
        assertEquals(cs.map { it.id }, training.ensureTrapCards(trap, Rank.L7).map { it.id })
        assertEquals(2, cards.all().size)

        val trapCard = cs.first { it.cardKind == CardKind.TRAP }
        val item = training.reviewItemOf(trapCard)
        assertFalse(item.flipped)
        assertEquals(trap.refutation, item.expectedMove)
        val o = training.submit(item, trap.refutation.uci, latencyMs = 2_000)
        assertTrue(o.correct)
        assertTrue(training.trapCards(trap.id).first { it.id == trapCard.id }.reps == 1)

        val counter = training.reviewItemOf(cs.first { it.cardKind == CardKind.COUNTER_TRAP })
        assertEquals(trap.safeMove, counter.expectedMove)
        val bad = training.submit(counter, trap.bait.uci, latencyMs = 3_000, cpLoss = trap.cpDrop)
        assertFalse(bad.correct)
    }
}
