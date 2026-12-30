package com.yijie.xiangqi.ui.board

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.training.analysis.MoveBadge

/**
 * 横向滚动的中文着法条。第 0 项为“开局”，第 i 项为第 i 步；当前步高亮并自动滚动到可见位置。
 *
 * @param labels 每一步的显示文本（通常为 [GameRecord.label]）
 * @param badges 可选：每一步的招法质量徽章（以 ply 为键）
 * @param branchCounts 可选：每一步的课程变招总数（以 1-based ply 为键，>= 2 时展示紧凑分叉角标）
 */
@Composable
fun MoveListStrip(
    labels: List<String>,
    currentPly: Int,
    onSelectPly: (Int) -> Unit,
    modifier: Modifier = Modifier,
    badges: Map<Int, MoveBadge> = emptyMap(),
    branchCounts: Map<Int, Int> = emptyMap(),
) {
    val listState = rememberLazyListState()
    LaunchedEffect(currentPly, labels.size) {
        val target = (currentPly - 2).coerceAtLeast(0)
        listState.animateScrollToItem(target)
    }
    val scheme = MaterialTheme.colorScheme
    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(labels.size + 1) { ply ->
            val current = ply == currentPly
            val text = if (ply == 0) "开局" else labels[ply - 1]
            val badge = badges[ply]
            val branchCount = if (ply > 0) branchCounts[ply] ?: 0 else 0
            val shape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(if (current) scheme.primary else scheme.surfaceContainerHigh.copy(alpha = 0.85f))
                    .border(
                        1.dp,
                        when {
                            current -> scheme.primary
                            branchCount >= 2 -> scheme.tertiary.copy(alpha = 0.65f)
                            else -> scheme.outlineVariant
                        },
                        shape,
                    )
                    .clickable { onSelectPly(ply) }
                    .padding(horizontal = if (branchCount >= 2) 10.dp else 12.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (badge != null) "$text ${badge.symbol}" else text,
                        color = when {
                            current -> scheme.onPrimary
                            badge != null && badge.isError -> BadgeStyle.color(badge)
                            else -> scheme.onSurface
                        },
                        fontFamily = FontFamily.Serif,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 14.sp,
                        maxLines = 1,
                    )
                    if (branchCount >= 2) {
                        val tagShape = RoundedCornerShape(4.dp)
                        Box(
                            Modifier
                                .clip(tagShape)
                                .background(
                                    if (current) scheme.onPrimary.copy(alpha = 0.22f)
                                    else scheme.tertiary.copy(alpha = 0.16f),
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${branchCount}变",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (current) scheme.onPrimary else scheme.tertiary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
