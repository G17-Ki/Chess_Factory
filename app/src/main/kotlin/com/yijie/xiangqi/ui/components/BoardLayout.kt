package com.yijie.xiangqi.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.BoardGeometry
import com.yijie.xiangqi.ui.board.LocalBoardDisplay

/**
 * 棋盘 + 可选侧栏（如 [com.yijie.xiangqi.ui.board.WdlBar]）的布局：
 * 按可用宽度与最大高度推算棋盘尺寸，侧栏与棋盘等高；
 * 在单栏宽屏（如平板竖屏 `800×1280` 与折叠屏 `720×840`）自动施加高度封顶，防止棋盘吃光下方精讲与工具栏空间。
 */
@Composable
fun BoardWithSidebar(
    modifier: Modifier = Modifier,
    maxBoardHeight: Dp = Dp.Unspecified,
    sidebarWidth: Dp = 26.dp,
    sidebar: (@Composable (Modifier) -> Unit)? = null,
    board: @Composable (Modifier) -> Unit,
) {
    val adaptive = LocalAdaptiveLayout.current
    val aspect = BoardGeometry.aspectRatio(LocalBoardDisplay.current.showCoordinates)
    val wideCap = adaptive.singlePaneWideMaxBoardHeightDp()?.dp
    val effectiveMaxHeight = when {
        wideCap != null && maxBoardHeight != Dp.Unspecified -> min(maxBoardHeight, wideCap)
        wideCap != null -> wideCap
        else -> maxBoardHeight
    }
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        val gap = if (sidebar != null) 6.dp else 0.dp
        val side = if (sidebar != null) sidebarWidth else 0.dp
        var boardWidth = (maxWidth - side - gap).coerceAtLeast(120.dp)
        if (effectiveMaxHeight != Dp.Unspecified) {
            boardWidth = min(boardWidth, effectiveMaxHeight * aspect).coerceAtLeast(120.dp)
        }
        val boardHeight = boardWidth / aspect
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            board(Modifier.width(boardWidth).height(boardHeight))
            if (sidebar != null) {
                Spacer(Modifier.width(gap))
                sidebar(Modifier.width(side).height(boardHeight * 0.94f))
            }
        }
    }
}

/**
 * 「棋盘 + 下方说明」的滚动区：按视口高度给棋盘一个上限（视口 − [reserve]），
 * 让长屏手机上落子后的判定/讲解不被挤到折叠线以下；宽屏单栏自动叠加高度封顶。
 */
@Composable
fun BoardScrollColumn(
    modifier: Modifier = Modifier,
    reserve: Dp = 130.dp,
    minBoardHeight: Dp = 260.dp,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.(maxBoardHeight: Dp) -> Unit,
) {
    val adaptive = LocalAdaptiveLayout.current
    BoxWithConstraints(modifier) {
        val budget = if (constraints.hasBoundedHeight) {
            adaptive.singlePaneBoardBudgetDp(maxHeight.value, reserve.value, minBoardHeight.value).dp
        } else {
            adaptive.singlePaneWideMaxBoardHeightDp()?.dp ?: Dp.Unspecified
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) { content(budget) }
    }
}

/**
 * 统一棋盘工作台自适应脚手架（`SPEC-CYCLE5-ADAPTIVE §4.1`）：
 * - 单栏态（手机竖屏 / 平板竖屏 / 折叠屏竖向展开）：保持原有垂直排布（抬头 → 棋盘+主体 → 底栏），手机竖屏零像素回归；
 * - 双栏态（手机横屏 / 折叠屏横向展开 / 平板横屏）：左侧全高居中大棋盘（硬保右栏最小宽不挤废），右侧承载抬头 + 滚动主体 + 底栏。
 */
@Composable
fun AdaptiveBoardScaffold(
    modifier: Modifier = Modifier,
    hasSidebar: Boolean = false,
    sidebarWidth: Dp = 32.dp,
    header: @Composable () -> Unit,
    board: @Composable (maxBoardHeight: Dp) -> Unit,
    body: @Composable ColumnScope.() -> Unit,
    footer: (@Composable () -> Unit)? = null,
    singlePaneBoardReserve: Dp = 130.dp,
    singlePaneMinBoardHeight: Dp = 260.dp,
    singlePaneBoardHeightProvider: ((viewportHeight: Dp) -> Dp)? = null,
    scrollableSinglePane: Boolean = true,
    scrollableTwoPaneBody: Boolean = true,
    scrollState: ScrollState = rememberScrollState(),
    twoPaneBodyScrollState: ScrollState = scrollState,
) {
    val adaptive = LocalAdaptiveLayout.current
    val aspect = BoardGeometry.aspectRatio(LocalBoardDisplay.current.showCoordinates)

    if (adaptive.useTwoPaneBoard) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val leftW = adaptive.twoPaneLeftWidthDp(
                availableWidthDp = maxWidth.value,
                availableHeightDp = maxHeight.value,
                boardAspect = aspect,
                hasSidebar = hasSidebar,
                sidebarWidthDp = sidebarWidth.value,
            ).dp
            val maxBoardH = (maxHeight - 8.dp).coerceAtLeast(160.dp)
            Row(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .width(leftW)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    board(maxBoardH)
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    header()
                    if (scrollableTwoPaneBody) {
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(twoPaneBodyScrollState),
                            content = body,
                        )
                    } else {
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            content = body,
                        )
                    }
                    footer?.invoke()
                }
            }
        }
    } else {
        Column(modifier.fillMaxSize()) {
            header()
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wideCap = adaptive.singlePaneWideMaxBoardHeightDp()?.dp
                val rawBudget = if (singlePaneBoardHeightProvider != null) {
                    singlePaneBoardHeightProvider(maxHeight)
                } else if (constraints.hasBoundedHeight) {
                    adaptive.singlePaneBoardBudgetDp(maxHeight.value, singlePaneBoardReserve.value, singlePaneMinBoardHeight.value).dp
                } else {
                    Dp.Unspecified
                }
                val boardBudget = when {
                    wideCap != null && rawBudget != Dp.Unspecified -> min(rawBudget, wideCap)
                    wideCap != null -> wideCap
                    else -> rawBudget
                }
                if (scrollableSinglePane) {
                    Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
                        board(boardBudget)
                        body()
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        board(boardBudget)
                        body()
                    }
                }
            }
            footer?.invoke()
        }
    }
}
