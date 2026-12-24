package com.yijie.xiangqi.ui.board

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlin.math.roundToInt

/**
 * 竖向红黑胜率条（WDL）。红胜/和/黑胜以 0..1 份额给出，变化时以弹簧动画平滑过渡。
 * 底部一方与棋盘方位一致：[orientation] = RED 时红色在下。
 */
@Composable
fun WdlBar(
    redWin: Float,
    draw: Float,
    blackWin: Float,
    modifier: Modifier = Modifier,
    orientation: Side = Side.RED,
    showLabels: Boolean = true,
) {
    val total = (redWin + draw + blackWin).takeIf { it > 0f } ?: 1f
    val spec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow)
    val r by animateFloatAsState(redWin / total, spec, label = "wdl-red")
    val d by animateFloatAsState(draw / total, spec, label = "wdl-draw")
    val palette = LocalBoardPalette.current
    val red = palette.redInk
    val black = Color(0xFF26221F)
    val drawColor = Color(0xFFBDB4A4)
    val redPct = (redWin / total * 100).roundToInt()
    val blackPct = (blackWin / total * 100).roundToInt()
    Column(
        modifier = modifier.semantics { contentDescription = "红方胜率 $redPct%，黑方胜率 $blackPct%" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val topPct = if (orientation == Side.RED) blackPct else redPct
        val bottomPct = if (orientation == Side.RED) redPct else blackPct
        if (showLabels) PercentLabel(topPct, if (orientation == Side.RED) MaterialTheme.colorScheme.onSurface else red)
        Canvas(
            Modifier
                .width(10.dp)
                .weight(1f)
                .fillMaxHeight(),
        ) {
            val w = size.width
            val h = size.height
            val rr = RoundRect(0f, 0f, w, h, CornerRadius(w / 2))
            val clip = Path().apply { addRoundRect(rr) }
            clipPath(clip) {
                val redH = h * r
                val drawH = h * d
                val blackH = h - redH - drawH
                val (topColor, topH) = if (orientation == Side.RED) black to blackH else red to redH
                val (bottomColor, bottomH) = if (orientation == Side.RED) red to redH else black to blackH
                drawRect(Brush.horizontalGradient(listOf(lighten(topColor), topColor)), Offset.Zero, Size(w, topH))
                drawRect(Brush.horizontalGradient(listOf(lighten(drawColor), drawColor)), Offset(0f, topH), Size(w, drawH))
                drawRect(Brush.horizontalGradient(listOf(lighten(bottomColor), bottomColor)), Offset(0f, h - bottomH), Size(w, bottomH))
                // 中线刻度
                drawLine(Color.White.copy(alpha = 0.7f), Offset(0f, h / 2), Offset(w, h / 2), strokeWidth = 1.5f)
                // 玻璃高光
                drawRect(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent), 0f, w * 0.6f), Offset.Zero, Size(w * 0.6f, h))
            }
            drawRoundRect(Color.Black.copy(alpha = 0.35f), cornerRadius = CornerRadius(w / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
        }
        if (showLabels) PercentLabel(bottomPct, if (orientation == Side.RED) red else MaterialTheme.colorScheme.onSurface)
    }
}

/** 由引擎 WDL（红方视角）直接绘制。 */
@Composable
fun WdlBar(wdl: Wdl?, modifier: Modifier = Modifier, orientation: Side = Side.RED, showLabels: Boolean = true) {
    if (wdl == null || wdl.total == 0) WdlBar(0.5f, 0f, 0.5f, modifier, orientation, showLabels)
    else WdlBar(wdl.win.toFloat(), wdl.draw.toFloat(), wdl.loss.toFloat(), modifier, orientation, showLabels)
}

@Composable
private fun PercentLabel(pct: Int, color: Color) {
    Text(
        "$pct%",
        color = color,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.padding(horizontal = 2.dp),
    )
}

private fun lighten(c: Color) = Color(c.red + (1 - c.red) * 0.25f, c.green + (1 - c.green) * 0.25f, c.blue + (1 - c.blue) * 0.25f, c.alpha)
