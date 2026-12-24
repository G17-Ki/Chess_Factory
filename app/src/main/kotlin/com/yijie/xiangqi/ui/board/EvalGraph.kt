package com.yijie.xiangqi.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yijie.xiangqi.ui.theme.LocalBoardPalette

/**
 * 可点击的胜率曲线。
 *
 * @param evals evals[i] 为第 i 步之后的红方 cp（i=0 为初始局面），null 表示尚未分析
 * @param currentPly 当前步（竖线标记）
 * @param turningPoints 转折点 ply（金色菱形标记）；默认由 [EvalMath.turningPoints] 自动识别
 * @param onSelectPly 点击或横向拖动时回调对应 ply
 */
@Composable
fun EvalGraph(
    evals: List<Int?>,
    currentPly: Int,
    modifier: Modifier = Modifier,
    turningPoints: List<Int> = remember(evals) { EvalMath.turningPoints(evals) },
    onSelectPly: (Int) -> Unit = {},
) {
    val palette = LocalBoardPalette.current
    val scheme = MaterialTheme.colorScheme
    val plies = (evals.size - 1).coerceAtLeast(0)
    val latestSelect by rememberUpdatedState(onSelectPly)
    val latestPlies by rememberUpdatedState(plies)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(72.dp)
            .semantics { contentDescription = "胜率曲线，共 $plies 步" }
            .pointerInput(Unit) {
                detectTapGestures { latestSelect(EvalMath.plyAt(it.x, size.width.toFloat(), latestPlies)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    latestSelect(EvalMath.plyAt(change.position.x, size.width.toFloat(), latestPlies))
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val mid = h / 2
        drawRoundRect(scheme.surfaceContainerHighest.copy(alpha = 0.7f), cornerRadius = CornerRadius(10.dp.toPx()))
        drawLine(scheme.outline.copy(alpha = 0.6f), Offset(0f, mid), Offset(w, mid), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        if (plies <= 0) return@Canvas
        val step = w / plies
        fun yOf(cp: Int) = mid - EvalMath.graphValue(cp) * (mid - 4.dp.toPx())

        val pts = evals.mapIndexedNotNull { i, e -> e?.let { Offset(i * step, yOf(it)) } }
        if (pts.size >= 2) {
            val line = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
            }
            val area = Path().apply {
                addPath(line)
                lineTo(pts.last().x, mid)
                lineTo(pts.first().x, mid)
                close()
            }
            // 红优在上（中线以上填朱红），黑优在下（填墨色）
            drawPath(
                area,
                Brush.verticalGradient(
                    0f to palette.redInk.copy(alpha = 0.55f), 0.5f to palette.redInk.copy(alpha = 0.08f),
                    0.5f to Color(0xFF1A1A1A).copy(alpha = 0.08f), 1f to Color(0xFF1A1A1A).copy(alpha = 0.6f),
                    startY = 0f, endY = h,
                ),
            )
            drawPath(line, scheme.primary, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        }
        // 转折点
        for (tp in turningPoints) {
            val e = evals.getOrNull(tp) ?: continue
            val c = Offset(tp * step, yOf(e))
            val s = 5.dp.toPx()
            val diamond = Path().apply { moveTo(c.x, c.y - s); lineTo(c.x + s, c.y); lineTo(c.x, c.y + s); lineTo(c.x - s, c.y); close() }
            drawPath(diamond, Color(0xFFE2B33C))
            drawPath(diamond, Color.Black.copy(alpha = 0.5f), style = Stroke(1f))
        }
        // 当前步
        val x = currentPly.coerceIn(0, plies) * step
        drawLine(scheme.secondary, Offset(x, 0f), Offset(x, h), 2.dp.toPx())
        evals.getOrNull(currentPly)?.let { drawCircle(scheme.secondary, 4.dp.toPx(), Offset(x, yOf(it))) }
    }
}
