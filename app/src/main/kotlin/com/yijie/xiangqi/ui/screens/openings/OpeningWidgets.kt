package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.ui.theme.LocalAppTheme
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent

/** 新中式配色：朱砂、赭石、松绿、黛蓝。 */
internal object OpeningColors {
    val Vermilion = Color(0xFFB8432F)
    val Ochre = Color(0xFFC08A2E)
    val Pine = Color(0xFF3E8A68)
    val Indigo = Color(0xFF55779A)
    val Ink = Color(0xFF2B2622)

    fun heat(h: MasteryHeat): Color = when (h) {
        MasteryHeat.UNSEEN -> Color(0xFF9A9188)
        MasteryHeat.NEW -> Indigo
        MasteryHeat.SHAKY -> Vermilion
        MasteryHeat.LEARNING -> Ochre
        MasteryHeat.SOLID -> Pine
    }
}

/** 子页面抬头：返回键 + 朱砂短竖 + 标题/副标题 + 右侧内容。 */
@Composable
internal fun PaneHeader(
    title: String,
    subtitle: String?,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(OpeningIcons.Back, contentDescription = "返回", tint = scheme.onSurface) }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Box(Modifier.width(4.dp).height(26.dp).clip(RoundedCornerShape(2.dp)).background(LocalBoardPalette.current.redInk))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = scheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

/** 掌握热力圆点（未收录为空心）。 */
@Composable
internal fun HeatDot(heat: MasteryHeat, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    val c = if (heat == MasteryHeat.SHAKY) redSideAccent() else OpeningColors.heat(heat)
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .then(if (heat == MasteryHeat.UNSEEN) Modifier.border(1.5.dp, c.copy(alpha = 0.6f), CircleShape) else Modifier.background(c)),
    )
}

/** 热力图例。 */
@Composable
internal fun HeatLegend(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        MasteryHeat.entries.forEach { h ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeatDot(h, size = 7.dp)
                Spacer(Modifier.width(2.dp))
                Text(h.label, fontSize = 10.sp, maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 胶囊选择条（单选）。 */
@Composable
internal fun PillChoice(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.8f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) scheme.primary else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, color = if (on) scheme.onPrimary else scheme.onSurface, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** 小型可点胶囊（带图标）。 */
@Composable
internal fun SmallAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) color else color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = if (filled) 1f else 0.45f), RoundedCornerShape(50))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .alpha(if (enabled) 1f else 0.4f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val lum = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
        val fg = if (filled) (if (lum > 0.52f) Color(0xFF1A1612) else Color.White) else color
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** 横向可滚动的一排胶囊。 */
@Composable
internal fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 细进度条。 */
@Composable
internal fun ThinProgress(fraction: Float, modifier: Modifier = Modifier, color: Color = OpeningColors.Pine, height: Dp = 5.dp) {
    val track = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = size.height / 2
        drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, size = Size(w, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
    }
}

/** 横向胜和负条（红/和/黑，按局数）。 */
@Composable
internal fun WdlStrip(red: Int, draw: Int, black: Int, modifier: Modifier = Modifier) {
    val total = (red + draw + black).coerceAtLeast(1).toFloat()
    val redC = LocalBoardPalette.current.redInk
    val blackC = if (LocalAppTheme.current.isDark) Color(0xFF53687E) else OpeningColors.Ink
    Canvas(modifier.height(6.dp)) {
        val r = size.height / 2
        val pill = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(r)))
        }
        clipPath(pill) {
            val rw = size.width * red / total
            val dw = size.width * draw / total
            drawRect(redC, size = Size(rw, size.height))
            drawRect(Color(0xFFCFC6B6), topLeft = Offset(rw, 0f), size = Size(dw, size.height))
            drawRect(blackC, topLeft = Offset(rw + dw, 0f), size = Size(size.width - rw - dw, size.height))
        }
    }
}

/** 倒计时环：[fraction] 为剩余比例。 */
@Composable
internal fun CountdownRing(fraction: Float, label: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val track = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val color = when {
        fraction > 0.5f -> OpeningColors.Pine
        fraction > 0.25f -> OpeningColors.Ochre
        else -> redSideAccent()
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 4.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

/** 居中加载提示。 */
@Composable
internal fun LoadingBox(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

/** 底部浮动提示条。 */
@Composable
internal fun MessageBar(text: String?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = text != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        Box(
            Modifier
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(OpeningColors.Ink.copy(alpha = 0.92f))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(text.orEmpty(), color = Color(0xFFF5EBDD), fontSize = 13.sp)
        }
    }
}

/** 带浅色底的文字块（棋理解说、导读等）。 */
@Composable
internal fun NoteBlock(title: String?, text: String, modifier: Modifier = Modifier, accent: Color = MaterialTheme.colorScheme.primary) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (title != null) Text(title, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(text, color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}
