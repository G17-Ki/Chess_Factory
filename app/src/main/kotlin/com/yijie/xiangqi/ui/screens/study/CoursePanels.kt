package com.yijie.xiangqi.ui.screens.study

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent

/**
 * 课程条（固定在打谱台抬头下方）：本讲视频 + 单行紧凑讲次控制（36dp）+ 逐着变化横滑胶囊。
 */
@Composable
internal fun CourseBar(
    vm: StudyViewModel,
    controller: CourseVideoController?,
    showVideo: Boolean,
    onToggleVideo: () -> Unit,
    folderChosen: Boolean,
    watched: Boolean,
    onPickFolder: () -> Unit,
    videoMaxHeight: Dp,
) {
    val l = vm.lesson ?: return
    val scheme = MaterialTheme.colorScheme
    val videoExpanded = controller != null && showVideo
    Column(Modifier.fillMaxWidth()) {
        if (videoExpanded) key(controller!!.uri) { CourseVideoPlayer(controller, videoMaxHeight) }
        Row(
            Modifier
                .fillMaxWidth()
                .height(if (videoExpanded) 30.dp else 36.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val idx = vm.courseLessons.indexOfFirst { it.id == l.id }
            CompactBarPill(
                text = "‹ 上一讲",
                enabled = idx > 0,
                onClick = { vm.nextLesson(-1) },
            )
            Spacer(Modifier.weight(1f))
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
                text = if (watched) "已学 ✓" else "标记已学",
                selected = watched,
                onClick = { vm.setWatched(l.id, !watched) },
            )
            CompactBarPill(
                text = "下一讲 ›",
                enabled = idx in 0 until vm.courseLessons.size - 1,
                onClick = { vm.nextLesson(1) },
            )
        }
        if (vm.lessonVars.isNotEmpty()) {
            val rowState = rememberLazyListState()
            val selectedIdx = vm.lessonVars.indexOfFirst { it.id == vm.currentVar?.id }
            LaunchedEffect(l.id, selectedIdx) {
                if (selectedIdx >= 0) rowState.animateScrollToItem(selectedIdx)
            }
            LazyRow(
                state = rowState,
                modifier = Modifier.fillMaxWidth().padding(bottom = if (videoExpanded) 2.dp else 4.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(vm.lessonVars, key = { _, v -> v.id }) { i, v ->
                    val on = vm.currentVar?.id == v.id
                    val shape = RoundedCornerShape(50)
                    Box(
                        Modifier
                            .height(if (videoExpanded) 24.dp else 32.dp)
                            .clip(shape)
                            .background(if (on) scheme.primary.copy(alpha = 0.16f) else scheme.surfaceContainerHigh.copy(alpha = 0.7f))
                            .border(1.dp, if (on) scheme.primary else scheme.outlineVariant.copy(alpha = 0.6f), shape)
                            .clickable { vm.selectVariation(v, seek = controller != null) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${i + 1}. ${v.title} · ${v.line.moves.size}步" + (v.startSec?.let { " · ${CourseNotes.time(it)}" } ?: ""),
                            fontSize = 11.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) scheme.primary else scheme.onSurface,
                            maxLines = 1,
                        )
                    }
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
            .height(24.dp)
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
        )
    }
}

/** 本条变化的讲解原话 + 本讲讲义（可折叠）。 */
@Composable
internal fun CourseNotesPanel(
    vm: StudyViewModel,
    hasVideo: Boolean,
    onOpenTree: () -> Unit = {},
) {
    val l = vm.lesson ?: return
    val scheme = MaterialTheme.colorScheme
    val ink = redSideAccent()
    var expanded by rememberSaveable(l.id) { mutableStateOf(false) }
    val blocks = remember(l.id) { CourseNotes.parse(l.notes) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.9f)).border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        val v = vm.currentVar
        if (v != null) {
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
                StatusPill("全线 ${v.line.moves.size} 步", color = scheme.primary)
                if (v.branchPly > 0) StatusPill("第 ${v.branchPly} 步分支", color = scheme.tertiary)
                StatusPill(
                    v.verificationLabel,
                    color = when (v.verification) {
                        "video" -> scheme.primary
                        "transcript" -> scheme.tertiary
                        else -> scheme.error
                    },
                )
            }
            v.explanation?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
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
        } else {
            Text(
                "本讲是原理 / 概述课，没有逐着变化：边看视频边在棋盘上自由走子，走出的着法可在“更多”里存入我的棋谱。",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
        Text("第${l.number}讲讲义", style = MaterialTheme.typography.titleSmall, color = ink)
        Spacer(Modifier.height(4.dp))
        val shown = if (expanded || blocks.size <= 6) blocks else blocks.take(6)
        shown.forEach { NoteBlockView(it) }
        if (blocks.size > 6) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起讲义" else "展开全部讲义（${blocks.size} 段）") }
        }
    }
}

@Composable
private fun NoteBlockView(b: NoteBlock) {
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
                LinearProgressIndicator(progress = { if (lessons.isEmpty()) 0f else done.toFloat() / lessons.size },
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
            .background(if (current) scheme.primary.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent)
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
