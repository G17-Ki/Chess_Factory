package com.yijie.xiangqi.ui.screens.openings

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.settings.DailyTrapTier
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.data.user.DailyStatEntity
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.ui.board.computeFocusWindow
import com.yijie.xiangqi.ui.screens.study.StudyGame
import com.yijie.xiangqi.ui.screens.traps.TrapFixtures
import com.yijie.xiangqi.ui.screens.traps.TrapRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyDuelLogicTest {

    private fun makePool(count: Int = 18): List<Trap> {
        val base = TrapFixtures.trap(safe = true)
        return (1..count).map { idx ->
            val lowFreq = if (idx <= 6) 0.12 else 0.01
            val highFreq = if (idx > 12) 0.14 else 0.01
            base.copy(
                id = idx.toLong(),
                name = "测试飞刀 #$idx",
                cpDrop = 500 + idx * 20,
                frequencies = listOf(lowFreq, lowFreq, highFreq, highFreq, highFreq),
            )
        }
    }

    @Test
    fun dailyTrapSelectorPartitionsThreeTiersAndAlternatesRoles() {
        val pool = makePool(18)
        val day = 20_500L

        val pLow = DailyTrapSelector.pick(pool, day, DailyTrapTier.L3_4)!!
        val pMid = DailyTrapSelector.pick(pool, day, DailyTrapTier.L5_6)!!
        val pHigh = DailyTrapSelector.pick(pool, day, DailyTrapTier.L7_PLUS)!!

        // 同一天不同段位档确定性分池，互不重复
        assertEquals(3, setOf(pLow.trap.id, pMid.trap.id, pHigh.trap.id).size)
        // 同日同档再次选择完全确定
        assertEquals(pMid.trap.id, DailyTrapSelector.pick(pool, day, DailyTrapTier.L5_6)!!.trap.id)

        // 按日期奇偶在 ACTIVE（设伏痛击）与 COUNTER（排雷反飞刀）间交替
        val nextDayMid = DailyTrapSelector.pick(pool, day + 1, DailyTrapTier.L5_6)!!
        assertNotEquals(pMid.role, nextDayMid.role)
        assertTrue(setOf(pMid.role, nextDayMid.role) == setOf(TrapRole.ACTIVE, TrapRole.COUNTER))
    }

    @Test
    fun dailyTrapSelectorRespects30DayNoRepeatAndKeepsSolvedTodayStable() {
        val pool = makePool(18)
        val day = 20_500L
        val firstPick = DailyTrapSelector.pick(pool, day, DailyTrapTier.L5_6)!!

        // 昨日已练过该刀 -> 今日应避开（30 天去重）
        val recent = setOf("${day - 1}:${firstPick.trap.id}")
        val secondPick = DailyTrapSelector.pick(pool, day, DailyTrapTier.L5_6, recentEntries = recent)!!
        assertNotEquals("近 30 天已练飞刀不应重复抽出", firstPick.trap.id, secondPick.trap.id)

        // 31 天前的历史记录已过期 -> 允许重新进入池中
        val expired = setOf("${day - 31}:${firstPick.trap.id}")
        val afterExpiry = DailyTrapSelector.pick(pool, day, DailyTrapTier.L5_6, recentEntries = expired)!!
        assertEquals(firstPick.trap.id, afterExpiry.trap.id)

        // 今日已破后保持稳态，便于直接晒破刀图
        val stable = DailyTrapSelector.pick(
            pool, day, DailyTrapTier.L5_6,
            recentEntries = recent,
            solvedTodayId = firstPick.trap.id,
        )!!
        assertEquals(firstPick.trap.id, stable.trap.id)
    }

    @Test
    fun revengeMistakePickerPrioritizesRecentCombatAndRepeatWeight() {
        val now = 1_700_000_000_000L
        val dayMs = 86_400_000L
        val start = Position.START_FEN
        val key = Position.startpos().canonicalKey

        val resolved = MistakeEntity(
            id = 1, fen = start, positionKey = key, played = "a3a4", best = "h2e2",
            cpLoss = 900, winDrop = 0.5, origin = MistakeOrigins.GAME, resolved = true, createdAt = now, lastAt = now,
        )
        val minor = MistakeEntity(
            id = 2, fen = start, positionKey = key, played = "a3a4", best = "h2e2",
            cpLoss = 180, winDrop = 0.1, origin = MistakeOrigins.GAME, createdAt = now, lastAt = now,
        )
        val illegalBest = MistakeEntity(
            id = 3, fen = start, positionKey = key, played = "a3a4", best = "a0a9",
            cpLoss = 900, winDrop = 0.6, origin = MistakeOrigins.GAME, createdAt = now, lastAt = now,
        )
        val reviewHuge = MistakeEntity(
            id = 4, fen = start, positionKey = key, played = "a3a4", best = "h2e2",
            cpLoss = 900, winDrop = 0.5, origin = MistakeOrigins.REVIEW, createdAt = now, lastAt = now,
        )
        val oldCombat = MistakeEntity(
            id = 5, fen = start, positionKey = key, played = "a3a4", best = "h2e2",
            cpLoss = 800, winDrop = 0.4, origin = MistakeOrigins.GAME, createdAt = now - 20 * dayMs, lastAt = now - 20 * dayMs,
        )
        val recentSingle = MistakeEntity(
            id = 6, fen = start, positionKey = key, played = "a3a4", best = "h2e2",
            cpLoss = 450, winDrop = 0.2, origin = MistakeOrigins.GAME, count = 1, createdAt = now - 2 * dayMs, lastAt = now - 2 * dayMs,
        )
        val recentRepeatOcr = MistakeEntity(
            id = 7, fen = start, positionKey = key, played = "", best = "h2e2",
            cpLoss = 420, winDrop = 0.2, origin = MistakeOrigins.OCR, count = 2, createdAt = now - dayMs, lastAt = now - dayMs,
        )

        val ordered = RevengeMistakePicker.pickOrdered(
            listOf(resolved, minor, illegalBest, reviewHuge, oldCombat, recentSingle, recentRepeatOcr),
            nowMs = now,
        )
        // resolved / cpLoss < 250 / illegalBest 全部被过滤
        assertEquals(listOf(7L, 6L, 5L, 4L), ordered.map { it.id })
        assertEquals(7L, RevengeMistakePicker.pickTop(listOf(recentSingle, recentRepeatOcr), now)?.id)
    }

    @Test
    fun streakProtectionAndMarkDailyTrapSolved() {
        val day = 20_500L
        assertFalse(DailyDuelLogic.isStreakAtRisk(2, null))
        assertTrue(DailyDuelLogic.isStreakAtRisk(3, null))
        assertTrue(DailyDuelLogic.isStreakAtRisk(5, DailyStatEntity(day, reviews = 0, games = 0, puzzles = 0)))
        assertFalse(DailyDuelLogic.isStreakAtRisk(5, DailyStatEntity(day, reviews = 1)))

        val s0 = Settings(
            dailyTrapSolvedDay = day - 1,
            dailyTrapStreak = 4,
            recentDailyTraps = setOf("${day - 40}:999", "${day - 5}:101"),
        )
        val s1 = DailyDuelLogic.markDailyTrapSolved(s0, trapId = 202L, epochDay = day)
        assertEquals(day, s1.dailyTrapSolvedDay)
        assertEquals(202L, s1.dailyTrapSolvedId)
        assertEquals(5, s1.dailyTrapStreak)
        assertTrue("$day:202" in s1.recentDailyTraps)
        assertTrue("${day - 5}:101" in s1.recentDailyTraps)
        assertFalse("超过 30 天的旧记录应自动清理", "${day - 40}:999" in s1.recentDailyTraps)

        // 同日再刷不重复累加连胜
        val s2 = DailyDuelLogic.markDailyTrapSolved(s1, trapId = 202L, epochDay = day)
        assertEquals(5, s2.dailyTrapStreak)

        // 断档后重置为 1
        val broken = DailyDuelLogic.markDailyTrapSolved(s1, trapId = 303L, epochDay = day + 3)
        assertEquals(1, broken.dailyTrapStreak)
    }

    @Test
    fun computeFocusWindowClampsToFiveOrSixSquareWindow() {
        // 右上角（红方视角 file=8, rank=9 -> col=8, row=0）应平滑贴边成 5x5 窗口
        val corner = computeFocusWindow(listOf(Square.of(8, 9), Square.of(7, 8)), Side.RED)
        assertEquals(5, corner.cols)
        assertEquals(5, corner.rows)
        assertEquals(4, corner.colStart)
        assertEquals(8, corner.colEnd)
        assertEquals(0, corner.rowStart)
        assertEquals(4, corner.rowEnd)

        // 跨越 5 格的长车走法应扩到 6x6 窗口，仍保持大棋子可读性
        val wide = computeFocusWindow(listOf(Square.of(1, 2), Square.of(6, 2)), Side.RED)
        assertEquals(6, wide.cols)
        assertEquals(6, wide.rows)
        assertTrue(1 in wide.colStart..wide.colEnd && 6 in wide.colStart..wide.colEnd)

        // 翻转黑方视角同样稳定落在合法坐标内
        val blackView = computeFocusWindow(listOf(Square.of(4, 0), Square.of(4, 2)), Side.BLACK)
        assertNotNull(blackView)
        assertTrue(blackView.colStart in 0..8 && blackView.colEnd in 0..8)
        assertTrue(blackView.rowStart in 0..9 && blackView.rowEnd in 0..9)
    }

    @Test
    fun computeFocusWindowHandlesLongSpanMovesAndNeverClipsBothEnds() {
        // 3A-P2-1 (A): 跨度 7 格的长步（rank 2 -> rank 8）放宽至 7x7 全包起止双方
        val from7 = Square.of(2, 2)
        val to7 = Square.of(2, 8)
        val w7 = computeFocusWindow(listOf(to7, from7), Side.RED, anchorSquare = to7)
        assertEquals(7, w7.rows)
        val to7Row = 9 - Square.rank(to7)
        val from7Row = 9 - Square.rank(from7)
        assertTrue("7格长步落点必须在窗内", to7Row in w7.rowStart..w7.rowEnd)
        assertTrue("7格长步起点必须在窗内", from7Row in w7.rowStart..w7.rowEnd)

        // 3A-P2-1 (B): 跨度 8 格超长炮/车贯穿（rank 2 -> rank 9，如炮3进7），必须锚定核心落点 to，严禁两端双双裁出
        val from8 = Square.of(7, 2) // row=7
        val to8 = Square.of(7, 9)   // row=0
        val w8 = computeFocusWindow(listOf(to8, from8), Side.RED, anchorSquare = to8)
        assertEquals(6, w8.rows)
        val to8Col = Square.file(to8)
        val to8Row = 9 - Square.rank(to8)
        assertTrue("超长步目标列必须在窗内", to8Col in w8.colStart..w8.colEnd)
        assertTrue("超长步核心落点必须在窗内（严禁中心空窗裁出两端）", to8Row in w8.rowStart..w8.rowEnd)

        // 3A-P2-1 (C): 另一侧次要格子很远时，优先全包主招起止两格（如炮9进4：i7 -> i3，跨度 5 格）
        val baitTo = Square.of(8, 3)   // row=6, col=8
        val baitFrom = Square.of(8, 7) // row=2, col=8
        val farRef1 = Square.of(0, 0)  // 远端左下角
        val farRef2 = Square.of(0, 9)  // 远端左上角
        val wTrap = computeFocusWindow(listOf(baitTo, baitFrom, farRef1, farRef2), Side.RED, anchorSquare = baitTo)
        assertTrue("主招落点必须在窗内", 8 in wTrap.colStart..wTrap.colEnd && 6 in wTrap.rowStart..wTrap.rowEnd)
        assertTrue("主招起点必须在窗内", 8 in wTrap.colStart..wTrap.colEnd && 2 in wTrap.rowStart..wTrap.rowEnd)
    }

    @Test
    fun pasteSourceLabelUsesChineseName() {
        assertEquals("粘贴导入", StudyGame.sourceLabel("paste"))
        assertEquals("剪贴板导入", StudyGame.sourceLabel("clipboard"))
        assertEquals("主题包", StudyGame.sourceLabel("pack:hu-ronghua"))
    }

    @Test
    fun revengeLossLabelHidesSentinelCpInProMode() {
        assertEquals("中绝杀", DailyDuelLogic.revengeLossLabel(9999, proMode = true))
        assertEquals("中绝杀", DailyDuelLogic.revengeLossLabel(1200, proMode = true))
        assertEquals("亏 480 cp", DailyDuelLogic.revengeLossLabel(480, proMode = true))

        val stdMate = DailyDuelLogic.revengeLossLabel(9999, proMode = false)
        assertTrue("标准模式绝杀文案不应为空", stdMate.isNotBlank())
        assertFalse("标准模式绝不能露出哨兵分值 9999: $stdMate", "9999" in stdMate)
    }
}
