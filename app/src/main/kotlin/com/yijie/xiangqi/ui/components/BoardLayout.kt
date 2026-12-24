package com.yijie.xiangqi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.yijie.xiangqi.ui.board.BoardGeometry
import com.yijie.xiangqi.ui.board.LocalBoardDisplay

/**
 * 棋盘 + 可选侧栏（如 [com.yijie.xiangqi.ui.board.WdlBar]）的布局：
 * 按可用宽度与最大高度推算棋盘尺寸，侧栏与棋盘等高。
 */
@Composable
fun BoardWithSidebar(
    modifier: Modifier = Modifier,
    maxBoardHeight: Dp = Dp.Unspecified,
    sidebarWidth: Dp = 26.dp,
    sidebar: (@Composable (Modifier) -> Unit)? = null,
    board: @Composable (Modifier) -> Unit,
) {
    val aspect = BoardGeometry.aspectRatio(LocalBoardDisplay.current.showCoordinates)
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        val gap = if (sidebar != null) 6.dp else 0.dp
        val side = if (sidebar != null) sidebarWidth else 0.dp
        var boardWidth = maxWidth - side - gap
        if (maxBoardHeight != Dp.Unspecified) boardWidth = min(boardWidth, maxBoardHeight * aspect)
        val boardHeight = boardWidth / aspect
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            board(Modifier.width(boardWidth).height(boardHeight))
            if (sidebar != null) {
                androidx.compose.foundation.layout.Spacer(Modifier.width(gap))
                sidebar(Modifier.width(side).height(boardHeight * 0.94f))
            }
        }
    }
}
