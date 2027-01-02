package com.yijie.xiangqi.ui.adaptive

import android.content.pm.ActivityInfo
import com.yijie.xiangqi.ui.screens.study.CourseVideoOrientationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutSpecTest {

    // ── 1. 五态互斥矩阵与边界窗口分类 ─────────────────────────────────────────────

    @Test
    fun `canonical 5 form factors map to expected specs`() {
        // ① 手机竖屏 411×915 — 100% 零回归
        val phonePortrait = AdaptiveLayoutSpec.from(411, 915)
        assertEquals(WindowFormFactor.COMPACT_PORTRAIT, phonePortrait.formFactor)
        assertFalse(phonePortrait.useNavigationRail)
        assertEquals(RailDensity.NONE, phonePortrait.railDensity)
        assertEquals(0, phonePortrait.railWidthDp)
        assertEquals(411, phonePortrait.contentWidthDp)
        assertFalse(phonePortrait.isShortHeight)
        assertFalse(phonePortrait.useTwoPaneBoard)
        assertFalse(phonePortrait.useThreeZoneCourse)
        assertEquals(1, phonePortrait.hubColumns)
        assertEquals(1, phonePortrait.catalogColumns)
        assertEquals(1, phonePortrait.listColumns)
        assertNull(phonePortrait.maxContentWidthDp)
        assertFalse(phonePortrait.isSinglePaneWide)

        // ② 手机横屏 915×411 — 超紧凑 60dp 竖轨 + 左右双栏
        val phoneLandscape = AdaptiveLayoutSpec.from(915, 411)
        assertEquals(WindowFormFactor.COMPACT_LANDSCAPE, phoneLandscape.formFactor)
        assertTrue(phoneLandscape.useNavigationRail)
        assertEquals(RailDensity.ULTRA_COMPACT, phoneLandscape.railDensity)
        assertEquals(60, phoneLandscape.railWidthDp)
        assertEquals(855, phoneLandscape.contentWidthDp)
        assertTrue(phoneLandscape.isShortHeight)
        assertTrue(phoneLandscape.useTwoPaneBoard)
        assertFalse(phoneLandscape.useThreeZoneCourse)
        assertEquals(2, phoneLandscape.hubColumns)
        assertEquals(2, phoneLandscape.catalogColumns)
        assertEquals(2, phoneLandscape.listColumns)
        assertFalse(phoneLandscape.isSinglePaneWide)

        // ③ 平板横屏 1280×800 — 标准 76dp 竖轨 + 三区看课 + 3 列目录
        val tabletLandscape = AdaptiveLayoutSpec.from(1280, 800)
        assertEquals(WindowFormFactor.TABLET_LANDSCAPE, tabletLandscape.formFactor)
        assertTrue(tabletLandscape.useNavigationRail)
        assertEquals(RailDensity.STANDARD, tabletLandscape.railDensity)
        assertEquals(76, tabletLandscape.railWidthDp)
        assertEquals(1204, tabletLandscape.contentWidthDp)
        assertFalse(tabletLandscape.isShortHeight)
        assertTrue(tabletLandscape.useTwoPaneBoard)
        assertTrue(tabletLandscape.useThreeZoneCourse)
        assertEquals(2, tabletLandscape.hubColumns)
        assertEquals(3, tabletLandscape.catalogColumns)
        assertEquals(2, tabletLandscape.listColumns)
        assertEquals(1080, tabletLandscape.maxContentWidthDp)
        assertFalse(tabletLandscape.isSinglePaneWide)

        // ④ 平板竖屏 800×1280 — 标准 72dp 竖轨 + 单栏宽屏棋盘封顶 + 2 列目录
        val tabletPortrait = AdaptiveLayoutSpec.from(800, 1280)
        assertEquals(WindowFormFactor.TABLET_PORTRAIT, tabletPortrait.formFactor)
        assertTrue(tabletPortrait.useNavigationRail)
        assertEquals(RailDensity.STANDARD, tabletPortrait.railDensity)
        assertEquals(72, tabletPortrait.railWidthDp)
        assertEquals(728, tabletPortrait.contentWidthDp)
        assertFalse(tabletPortrait.isShortHeight)
        assertFalse(tabletPortrait.useTwoPaneBoard)
        assertFalse(tabletPortrait.useThreeZoneCourse)
        assertEquals(2, tabletPortrait.hubColumns)
        assertEquals(2, tabletPortrait.catalogColumns)
        assertEquals(2, tabletPortrait.listColumns)
        assertEquals(840, tabletPortrait.maxContentWidthDp)
        assertTrue(tabletPortrait.isSinglePaneWide)

        // ⑤ 折叠屏竖向展开 720×840 — 标准 72dp 竖轨 + 单栏宽屏棋盘封顶
        val foldPortrait = AdaptiveLayoutSpec.from(720, 840)
        assertEquals(WindowFormFactor.MEDIUM_SQUARE, foldPortrait.formFactor)
        assertTrue(foldPortrait.useNavigationRail)
        assertEquals(RailDensity.STANDARD, foldPortrait.railDensity)
        assertEquals(72, foldPortrait.railWidthDp)
        assertEquals(648, foldPortrait.contentWidthDp)
        assertFalse(foldPortrait.isShortHeight)
        assertFalse(foldPortrait.useTwoPaneBoard)
        assertFalse(foldPortrait.useThreeZoneCourse)
        assertEquals(2, foldPortrait.hubColumns)
        assertEquals(2, foldPortrait.catalogColumns)
        assertEquals(840, foldPortrait.maxContentWidthDp)
        assertTrue(foldPortrait.isSinglePaneWide)

        // ⑤b 折叠屏横向展开 840×720 — MEDIUM_SQUARE 但 w > h 且 contentW = 768 >= 620 -> 双栏
        val foldLandscape = AdaptiveLayoutSpec.from(840, 720)
        assertEquals(WindowFormFactor.MEDIUM_SQUARE, foldLandscape.formFactor)
        assertTrue(foldLandscape.useTwoPaneBoard)
        assertFalse(foldLandscape.useThreeZoneCourse)
        assertFalse(foldLandscape.isSinglePaneWide)
    }

    @Test
    fun `boundary window sizes follow exact priority order`() {
        // 360×800 经典小屏手机竖屏
        assertEquals(WindowFormFactor.COMPACT_PORTRAIT, AdaptiveLayoutSpec.from(360, 800).formFactor)
        // 800×360 经典小屏手机横屏
        val smallLand = AdaptiveLayoutSpec.from(800, 360)
        assertEquals(WindowFormFactor.COMPACT_LANDSCAPE, smallLand.formFactor)
        assertTrue(smallLand.useTwoPaneBoard) // contentW = 740 >= 520
        assertEquals(2, smallLand.hubColumns) // contentW = 740 >= 600

        // 极窄分屏横条 540×320：COMPACT_LANDSCAPE 但 contentW = 480 < 520，自动退回单栏不挤爆
        val tinyLand = AdaptiveLayoutSpec.from(540, 320)
        assertEquals(WindowFormFactor.COMPACT_LANDSCAPE, tinyLand.formFactor)
        assertTrue(tinyLand.useNavigationRail)
        assertEquals(RailDensity.ULTRA_COMPACT, tinyLand.railDensity)
        assertFalse(tinyLand.useTwoPaneBoard)
        assertEquals(1, tinyLand.hubColumns)
        assertEquals(1, tinyLand.catalogColumns)

        // 320×480 小屏竖屏（h < 500 但 w <= h，不进 COMPACT_LANDSCAPE）
        val tinyPortrait = AdaptiveLayoutSpec.from(320, 480)
        assertEquals(WindowFormFactor.COMPACT_PORTRAIT, tinyPortrait.formFactor)
        assertFalse(tinyPortrait.useNavigationRail)
        assertTrue(tinyPortrait.isShortHeight)

        // 599×900 仍为 COMPACT_PORTRAIT；600×900 跃迁至 TABLET_PORTRAIT（900 >= 600 * 1.2 = 720）
        assertEquals(WindowFormFactor.COMPACT_PORTRAIT, AdaptiveLayoutSpec.from(599, 900).formFactor)
        assertEquals(WindowFormFactor.TABLET_PORTRAIT, AdaptiveLayoutSpec.from(600, 900).formFactor)

        // 840×699 -> w >= 840 && 840 >= 699 * 1.2 (838.8) -> TABLET_LANDSCAPE
        val tabletBoundary = AdaptiveLayoutSpec.from(840, 699)
        assertEquals(WindowFormFactor.TABLET_LANDSCAPE, tabletBoundary.formFactor)
        assertEquals(2, tabletBoundary.catalogColumns) // contentW = 764 < 1000 -> 2 列

        // 840×701 -> 840 < 701 * 1.2 (841.2) -> MEDIUM_SQUARE（仍满足双栏）
        val squareBoundary = AdaptiveLayoutSpec.from(840, 701)
        assertEquals(WindowFormFactor.MEDIUM_SQUARE, squareBoundary.formFactor)
        assertTrue(squareBoundary.useTwoPaneBoard)

        // 1024×768 4:3 平板横屏 -> 1024 >= 768 * 1.2 (921.6) -> TABLET_LANDSCAPE
        val ipadLand = AdaptiveLayoutSpec.from(1024, 768)
        assertEquals(WindowFormFactor.TABLET_LANDSCAPE, ipadLand.formFactor)
        assertEquals(2, ipadLand.catalogColumns) // contentW = 948 < 1000 -> 2 列

        // 768×1024 4:3 平板竖屏 -> 1024 >= 768 * 1.2 (921.6) -> TABLET_PORTRAIT
        assertEquals(WindowFormFactor.TABLET_PORTRAIT, AdaptiveLayoutSpec.from(768, 1024).formFactor)

        // 极端退化 0×0 / 负数输入不崩
        val degenerate = AdaptiveLayoutSpec.from(0, -10)
        assertEquals(WindowFormFactor.COMPACT_PORTRAIT, degenerate.formFactor)
        assertEquals(1, degenerate.windowWidthDp)
        assertEquals(1, degenerate.windowHeightDp)
    }

    // ── 2. 双栏几何守门公式 ─────────────────────────────────────────────────────

    @Test
    fun `twoPaneLeftWidthDp guarantees min right pane width and board bounds`() {
        val boardAspect = 0.835f
        val cases = listOf(
            AdaptiveLayoutSpec.from(800, 360),   // 小屏手机横屏
            AdaptiveLayoutSpec.from(915, 411),   // 红魔手机横屏
            AdaptiveLayoutSpec.from(1280, 800),  // 11 寸平板横屏
            AdaptiveLayoutSpec.from(1024, 768),  // 4:3 平板横屏
            AdaptiveLayoutSpec.from(840, 720),   // 折叠屏横向展开
        )
        for (spec in cases) {
            assertTrue("Expected two-pane for ${spec.windowWidthDp}x${spec.windowHeightDp}", spec.useTwoPaneBoard)
            val availW = spec.contentWidthDp.toFloat()
            val availH = (spec.contentHeightDp - 44).toFloat() // 扣去顶栏高度
            for (hasSidebar in listOf(false, true)) {
                val leftW = spec.twoPaneLeftWidthDp(
                    availableWidthDp = availW,
                    availableHeightDp = availH,
                    boardAspect = boardAspect,
                    hasSidebar = hasSidebar,
                )
                val rightW = availW - leftW
                assertTrue(
                    "Right pane too narrow ($rightW < ${spec.minRightPaneWidthDp}) for ${spec.windowWidthDp}x${spec.windowHeightDp}",
                    rightW >= spec.minRightPaneWidthDp - 0.01f,
                )
                assertTrue(
                    "Left pane exceeds share ($leftW > ${availW * spec.leftPaneShare}) for ${spec.windowWidthDp}x${spec.windowHeightDp}",
                    leftW <= availW * spec.leftPaneShare + 0.01f,
                )
                assertTrue("Left pane must be >= 160dp", leftW >= 160f)
                val sideW = if (hasSidebar) 32f else 0f
                val maxByHeight = (availH - 12f).coerceAtLeast(160f) * boardAspect + sideW + 12f
                assertTrue(
                    "Left pane exceeds height-derived width ($leftW > $maxByHeight)",
                    leftW <= maxByHeight + 0.01f,
                )
            }
        }
    }

    // ── 3. 单栏宽屏棋盘高度封顶（平板竖屏 & 折叠屏防撑爆） ─────────────────────────

    @Test
    fun `singlePaneWideMaxBoardHeightDp caps foldable and tablet portrait without regressing phone portrait`() {
        // 手机竖屏返回 null，且单栏预算 100% 保留原有紧凑算法
        val phone = AdaptiveLayoutSpec.from(411, 915)
        assertNull(phone.singlePaneWideMaxBoardHeightDp())
        assertEquals(670f, phone.singlePaneBoardBudgetDp(800f, compactReserveDp = 130f, compactMinDp = 260f), 0.01f)
        assertEquals(
            416f,
            phone.singlePaneStudyBoardBudgetDp(800f, compactRatio = 0.52f, compactMinDp = 240f, compactMaxDp = 420f),
            0.01f,
        )

        // 折叠屏 720×840：封顶 ~470dp（棋盘宽 ~393dp，绝不撑成 738dp 挤废下方精讲与 ToolBar）
        val fold = AdaptiveLayoutSpec.from(720, 840)
        val foldCap = fold.singlePaneWideMaxBoardHeightDp()
        assertNotNull(foldCap)
        assertTrue("Foldable board cap $foldCap should be in [440, 480]", foldCap!! in 440f..480f)
        val foldStudy = fold.singlePaneStudyBoardBudgetDp(780f, compactRatio = 0.54f, compactMinDp = 240f, compactMaxDp = 420f)
        assertTrue("Foldable study board $foldStudy should stay <= cap $foldCap", foldStudy <= foldCap + 0.01f)
        assertTrue("Foldable study board $foldStudy should remain generous (>= 440dp)", foldStudy >= 440f)

        // 平板竖屏 800×1280：封顶 ~672dp（棋盘宽 ~561dp，下方仍留 ~600dp 精讲与操作区）
        val tabPortrait = AdaptiveLayoutSpec.from(800, 1280)
        val tabCap = tabPortrait.singlePaneWideMaxBoardHeightDp()
        assertNotNull(tabCap)
        assertTrue("Tablet portrait board cap $tabCap should be in [650, 675]", tabCap!! in 650f..675f)
        val tabStudy = tabPortrait.singlePaneStudyBoardBudgetDp(1200f, compactRatio = 0.54f, compactMinDp = 240f, compactMaxDp = 420f)
        assertTrue("Tablet portrait study board $tabStudy should stay <= cap $tabCap", tabStudy <= tabCap + 0.01f)
        assertTrue("Tablet portrait study board $tabStudy should be generous (>= 600dp)", tabStudy >= 600f)

        // 双栏形态（平板横屏 / 手机横屏 / 折叠屏横屏）均不需要单栏封顶
        assertNull(AdaptiveLayoutSpec.from(1280, 800).singlePaneWideMaxBoardHeightDp())
        assertNull(AdaptiveLayoutSpec.from(915, 411).singlePaneWideMaxBoardHeightDp())
        assertNull(AdaptiveLayoutSpec.from(840, 720).singlePaneWideMaxBoardHeightDp())
    }

    // ── 4. 抽屉与视频动态高度（彻底消除 360dp 写死裁切） ───────────────────────────

    @Test
    fun `sheet and video heights stay within viewport across extreme heights`() {
        val tinyLand = AdaptiveLayoutSpec.from(800, 360)
        assertTrue(tinyLand.sheetMaxHeightDp < tinyLand.windowHeightDp)
        assertTrue(tinyLand.sheetListMaxHeightDp < tinyLand.sheetMaxHeightDp)
        assertEquals(259, tinyLand.sheetMaxHeightDp)      // 360 * 0.72 = 259
        assertEquals(194, tinyLand.sheetListMaxHeightDp)  // 360 * 0.54 = 194

        val tablet = AdaptiveLayoutSpec.from(1280, 800)
        assertEquals(520, tablet.sheetMaxHeightDp)        // capped at 520
        assertEquals(420, tablet.sheetListMaxHeightDp)    // capped at 420
        assertEquals(288f, tablet.threeZoneVideoMaxHeightDp(), 0.01f) // 800 * 0.36 = 288

        val giantTablet = AdaptiveLayoutSpec.from(1600, 1000)
        assertEquals(290f, giantTablet.threeZoneVideoMaxHeightDp(), 0.01f) // capped at 290

        val phone = AdaptiveLayoutSpec.from(411, 915)
        assertTrue(phone.inlineVideoMaxHeightDp() in 165f..250f)

        // 5-P2-1：手机横屏矮屏态按实测 body 剩余高度扣除 36dp（控制栏+内边距），严防裁切控制栏与「全屏」按钮
        val phoneLand = AdaptiveLayoutSpec.from(915, 411)
        assertEquals(105f, phoneLand.compactVideoSurfaceMaxHeightDp(141f), 0.01f)
        assertEquals(160f, phoneLand.compactVideoSurfaceMaxHeightDp(196f), 0.01f)
        assertEquals(72f, phoneLand.compactVideoSurfaceMaxHeightDp(90f), 0.01f)
    }

    // ── 5. 全屏视频方向策略（不锁死平板横屏 & 退出绝不锁死竖屏） ────────────────────

    @Test
    fun `CourseVideoOrientationPolicy requests landscape only when not already landscape and always restores unspecified`() {
        // 竖屏进入全屏 -> 临时横屏
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            CourseVideoOrientationPolicy.orientationOnEnterFullscreen(411, 915),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            CourseVideoOrientationPolicy.orientationOnEnterFullscreen(800, 1280),
        )
        // 正方形进入全屏 -> 临时横屏
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            CourseVideoOrientationPolicy.orientationOnEnterFullscreen(720, 720),
        )
        // 已在横屏（平板横屏 / 手机横屏 / 折叠屏横屏）进入全屏 -> null（不覆盖系统方向）
        assertNull(CourseVideoOrientationPolicy.orientationOnEnterFullscreen(1280, 800))
        assertNull(CourseVideoOrientationPolicy.orientationOnEnterFullscreen(915, 411))
        assertNull(CourseVideoOrientationPolicy.orientationOnEnterFullscreen(840, 720))

        // 退出全屏一律恢复 UNSPECIFIED（绝不锁死回 PORTRAIT）
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            CourseVideoOrientationPolicy.orientationOnExitFullscreen(),
        )
    }
}
