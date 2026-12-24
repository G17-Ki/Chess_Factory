package com.yijie.xiangqi.ui.screens.mastery

import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.DailyStatEntity
import com.yijie.xiangqi.data.user.ExamEntity
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.training.mastery.Radar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class MasteryLogicTest {

    @Test fun sealLabelUsesChineseNumerals() {
        assertEquals("业五", MasteryLogic.sealLabel(Rank.L5))
        assertEquals("业九", MasteryLogic.sealLabel(Rank.L9))
    }

    @Test fun dimStatusAndProgress() {
        val radar = Radar(Dimension.entries.associateWith { 40.0 })
        val st = MasteryLogic.dimStatus(radar, Rank.L6)
        assertEquals(5, st.size)
        // L6: opening 35, traps 30, middle 35, endgame 25, review 60
        assertTrue(st.first { it.dim == Dimension.OPENING }.met)
        val review = st.first { it.dim == Dimension.REVIEW }
        assertFalse(review.met)
        assertEquals(20.0, review.gap, 1e-9)
        val p = MasteryLogic.progressTo(radar, Rank.L6)
        assertEquals((4 + 40.0 / 60) / 5, p, 1e-9)
        assertEquals(1.0, MasteryLogic.progressTo(radar, null), 0.0)
        assertTrue(MasteryLogic.dimStatus(radar, Rank.L5).isEmpty())
    }

    @Test fun stepStates() {
        assertEquals(MasteryLogic.StepState.CERTIFIED, MasteryLogic.stepState(Rank.L5, Rank.L6, Rank.L5))
        assertEquals(MasteryLogic.StepState.CURRENT_TARGET, MasteryLogic.stepState(Rank.L7, Rank.L6, Rank.L8))
        assertEquals(MasteryLogic.StepState.RADAR_REACHED, MasteryLogic.stepState(Rank.L8, Rank.L6, Rank.L8))
        assertEquals(MasteryLogic.StepState.LOCKED, MasteryLogic.stepState(Rank.L9, Rank.L6, Rank.L8))
    }

    @Test fun heatmapShapeAndLevels() {
        val today = LocalDate.of(2026, 12, 24).toEpochDay() // Thursday
        val stats = listOf(
            DailyStatEntity(day = today, reviews = 30),
            DailyStatEntity(day = today - 1, reviews = 5),
            DailyStatEntity(day = today - 2, reviews = 2, games = 2),
        )
        val grid = MasteryLogic.heatmap(stats, today, goal = 30, weeks = 20)
        assertEquals(20, grid.size)
        assertTrue(grid.all { it.size == 7 })
        // 每列从周一开始
        grid.forEach { col -> assertEquals(DayOfWeek.MONDAY, LocalDate.ofEpochDay(col.first().day).dayOfWeek) }
        val cells = grid.flatten()
        val t = cells.first { it.day == today }
        assertEquals(4, t.level)
        assertFalse(t.future)
        assertEquals(1, cells.first { it.day == today - 1 }.level) // 5/30 < 0.25
        assertEquals(12, cells.first { it.day == today - 2 }.activity) // 2 + 2*5
        assertTrue(cells.first { it.day == today + 1 }.future)
        assertEquals(today, grid.last().first { !it.future && it.day == today }.day)
        assertEquals(0, MasteryLogic.heatLevel(0, 30))
        assertEquals(3, MasteryLogic.heatLevel(20, 30))
        val labels = MasteryLogic.monthLabels(grid)
        assertEquals(20, labels.size)
        assertTrue(labels.first() != null)
    }

    @Test fun examProgressHopelessAndSecured() {
        val e1 = ExamEntity(targetRank = "L6", startedAt = 0, results = "0,0,0")
        val p1 = MasteryLogic.examProgress(e1)
        assertEquals(5, p1.need)
        assertEquals(2, p1.remaining)
        assertTrue(p1.hopeless)
        assertFalse(p1.secured)
        val e2 = ExamEntity(targetRank = "L6", startedAt = 0, results = "1,1,1")
        val p2 = MasteryLogic.examProgress(e2)
        assertTrue(p2.secured)
        assertFalse(p2.hopeless)
        assertEquals(Side.RED, MasteryLogic.examSide(0))
        assertEquals(Side.BLACK, MasteryLogic.examSide(1))
        assertEquals("2.5", MasteryLogic.formatPoints(2.5))
        assertEquals("3", MasteryLogic.formatPoints(3.0))
        assertEquals("和", MasteryLogic.resultGlyph(0.5))
    }

    private fun mistake(id: Long, origin: String, loss: Int, last: Long, count: Int = 1) = MistakeEntity(
        id = id, fen = "", positionKey = 0, played = "a0a1", best = null, cpLoss = loss, origin = origin,
        count = count, createdAt = 0, lastAt = last,
    )

    @Test fun mistakeFilteringAndSorting() {
        val items = listOf(
            mistake(1, "game", 350, 10) to listOf("捉双"),
            mistake(2, "review", 150, 30, count = 3) to listOf("闷宫"),
            mistake(3, "game", 50, 20) to listOf("捉双", "抽将"),
        )
        fun ids(f: MasteryLogic.MistakeFilter) = MasteryLogic.filterMistakes(items, f, { it.first }, { it.second }).map { it.first.id }
        assertEquals(listOf(2L, 3L, 1L), ids(MasteryLogic.MistakeFilter()))
        assertEquals(listOf(3L, 1L), ids(MasteryLogic.MistakeFilter(origin = MasteryLogic.OriginFilter.GAME)))
        assertEquals(listOf(1L), ids(MasteryLogic.MistakeFilter(severity = MasteryLogic.Severity.BLUNDER)))
        assertEquals(listOf(3L), ids(MasteryLogic.MistakeFilter(severity = MasteryLogic.Severity.MINOR)))
        assertEquals(listOf(1L, 3L), ids(MasteryLogic.MistakeFilter(motif = "捉双", sort = MasteryLogic.SortBy.LOSS)))
        assertEquals(listOf(2L, 3L, 1L), ids(MasteryLogic.MistakeFilter(sort = MasteryLogic.SortBy.COUNT)))
        assertEquals("捉双", MasteryLogic.topMotifs(items.map { it.second }).first())
        assertEquals("-3.5", MasteryLogic.formatLoss(350))
        assertEquals("失杀", MasteryLogic.formatLoss(30_000))
    }

    @Test fun settingsHelpers() {
        assertEquals("", MasteryLogic.maskKey("  "))
        assertEquals("••••", MasteryLogic.maskKey("abcd"))
        assertEquals("sk-••••••wxyz", MasteryLogic.maskKey("sk-1234567890wxyz"))
        assertTrue(MasteryLogic.isSha256("a".repeat(64)))
        assertFalse(MasteryLogic.isSha256("g".repeat(64)))
        assertFalse(MasteryLogic.isSha256("a".repeat(63)))
        assertTrue(MasteryLogic.isHttpUrl("https://example.com/x.nnue"))
        assertFalse(MasteryLogic.isHttpUrl("ftp://example.com/x"))
        assertFalse(MasteryLogic.isHttpUrl("https://exa mple.com/x"))
        assertEquals("nnue-pikafish-2026-12345", MasteryLogic.packId("nnue", "Pikafish 2026", 1_012_345))
        assertEquals("games-42", MasteryLogic.packId("games", "全国赛", 42))
        assertEquals("1.0 MB", MasteryLogic.formatBytes(1 shl 20))
        assertEquals("12 B", MasteryLogic.formatBytes(12))
        assertEquals("0.5 秒", MasteryLogic.formatSeconds(500))
        assertEquals("3 秒", MasteryLogic.formatSeconds(3000))
        assertEquals(3, MasteryLogic.nearestIndexInt(MasteryLogic.HASH_STEPS, 120))
        assertEquals(0, MasteryLogic.nearestIndex(MasteryLogic.MOVETIME_STEPS, 100))
        assertEquals("—", MasteryLogic.shortSha(null))
        assertNull(MasteryLogic.MistakeFilter().motif)
    }
}
