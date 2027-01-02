package com.yijie.xiangqi.ui.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Cycle 5 五态窗口形态（基于实测窗口可用宽高 `dp`，按序互斥，严禁依赖 `Configuration.orientation`）。
 */
enum class WindowFormFactor {
    /** 手机横屏 / 极矮分屏：`h < 500 && w > h` */
    COMPACT_LANDSCAPE,
    /** 手机竖屏 / 窄分屏：其余 `w < 600`（100% 保持原竖屏零回归） */
    COMPACT_PORTRAIT,
    /** 平板横屏：`w >= 840 && w >= h * 1.2f` */
    TABLET_LANDSCAPE,
    /** 平板竖屏：`h >= 900 && h >= w * 1.2f` */
    TABLET_PORTRAIT,
    /** 折叠屏展开态 / 近似方分屏：其余 `w >= 600 && h >= 500` */
    MEDIUM_SQUARE,
}

/** 导航形态密度。 */
enum class RailDensity {
    /** 底部 5-Tab `NavigationBar`（仅 `COMPACT_PORTRAIT`） */
    NONE,
    /** 左侧超紧凑 60dp 竖轨（`h < 500dp`，总高 288dp，360dp 屏零溢出） */
    ULTRA_COMPACT,
    /** 左侧标准 72–76dp 竖轨（`h >= 500dp`） */
    STANDARD,
}

/**
 * 统一窗口自适应规格模型（纯 Kotlin，零 Android/Compose 依赖，供 JVM 单测全覆盖）。
 */
@Immutable
data class AdaptiveLayoutSpec(
    val windowWidthDp: Int,
    val windowHeightDp: Int,
    val formFactor: WindowFormFactor,
    val useNavigationRail: Boolean,
    val railDensity: RailDensity,
    val railWidthDp: Int,
    val contentWidthDp: Int,
    val contentHeightDp: Int,
    val isShortHeight: Boolean,
    val useTwoPaneBoard: Boolean,
    val useThreeZoneCourse: Boolean,
    val listColumns: Int,
    val hubColumns: Int,
    val catalogColumns: Int,
    val maxContentWidthDp: Int?,
    val leftPaneShare: Float,
    val minRightPaneWidthDp: Int,
    val sheetMaxWidthDp: Int = 600,
    val shareSheetMaxWidthDp: Int = 640,
) {
    /** 抽屉内容区最大高度（dp），彻底替代写死 `360.dp` 与 `screenHeightDp * 0.86f`。 */
    val sheetMaxHeightDp: Int
        get() = (windowHeightDp * 0.72f).toInt().coerceIn(180, 520)

    /** 抽屉内部可滚动列表的最大高度（dp），在 360dp 手机横屏保留足够标题与留白零裁切。 */
    val sheetListMaxHeightDp: Int
        get() = (windowHeightDp * 0.54f).toInt().coerceIn(150, 420)

    /** 是否属于单栏宽屏（如平板竖屏 `800×1280` 或折叠屏竖向展开 `720×840`），需对棋盘高度封顶。 */
    val isSinglePaneWide: Boolean
        get() = !useTwoPaneBoard && windowWidthDp >= 600

    /**
     * 双栏几何守门公式（`SPEC-CYCLE5-ADAPTIVE §2`）：
     * 左栏棋盘总宽取 `min(contentW * leftShare, (contentH - 12) * aspect + sidebarW + 12, contentW - minRightPaneWidth)`，
     * 硬保右栏永不被挤废且棋盘完整显示。
     */
    fun twoPaneLeftWidthDp(
        availableWidthDp: Float,
        availableHeightDp: Float,
        boardAspect: Float,
        hasSidebar: Boolean,
        sidebarWidthDp: Float = 32f,
    ): Float {
        val sideW = if (hasSidebar) sidebarWidthDp else 0f
        val safeH = (availableHeightDp - 12f).coerceAtLeast(160f)
        val maxByHeight = safeH * boardAspect + sideW + 12f
        val maxByShare = availableWidthDp * leftPaneShare
        val maxByRightMin = (availableWidthDp - minRightPaneWidthDp).coerceAtLeast(160f)
        return min(min(maxByHeight, maxByShare), maxByRightMin).coerceAtLeast(160f)
    }

    /**
     * 单栏宽屏棋盘高度封顶（防止 `720×840dp` 折叠屏撑成 738dp 巨无霸挤废下方精讲与 ToolBar）。
     * - `MEDIUM_SQUARE` (`720×840dp`) → `~538dp` 高（宽 `~449dp`，居中呈现 `~450×540dp`）；
     * - `TABLET_PORTRAIT` (`800×1280dp`) → `~670dp` 高（宽 `~559dp`，居中呈现 `~560×670dp`）；
     * - 其他形态返回 `null`（手机竖屏 100% 沿用现网逻辑）。
     */
    fun singlePaneWideMaxBoardHeightDp(): Float? {
        if (!isSinglePaneWide) return null
        return when (formFactor) {
            WindowFormFactor.TABLET_PORTRAIT -> (windowHeightDp * 0.525f).coerceIn(500f, 675f)
            WindowFormFactor.MEDIUM_SQUARE -> (windowHeightDp * 0.56f).coerceIn(360f, 480f)
            else -> (windowHeightDp * 0.56f).coerceIn(360f, 480f)
        }
    }

    /**
     * 单栏宽屏下结合可用视口高度反推棋盘高度上限；在 `COMPACT_PORTRAIT` 返回原有紧凑公式（零回归）。
     */
    fun singlePaneBoardBudgetDp(
        viewportHeightDp: Float,
        compactReserveDp: Float = 130f,
        compactMinDp: Float = 260f,
    ): Float {
        val wideCap = singlePaneWideMaxBoardHeightDp() ?: return (viewportHeightDp - compactReserveDp).coerceAtLeast(compactMinDp)
        val viewportReserve = if (formFactor == WindowFormFactor.TABLET_PORTRAIT) 220f else 170f
        val byViewport = (viewportHeightDp - viewportReserve).coerceAtLeast(320f)
        return min(wideCap, byViewport)
    }

    /**
     * 课程/默写等带精讲区页面的单栏棋盘高度预算：
     * - 手机竖屏 100% 保留原有 `viewport * compactRatio` + `[compactMinDp, compactMaxDp]` 零回归；
     * - 平板竖屏 (`800×1280`) 与折叠屏单栏 (`720×840`) 放宽上限至宽屏封顶，呈大气居中大棋盘同时预留充裕精讲区。
     */
    fun singlePaneStudyBoardBudgetDp(
        viewportHeightDp: Float,
        compactRatio: Float,
        compactMinDp: Float,
        compactMaxDp: Float,
    ): Float {
        val wideCap = singlePaneWideMaxBoardHeightDp()
            ?: return (viewportHeightDp * compactRatio).coerceIn(compactMinDp, compactMaxDp)
        val byViewport = (viewportHeightDp * 0.62f).coerceAtLeast(compactMinDp)
        return min(wideCap, byViewport)
    }

    /** 平板三区旗舰看课的视频区最大高度（dp）：`(contentH * 0.36f).coerceIn(180f, 290f)`。 */
    fun threeZoneVideoMaxHeightDp(): Float = (contentHeightDp * 0.36f).coerceIn(180f, 290f)

    /** 竖屏/单栏内嵌视频最大高度（dp），替代 `LocalConfiguration.current.screenHeightDp * 0.24f`。 */
    fun inlineVideoMaxHeightDp(): Float = when {
        useThreeZoneCourse -> threeZoneVideoMaxHeightDp()
        isShortHeight -> (contentHeightDp * 0.40f).coerceIn(128f, 168f)
        else -> (contentHeightDp * 0.24f).coerceIn(165f, 250f)
    }

    /**
     * 手机横屏/非三区双栏视频模式（`5-P2-1`）：根据右栏 `body` 实测可用高度扣除 `VideoControls` 与垂直内边距（36dp），
     * 确保视频画面零底边裁切且播放/暂停/进度条/时间戳/「全屏」按钮 100% 完整露出可点击。
     */
    fun compactVideoSurfaceMaxHeightDp(availableBodyHeightDp: Float): Float =
        (availableBodyHeightDp - 36f).coerceAtLeast(72f)

    companion object {
        val DefaultPhonePortrait: AdaptiveLayoutSpec = from(411, 915)

        /**
         * 严格按 `SPEC-CYCLE5-ADAPTIVE §2` 五态互斥顺序计算窗口规格。
         */
        fun from(widthDp: Int, heightDp: Int): AdaptiveLayoutSpec {
            val w = widthDp.coerceAtLeast(1)
            val h = heightDp.coerceAtLeast(1)
            val isShort = h < 500
            return when {
                // ① 手机横屏 / 极矮分屏
                h < 500 && w > h -> {
                    val railW = 60
                    val contentW = (w - railW).coerceAtLeast(1)
                    val twoPane = contentW >= 520
                    AdaptiveLayoutSpec(
                        windowWidthDp = w,
                        windowHeightDp = h,
                        formFactor = WindowFormFactor.COMPACT_LANDSCAPE,
                        useNavigationRail = true,
                        railDensity = RailDensity.ULTRA_COMPACT,
                        railWidthDp = railW,
                        contentWidthDp = contentW,
                        contentHeightDp = h,
                        isShortHeight = isShort,
                        useTwoPaneBoard = twoPane,
                        useThreeZoneCourse = false,
                        listColumns = if (contentW >= 560) 2 else 1,
                        hubColumns = if (contentW >= 600) 2 else 1,
                        catalogColumns = if (contentW >= 560) 2 else 1,
                        maxContentWidthDp = null,
                        leftPaneShare = 0.49f,
                        minRightPaneWidthDp = 280,
                    )
                }
                // ② 手机竖屏 / 窄分屏（100% 零回归）
                w < 600 -> {
                    AdaptiveLayoutSpec(
                        windowWidthDp = w,
                        windowHeightDp = h,
                        formFactor = WindowFormFactor.COMPACT_PORTRAIT,
                        useNavigationRail = false,
                        railDensity = RailDensity.NONE,
                        railWidthDp = 0,
                        contentWidthDp = w,
                        contentHeightDp = h,
                        isShortHeight = isShort,
                        useTwoPaneBoard = false,
                        useThreeZoneCourse = false,
                        listColumns = 1,
                        hubColumns = 1,
                        catalogColumns = 1,
                        maxContentWidthDp = null,
                        leftPaneShare = 1f,
                        minRightPaneWidthDp = 0,
                    )
                }
                // ③ 平板横屏
                w >= 840 && w >= h * 1.2f -> {
                    val railW = 76
                    val contentW = (w - railW).coerceAtLeast(1)
                    AdaptiveLayoutSpec(
                        windowWidthDp = w,
                        windowHeightDp = h,
                        formFactor = WindowFormFactor.TABLET_LANDSCAPE,
                        useNavigationRail = true,
                        railDensity = RailDensity.STANDARD,
                        railWidthDp = railW,
                        contentWidthDp = contentW,
                        contentHeightDp = h,
                        isShortHeight = isShort,
                        useTwoPaneBoard = true,
                        useThreeZoneCourse = true,
                        listColumns = 2,
                        hubColumns = 2,
                        catalogColumns = if (contentW >= 1000) 3 else 2,
                        maxContentWidthDp = 1080,
                        leftPaneShare = 0.56f,
                        minRightPaneWidthDp = 380,
                    )
                }
                // ④ 平板竖屏
                h >= 900 && h >= w * 1.2f -> {
                    val railW = 72
                    val contentW = (w - railW).coerceAtLeast(1)
                    AdaptiveLayoutSpec(
                        windowWidthDp = w,
                        windowHeightDp = h,
                        formFactor = WindowFormFactor.TABLET_PORTRAIT,
                        useNavigationRail = true,
                        railDensity = RailDensity.STANDARD,
                        railWidthDp = railW,
                        contentWidthDp = contentW,
                        contentHeightDp = h,
                        isShortHeight = isShort,
                        useTwoPaneBoard = false,
                        useThreeZoneCourse = false,
                        listColumns = 2,
                        hubColumns = 2,
                        catalogColumns = 2,
                        maxContentWidthDp = 840,
                        leftPaneShare = 1f,
                        minRightPaneWidthDp = 0,
                    )
                }
                // ⑤ 折叠屏展开态 / 近似方分屏（w >= 600 && h >= 500）
                else -> {
                    val railW = 72
                    val contentW = (w - railW).coerceAtLeast(1)
                    val twoPane = w > h && contentW >= 620
                    AdaptiveLayoutSpec(
                        windowWidthDp = w,
                        windowHeightDp = h,
                        formFactor = WindowFormFactor.MEDIUM_SQUARE,
                        useNavigationRail = true,
                        railDensity = RailDensity.STANDARD,
                        railWidthDp = railW,
                        contentWidthDp = contentW,
                        contentHeightDp = h,
                        isShortHeight = isShort,
                        useTwoPaneBoard = twoPane,
                        useThreeZoneCourse = false,
                        listColumns = 2,
                        hubColumns = if (contentW >= 600) 2 else 1,
                        catalogColumns = 2,
                        maxContentWidthDp = 840,
                        leftPaneShare = 0.52f,
                        minRightPaneWidthDp = 320,
                    )
                }
            }
        }
    }
}

/** 全局实时自适应布局规格（在 [com.yijie.xiangqi.ui.YiJieAppShell] 根部通过实测窗口宽高提供）。 */
val LocalAdaptiveLayout = compositionLocalOf { AdaptiveLayoutSpec.DefaultPhonePortrait }

/**
 * 宽屏居中限宽容器：在窄屏维持 100% 全宽；在宽屏将内容水平居中并限宽（默认 [maxWidth] = 840.dp），
 * 消除平板横屏单行无限拉长的阅读疲劳。
 */
@Composable
fun AdaptiveCenteredBox(
    modifier: Modifier = Modifier,
    maxWidth: Dp? = LocalAdaptiveLayout.current.maxContentWidthDp?.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val innerMod = if (maxWidth != null) Modifier.widthIn(max = maxWidth).fillMaxWidth() else Modifier.fillMaxWidth()
        Box(innerMod, content = content)
    }
}
