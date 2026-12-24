package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette

/** 朱砂印章：已认证为实心朱红，未认证为淡描边。 */
@Composable
internal fun RankSeal(text: String, lit: Boolean, size: Dp = 56.dp, fontSize: TextUnit = 18.sp, tilt: Float = -4f) {
    val ink = LocalBoardPalette.current.redInk
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(size * 0.16f)
    Box(
        Modifier
            .size(size)
            .rotate(if (lit) tilt else 0f)
            .clip(shape)
            .background(
                if (lit) Brush.linearGradient(listOf(ink, ink.copy(red = (ink.red * 0.72f)))) else Brush.linearGradient(
                    listOf(scheme.surfaceVariant.copy(alpha = 0.35f), scheme.surfaceVariant.copy(alpha = 0.2f)),
                ),
            )
            .border(if (lit) 2.dp else 1.dp, if (lit) Color(0xFFF3D9B0).copy(alpha = 0.75f) else scheme.outline.copy(alpha = 0.5f), shape)
            .padding(3.dp)
            .border(0.8.dp, if (lit) Color(0xFFF3D9B0).copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(size * 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (lit) Color(0xFFFFF3E0) else scheme.onSurfaceVariant.copy(alpha = 0.6f),
            fontFamily = BrandKaiFamily,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            lineHeight = fontSize * 1.05f,
        )
    }
}

/** 细长进度条（带平滑动画）。 */
@Composable
internal fun ThinProgress(fraction: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, height: Dp = 6.dp, marker: Float? = null) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(700), label = "progress")
    val track = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    Box(modifier.height(height).clip(RoundedCornerShape(height / 2)).background(track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f).clip(RoundedCornerShape(height / 2)).background(color))
        if (marker != null) {
            Row(Modifier.fillMaxWidth()) {
                if (marker > 0f) Spacer(Modifier.weight(marker.coerceIn(0.001f, 1f)))
                Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)))
                if (marker < 1f) Spacer(Modifier.weight((1f - marker).coerceIn(0.001f, 1f)))
            }
        }
    }
}

/** 开关行。 */
@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/**
 * 离散步进滑杆：拖动时只更新本地显示，松手后才回调 [onCommit]（写入 DataStore）。
 */
@Composable
internal fun StepSlider(
    title: String,
    index: Int,
    count: Int,
    label: (Int) -> String,
    onCommit: (Int) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    var drag by remember(index, count) { mutableFloatStateOf(index.toFloat()) }
    val shown = drag.toInt().coerceIn(0, (count - 1).coerceAtLeast(0))
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(label(shown), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = drag,
            onValueChange = { drag = it.coerceIn(0f, (count - 1).toFloat()) },
            onValueChangeFinished = { val i = drag.toInt().coerceIn(0, count - 1); drag = i.toFloat(); if (i != index) onCommit(i) },
            valueRange = 0f..(count - 1).coerceAtLeast(1).toFloat(),
            steps = (count - 2).coerceAtLeast(0),
            enabled = enabled && count > 1,
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant, inactiveTickColor = Color.Transparent, activeTickColor = Color.Transparent),
        )
    }
}

/** 单选胶囊组（可横向滚动）。 */
@Composable
internal fun <T> ChoiceChips(options: List<T>, selected: T?, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o -> Pill(label(o), o == selected) { onSelect(o) } }
    }
}

@Composable
internal fun Pill(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) scheme.primary.copy(alpha = 0.18f) else scheme.surfaceVariant.copy(alpha = 0.35f))
            .border(1.dp, if (selected) scheme.primary.copy(alpha = 0.7f) else scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text,
            fontSize = 13.sp,
            color = if (!enabled) scheme.onSurfaceVariant.copy(alpha = 0.4f) else if (selected) scheme.primary else scheme.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 主要动作按钮（朱砂底）。 */
@Composable
internal fun InkButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = true, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        !enabled -> scheme.surfaceVariant.copy(alpha = 0.4f)
        primary -> scheme.primary
        else -> scheme.surfaceVariant.copy(alpha = 0.5f)
    }
    val fg = when {
        !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.5f)
        primary -> scheme.onPrimary
        else -> scheme.onSurface
    }
    Box(
        modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (primary && enabled) Color.Transparent else scheme.outlineVariant.copy(alpha = 0.7f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** 小标签（键值）。 */
@Composable
internal fun StatBlock(value: String, label: String, modifier: Modifier = Modifier, accent: Color = MaterialTheme.colorScheme.primary) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = BrandKaiFamily, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = color)
}

@Composable
internal fun SubTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}
