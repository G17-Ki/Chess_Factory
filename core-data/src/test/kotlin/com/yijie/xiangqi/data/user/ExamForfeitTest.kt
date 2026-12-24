package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.data.testutil.FakeCardDao
import com.yijie.xiangqi.data.testutil.FakeExamDao
import com.yijie.xiangqi.data.testutil.FakeReviewLogDao
import com.yijie.xiangqi.data.testutil.FakeUserGameDao
import com.yijie.xiangqi.training.Rank
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class ExamForfeitTest {
    private val exams = FakeExamDao()
    private val clock = DayClock(ZoneOffset.UTC) { 1_000_000L }
    private val mastery = MasteryRepository(FakeCardDao(), FakeReviewLogDao(), FakeUserGameDao(), exams, { error("no kb") }, clock)

    @Test fun forfeitFillsRemainingWithLossesAndFinishes() = runTest {
        val id = exams.insert(ExamEntity(targetRank = Rank.L6.name, startedAt = 1L))
        mastery.recordExamGame(id, 10L, 1.0)
        mastery.recordExamGame(id, 11L, 0.5)
        assertNotNull(mastery.activeExam())

        val e = mastery.forfeitExam(id)!!
        assertEquals(listOf(1.0, 0.5, 0.0, 0.0, 0.0), e.resultList)
        assertEquals(1_000_000L, e.finishedAt)
        assertEquals(false, e.passed)
        assertNull(mastery.activeExam())
        assertTrue(mastery.passedRanks().isEmpty())
        // 已结束的考试再次放弃不变
        assertEquals(e, mastery.forfeitExam(id))
    }

    @Test fun forfeitAfterEnoughPointsStillPasses() = runTest {
        val id = exams.insert(ExamEntity(targetRank = Rank.L6.name, startedAt = 1L))
        repeat(3) { mastery.recordExamGame(id, 20L + it, 1.0) }
        val e = mastery.forfeitExam(id)!!
        assertEquals(true, e.passed)
        assertEquals(listOf(Rank.L6), mastery.passedRanks())
        assertFalse(e.resultList.size != 5)
    }

    @Test fun unknownExamIsNull() = runTest {
        assertNull(mastery.forfeitExam(999L))
    }
}
