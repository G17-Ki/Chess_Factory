package com.yijie.xiangqi.ui.screens.study

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.training.explain.CourseTranscriptSanitizer
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent

/** 三主题自适应的课程变例性质色标（胡桃木 / 宣纸古韵 / 墨玉夜均保持高对比度）。 */
@Composable
internal fun variationNatureColor(nature: VariationNature): Color {
    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.surface.luminance() > 0.5f
    return when (nature) {
        VariationNature.MAIN -> if (isLight) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
        VariationNature.SHARP -> redSideAccent()
        VariationNature.BALANCED -> if (isLight) Color(0xFF2B6CB0) else Color(0xFF6AB0F3)
        VariationNature.PRINCIPLE -> scheme.tertiary
        VariationNature.CAUTION -> if (isLight) Color(0xFFB36B00) else Color(0xFFF0B44C)
        VariationNature.MISTAKE -> scheme.error
        VariationNature.UNKNOWN -> scheme.onSurfaceVariant
    }
}

/**
 * 课程条（固定在打谱台抬头下方）：本讲视频 + 单行紧凑讲次控制 + 单行紧凑变例定位栏（点开分支树抽屉）。
 */
@Composable
internal fun CourseBar(
    vm: StudyViewModel,
    branchTree: CourseBranchTree,
    controller: CourseVideoController?,
    showVideo: Boolean,
    onToggleVideo: () -> Unit,
    folderChosen: Boolean,
    watched: Boolean,
    onPickFolder: () -> Unit,
    onOpenBranchTree: () -> Unit,
    videoMaxHeight: Dp,
    embedVideo: Boolean = true,
    compactVideoTabOn: Boolean? = null,
    onToggleCompactVideoTab: (() -> Unit)? = null,
) {
    val l = vm.lesson ?: return
    val scheme = MaterialTheme.colorScheme
    val compact = LocalAdaptiveLayout.current.isShortHeight
    val videoExpanded = controller != null && showVideo
    Column(Modifier.fillMaxWidth()) {
        if (videoExpanded && embedVideo) key(controller!!.uri) { CourseVideoPlayer(controller, videoMaxHeight) }
        Row(
            Modifier
                .fillMaxWidth()
                .height(if (videoExpanded || compact) 28.dp else 34.dp)
                .padding(horizontal = if (compact) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        ) {
            val idx = vm.courseLessons.indexOfFirst { it.id == l.id }
            CompactBarPill(
                text = "‹ 上一讲",
                enabled = idx > 0,
                onClick = { vm.nextLesson(-1) },
            )
            Spacer(Modifier.weight(1f))
            if (videoExpanded && compactVideoTabOn != null && onToggleCompactVideoTab != null) {
                CompactBarPill(
                    text = if (compactVideoTabOn) "切精讲" else "看视频",
                    selected = compactVideoTabOn,
                    onClick = onToggleCompactVideoTab,
                )
            }
            when {
                controller != null -> CompactBarPill(
                    text = if (showVideo) "收起视频" else "▶ 播放视频",
                    selected = !showVideo,
                    onClick = onToggleVideo,
                )
                vm.videoScanning -> Text("扫描视频…", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                !folderChosen -> CompactBarPill(text = "关联视频", selected = true, onClick = onPickFolder)
                vm.videoUnsupported(l) -> Text("格式不支持", fontSize = 11.sp, color = scheme.error)
                else -> Text("无本讲视频", fontSize = 11.sp, color = scheme.onSurfaceVariant)
            }
            CompactBarPill(
                text = if (watched) "整讲已学 ✓" else "整讲已学",
                selected = watched,
                onClick = { vm.setWatched(l.id, !watched) },
            )
            CompactBarPill(
                text = "下一讲 ›",
                enabled = idx in 0 until vm.courseLessons.size - 1,
                onClick = { vm.nextLesson(1) },
            )
        }
        val curVar = vm.currentVar
        if (vm.lessonVars.isNotEmpty() && curVar != null) {
            val varIndex = branchTree.indexOf(curVar.id).coerceAtLeast(0)
            val nature = remember(curVar.explanation) { VariationNature.parse(curVar.explanation) }
            val natColor = variationNatureColor(nature)
            val shape = RoundedCornerShape(10.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compact) 8.dp else 10.dp)
                    .padding(bottom = if (videoExpanded || compact) 2.dp else 4.dp)
                    .height(if (videoExpanded || compact) 26.dp else 32.dp)
                    .clip(shape)
                    .background(scheme.surfaceContainerHigh.copy(alpha = 0.72f))
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), shape)
                    .clickable(onClick = onOpenBranchTree)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "${varIndex + 1}/${vm.lessonVars.size}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary,
                    maxLines = 1,
                )
                Text(
                    curVar.title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (nature != VariationNature.UNKNOWN) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(natColor.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            "${nature.badge}${nature.shortLabel}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = natColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Text(
                    "分支树 ▾",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * 第二层导航：棋盘下方行内变招分叉条（严格单行 38dp，绝不撑高首屏）。
 * 四态 4 选 1：分叉口「下步 N 变」/ 分叉着「本步 N 变」/ 连续双分叉互切 / 单线雷达或末步回溯。
 */
@Composable
internal fun CourseForkBar(
    snapshot: PlyBranchSnapshot,
    totalVars: Int,
    canGoBack: Boolean,
    onPopBack: () -> Unit,
    onSelectNextBranch: (CourseBranchOption) -> Unit,
    onSelectSibling: (CourseBranchOption) -> Unit,
    onJumpToPly: (Int) -> Unit,
    onOpenBranchTree: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val hasNextFork = snapshot.nextBranches.size >= 2
    val hasSiblingFork = snapshot.siblingsAtPly.size >= 2
    val defaultToNext = hasNextFork && (!hasSiblingFork || snapshot.nextBranches.size > snapshot.siblingsAtPly.size)
    var showNextInDoubleFork by remember(snapshot.ply, snapshot.siblingsAtPly.size, snapshot.nextBranches.size) {
        mutableStateOf(defaultToNext)
    }
    val showingNext = hasNextFork && (!hasSiblingFork || showNextInDoubleFork)

    Row(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (canGoBack) {
            CompactBarPill(
                text = "↩",
                selected = false,
                onClick = onPopBack,
            )
        }
        when {
            showingNext -> {
                ForkLeadTag("下步${snapshot.nextBranches.size}变", crimson)
                Row(
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    snapshot.nextBranches.forEach { opt ->
                        ForkOptionChip(opt = opt, onClick = { onSelectNextBranch(opt) })
                    }
                }
                if (hasSiblingFork) {
                    CompactBarPill(
                        text = "本步${snapshot.siblingsAtPly.size}变⇄",
                        selected = false,
                        onClick = { showNextInDoubleFork = false },
                    )
                }
            }
            hasSiblingFork -> {
                ForkLeadTag("本步${snapshot.siblingsAtPly.size}变", scheme.primary)
                Row(
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    snapshot.siblingsAtPly.forEach { opt ->
                        ForkOptionChip(opt = opt, onClick = { onSelectSibling(opt) })
                    }
                }
                if (hasNextFork) {
                    CompactBarPill(
                        text = "下步${snapshot.nextBranches.size}变⇄",
                        selected = true,
                        onClick = { showNextInDoubleFork = true },
                    )
                }
            }
            snapshot.nextForkTargetPly != null -> {
                Text(
                    "单线延续 · 第${snapshot.nextForkTargetPly}步有${snapshot.nextForkCount}变",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                CompactBarPill(
                    text = "跳至分叉 ›",
                    selected = true,
                    onClick = { onJumpToPly((snapshot.nextForkTargetPly - 1).coerceAtLeast(0)) },
                )
                CompactBarPill(
                    text = "分支树($totalVars)",
                    selected = false,
                    onClick = onOpenBranchTree,
                )
            }
            snapshot.prevForkPly != null -> {
                Text(
                    if (snapshot.nextBranches.isEmpty()) "本变已至末步" else "后段单线延续",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                CompactBarPill(
                    text = "回第${snapshot.prevForkPly}步看他变 ↩",
                    selected = true,
                    onClick = { onJumpToPly(snapshot.prevForkPly) },
                )
                CompactBarPill(
                    text = "分支树($totalVars)",
                    selected = false,
                    onClick = onOpenBranchTree,
                )
            }
            else -> {
                Text(
                    "本讲共 ${totalVars} 条变化 · 当前单线讲解",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                CompactBarPill(
                    text = "分支树($totalVars)",
                    selected = false,
                    onClick = onOpenBranchTree,
                )
            }
        }
    }
}

@Composable
private fun ForkLeadTag(text: String, accent: Color) {
    val shape = RoundedCornerShape(7.dp)
    Box(
        Modifier
            .height(26.dp)
            .clip(shape)
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), shape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun ForkOptionChip(opt: CourseBranchOption, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val natColor = variationNatureColor(opt.nature)
    val shape = RoundedCornerShape(50)
    val countSuffix = if (opt.totalLines > 1) "·${opt.totalLines}" else ""
    val label = "${opt.chinese} ${opt.nature.badge}$countSuffix"
    Box(
        Modifier
            .height(28.dp)
            .clip(shape)
            .background(
                if (opt.isCurrent) scheme.primary.copy(alpha = 0.18f)
                else scheme.surfaceContainerHigh.copy(alpha = 0.8f),
            )
            .border(
                1.dp,
                if (opt.isCurrent) scheme.primary else natColor.copy(alpha = 0.45f),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontFamily = FontFamily.Serif,
            fontWeight = if (opt.isCurrent) FontWeight.Bold else FontWeight.Medium,
            color = if (opt.isCurrent) scheme.primary else scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 第三层导航：本讲变例分层分支树抽屉（按真实公共前缀缩进，展示分叉步、性质色标、步数与视频时间戳）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseBranchTreeSheet(
    lesson: CourseLesson,
    nodes: List<CourseTreeNode>,
    currentVarId: String?,
    onSelectNode: (CourseTreeNode) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val currentRow = remember(nodes, currentVarId) { nodes.indexOfFirst { it.variation.id == currentVarId } }
    LaunchedEffect(currentRow) {
        if (currentRow > 2) listState.scrollToItem((currentRow - 2).coerceAtLeast(0))
    }

    val adaptive = LocalAdaptiveLayout.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = adaptive.sheetMaxWidthDp.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = adaptive.sheetMaxHeightDp.dp)
                .padding(bottom = 16.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "第${lesson.number}讲 · 分支树（${nodes.size} 变）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${lesson.title} · 点击任意分支直达关键分叉步",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                items(nodes, key = { it.variation.id }) { node ->
                    val v = node.variation
                    val selected = v.id == currentVarId
                    val natColor = variationNatureColor(node.nature)
                    val guideColor = scheme.outlineVariant.copy(alpha = 0.85f)
                    val clampedDepth = node.depth.coerceAtMost(5)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .background(if (selected) scheme.primary.copy(alpha = 0.11f) else Color.Transparent)
                            .clickable {
                                onSelectNode(node)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (clampedDepth > 0) {
                            Canvas(
                                Modifier
                                    .width((clampedDepth * 11).dp)
                                    .fillMaxHeight(),
                            ) {
                                val stepW = 11.dp.toPx()
                                val midY = size.height * 0.45f
                                val stroke = 1.2.dp.toPx()
                                // 绘制祖先延续竖线
                                for (d in 0 until clampedDepth - 1) {
                                    if (node.ancestorHasNext.getOrNull(d) == true) {
                                        val x = d * stepW + stepW * 0.5f
                                        drawLine(guideColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
                                    }
                                }
                                // 绘制当前层折线 ├─ 或 └─
                                val x = (clampedDepth - 1) * stepW + stepW * 0.5f
                                val endY = if (node.isLastSibling) midY else size.height
                                drawLine(guideColor, Offset(x, 0f), Offset(x, endY), strokeWidth = stroke)
                                drawLine(guideColor, Offset(x, midY), Offset(clampedDepth * stepW - 2.dp.toPx(), midY), strokeWidth = stroke)
                            }
                        }
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (selected) scheme.primary else natColor),
                        )
                        Spacer(Modifier.width(7.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                val compactLabel = (node.branchMoveLabel?.replace("回合", "回") ?: v.title)
                                Text(
                                    "${node.index + 1}. $compactLabel",
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (selected) scheme.primary else scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (node.nature != VariationNature.UNKNOWN) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(natColor.copy(alpha = 0.14f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            "${node.nature.badge}${node.nature.shortLabel}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = natColor,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                Text(
                                    "${v.line.moves.size}步" + (v.startSec?.let { "·${CourseNotes.time(it)}" } ?: ""),
                                    fontSize = 10.sp,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Text(
                                node.gist.ifBlank { v.title },
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.25f), modifier = Modifier.padding(horizontal = 14.dp))
                }
            }
        }
    }
}

@Composable
private fun CompactBarPill(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .height(26.dp)
            .clip(shape)
            .background(if (selected) scheme.primary.copy(alpha = 0.15f) else scheme.surfaceContainerHigh.copy(alpha = 0.65f))
            .border(1.dp, if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.5f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = when {
                !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.4f)
                selected -> scheme.primary
                else -> scheme.onSurface
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 本条变化的综述原话 + 本讲讲义（移至当前步精讲主卡下方，默认折叠讲义；0 变例原理讲自动展开三大心法）。 */
@Composable
internal fun CourseNotesPanel(
    vm: StudyViewModel,
    hasVideo: Boolean,
    onOpenTree: () -> Unit = {},
) {
    val l = vm.lesson ?: return
    val scheme = MaterialTheme.colorScheme
    val ink = redSideAccent()
    val v = vm.currentVar
    val isPrincipleOnly = v == null && vm.lessonVars.isEmpty()
    var expanded by rememberSaveable(l.id, isPrincipleOnly) { mutableStateOf(isPrincipleOnly) }
    val blocks = remember(l.id) { CourseNotes.parse(l.notes) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.9f)).border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        if (v != null) {
            val nature = remember(v.explanation) { VariationNature.parse(v.explanation) }
            val gist = remember(v.explanation) { VariationNature.gistText(v.explanation) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(v.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (v.startSec != null) {
                    if (hasVideo) TextButton(onClick = { vm.seekToVariation(v) }) { Text("▶ ${CourseNotes.time(v.startSec)} 处讲解") }
                    else StatusPill("视频 ${CourseNotes.time(v.startSec)}–${CourseNotes.time(v.endSec)}", color = scheme.tertiary)
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (nature != VariationNature.UNKNOWN) {
                    StatusPill("${nature.badge} ${nature.shortLabel}", color = variationNatureColor(nature))
                }
                StatusPill("全线 ${v.line.moves.size} 步", color = scheme.primary)
                if (v.branchPly > 0) StatusPill("第 ${v.branchPly + 1} 步分支", color = scheme.tertiary)
                StatusPill(
                    v.verificationLabel,
                    color = when (v.verification) {
                        "video" -> scheme.primary
                        "transcript" -> scheme.tertiary
                        else -> scheme.error
                    },
                )
            }
            gist.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (v.verification == "inferred" || v.verification == "review") {
                Text(
                    "提示：标有【推】/【待核】的局部着法来自转录与棋规补全，可对照视频画面校验。",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            v.quote?.takeIf { it.isNotBlank() }?.let { q ->
                val cleaned = remember(q) { CourseTranscriptSanitizer.sanitize(q) }
                if (cleaned.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(ink.copy(alpha = 0.7f)))
                        Spacer(Modifier.width(8.dp))
                        Text("黄老师原话：$cleaned", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (v.branchPly > 0 && vm.ply != 0) {
                    AssistChip(onClick = { vm.goTo(0) }, label = { Text("从第 1 步看") })
                }
                AssistChip(onClick = { vm.saveOpening(Side.RED) }, label = { Text("收录盲背·红") })
                AssistChip(onClick = { vm.saveOpening(Side.BLACK) }, label = { Text("收录盲背·黑") })
                AssistChip(onClick = onOpenTree, label = { Text("星图延伸") })
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isPrincipleOnly) "第${l.number}讲 · 布局心法精讲" else "第${l.number}讲讲义",
                style = MaterialTheme.typography.titleSmall,
                color = ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (isPrincipleOnly) {
                StatusPill("原理课 · 自由摆子", color = scheme.tertiary)
            }
        }
        Spacer(Modifier.height(4.dp))
        val previewLimit = if (isPrincipleOnly) 8 else 4
        val shown = if (expanded || blocks.size <= previewLimit) blocks else blocks.take(previewLimit)
        shown.forEach { NoteBlockView(it) }
        if (blocks.size > previewLimit) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起讲义" else "展开全部讲义（${blocks.size} 段）") }
        }
    }
}

@Composable
internal fun NoteBlockView(b: NoteBlock) {
    val scheme = MaterialTheme.colorScheme
    when (b) {
        is NoteBlock.Heading -> Text(
            b.text, style = if (b.level <= 2) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
        )
        is NoteBlock.Paragraph -> Text(rich(b.text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
        is NoteBlock.Bullet -> Row(Modifier.padding(vertical = 2.dp)) {
            Text("• ", style = MaterialTheme.typography.bodyMedium, color = redSideAccent())
            Text(rich(b.text), style = MaterialTheme.typography.bodyMedium)
        }
        is NoteBlock.Code -> Text(
            b.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp))
                .background(scheme.surfaceContainerHighest).padding(10.dp),
        )
    }
}

private fun rich(text: String): AnnotatedString = buildAnnotatedString {
    for ((s, bold) in CourseNotes.boldSpans(text)) {
        if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(s) } else append(s)
    }
}

// ---------------------------------------------------------------------- 课程目录

/** 课程目录：按章分组，显示编号、变化数、视频是否就绪、已学标记；末尾是进阶名局库入口。 */
@Composable
internal fun CourseLibraryPane(
    vm: StudyViewModel,
    watched: Set<String>,
    folderChosen: Boolean,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onOpen: (CourseLesson) -> Unit,
    onOpenMasters: () -> Unit,
) {
    val lessons = vm.courseLessons
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val chapters = remember(lessons) { lessons.groupBy { it.chapter }.toList() }
    LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            val done = lessons.count { it.id in watched }
            val matched = lessons.count { vm.videoFor(it) != null }
            Column(
                Modifier.fillMaxWidth().padding(14.dp).clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainer)
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp)).padding(14.dp),
            ) {
                Text(lessons.firstOrNull()?.course ?: "视频课程", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${lessons.size} 讲 · ${chapters.size} 章 · 带逐着变化 ${lessons.count { it.variationCount > 0 }} 讲 · 已学 $done/${lessons.size}",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (lessons.isEmpty()) 0f else done.toFloat() / lessons.size },
                    modifier = Modifier.fillMaxWidth(),
                    color = scheme.primary,
                    trackColor = scheme.onSurface.copy(alpha = 0.12f),
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(10.dp))
                when {
                    vm.videoScanning -> Text("正在扫描视频文件…", style = MaterialTheme.typography.bodySmall)
                    matched > 0 -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("视频可播放 $matched/${lessons.size} 讲", style = MaterialTheme.typography.bodyMedium, color = scheme.primary, modifier = Modifier.weight(1f))
                            TextButton(onClick = onRescan) { Text("重新扫描") }
                            TextButton(onClick = onPickFolder) { Text("更换") }
                        }
                        vm.videoFolderError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
                    }
                    else -> {
                        vm.videoFolderError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
                        Text(
                            "视频（约 2.7 GB）不打包进 App：把课程文件夹拷到手机（例如 Movies/布局一点通），在这里选择该文件夹，" +
                                "按文件名开头的编号自动对应到各讲。没有视频也可以看讲义、摆变化。",
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = onPickFolder) { Text(if (folderChosen) "重新选择视频文件夹" else "选择视频文件夹") }
                    }
                }
            }
        }
        chapters.forEachIndexed { ci, (chapter, list) ->
            item(key = "ch-$chapter") {
                Text(
                    "第${ci + 1}章 · $chapter", style = MaterialTheme.typography.labelLarge, color = ink, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 4.dp),
                )
            }
            items(list, key = { it.id }) { l ->
                LessonRow(
                    l, current = vm.lesson?.id == l.id, watched = l.id in watched, hasVideo = vm.videoFor(l) != null,
                    unsupported = vm.videoUnsupported(l), onClick = { onOpen(l) },
                )
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp)) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onOpenMasters, modifier = Modifier.fillMaxWidth()) {
                    Icon(StudyIcons.Library, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("进阶 · 名局库（2,400 局）")
                }
                Text(
                    "布局学扎实之后，再来研究大师实战谱。",
                    style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun LessonRow(l: CourseLesson, current: Boolean, watched: Boolean, hasVideo: Boolean, unsupported: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .background(if (current) scheme.primary.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (watched) ink.copy(alpha = 0.16f) else scheme.surfaceContainerHighest)
                .border(1.dp, if (watched) ink else scheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(l.number, fontSize = if (l.number.length > 2) 11.sp else 14.sp, fontWeight = FontWeight.Bold, color = if (watched) ink else scheme.onSurface) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(l.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    l.subtitle,
                    if (l.variationCount > 0) "逐着变化 ${l.variationCount} 条" else "原理讲解",
                    if (hasVideo) "视频 ✓" else if (unsupported) "视频格式不支持" else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (watched) Icon(YiJieIcons.Check, "已学", tint = ink, modifier = Modifier.size(20.dp))
    }
}
