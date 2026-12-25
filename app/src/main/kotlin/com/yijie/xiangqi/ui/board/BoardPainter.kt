package com.yijie.xiangqi.ui.board

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.theme.BoardPalette
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** 棋盘绘制例程（静态盘面层 + 动态叠层）。 */
internal object BoardPainter {

    /** 静态盘面所需的预计算对象（在 drawWithCache 中构建一次）。 */
    class StaticLayer(
        val g: BoardGeometry,
        val boardRect: RoundRect,
        val boardPath: Path,
        val gridPath: Path,
        val starPath: Path,
        val lineWidth: Float,
        val textPaint: Paint,
        val coordPaint: Paint,
        val shadowPaint: Paint,
    )

    fun buildStatic(g: BoardGeometry, palette: BoardPalette, typeface: Typeface?): StaticLayer {
        val c = g.cell
        val corner = c * 0.16f
        val rect = RoundRect(g.left, g.top, g.left + g.boardWidth, g.top + g.boardHeight, CornerRadius(corner))
        val boardPath = Path().apply { addRoundRect(rect) }
        val lw = (c * 0.024f).coerceAtLeast(1.2f)

        val grid = Path()
        // 横线
        for (row in 0..9) {
            grid.moveTo(g.xOfColumn(0), g.yOfRow(row))
            grid.lineTo(g.xOfColumn(8), g.yOfRow(row))
        }
        // 纵线：边线贯通，内线在楚河处断开
        for (col in 0..8) {
            if (col == 0 || col == 8) {
                grid.moveTo(g.xOfColumn(col), g.yOfRow(0)); grid.lineTo(g.xOfColumn(col), g.yOfRow(9))
            } else {
                grid.moveTo(g.xOfColumn(col), g.yOfRow(0)); grid.lineTo(g.xOfColumn(col), g.yOfRow(4))
                grid.moveTo(g.xOfColumn(col), g.yOfRow(5)); grid.lineTo(g.xOfColumn(col), g.yOfRow(9))
            }
        }
        // 九宫斜线
        for ((r0, r1) in listOf(0 to 2, 7 to 9)) {
            grid.moveTo(g.xOfColumn(3), g.yOfRow(r0)); grid.lineTo(g.xOfColumn(5), g.yOfRow(r1))
            grid.moveTo(g.xOfColumn(5), g.yOfRow(r0)); grid.lineTo(g.xOfColumn(3), g.yOfRow(r1))
        }

        // 兵炮位十字星标：四个象限的 L 形，边线外侧省略
        val star = Path()
        val gap = c * 0.085f
        val arm = c * 0.2f
        for ((file, rank) in BoardGeometry.STAR_POINTS) {
            val sq = rank * 9 + file
            val p = g.center(sq)
            val col = g.column(sq)
            for (sx in listOf(-1, 1)) {
                if ((col == 0 && sx < 0) || (col == 8 && sx > 0)) continue
                for (sy in listOf(-1, 1)) {
                    val x0 = p.x + sx * gap
                    val y0 = p.y + sy * gap
                    star.moveTo(x0 + sx * arm, y0)
                    star.lineTo(x0, y0)
                    star.lineTo(x0, y0 + sy * arm)
                }
            }
        }

        val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface ?: Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = c * 0.6f
            color = palette.riverText.toArgb()
        }
        val coord = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface ?: Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            textSize = c * 0.34f
            color = palette.coordinate.toArgb()
        }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.baseDark.toArgb()
            setShadowLayer(c * 0.35f, 0f, c * 0.12f, Color.Black.copy(alpha = 0.55f).toArgb())
        }
        return StaticLayer(g, rect, boardPath, grid, star, lw, text, coord, shadow)
    }

    fun DrawScope.drawStatic(layer: StaticLayer, palette: BoardPalette, texture: ImageBitmap?) {
        val g = layer.g
        val c = g.cell
        val r = layer.boardRect
        // 盘面落影
        drawContext.canvas.nativeCanvas.drawRoundRect(r.left, r.top, r.right, r.bottom, r.topLeftCornerRadius.x, r.topLeftCornerRadius.y, layer.shadowPaint)
        clipPath(layer.boardPath) {
            if (texture != null) {
                drawImage(
                    texture,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(texture.width, texture.height),
                    dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()),
                    dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )
            } else {
                drawRect(Brush.linearGradient(listOf(palette.baseLight, palette.baseDark), Offset(r.left, r.top), Offset(r.right, r.bottom)))
            }
            // 边缘暗角，增加材质纵深
            drawRect(
                Brush.radialGradient(
                    0f to Color.Transparent, 0.72f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.16f),
                    center = Offset(r.left + r.width / 2, r.top + r.height / 2), radius = r.height * 0.72f,
                ),
            )
        }
        // 倒角：左上受光、右下背光
        val bevel = c * 0.05f
        drawRoundRect(
            brush = Brush.linearGradient(listOf(palette.boardEdgeLight.copy(alpha = 0.85f), palette.boardEdgeDark.copy(alpha = 0.9f)), Offset(r.left, r.top), Offset(r.right, r.bottom)),
            topLeft = Offset(r.left + bevel / 2, r.top + bevel / 2),
            size = Size(r.width - bevel, r.height - bevel),
            cornerRadius = CornerRadius(r.topLeftCornerRadius.x - bevel / 2),
            style = Stroke(bevel),
        )
        drawRoundRect(
            color = palette.boardEdgeDark.copy(alpha = 0.45f),
            topLeft = Offset(r.left + bevel * 1.2f, r.top + bevel * 1.2f),
            size = Size(r.width - bevel * 2.4f, r.height - bevel * 2.4f),
            cornerRadius = CornerRadius(r.topLeftCornerRadius.x - bevel),
            style = Stroke(1f),
        )

        val lw = layer.lineWidth
        val lineColor = palette.line
        // 外框（双线边框外侧粗线）
        val frameGap = c * 0.13f
        drawRect(
            color = palette.frame,
            topLeft = Offset(g.gridLeft - frameGap, g.gridTop - frameGap),
            size = Size(8 * c + 2 * frameGap, 9 * c + 2 * frameGap),
            style = Stroke(lw * 2.6f),
        )
        drawPath(layer.gridPath, lineColor, style = Stroke(lw, cap = StrokeCap.Square))
        // 网格外缘（双线边框内侧线）加粗
        drawRect(lineColor, Offset(g.gridLeft, g.gridTop), Size(8 * c, 9 * c), style = Stroke(lw * 1.6f))
        drawPath(layer.starPath, lineColor, style = Stroke(lw, join = StrokeJoin.Miter))

        // 楚河 漢界：书法楷体 + 受光阴刻
        val canvas = drawContext.canvas.nativeCanvas
        val riverY = (g.yOfRow(4) + g.yOfRow(5)) / 2f
        val tp = layer.textPaint
        val fm = tp.fontMetrics
        val baseline = riverY - (fm.ascent + fm.descent) / 2f
        val chars = listOf("楚" to 1.3f, "河" to 2.7f, "漢" to 5.3f, "界" to 6.7f)
        val engrave = tp.color
        tp.color = palette.boardEdgeLight.copy(alpha = 0.45f).toArgb()
        for ((ch, col) in chars) canvas.drawText(ch, g.gridLeft + col * c + c * 0.025f, baseline + c * 0.025f, tp)
        tp.color = engrave
        for ((ch, col) in chars) canvas.drawText(ch, g.gridLeft + col * c, baseline, tp)

        if (g.showCoordinates) {
            val cp = layer.coordPaint
            val cfm = cp.fontMetrics
            val shift = -(cfm.ascent + cfm.descent) / 2f
            for (col in 0..8) {
                val x = g.xOfColumn(col)
                canvas.drawText(g.fileLabel(col, bottom = false), x, g.labelY(bottom = false) + shift, cp)
                canvas.drawText(g.fileLabel(col, bottom = true), x, g.labelY(bottom = true) + shift, cp)
            }
        }
    }

    /** 上一手起止格的角框。 */
    fun DrawScope.drawLastMove(g: BoardGeometry, move: Move, color: Color) {
        val c = g.cell
        val half = c * 0.47f
        val len = c * 0.17f
        val w = (c * 0.04f).coerceAtLeast(2f)
        for ((sq, alpha) in listOf(move.from to 0.65f, move.to to 1f)) {
            val p = g.center(sq)
            val path = Path()
            for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) {
                val x = p.x + sx * half
                val y = p.y + sy * half
                path.moveTo(x - sx * len, y)
                path.lineTo(x, y)
                path.lineTo(x, y - sy * len)
            }
            drawPath(path, color.copy(alpha = alpha), style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    fun DrawScope.drawSelectionGlow(center: Offset, cell: Float, color: Color, pulse: Float) {
        val radius = cell * (0.62f + 0.04f * pulse)
        drawCircle(
            Brush.radialGradient(
                0f to color.copy(alpha = 0f), 0.62f to color.copy(alpha = 0.0f), 0.74f to color.copy(alpha = 0.55f + 0.25f * pulse), 1f to color.copy(alpha = 0f),
                center = center, radius = radius,
            ),
            radius = radius, center = center,
        )
    }

    fun DrawScope.drawHint(center: Offset, cell: Float, color: Color, pulse: Float) {
        val radius = cell * (0.5f + 0.06f * pulse)
        drawCircle(color.copy(alpha = 0.18f + 0.14f * pulse), radius, center)
        drawCircle(color.copy(alpha = 0.75f), radius, center, style = Stroke(cell * 0.045f))
    }

    fun DrawScope.drawLegalDot(center: Offset, cell: Float, color: Color) {
        drawCircle(Color.Black.copy(alpha = 0.18f), cell * 0.115f, center + Offset(0f, cell * 0.015f))
        drawCircle(color.copy(alpha = 0.85f), cell * 0.1f, center)
        drawCircle(Color.White.copy(alpha = 0.35f), cell * 0.04f, center - Offset(cell * 0.025f, cell * 0.025f))
    }

    fun DrawScope.drawCaptureRing(center: Offset, cell: Float, color: Color) {
        val r = cell * 0.49f
        drawCircle(color.copy(alpha = 0.25f), r + cell * 0.03f, center, style = Stroke(cell * 0.09f))
        drawCircle(color, r, center, style = Stroke(cell * 0.05f))
    }

    /** 摆盘违规格 / 2C 低置信度格琥珀警戒环。 */
    fun DrawScope.drawWarningRing(center: Offset, cell: Float, color: Color = Color(0xFFE08B1F)) {
        val r = cell * 0.50f
        drawCircle(color.copy(alpha = 0.20f), r, center)
        drawCircle(color, r, center, style = Stroke(cell * 0.06f))
    }

    fun DrawScope.drawArrow(g: BoardGeometry, arrow: BoardArrow) {
        val shape = ArrowGeometry.build(g.center(arrow.move.from), g.center(arrow.move.to), g.cell, ArrowStyle.shaftHalfWidth(arrow.kind)) ?: return
        val path = Path().apply {
            moveTo(shape.points[0].x, shape.points[0].y)
            for (i in 1 until shape.points.size) lineTo(shape.points[i].x, shape.points[i].y)
            close()
        }
        val (c0, c1) = ArrowStyle.colors(arrow.kind)
        val alpha = if (arrow.kind == ArrowKind.SECONDARY) 0.7f else 0.8f
        drawPath(path, Brush.linearGradient(listOf(c0.copy(alpha = alpha), c1.copy(alpha = alpha)), shape.tail, shape.tip))
        drawPath(path, Color.White.copy(alpha = 0.55f), style = Stroke(g.cell * 0.022f, join = StrokeJoin.Round))
    }

    fun DrawScope.drawBadge(center: Offset, cell: Float, badge: MoveBadge, paint: Paint) {
        val bc = center + Offset(cell * 0.36f, -cell * 0.36f)
        val r = cell * 0.2f
        val color = BadgeStyle.color(badge)
        drawCircle(Color.Black.copy(alpha = 0.3f), r * 1.05f, bc + Offset(0f, r * 0.14f))
        drawCircle(Color.White, r * 1.08f, bc)
        drawCircle(Brush.verticalGradient(listOf(color.copy(alpha = 1f), darker(color)), bc.y - r, bc.y + r), r, bc)
        val text = badge.symbol
        paint.textSize = if (text.length >= 2) r * 1.0f else r * 1.3f
        val fm = paint.fontMetrics
        drawContext.canvas.nativeCanvas.drawText(text, bc.x, bc.y - (fm.ascent + fm.descent) / 2f, paint)
    }

    /**
     * 绘制一枚棋子（含落影）。[lift] ∈ [0,1] 为抬起程度：棋子上移并放大，落影变大变淡并远离。
     */
    fun DrawScope.drawPiece(
        sprite: ImageBitmap,
        center: Offset,
        diameter: Int,
        palette: BoardPalette,
        lift: Float = 0f,
        alpha: Float = 1f,
    ) {
        val r = diameter / 2f
        val scale = 1f + 0.12f * lift
        val shadowR = r * (1.02f + 0.22f * lift)
        val sc = center + Offset(r * (0.06f + 0.1f * lift), r * (0.16f + 0.3f * lift))
        val sa = alpha * (0.5f - 0.18f * lift)
        drawCircle(
            Brush.radialGradient(
                0f to palette.pieceShadow.copy(alpha = sa), 0.72f to palette.pieceShadow.copy(alpha = sa * 0.65f), 1f to Color.Transparent,
                center = sc, radius = shadowR,
            ),
            radius = shadowR, center = sc,
        )
        val visual = center - Offset(0f, r * 0.42f * lift)
        val w = (sprite.width * scale).roundToInt()
        val h = (sprite.height * scale).roundToInt()
        val ox = (visual.x - (r + 1f) * scale).roundToInt()
        val oy = (visual.y - (r + 1f) * scale).roundToInt()
        drawImage(
            sprite,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(sprite.width, sprite.height),
            dstOffset = IntOffset(ox, oy),
            dstSize = IntSize(w, h),
            alpha = alpha,
            filterQuality = if (scale == 1f) FilterQuality.None else FilterQuality.High,
        )
    }

    /** 盲棋模式下选中格的标记（不暴露棋子）。 */
    fun DrawScope.drawBlindMarker(center: Offset, cell: Float, color: Color) {
        drawCircle(color.copy(alpha = 0.22f), cell * 0.42f, center)
        drawCircle(color, cell * 0.42f, center, style = Stroke(cell * 0.04f))
    }

    /** 弧线走子：t ∈ [0,1] → 位置与抬起程度。 */
    fun arc(from: Offset, to: Offset, t: Float): Pair<Offset, Float> {
        val p = Offset(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
        return p to sin(PI.toFloat() * t)
    }

    inline fun DrawScope.scaled(scale: Float, pivot: Offset, block: DrawScope.() -> Unit) {
        withTransform({ scale(scale, scale, pivot) }, block)
    }

    private fun darker(c: Color) = Color(c.red * 0.72f, c.green * 0.72f, c.blue * 0.72f, c.alpha)
}
