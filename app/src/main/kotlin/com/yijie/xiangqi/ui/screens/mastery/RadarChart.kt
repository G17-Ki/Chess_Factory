package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.res.ResourcesCompat
import com.yijie.xiangqi.R
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.training.mastery.Radar
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 五维能力雷达图：底网五边形 + 目标段位要求（虚线）+ 当前能力（朱砂填充，入场动画）。
 * 点击轴标签附近回调 [onSelect]。
 */
@Composable
internal fun RadarChart(
    radar: Radar,
    target: Map<Dimension, Double>?,
    targetLabel: String?,
    selected: Dimension?,
    modifier: Modifier = Modifier,
    onSelect: (Dimension) -> Unit = {},
) {
    val dims = Dimension.entries
    val anim = remember { Animatable(0f) }
    val key = dims.joinToString { radar[it].roundToInt().toString() }
    LaunchedEffect(key) {
        anim.snapTo(0f)
        anim.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val gridColor = scheme.onSurface.copy(alpha = 0.16f)
    val labelColor = scheme.onSurface
    val dimColor = scheme.onSurfaceVariant
    val targetColor = scheme.tertiary
    val context = LocalContext.current
    val typeface = remember { runCatching { ResourcesCompat.getFont(context, R.font.yijie_kai) }.getOrNull() }
    val density = LocalDensity.current
    val labelPx = with(density) { androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp).toPx() }
    val valuePx = with(density) { androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp).toPx() }

    fun angle(i: Int) = -PI / 2 + i * 2 * PI / dims.size

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1.18f)
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    val c = Offset(size.width / 2f, size.height / 2f + size.height * 0.02f)
                    val dx = p.x - c.x
                    val dy = p.y - c.y
                    if (hypot(dx, dy) < 12f) return@detectTapGestures
                    var a = atan2(dy.toDouble(), dx.toDouble()) + PI / 2
                    if (a < 0) a += 2 * PI
                    val idx = ((a + PI / dims.size) / (2 * PI / dims.size)).toInt() % dims.size
                    onSelect(dims[idx])
                }
            },
    ) {
        val c = Offset(size.width / 2f, size.height / 2f + size.height * 0.02f)
        val r = minOf(size.width, size.height) * 0.34f
        fun point(i: Int, v: Double): Offset {
            val a = angle(i)
            val rr = r * (v / 100.0).coerceIn(0.0, 1.0).toFloat()
            return Offset(c.x + (rr * cos(a)).toFloat(), c.y + (rr * sin(a)).toFloat())
        }
        fun poly(values: (Int) -> Double): Path = Path().apply {
            dims.indices.forEach { i -> val p = point(i, values(i)); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
            close()
        }
        // 底网
        for (ring in 1..5) {
            drawPath(poly { ring * 20.0 }, gridColor, style = Stroke(width = if (ring == 5) 2f else 1f))
        }
        dims.indices.forEach { i -> drawLine(gridColor, c, point(i, 100.0), strokeWidth = 1f) }
        // 目标段位要求
        if (target != null) {
            drawPath(
                poly { target[dims[it]] ?: 0.0 },
                targetColor.copy(alpha = 0.9f),
                style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
            )
        }
        // 当前能力
        val t = anim.value.toDouble()
        val cur = poly { radar[dims[it]] * t }
        drawPath(cur, ink.copy(alpha = 0.28f))
        drawPath(cur, ink, style = Stroke(width = 4f))
        dims.indices.forEach { i ->
            val p = point(i, radar[dims[i]] * t)
            val met = target?.get(dims[i])?.let { radar[dims[i]] >= it } ?: true
            drawCircle(if (met) ink else targetColor, radius = if (dims[i] == selected) 9f else 6f, center = p)
            drawCircle(Color.White.copy(alpha = 0.85f), radius = 2.5f, center = p)
        }
        // 轴标签
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            this.typeface = typeface
        }
        dims.forEachIndexed { i, d ->
            val a = angle(i)
            val lr = r + labelPx * 1.7f
            val x = c.x + (lr * cos(a)).toFloat()
            val y = c.y + (lr * sin(a)).toFloat()
            paint.textSize = labelPx
            paint.color = (if (d == selected) ink else labelColor).toArgb()
            paint.isFakeBoldText = d == selected
            drawContext.canvas.nativeCanvas.drawText(d.label, x, y, paint)
            paint.textSize = valuePx
            paint.isFakeBoldText = false
            paint.color = dimColor.toArgb()
            val need = target?.get(d)
            val v = "${floor(radar[d]).toInt()}" + (need?.let { " / ${it.roundToInt()}" } ?: "")
            drawContext.canvas.nativeCanvas.drawText(v, x, y + valuePx * 1.3f, paint)
        }
        if (targetLabel != null && target != null) {
            paint.textSize = valuePx
            paint.color = targetColor.toArgb()
            paint.textAlign = android.graphics.Paint.Align.LEFT
            drawContext.canvas.nativeCanvas.drawText("┅ $targetLabel 要求", 4f, size.height - 6f, paint)
            paint.color = ink.toArgb()
            paint.textAlign = android.graphics.Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText("■ 当前能力", size.width - 4f, size.height - 6f, paint)
        }
    }
}
