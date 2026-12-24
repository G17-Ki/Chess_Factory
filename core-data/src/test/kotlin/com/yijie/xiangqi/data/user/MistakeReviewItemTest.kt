package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.testutil.FakeCardDao
import com.yijie.xiangqi.data.testutil.FakeDailyStatDao
import com.yijie.xiangqi.data.testutil.FakeMistakeDao
import com.yijie.xiangqi.data.testutil.FakeRepertoireDao
import com.yijie.xiangqi.data.testutil.FakeReviewLogDao
import com.yijie.xiangqi.data.testutil.FakeUserGameDao
import com.yijie.xiangqi.training.fsrs.CardKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class MistakeReviewItemTest {
    private val clock = DayClock(ZoneOffset.UTC) { 1_700_000_000_000L }
    private val cards = FakeCardDao()
    private val mistakes = FakeMistakeDao()
    private val training = TrainingRepository(
        cards, FakeReviewLogDao(), FakeRepertoireDao(), FakeUserGameDao(), mistakes, FakeDailyStatDao(),
        Transactor.DIRECT, { error("no kb") }, ReviewScheduler(), clock,
    )

    private suspend fun mistake(best: String?, cardId: Long? = null): MistakeEntity {
        val pos = Fen.parse(Position.START_FEN, strict = false)
        val id = mistakes.insert(
            MistakeEntity(
                fen = Position.START_FEN, positionKey = pos.canonicalKey, played = "a3a4", best = best, cpLoss = 150,
                origin = "game", gameId = 7L, cardId = cardId, ply = 0, createdAt = 1L, lastAt = 1L,
            ),
        )
        return mistakes.all().first { it.id == id }
    }

    @Test fun createsAndLinksMistakeCardOnce() = runTest {
        val m = mistake("h2e2")
        val item = training.mistakeReviewItem(m)
        assertNotNull(item)
        assertEquals(CardKind.MISTAKE, item!!.kind)
        assertEquals("h2e2", item.expectedMove.uci)
        assertEquals(1, cards.all().size)
        val linked = mistakes.all().single()
        assertEquals(item.card.id, linked.cardId)
        // 再次获取复用同一张卡
        val again = training.mistakeReviewItem(linked)!!
        assertEquals(item.card.id, again.card.id)
        assertEquals(1, cards.all().size)
    }

    @Test fun correctAnswerResolvesMistake() = runTest {
        val item = training.mistakeReviewItem(mistake("h2e2"))!!
        val o = training.submit(item, "h2e2", latencyMs = 2_000)
        assertTrue(o.correct)
        assertTrue(training.observeOpenMistakes().first().isEmpty())
    }

    @Test fun manualResolveToggles() = runTest {
        val m = mistake("h2e2")
        training.setMistakeResolved(m.id, true)
        assertTrue(training.observeOpenMistakes().first().isEmpty())
        training.setMistakeResolved(m.id, false)
        assertEquals(1, training.observeOpenMistakes().first().size)
    }

    @Test fun noBestMoveAndNoCardGivesNull() = runTest {
        assertNull(training.mistakeReviewItem(mistake(null)))
        assertTrue(cards.all().isEmpty())
    }
}
