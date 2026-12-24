package com.yijie.xiangqi.ui.board

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import com.yijie.xiangqi.core.Move
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 棋盘显示偏好（由设置驱动，经 [LocalBoardDisplay] 下发）。 */
@Immutable
data class BoardDisplayOptions(
    val glyphStyle: PieceGlyphStyle = PieceGlyphStyle.TRADITIONAL,
    val showCoordinates: Boolean = true,
    val animateMoves: Boolean = true,
)

val LocalBoardDisplay = staticCompositionLocalOf { BoardDisplayOptions() }

/**
 * 棋盘交互与动画状态持有者：选中格、拖拽中的棋子、非法落点回弹动画、走子动画的上一盘面快照。
 * 业务状态（局面、着法）由调用方以无状态参数传给 [XiangqiBoard]。
 */
@Stable
class BoardState internal constructor(private val scope: CoroutineScope) {
    /** 当前选中的格子（无选中为 null）。 */
    var selected: Int? by mutableStateOf(null)
        internal set

    internal var dragFrom by mutableIntStateOf(-1)
    internal var dragPosition by mutableStateOf(Offset.Zero)

    internal var snapSquare by mutableIntStateOf(-1)
    internal val snapOffset = Animatable(Offset.Zero, Offset.VectorConverter)

    /** 走子动画用：上一次绘制的盘面快照（非 State，仅在组合中按局面键更新）。 */
    internal var lastBoard: IntArray? = null

    /** 拖拽落子后跳过对应的位移动画（棋子已在终点）。 */
    internal var suppressMove: Move? = null

    val isDragging: Boolean get() = dragFrom >= 0

    fun clearSelection() {
        selected = null
    }

    internal fun select(square: Int?) {
        selected = square
    }

    internal fun startDrag(square: Int, at: Offset) {
        snapSquare = -1
        dragFrom = square
        dragPosition = at
    }

    internal fun endDrag() {
        dragFrom = -1
    }

    /** 拖到非法位置：棋子从松手处回弹到原位。 */
    internal fun snapBack(square: Int, from: Offset, to: Offset) {
        dragFrom = -1
        snapSquare = square
        scope.launch {
            snapOffset.snapTo(from)
            snapOffset.animateTo(to, spring(dampingRatio = 0.72f, stiffness = 900f))
            if (snapSquare == square) snapSquare = -1
        }
    }
}

@Composable
fun rememberBoardState(): BoardState {
    val scope = rememberCoroutineScope()
    return remember { BoardState(scope) }
}
