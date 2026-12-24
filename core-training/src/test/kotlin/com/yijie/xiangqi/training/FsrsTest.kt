package com.yijie.xiangqi.training

import com.yijie.xiangqi.training.fsrs.Attempt
import com.yijie.xiangqi.training.fsrs.AutoGrader
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.fsrs.Fsrs
import com.yijie.xiangqi.training.fsrs.MemoryState
import com.yijie.xiangqi.training.fsrs.Priority
import com.yijie.xiangqi.training.fsrs.Rating
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.training.mastery.MasteryInputs
import com.yijie.xiangqi.training.mastery.RankModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FsrsTest {
    private val fsrs = Fsrs()
    private val day = 86_400_000L

    @Test
    fun retrievabilityCurve() {
        for (s in listOf(0.5, 3.0, 20.0, 180.0)) {
            assertEquals(0.9, fsrs.retrievability(s, s), 1e-9)
            assertEquals(1.0, fsrs.retrievability(0.0, s), 1e-9)
            // 单调递减
            var prev = 1.0
            for (t in 1..400) {
                val r = fsrs.retrievability(t.toDouble(), s)
                assertTrue(r < prev)
                prev = r
            }
        }
        // 目标保持率 0.9 时间隔 = 稳定性
        assertEquals(12.0, fsrs.intervalDays(12.0), 1e-6)
        assertTrue(fsrs.intervalDays(12.0, 0.8) > fsrs.intervalDays(12.0, 0.95))
    }

    @Test
    fun ratingsOrderIntervals() {
        val t0 = 1_700_000_000_000L
        val first = fsrs.review(MemoryState(), Rating.GOOD, t0)
        val t1 = first.due
        val again = fsrs.review(first, Rating.AGAIN, t1)
        val hard = fsrs.review(first, Rating.HARD, t1)
        val good = fsrs.review(first, Rating.GOOD, t1)
        val easy = fsrs.review(first, Rating.EASY, t1)
        assertTrue(again.due - t1 < hard.due - t1)
        assertTrue(hard.due < good.due)
        assertTrue(good.due < easy.due)
        assertTrue(again.stability <= first.stability)
        assertEquals(1, again.lapses)
        assertTrue(easy.difficulty < hard.difficulty)
    }

    @Test
    fun successiveGoodReviewsGrowStability() {
        var st = MemoryState()
        var now = 1_700_000_000_000L
        val stabilities = ArrayList<Double>()
        repeat(8) {
            st = fsrs.review(st, Rating.GOOD, now)
            stabilities += st.stability
            now = st.due
        }
        for (i in 1 until stabilities.size) assertTrue("S 应递增: $stabilities", stabilities[i] > stabilities[i - 1])
        assertTrue("8 次 Good 后间隔应超过一个月: ${stabilities.last()}", stabilities.last() > 30)
        // 到期时可提取性不低于目标值 0.9（间隔受 365 天上限约束时会更高）
        assertTrue(fsrs.retrievability(st, st.due) >= 0.9 - 1e-6)
        val st3 = generateSequence(MemoryState() to 1_700_000_000_000L) { (s, t) -> fsrs.review(s, Rating.GOOD, t).let { it to it.due } }
            .drop(3).first().first
        assertTrue(st3.stability < 365)
        assertEquals(0.9, fsrs.retrievability(st3, st3.due), 0.01)
        assertTrue(fsrs.retrievability(st3, st3.due + 30 * day) < 0.9)
        assertTrue(fsrs.retrievability(st, st.due + 30 * day) < fsrs.retrievability(st, st.due))
    }

    @Test
    fun autoGraderMapping() {
        val k = CardKind.OPENING
        assertEquals(Rating.AGAIN, AutoGrader.grade(k, Attempt(false, 1000)))
        assertEquals(Rating.AGAIN, AutoGrader.grade(k, Attempt(true, 1000, timedOut = true)))
        assertEquals(Rating.EASY, AutoGrader.grade(k, Attempt(true, 2000)))
        assertEquals(Rating.GOOD, AutoGrader.grade(k, Attempt(true, 6000)))
        assertEquals(Rating.HARD, AutoGrader.grade(k, Attempt(true, 13_000)))
        assertEquals(Rating.HARD, AutoGrader.grade(k, Attempt(true, 2000, retries = 1)))
        assertEquals(Rating.HARD, AutoGrader.grade(k, Attempt(true, 2000, usedHint = true)))
    }

    @Test
    fun priorityFactors() {
        val base = Priority.compute(0.7, 0.3, 100, 0.05, 6000, 6000)
        assertTrue(Priority.compute(0.5, 0.3, 100, 0.05, 6000, 6000) > base) // 更易遗忘
        assertTrue(Priority.compute(0.7, 0.6, 100, 0.05, 6000, 6000) > base) // 更常遇到
        assertTrue(Priority.compute(0.7, 0.3, 400, 0.05, 6000, 6000) > base) // 代价更大
        assertTrue(Priority.compute(0.7, 0.3, 100, 0.30, 6000, 6000) > base)
        assertTrue(Priority.compute(0.7, 0.3, 100, 0.05, 12000, 6000) > base) // 犹豫
        assertEquals(0.0, Priority.compute(1.0, 0.3, 100, 0.05, 6000, 6000), 1e-12)
    }

    @Test
    fun rankModelThresholds() {
        val weak = RankModel.radar(MasteryInputs())
        assertEquals(Rank.L5, RankModel.radarRank(weak))
        val strong = RankModel.radar(
            MasteryInputs(
                openingCoverage = 0.7, trapRetention = 0.8, trapTimedAccuracy = 0.75,
                tacticPerformance = 2000.0, tacticAttempts = 30, endgamePassed = 30, endgameTotal = 40,
                recentAccuracies = List(10) { 84.0 },
            ),
        )
        assertEquals(Rank.L8, RankModel.radarRank(strong))
        assertTrue(RankModel.eligibleForExam(strong, Rank.L8).not()) // 业9 开局需 80
        assertTrue(RankModel.eligibleForExam(strong, Rank.L7))
        assertTrue(RankModel.gaps(strong, Rank.L8).containsKey(Dimension.OPENING))
        assertTrue(RankModel.examPassed(Rank.L7, listOf(1.0, 0.5, 1.0, 0.0, 0.5)))
        assertFalse(RankModel.examPassed(Rank.L9, listOf(1.0, 0.5, 1.0, 0.0, 0.5)))
        assertFalse(RankModel.examPassed(Rank.L7, listOf(1.0, 1.0)))
    }
}
