package com.yijie.xiangqi.ui.board

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.core.content.res.ResourcesCompat
import com.yijie.xiangqi.R
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.ui.board.BoardPainter.drawArrow
import com.yijie.xiangqi.ui.board.BoardPainter.drawBadge
import com.yijie.xiangqi.ui.board.BoardPainter.drawBlindMarker
import com.yijie.xiangqi.ui.board.BoardPainter.drawCaptureRing
import com.yijie.xiangqi.ui.board.BoardPainter.drawHint
import com.yijie.xiangqi.ui.board.BoardPainter.drawLastMove
import com.yijie.xiangqi.ui.board.BoardPainter.drawLegalDot
import com.yijie.xiangqi.ui.board.BoardPainter.drawPiece
import com.yijie.xiangqi.ui.board.BoardPainter.drawSelectionGlow
import com.yijie.xiangqi.ui.board.BoardPainter.drawStatic
import com.yijie.xiangqi.ui.board.BoardPainter.drawWarningRing
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/**
 * 弈阶 Canvas 棋盘（无 WebView，硬件加速绘制）。
 *
 * 无状态 API：局面、方位、上一手、箭头、徽章等全部由参数传入；只有选中/拖拽/动画等瞬态保存在 [state]。
 * 只接受 [Position.legalMoves] 中的着法，合法着法通过 [onMove] 回调，调用方负责推进局面。
 *
 * @param position 当前局面（视为不可变快照；局面键变化时触发走子动画）
 * @param orientation 底部一方（RED = 红方在下）；坐标与棋盘随之翻转
 * @param lastMove 上一手（绘制起止角框）
 * @param arrows Multi-PV / 威胁箭头
 * @param badges 招法质量徽章（目标格右上角）
 * @param hints 提示高亮的格子
 * @param selectableSide 允许操作的一方；仅当其为走子方时可选子，null 表示不可选
 * @param interactive 是否响应点击/拖拽走子（为 false 时仍可响应 [onSwipe]）
 * @param inputLocked 输入锁（如引擎思考中），锁定时忽略走子操作
 * @param blind 盲棋模式：隐藏全部棋子
 * @param onSwipe 在棋盘空白处或不可操作时横向滑动：+1 下一步，-1 上一步
 * @param onIllegalMove 选中棋子后点了非法落点（可用于播放错误提示音）
 */
@Composable
fun XiangqiBoard(
    position: Position,
    modifier: Modifier = Modifier,
    orientation: Side = Side.RED,
    lastMove: Move? = null,
    arrows: List<BoardArrow> = emptyList(),
    badges: List<BoardBadge> = emptyList(),
    hints: Set<Int> = emptySet(),
    warningSquares: Set<Int> = emptySet(),
    selectableSide: Side? = position.sideToMove,
    interactive: Boolean = true,
    inputLocked: Boolean = false,
    blind: Boolean = false,
    showCoordinates: Boolean = LocalBoardDisplay.current.showCoordinates,
    glyphStyle: PieceGlyphStyle = LocalBoardDisplay.current.glyphStyle,
    animateMoves: Boolean = LocalBoardDisplay.current.animateMoves,
    state: BoardState = rememberBoardState(),
    onSwipe: ((Int) -> Unit)? = null,
    onIllegalMove: (() -> Unit)? = null,
    onEditTap: ((Int) -> Unit)? = null,
    onEditDrag: ((from: Int, to: Int?) -> Unit)? = null,
    onMove: (Move) -> Unit = {},
) {
    val palette = LocalBoardPalette.current
    val context = LocalContext.current
    val typeface: Typeface? = remember { runCatching { ResourcesCompat.getFont(context, R.font.yijie_kai) }.getOrNull() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val geometry = remember(size, orientation, showCoordinates) {
        if (size.width == 0) null else BoardGeometry(size.width.toFloat(), size.height.toFloat(), orientation, showCoordinates)
    }

    // ---------------------------------------------------------------- 走子动画（前进/后退一步自动识别）
    val boardKey = position.key
    val (snapshot, diff) = remember(boardKey) {
        val now = position.board.copyOf()
        val prev = state.lastBoard
        state.lastBoard = now
        var d = if (prev != null && animateMoves) BoardDiff.between(prev, now) else null
        val suppressed = state.suppressMove
        state.suppressMove = null
        if (d != null && suppressed != null && d.from == suppressed.from && d.to == suppressed.to) d = null
        now to d
    }
    val progress = remember(boardKey) { Animatable(if (diff != null) 0f else 1f) }
    LaunchedEffect(boardKey) {
        state.select(null)
        if (diff != null && geometry != null) {
            val dist = hypot(
                (geometry.column(diff.from) - geometry.column(diff.to)).toFloat(),
                (geometry.row(diff.from) - geometry.row(diff.to)).toFloat(),
            )
            val duration = (130 + dist * 10).toInt().coerceAtMost(210)
            progress.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
        } else {
            progress.snapTo(1f)
        }
    }

    // ---------------------------------------------------------------- 合法着法（选中时计算）
    val selected = state.selected
    val legalTargets: List<Move> = remember(boardKey, selected) {
        if (selected == null || position[selected] == 0) emptyList() else position.legalMovesFrom(selected)
    }

    // ---------------------------------------------------------------- 材质（后台生成并缓存）
    val texKey = geometry?.let { BoardTextureCache.Key(it.boardWidth.toInt().coerceAtLeast(1), it.boardHeight.toInt().coerceAtLeast(1), palette) }
    val texture by produceState(texKey?.let { BoardTextureCache.peek(it) }, texKey) {
        if (texKey != null && value == null) value = withContext(Dispatchers.Default) { BoardTextureCache.getOrCreate(texKey) }
    }

    // ---------------------------------------------------------------- 棋子精灵
    val diameter = geometry?.let { (it.pieceDiameter).toInt() } ?: 0
    val sprites: Map<Int, androidx.compose.ui.graphics.ImageBitmap> = remember(diameter, palette, glyphStyle, typeface) {
        if (diameter <= 4) emptyMap() else buildMap {
            for (p in listOf(1, 2, 3, 4, 5, 6, 7, -1, -2, -3, -4, -5, -6, -7)) put(p, PieceSprites.get(PieceSprites.Key(p, diameter, palette, glyphStyle, typeface)))
        }
    }

    val pulse = if (hints.isNotEmpty() || selected != null) {
        val t = rememberInfiniteTransition(label = "pulse")
        val v by t.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "pulse")
        v
    } else 0f

    val badgePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.White.toArgb()
            textAlign = Paint.Align.CENTER
            this.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    // ---------------------------------------------------------------- 手势
    val latestPosition by rememberUpdatedState(position)
    val latestGeometry by rememberUpdatedState(geometry)
    val canInteract by rememberUpdatedState(interactive && !inputLocked)
    val latestSelectable by rememberUpdatedState(selectableSide)
    val latestOnMove by rememberUpdatedState(onMove)
    val latestOnSwipe by rememberUpdatedState(onSwipe)
    val latestOnIllegal by rememberUpdatedState(onIllegalMove)
    val latestOnEditTap by rememberUpdatedState(onEditTap)
    val latestOnEditDrag by rememberUpdatedState(onEditDrag)
    val latestLegal by rememberUpdatedState(legalTargets)

    fun canSelect(sq: Int): Boolean {
        val pos = latestPosition
        val p = pos[sq]
        val side = latestSelectable ?: return false
        return p != 0 && Piece.belongsTo(p, side) && pos.sideToMove == side
    }

    fun tryMove(from: Int, to: Int): Move? {
        val m = Move(from, to)
        val legal = if (state.selected == from) latestLegal else latestPosition.legalMovesFrom(from)
        return if (legal.contains(m)) m else null
    }

    val gestureModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val g = latestGeometry ?: return@awaitEachGesture
            val downSq = g.hitTest(down.position)
            val editTap = latestOnEditTap
            val editDrag = latestOnEditDrag
            if (editTap != null) {
                val hasPiece = downSq != null && latestPosition[downSq] != 0 && editDrag != null
                var dragging = false
                var last = down.position
                val slop = viewConfiguration.touchSlop
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        last = change.position
                        break
                    }
                    last = change.position
                    val delta = last - down.position
                    if (!dragging && hasPiece && delta.getDistance() > slop) {
                        dragging = true
                        state.startDrag(downSq!!, last)
                    }
                    if (dragging) {
                        state.dragPosition = last
                        change.consume()
                    }
                }
                if (dragging) {
                    val from = downSq!!
                    val target = g.hitTest(last, tolerance = 0.62f)
                    state.endDrag()
                    if (target != from) editDrag?.invoke(from, target)
                } else if (downSq != null) {
                    editTap(downSq)
                }
                return@awaitEachGesture
            }
            val interactiveNow = canInteract
            val ownPiece = interactiveNow && downSq != null && canSelect(downSq)
            var dragging = false
            var swiped = false
            var last = down.position
            val slop = viewConfiguration.touchSlop
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    last = change.position
                    break
                }
                last = change.position
                val delta = last - down.position
                if (!dragging && ownPiece && delta.getDistance() > slop) {
                    dragging = true
                    state.select(downSq)
                    state.startDrag(downSq!!, last)
                }
                if (dragging) {
                    state.dragPosition = last
                    change.consume()
                } else if (!ownPiece && !swiped && latestOnSwipe != null) {
                    val dir = g.swipeDirection(delta.x, delta.y)
                    if (dir != 0) {
                        swiped = true
                        latestOnSwipe?.invoke(dir)
                        change.consume()
                    }
                }
            }
            if (dragging) {
                val from = downSq!!
                val target = g.hitTest(last, tolerance = 0.62f)
                val move = if (target != null && target != from && canInteract) tryMove(from, target) else null
                if (move != null) {
                    state.endDrag()
                    state.select(null)
                    state.suppressMove = move
                    latestOnMove(move)
                } else {
                    state.snapBack(from, last, g.center(from))
                    if (target != null && target != from) latestOnIllegal?.invoke()
                }
            } else if (!swiped) {
                // 点击
                if (!canInteract) return@awaitEachGesture
                val sel = state.selected
                when {
                    downSq == null -> state.select(null)
                    sel != null && sel != downSq && !canSelect(downSq) -> {
                        val move = tryMove(sel, downSq)
                        state.select(null)
                        if (move != null) latestOnMove(move) else latestOnIllegal?.invoke()
                    }
                    canSelect(downSq) -> state.select(if (sel == downSq) null else downSq)
                    else -> state.select(null)
                }
            }
        }
    }

    androidx.compose.foundation.layout.Spacer(
        modifier = modifier
            .aspectRatio(BoardGeometry.aspectRatio(showCoordinates))
            .onSizeChanged { size = it }
            .semantics { contentDescription = "象棋棋盘" }
            .then(gestureModifier)
            .drawWithCache {
                val g = geometry
                val layer = g?.let { BoardPainter.buildStatic(it, palette, typeface) }
                val tex = texture
                onDrawBehind { if (layer != null) drawStatic(layer, palette, tex) }
            }
            .drawBehind {
                val g = geometry ?: return@drawBehind
                val c = g.cell
                val t = progress.value
                val animating = diff != null && t < 1f

                lastMove?.let { drawLastMove(g, it, palette.lastMove) }
                for (sq in warningSquares) drawWarningRing(g.center(sq), c)
                for (sq in hints) drawHint(g.center(sq), c, palette.hint, pulse)
                if (selected != null && !blind) drawSelectionGlow(g.center(selected), c, palette.selection, pulse)

                // 棋子
                if (!blind && sprites.isNotEmpty()) {
                    for (sq in 0 until 90) {
                        val p = snapshot[sq]
                        if (p == 0) continue
                        if (sq == state.dragFrom || sq == state.snapSquare) continue
                        if (animating && sq == diff!!.to) continue
                        val sprite = sprites[p] ?: continue
                        if (animating && sq == diff!!.from && diff.revived != 0) {
                            drawPiece(sprite, g.center(sq), diameter, palette, alpha = t)
                            continue
                        }
                        val lift = if (sq == selected) 0.35f else 0f
                        drawPiece(sprite, g.center(sq), diameter, palette, lift = lift)
                    }
                    if (animating) {
                        val d = diff!!
                        if (d.captured != 0) sprites[d.captured]?.let { drawPiece(it, g.center(d.to), diameter, palette, alpha = 1f - t) }
                    }
                } else if (blind && selected != null) {
                    drawBlindMarker(g.center(selected), c, palette.selection)
                }

                // 合法落点与吃子红环
                if (selected != null) {
                    for (m in legalTargets) {
                        val center = g.center(m.to)
                        if (snapshot[m.to] != 0 && !blind) drawCaptureRing(center, c, palette.captureRing)
                        else drawLegalDot(center, c, palette.legalDot)
                    }
                }

                for (a in arrows) drawArrow(g, a)
                for (b in badges) drawBadge(g.center(b.square), c, b.badge, badgePaint)

                // 走子动画：弧线 + 抬起缩放 + 落影
                if (animating && !blind) {
                    val d = diff!!
                    sprites[d.piece]?.let {
                        val (pos, lift) = BoardPainter.arc(g.center(d.from), g.center(d.to), t)
                        drawPiece(it, pos, diameter, palette, lift = lift)
                    }
                }
                // 回弹
                if (state.snapSquare >= 0 && !blind) {
                    val p = snapshot[state.snapSquare]
                    sprites[p]?.let { drawPiece(it, state.snapOffset.value, diameter, palette, lift = 0.35f) }
                }
                // 拖拽中的棋子在最上层
                if (state.dragFrom >= 0 && !blind) {
                    val p = snapshot[state.dragFrom]
                    sprites[p]?.let { drawPiece(it, state.dragPosition, diameter, palette, lift = 1f) }
                    g.hitTest(state.dragPosition, 0.62f)?.let { target ->
                        if (latestOnEditTap != null || legalTargets.any { it.to == target }) drawHint(g.center(target), c, palette.selection, 1f)
                    }
                }
            },
    )
}

/** 便捷：由 Offset 判断两点距离。 */
internal fun Offset.distanceTo(o: Offset): Float = hypot(x - o.x, y - o.y)
