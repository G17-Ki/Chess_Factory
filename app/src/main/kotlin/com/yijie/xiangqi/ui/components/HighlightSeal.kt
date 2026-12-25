package com.yijie.xiangqi.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.delay

/** 一次高光朱砂印章事件（stamp 为递增序号，保证同文案连发也能重新落印）。 */
data class SealEvent(
    val stamp: Int,
    val title: String,
    val subtitle: String? = null,
)

/**
 * 根据高光落子所在象限自动避让印章位置：
 * 当最后一手落在棋盘视觉右上象限时，朱砂方印改落左上角（+5° 倾角），避免遮挡绝杀子。
 */
internal fun sealPlacementFor(avoidSquare: Int?, orientation: Side): Pair<Alignment, Float> {
    if (avoidSquare != null && avoidSquare in 0 until Square.COUNT) {
        val file = Square.file(avoidSquare)
        val rank = Square.rank(avoidSquare)
        val visualCol = if (orientation == Side.RED) file else 8 - file
        val visualRow = if (orientation == Side.RED) 9 - rank else rank
        if (visualCol >= 4 && visualRow <= 4) {
            return Alignment.TopStart to 5f
        }
    }
    return Alignment.TopEnd to -5f
}

/**
 * 新中式克制朱砂落印仪式感（DEC-005）：
 * 妙手 !! / 飞刀命中 ⚡ / 绝杀瞬间在棋盘一隅轻落一枚朱砂方印，随后淡出，不遮挡视野、无廉价粒子爆炸。
 */
@Composable
fun HighlightSealOverlay(
    event: SealEvent?,
    modifier: Modifier = Modifier,
    holdMs: Long = 1350L,
    avoidSquare: Int? = null,
    orientation: Side = Side.RED,
) {
    var visible by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<SealEvent?>(null) }

    LaunchedEffect(event?.stamp) {
        if (event == null) {
            visible = false
            return@LaunchedEffect
        }
        shown = event
        visible = true
        delay(holdMs)
        visible = false
    }

    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 1.24f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "sealScale",
    )
    val sealRed = redSideAccent()
    val (alignment, tiltDeg) = remember(avoidSquare, orientation) { sealPlacementFor(avoidSquare, orientation) }

    Box(modifier = modifier, contentAlignment = alignment) {
        AnimatedVisibility(
            visible = visible && shown != null,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(340)),
        ) {
            val e = shown ?: return@AnimatedVisibility
            val shape = RoundedCornerShape(8.dp)
            Box(
                Modifier
                    .padding(
                        top = 12.dp,
                        start = if (alignment == Alignment.TopStart) 12.dp else 0.dp,
                        end = if (alignment == Alignment.TopEnd) 12.dp else 0.dp,
                    )
                    .scale(scale)
                    .rotate(tiltDeg)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                    .border(2.dp, sealRed, shape)
                    .padding(3.dp),
            ) {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(sealRed.copy(alpha = 0.12f))
                        .border(0.8.dp, sealRed.copy(alpha = 0.72f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        e.title,
                        fontFamily = BrandKaiFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = sealRed,
                        maxLines = 1,
                    )
                    if (!e.subtitle.isNullOrBlank()) {
                        Text(
                            e.subtitle,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = sealRed.copy(alpha = 0.88f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
