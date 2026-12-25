package com.yijie.xiangqi.ui.board

import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.yijie.xiangqi.R
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import com.yijie.xiangqi.ui.board.BoardPainter.drawPiece
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 局部聚焦子棋盘在屏幕坐标系（col 0..8, row 0..9）下的裁剪窗口（纯计算，可单测）。 */
data class FocusWindow(
    val colStart: Int,
    val colEnd: Int,
    val rowStart: Int,
    val rowEnd: Int,
) {
    val cols: Int get() = colEnd - colStart + 1
    val rows: Int get() = rowEnd - rowStart + 1
}

/**
 * 计算包含 [focusSquares] 的紧凑正方形局部窗口（默认 5×5，必要时扩至 6×6，长步最多放宽到 7×7）：
 * - 优先完整包住全部涉事格；若全集跨度 > 7 格，先尝试完整包住主招起止两格（前 2 项）；
 * - 若单步本身跨度仍超过 7 格（如长炮/长车贯穿全场），使用 [maxSpan]×[maxSpan] 窗口并**锚定核心攻击落点 [anchorSquare]**
 *   （留出 1 格后方护子视野与来向箭身通道），严禁中点空窗把起子与落子双双裁出画外。
 */
fun computeFocusWindow(
    focusSquares: Collection<Int>,
    orientation: Side,
    baseSpan: Int = 5,
    maxSpan: Int = 6,
    anchorSquare: Int? = null,
): FocusWindow {
    fun toCoord(sq: Int): Pair<Int, Int> {
        val col = if (orientation == Side.RED) Square.file(sq) else 8 - Square.file(sq)
        val row = if (orientation == Side.RED) 9 - Square.rank(sq) else Square.rank(sq)
        return col to row
    }
    val coords = focusSquares.filter { it in 0 until Square.COUNT }.map(::toCoord)
    if (coords.isEmpty()) {
        return FocusWindow(colStart = 2, colEnd = 6, rowStart = 0, rowEnd = 4)
    }
    val extendedSpan = maxOf(maxSpan, 7).coerceAtMost(9)

    fun tryFitAll(subset: List<Pair<Int, Int>>): FocusWindow? {
        val minC = subset.minOf { it.first }
        val maxC = subset.maxOf { it.first }
        val minR = subset.minOf { it.second }
        val maxR = subset.maxOf { it.second }
        val needed = maxOf(maxC - minC + 1, maxR - minR + 1)
        if (needed > extendedSpan) return null
        val span = needed.coerceIn(baseSpan, extendedSpan)
        val colStart = ((minC + maxC + 1 - span) / 2).coerceIn(0, (9 - span).coerceAtLeast(0))
        val rowStart = ((minR + maxR + 1 - span) / 2).coerceIn(0, (10 - span).coerceAtLeast(0))
        return FocusWindow(
            colStart = colStart,
            colEnd = (colStart + span - 1).coerceAtMost(8),
            rowStart = rowStart,
            rowEnd = (rowStart + span - 1).coerceAtMost(9),
        )
    }

    // 1. 尝试全包（<= 7 格）
    tryFitAll(coords)?.let { return it }

    // 2. 全集过宽时优先全包主招起止两格（如 bait.to + bait.from），防止另一侧无关招法拖走视口
    val primary = if (anchorSquare != null && anchorSquare in 0 until Square.COUNT) {
        val anchorCoord = toCoord(anchorSquare)
        val partner = coords.firstOrNull { it != anchorCoord }
        listOfNotNull(anchorCoord, partner)
    } else {
        coords.take(2)
    }
    if (primary.size >= 2) {
        tryFitAll(primary)?.let { return it }
    }

    // 3. 超长单步（跨度 > 7 格，如炮3进7 / 车二进八）：以 maxSpan 窗口锚定核心落点并向起子方向留足箭身通道
    val anchor = anchorSquare?.takeIf { it in 0 until Square.COUNT }?.let(::toCoord) ?: coords.first()
    val others = primary.filter { it != anchor }.ifEmpty { coords.filter { it != anchor } }
    val span = maxSpan.coerceIn(baseSpan, 9)

    fun axisStart(anchorVal: Int, vals: List<Int>, otherVals: List<Int>, boardLen: Int): Int {
        val lo = vals.minOrNull() ?: anchorVal
        val hi = vals.maxOrNull() ?: anchorVal
        if (hi - lo + 1 <= span) {
            return ((lo + hi + 1 - span) / 2).coerceIn(0, (boardLen - span).coerceAtLeast(0))
        }
        val avgOther = if (otherVals.isNotEmpty()) otherVals.average() else anchorVal.toDouble()
        val desired = when {
            avgOther < anchorVal - 0.1 -> anchorVal - (span - 2) // 进攻从低坐标来：目标放尾端内缩 1 格
            avgOther > anchorVal + 0.1 -> anchorVal - 1          // 进攻从高坐标来：目标放首端内缩 1 格
            else -> anchorVal - span / 2
        }
        return desired.coerceIn(0, (boardLen - span).coerceAtLeast(0))
    }

    val colStart = axisStart(anchor.first, primary.map { it.first }, others.map { it.first }, 9)
    val rowStart = axisStart(anchor.second, primary.map { it.second }, others.map { it.second }, 10)
    return FocusWindow(
        colStart = colStart,
        colEnd = (colStart + span - 1).coerceAtMost(8),
        rowStart = rowStart,
        rowEnd = (rowStart + span - 1).coerceAtMost(9),
    )
}

/**
 * 首页「今日开战台」专用局部放大棋盘：
 * 仅截取交火核心区 5×5 / 6×6 交叉点，棋子放大近 2 倍，复用真实木/纸/玉材质配色、立体棋子精灵与进攻/警戒箭头。
 */
@Composable
fun FocusedMiniBoard(
    position: Position,
    focusSquares: List<Int>,
    orientation: Side = position.sideToMove,
    arrows: List<BoardArrow> = emptyList(),
    highlightSquare: Int? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalBoardPalette.current
    val glyphStyle = LocalBoardDisplay.current.glyphStyle
    val context = LocalContext.current
    val typeface: Typeface? = remember { runCatching { ResourcesCompat.getFont(context, R.font.yijie_kai) }.getOrNull() }
    val anchorSquare = remember(arrows, highlightSquare, focusSquares) {
        arrows.firstOrNull()?.move?.to ?: highlightSquare ?: focusSquares.firstOrNull()
    }
    val window = remember(focusSquares, orientation, anchorSquare) {
        computeFocusWindow(focusSquares, orientation, anchorSquare = anchorSquare)
    }
    val boardSnapshot = remember(position.key) { position.board.copyOf() }
    val shape = RoundedCornerShape(12.dp)

    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.baseLight, palette.baseDark)))
            .border(1.2.dp, palette.boardEdgeDark.copy(alpha = 0.72f), shape)
            .semantics { contentDescription = "局部放大战术棋盘" },
    ) {
        val w = size.width
        val h = size.height
        if (w <= 4f || h <= 4f) return@Canvas

        val marginUnits = 0.62f
        val unitsX = (window.cols - 1) + 2f * marginUnits
        val unitsY = (window.rows - 1) + 2f * marginUnits
        val cell = minOf(w / unitsX, h / unitsY)
        val gridW = (window.cols - 1) * cell
        val gridH = (window.rows - 1) * cell
        val originX = (w - gridW) / 2f
        val originY = (h - gridH) / 2f

        fun colOf(sq: Int): Int = if (orientation == Side.RED) Square.file(sq) else 8 - Square.file(sq)
        fun rowOf(sq: Int): Int = if (orientation == Side.RED) 9 - Square.rank(sq) else Square.rank(sq)
        fun xOfCol(col: Int): Float = originX + (col - window.colStart) * cell
        fun yOfRow(row: Int): Float = originY + (row - window.rowStart) * cell
        fun centerOf(sq: Int): Offset = Offset(xOfCol(colOf(sq)), yOfRow(rowOf(sq)))

        val lw = (cell * 0.032f).coerceAtLeast(1.1f)
        val lineColor = palette.line.copy(alpha = 0.85f)

        clipRect {
            // 楚河汉界柔和留白提示（若窗口横跨第 4~5 行）
            if (window.rowStart <= 4 && window.rowEnd >= 5) {
                val riverTop = yOfRow(4)
                val riverBottom = yOfRow(5)
                drawRect(
                    color = palette.boardEdgeLight.copy(alpha = 0.16f),
                    topLeft = Offset(0f, riverTop),
                    size = Size(w, riverBottom - riverTop),
                )
            }

            // 横线（延伸至裁切边，真棋盘边封口）
            val extL = if (window.colStart == 0) xOfCol(0) else 0f
            val extR = if (window.colEnd == 8) xOfCol(8) else w
            for (r in window.rowStart..window.rowEnd) {
                val y = yOfRow(r)
                val stroke = if (r == 0 || r == 9) lw * 1.6f else lw
                drawLine(lineColor, Offset(extL, y), Offset(extR, y), strokeWidth = stroke)
            }

            // 纵线（内线在楚河汉界 4~5 行间断开）
            val extT = if (window.rowStart == 0) yOfRow(0) else 0f
            val extB = if (window.rowEnd == 9) yOfRow(9) else h
            for (c in window.colStart..window.colEnd) {
                val x = xOfCol(c)
                val stroke = if (c == 0 || c == 8) lw * 1.6f else lw
                if (c == 0 || c == 8) {
                    drawLine(lineColor, Offset(x, extT), Offset(x, extB), strokeWidth = stroke)
                } else {
                    if (window.rowStart <= 4) {
                        drawLine(lineColor, Offset(x, extT), Offset(x, yOfRow(minOf(4, window.rowEnd))), strokeWidth = stroke)
                    }
                    if (window.rowEnd >= 5) {
                        drawLine(lineColor, Offset(x, yOfRow(maxOf(5, window.rowStart))), Offset(x, extB), strokeWidth = stroke)
                    }
                }
            }

            // 九宫斜线
            for ((r0, r1) in listOf(0 to 2, 7 to 9)) {
                if (window.rowEnd >= r0 && window.rowStart <= r1 && window.colEnd >= 3 && window.colStart <= 5) {
                    drawLine(lineColor, Offset(xOfCol(3), yOfRow(r0)), Offset(xOfCol(5), yOfRow(r1)), strokeWidth = lw)
                    drawLine(lineColor, Offset(xOfCol(5), yOfRow(r0)), Offset(xOfCol(3), yOfRow(r1)), strokeWidth = lw)
                }
            }

            // 焦点格脉冲高亮底环（3A-P2-1: 严禁对窗口外坐标绘制残缺半圈）
            if (highlightSquare != null && highlightSquare in 0 until Square.COUNT) {
                val hcCol = colOf(highlightSquare)
                val hcRow = rowOf(highlightSquare)
                if (hcCol in window.colStart..window.colEnd && hcRow in window.rowStart..window.rowEnd) {
                    val hc = centerOf(highlightSquare)
                    drawCircle(palette.lastMove.copy(alpha = 0.28f), radius = cell * 0.50f, center = hc)
                    drawCircle(palette.lastMove.copy(alpha = 0.85f), radius = cell * 0.50f, center = hc, style = Stroke(cell * 0.055f))
                }
            }

            // 立体棋子精灵（仅绘窗口内棋子）
            val diameter = (cell * 0.88f).roundToInt().coerceAtLeast(16)
            for (sq in 0 until Square.COUNT) {
                val piece = boardSnapshot[sq]
                if (piece == 0) continue
                val c = colOf(sq)
                val r = rowOf(sq)
                if (c !in window.colStart..window.colEnd || r !in window.rowStart..window.rowEnd) continue
                val sprite = PieceSprites.get(PieceSprites.Key(piece, diameter, palette, glyphStyle, typeface))
                drawPiece(sprite, centerOf(sq), diameter, palette)
            }

            // 焦点箭头（红威胁 / 绿金反击；3A-P3-1: 短步吃子适度回缩箭尖避免压住目标棋子汉字）
            for (arrow in arrows) {
                val rawFrom = centerOf(arrow.move.from)
                val rawTo = centerOf(arrow.move.to)
                val dx = rawTo.x - rawFrom.x
                val dy = rawTo.y - rawFrom.y
                val dist = hypot(dx, dy)
                val adjustedTo = if (dist > cell * 0.5f && boardSnapshot[arrow.move.to] != 0) {
                    val pullback = if (dist <= cell * 1.55f) cell * 0.22f else cell * 0.14f
                    val scale = ((dist - pullback) / dist).coerceAtLeast(0.55f)
                    Offset(rawFrom.x + dx * scale, rawFrom.y + dy * scale)
                } else {
                    rawTo
                }
                val shapePoly = ArrowGeometry.build(
                    from = rawFrom,
                    to = adjustedTo,
                    cell = cell,
                    shaftHalfWidth = ArrowStyle.shaftHalfWidth(arrow.kind),
                ) ?: continue
                val path = Path().apply {
                    moveTo(shapePoly.points[0].x, shapePoly.points[0].y)
                    for (i in 1 until shapePoly.points.size) lineTo(shapePoly.points[i].x, shapePoly.points[i].y)
                    close()
                }
                val (c0, c1) = ArrowStyle.colors(arrow.kind)
                drawPath(path, Brush.linearGradient(listOf(c0.copy(alpha = 0.86f), c1.copy(alpha = 0.86f)), shapePoly.tail, shapePoly.tip))
                drawPath(path, Color.White.copy(alpha = 0.6f), style = Stroke(cell * 0.028f, join = StrokeJoin.Round, cap = StrokeCap.Round))
            }
        }
    }
}
