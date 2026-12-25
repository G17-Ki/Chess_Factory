package com.yijie.xiangqi.ui.screens.traps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.training.fsrs.Rating
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette

/** 朱砂色（杀伤、诱饵、失败）。 */
@Composable
internal fun cinnabar(): Color = LocalBoardPalette.current.redInk.let { if (MaterialTheme.colorScheme.background.luminanceLow()) MaterialTheme.colorScheme.secondary else it }

private fun Color.luminanceLow(): Boolean = (0.299f * red + 0.587f * green + 0.114f * blue) < 0.5f

/** 圆角小签（筛选 / 段位 / 状态切换）。 */
@Composable
internal fun TrapChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.22f) else scheme.surfaceContainer.copy(alpha = 0.7f))
            .border(1.dp, if (selected) accent.copy(alpha = 0.8f) else scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                !enabled -> scheme.onSurface.copy(alpha = 0.35f)
                selected -> accent
                else -> scheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}

/** 双维度切换的分段卡片。 */
@Composable
internal fun RowScope.SegmentCard(title: String, tag: String, desc: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .weight(1f)
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.18f) else scheme.surfaceContainer.copy(alpha = 0.75f))
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // 标签单独成行：窄屏上“标题·标签”同行会把标签挤成两行。
        Text(
            tag, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false,
            color = if (selected) accent else scheme.onSurfaceVariant,
        )
        Text(
            title, fontFamily = BrandKaiFamily, fontSize = 18.sp, maxLines = 1, softWrap = false,
            color = if (selected) accent else scheme.onSurface,
        )
        Spacer(Modifier.height(3.dp))
        Text(desc, fontSize = 11.sp, lineHeight = 15.sp, color = scheme.onSurfaceVariant, maxLines = 2)
    }
}

/** 主操作按钮（底部操作栏右侧的实心朱漆按钮）。 */
@Composable
internal fun PrimaryAction(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = MaterialTheme.colorScheme.primary) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (enabled) color else color.copy(alpha = 0.3f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
    }
}

/** 次操作按钮（描边）。 */
@Composable
internal fun SecondaryAction(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .clip(shape)
            .border(1.dp, scheme.primary.copy(alpha = if (enabled) 0.8f else 0.3f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = scheme.primary.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = scheme.primary.copy(alpha = if (enabled) 1f else 0.4f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
    }
}

/** 一行小标题 + 值（统计块）。 */
@Composable
internal fun StatBlock(label: String, value: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontFamily = BrandKaiFamily, fontSize = 22.sp, color = color, maxLines = 1)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** 分区标题（带朱砂竖条）。 */
@Composable
internal fun SectionTitle(title: String, note: String? = null, modifier: Modifier = Modifier) {
    val accent = cinnabar()
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(accent))
        Spacer(Modifier.width(8.dp))
        Text(title, fontFamily = BrandKaiFamily, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        if (note != null) Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 着法中文记谱（非法时返回 null）。 */
internal fun chinese(pos: Position, m: Move?): String? =
    if (m == null || !pos.isLegal(m)) null else runCatching { Notation.toChinese(pos, m) }.getOrNull()

internal fun ratingLabel(r: Rating): String = when (r) {
    Rating.AGAIN -> "重来"
    Rating.HARD -> "困难"
    Rating.GOOD -> "良好"
    Rating.EASY -> "轻松"
}

/** 相对时间（下一次复习）。 */
internal fun relativeDue(due: Long, now: Long = System.currentTimeMillis()): String {
    val d = due - now
    return when {
        d <= 60_000L -> "即刻"
        d < 3_600_000L -> "${d / 60_000L} 分钟后"
        d < 86_400_000L -> "${d / 3_600_000L} 小时后"
        else -> "${d / 86_400_000L} 天后"
    }
}

/** 分差文本（带符号）。 */
internal fun cpText(cp: Int): String = if (cp > 0) "+$cp" else "$cp"

private val LEADING_TRAP_DIGITS = Regex("""^\s*[0-9０-９]{1,3}(?=[\u4e00-\u9fff])(?![0-9０-９]*[步回轮年路星招局盘次秒分])""")

/** 清理名家飞刀标题前导编号（如「15集中兵力」→「集中兵力」），保留「6步杀」「1985年」等正文。 */
internal fun cleanTrapTitle(name: String): String = name.replace(LEADING_TRAP_DIGITS, "").trim().ifBlank { name }
