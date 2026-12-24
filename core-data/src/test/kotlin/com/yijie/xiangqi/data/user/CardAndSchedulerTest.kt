package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.fsrs.Rating
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import kotlin.random.Random

class CardFactoryTest {
    companion object {
        lateinit var kb: KnowledgeBase
        @BeforeClass @JvmStatic fun open() { kb = KnowledgeBase(JdbcSqlDb.openResourceCopy("knowledge_fixture.db")) }
        @AfterClass @JvmStatic fun close() { kb.close() }
    }

    private val now = 1_700_000_000_000L

    @Test fun lineCardsOnlyForUserSide() {
        val line = kb.presetLines(Rank.L6, Side.BLACK).first()
        val f = CardFactory(Rank.L6, kb.graph)
        val cards = f.fromLine(line, Side.BLACK, now = now)
        assertTrue(cards.isNotEmpty())
        assertEquals(line.moves.size / 2, cards.size)
        for (c in cards) {
            val pos = Fen.parse(c.fen, strict = false)
            assertEquals(Side.BLACK, pos.sideToMove)
            assertTrue(pos.isLegal(Move.parse(c.expectedMove)))
            assertEquals(pos.canonicalKey, c.positionKey)
            assertEquals("black", c.userSide)
            assertEquals(CardKind.OPENING, c.cardKind)
            assertTrue(c.encounterFreq in CardFactory.MIN_FREQ..1.0)
            assertTrue(c.memory.isNew)
        }
        // 遭遇率沿线单调不增（每经过一个对手着法乘以其概率）
        assertTrue(cards.zipWithNext().all { (a, b) -> b.encounterFreq <= a.encounterFreq + 1e-12 })
    }

    @Test fun mirroredCardsAreLegalAndShareKey() {
        val line = kb.presetLines(Rank.L6, Side.RED).first()
        val f = CardFactory(Rank.L6)
        val plain = f.fromLine(line, Side.RED, mirrored = false, now = now)
        val mirror = f.fromLine(line, Side.RED, mirrored = true, now = now)
        assertEquals(plain.size, mirror.size)
        for ((a, b) in plain.zip(mirror)) {
            assertTrue(b.mirrored)
            assertEquals(a.positionKey, b.positionKey)
            assertEquals(Move.parse(a.expectedMove).mirror().uci, b.expectedMove)
            assertTrue(Fen.parse(b.fen, strict = false).isLegal(Move.parse(b.expectedMove)))
        }
    }

    @Test fun trapProducesTrapAndCounterCards() {
        val trap = kb.traps().first { it.safeMove != null }
        val cards = CardFactory(Rank.L7).fromTrap(trap, now = now)
        assertEquals(2, cards.size)
        val (t, c) = cards
        assertEquals(CardKind.TRAP, t.cardKind)
        assertEquals(trap.refutation.uci, t.expectedMove)
        assertEquals(Fen.format(Fen.parse(trap.baitFen, strict = false)), t.fen)
        assertEquals(sideValue(trap.trapper), t.userSide)
        assertEquals(trap.cpDrop, t.cpDrop)
        assertEquals(CardKind.COUNTER_TRAP, c.cardKind)
        assertEquals(trap.safeMove!!.uci, c.expectedMove)
        assertEquals(sideValue(trap.trapper.opponent), c.userSide)
        assertNotEquals(t.step, c.step)
    }

    @Test fun puzzleEndgameMistakeCards() {
        val f = CardFactory(Rank.L5)
        val p = kb.puzzles(PuzzleKinds.MATE).first()
        val pc = f.fromPuzzle(p, now = now)
        assertEquals(CardKind.TACTIC, pc.cardKind)
        assertEquals(p.rating, pc.itemRating)
        assertEquals(p.solution.first().uci, pc.expectedMove)
        val e = kb.endgames().first()
        val ec = f.fromEndgame(e, now)
        assertEquals(CardKind.ENDGAME, ec.cardKind)
        val start = Position.startpos()
        val m = MistakeEntity(
            id = 9, fen = Position.START_FEN, positionKey = start.canonicalKey, played = "a3a4", best = "h2e2",
            cpLoss = 150, origin = "game", createdAt = now, lastAt = now,
        )
        val mc = f.fromMistake(m, now)!!
        assertEquals(CardKind.MISTAKE, mc.cardKind)
        assertEquals(9L, mc.sourceId)
        assertNull(f.fromMistake(m.copy(best = "a0a5"), now))  // 非法最佳着 → 不建卡
        assertNull(f.fromMistake(m.copy(best = null), now))
    }

    @Test fun illegalLineIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CardFactory(Rank.L5).fromMoves("bad", Position.START_FEN, listOf(Move.parse("h2e2"), Move.parse("h2e2")), Side.RED, false, now, CardSources.REPERTOIRE, 1)
        }
    }
}

class ReviewSchedulerTest {
    private val now = 1_700_000_000_000L
    private val day = 86_400_000L
    private val sched = ReviewScheduler()

    private fun card(id: Long, freq: Double = 0.5, reps: Int = 0, due: Long = 0, stability: Double = 0.0, kind: CardKind = CardKind.OPENING) = CardEntity(
        id = id, kind = kind.name, source = CardSources.LINE, sourceId = id, title = "t", fen = Position.START_FEN,
        positionKey = Position.startpos().canonicalKey, expectedMove = "h2e2", altMoves = "b2e2", userSide = "red",
        encounterFreq = freq, reps = reps, due = due, stability = stability, difficulty = 5.0,
        lastReview = if (reps > 0) due - (stability * day).toLong() else 0,
    )

    @Test fun queueInterleavesNewCards() {
        val due = (1L..8L).map { card(it, reps = 2, due = now - it * day, stability = 3.0) }
        val fresh = (100L..105L).map { card(it, freq = it / 1000.0) }
        val q = sched.queue(due, fresh, now, limit = 50, newLimit = 3)
        assertEquals(11, q.size)
        // 第 5 个位置（4 张复习后）是遭遇率最高的新卡
        assertTrue(q[4].card.memory.isNew)
        assertEquals(105L, q[4].card.id)
        assertEquals(3, q.count { it.card.memory.isNew })
        val reviewed = q.filter { !it.card.memory.isNew }
        assertTrue(reviewed.zipWithNext().all { (a, b) -> a.priority >= b.priority })
        // 未到期 / 暂停的卡不进入队列
        val notDue = card(50, reps = 1, due = now + day, stability = 2.0)
        val suspended = card(51, reps = 1, due = now - day, stability = 2.0).copy(suspended = true)
        assertTrue(sched.queue(listOf(notDue, suspended), emptyList(), now, 10, 0).isEmpty())
        assertEquals(2, sched.queue(due, fresh, now, limit = 2, newLimit = 3).size)
    }

    @Test fun mirrorFlipTransformsAcceptedSet() {
        val c = card(1)
        val item = sched.item(c, 1.0, flip = true)
        assertTrue(item.flipped)
        assertEquals(setOf(Move.parse("h2e2").mirror().uci, Move.parse("b2e2").mirror().uci), item.accepted)
        assertEquals(Move.parse("h2e2").mirror(), item.expectedMove)
        val pos = Fen.parse(item.fen, strict = false)
        assertTrue(item.accepted.all { pos.isLegal(Move.parse(it)) })
        val q = sched.queue(emptyList(), listOf(c), now, 10, 10, mirrorRandom = true, random = Random(1))
        assertEquals(1, q.size)
    }

    @Test fun reviewCorrectAndWrong() {
        val c = card(1)
        val item = sched.item(c, 1.0, false)
        val ok = sched.review(item, "h2e2", latencyMs = 2_000, now = now)
        assertTrue(ok.correct)
        assertTrue(ok.wasNew)
        assertTrue(ok.rating == Rating.GOOD || ok.rating == Rating.EASY)
        assertEquals(1, ok.card.reps)
        assertTrue(ok.card.due > now)
        assertEquals(2_000, ok.card.meanLatencyMs)
        assertEquals(ok.card.due, ok.log.dueAfter)

        val alt = sched.review(item, "b2e2", 3_000, now)
        assertTrue(alt.correct)

        val bad = sched.review(item, "a3a4", latencyMs = 5_000, now = now, cpLoss = 80)
        assertFalse(bad.correct)
        assertEquals(Rating.AGAIN, bad.rating)
        assertEquals(80, bad.log.cpLoss)

        val engineOk = sched.review(item, "c3c4", 4_000, now, engineAccepted = true)
        assertTrue(engineOk.correct)
        val timeout = sched.review(item, "h2e2", 9_000, now, timedOut = true)
        assertFalse(timeout.correct)

        val s1 = sched.accumulate(10, null, ok)
        val s2 = sched.accumulate(10, s1, bad)
        assertEquals(2, s2.reviews)
        assertEquals(1, s2.correct)
        assertEquals(2, s2.newCards)
        assertEquals(1, s2.mistakes)
        assertEquals(7_000, s2.studyMs)
    }

    @Test fun priorityFavoursFrequentAndForgotten() {
        val fresh = card(1, freq = 0.9, reps = 3, due = now, stability = 1.0)
        val rare = card(2, freq = 0.05, reps = 3, due = now, stability = 1.0)
        assertTrue(sched.priority(fresh, now) > sched.priority(rare, now))
        val forgotten = card(3, freq = 0.5, reps = 3, due = now - 30 * day, stability = 1.0).copy(lastReview = now - 31 * day)
        val recent = card(4, freq = 0.5, reps = 3, due = now, stability = 30.0).copy(lastReview = now - day)
        assertTrue(sched.priority(forgotten, now) > sched.priority(recent, now))
        assertNotNull(sched.fsrs)
    }
}
