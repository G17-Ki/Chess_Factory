package com.yijie.xiangqi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalMasteryBadge
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent

/** 页面抬头：宋体标题 + 朱砂短竖 + 副标题，左侧可选返回箭头，右侧可放状态胶囊；矮屏横态自动紧凑。 */
@Composable
fun ScreenHeader(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    compactTitle: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val compactBar = LocalAdaptiveLayout.current.isShortHeight
    Row(
        modifier
            .fillMaxWidth()
            .padding(
                start = when {
                    compactBar && onBack != null -> 4.dp
                    compactBar -> 10.dp
                    onBack != null -> 8.dp
                    else -> 18.dp
                },
                end = if (compactBar) 8.dp else 14.dp,
                top = if (compactBar) 4.dp else 10.dp,
                bottom = if (compactBar) 3.dp else 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                Modifier
                    .size(if (compactBar) 32.dp else 40.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    YiJieIcons.Back,
                    contentDescription = "返回",
                    tint = scheme.onSurface,
                    modifier = if (compactBar) Modifier.size(18.dp) else Modifier,
                )
            }
            Spacer(Modifier.width(2.dp))
        }
        Box(
            Modifier
                .width(if (compactBar) 3.dp else 4.dp)
                .height(if (compactBar) 20.dp else 30.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(LocalBoardPalette.current.redInk),
        )
        Spacer(Modifier.width(if (compactBar) 7.dp else 10.dp))
        val titleStyle = when {
            compactBar -> MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 19.sp)
            compactTitle -> MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 23.sp)
            else -> MaterialTheme.typography.titleLarge
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = titleStyle, color = scheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = if (compactBar) MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp) else MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/** 图标 + 文字的竖排工具按钮（用于棋盘下方的操作条；极矮横屏自动启用紧凑尺寸）。 */
@Composable
fun ToolButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val compact = LocalAdaptiveLayout.current.isShortHeight
    val tint = when {
        selected -> scheme.primary
        else -> scheme.onSurface
    }
    Column(
        modifier
            .widthIn(min = if (compact) 44.dp else 56.dp)
            .clip(RoundedCornerShape(if (compact) 11.dp else 14.dp))
            .background(if (selected) scheme.primary.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) 5.dp else 8.dp, vertical = if (compact) 3.dp else 6.dp)
            .alpha(if (enabled) 1f else 0.38f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(if (compact) 20.dp else 24.dp))
        Spacer(Modifier.height(if (compact) 1.dp else 2.dp))
        Text(
            label,
            fontSize = if (compact) 10.sp else 11.sp,
            color = tint,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 记录当前可见的底部 ToolBar 数量，供外壳悬浮条（如剪贴板提示）自动避让底部操作栏。 */
val LocalToolBarCount = compositionLocalOf<MutableIntState?> { null }

/** 均分的操作条容器。与右侧主按钮同行并排时可传 `horizontalPadding = 0.dp` 避免多裁一层边距。 */
@Composable
fun ToolBar(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 12.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val barCounter = LocalToolBarCount.current
    DisposableEffect(barCounter) {
        if (barCounter != null) barCounter.intValue += 1
        onDispose {
            if (barCounter != null) barCounter.intValue = (barCounter.intValue - 1).coerceAtLeast(0)
        }
    }
    val scheme = MaterialTheme.colorScheme
    val compact = LocalAdaptiveLayout.current.isShortHeight
    val effPad = if (compact && horizontalPadding == 12.dp) 6.dp else horizontalPadding
    val radius = if (compact) 16.dp else 20.dp
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = effPad)
            .clip(RoundedCornerShape(radius))
            .background(scheme.surfaceContainer.copy(alpha = 0.85f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(radius))
            .padding(vertical = if (compact) 2.dp else 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 小型状态胶囊。 */
@Composable
fun StatusPill(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 4.dp,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
    ) {
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** 顶栏一键切换「标准私教 / Pro」紧凑胶囊（DEC-002：一套代码双视角，零跳转成本）。 */
@Composable
fun ProModePill(
    proMode: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (proMode) redSideAccent() else MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(if (proMode) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(1.dp, if (proMode) accent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), shape)
            .clickable(role = Role.Switch, onClick = onToggle)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            if (proMode) "Pro 开" else "Pro",
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * 各主 Tab 顶栏右上角常驻「段位·我的」印章（DEC-014 2A）：
 * 朱砂方印显示当前段位（如「业5」）+「我的」，存在未清错题时亮起精致红点，1 击全屏呼出「段位成长」。
 */
@Composable
fun MasteryProfileChip(modifier: Modifier = Modifier) {
    // 侧边 NavigationRail 形态顶部已内嵌「段位·我的」印章，主 Tab 顶栏自动隐身避免双入口重复
    if (LocalAdaptiveLayout.current.useNavigationRail) return
    val nav = LocalAppNavigator.current
    val badge = LocalMasteryBadge.current
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val shape = RoundedCornerShape(50)
    Box(modifier) {
        Row(
            Modifier
                .clip(shape)
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.92f))
                .border(1.dp, ink.copy(alpha = 0.45f), shape)
                .clickable(role = Role.Button) { nav.openMastery() }
                .padding(start = 4.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(ink)
                    .border(0.8.dp, Color(0xFFF3D9B0).copy(alpha = 0.75f), RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    badge.rankLabel,
                    color = Color(0xFFFFF3E0),
                    fontFamily = BrandKaiFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                "我的",
                color = scheme.onSurface,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (badge.openMistakeCount > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE53935))
                    .border(1.dp, scheme.surfaceContainerHigh, CircleShape),
            )
        }
    }
}

/** 带标题的半透明卡片分区。 */
@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.9f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/** 信息行：左侧说明，右侧强调值。 */
@Composable
fun InfoLine(text: String, modifier: Modifier = Modifier, accent: String? = null, accentColor: Color = MaterialTheme.colorScheme.primary) {
    Row(modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 2)
        if (accent != null) Text(accent, style = MaterialTheme.typography.titleSmall, color = accentColor, maxLines = 1)
    }
}
