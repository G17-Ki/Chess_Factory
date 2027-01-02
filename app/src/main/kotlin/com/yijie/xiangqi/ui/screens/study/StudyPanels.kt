package com.yijie.xiangqi.ui.screens.study

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.coach.CoachSource
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.analysis.SideStats
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CourseNotesAnchor
import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.training.explain.CourseTranscriptSanitizer
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.training.explain.StepNoteSource
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.board.BadgeStyle
import com.yijie.xiangqi.ui.board.EvalGraph
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.blackSideAccent
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlin.math.abs
import kotlin.math.roundToInt

/** 红方视角 cp → “红优 1.35” 之类的简短文本。 */
internal fun evalText(redCp: Int?): String = when {
    redCp == null -> "—"
    abs(redCp) >= 1900 -> if (redCp > 0) "红方胜势" else "黑方胜势"
    abs(redCp) < 20 -> "均势"
    redCp > 0 -> "红优 %.2f".format(redCp / 100.0)
    else -> "黑优 %.2f".format(-redCp / 100.0)
}

/** 走子方视角 cp → “+35 分”。 */
internal fun cpText(cp: Int?): String = when {
    cp == null -> "—"
    cp >= 1900 -> "杀棋"
    cp <= -1900 -> "被杀"
    cp > 0 -> "+$cp 分"
    else -> "$cp 分"
}

/** 一条 PV 转中文（遇非法着法截断）。 */
internal fun pvChinese(pos: Position, pv: List<String>, max: Int = 6): String {
    val p = pos.copy()
    val out = ArrayList<String>()
    for (s in pv.take(max)) {
        val m = Move.parseOrNull(s) ?: break
        if (!p.isLegal(m)) break
        out += Notation.toChinese(p, m)
        p.makeMove(m)
    }
    return out.joinToString(" ")
}

@Composable
internal fun BadgeChip(badge: MoveBadge, modifier: Modifier = Modifier, count: Int? = null) {
    val c = BadgeStyle.color(badge)
    Row(
        modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.15f)).border(1.dp, c.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(badge.symbol, color = c, fontWeight = FontWeight.Black, fontSize = 12.sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(3.dp))
        Text(badge.label + (count?.let { " $it" } ?: ""), color = c, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

// ---------------------------------------------------------------------- 当前着法

@Composable
internal fun CurrentMovePanel(
    vm: StudyViewModel,
    liveLines: List<PvInfo>,
    arrowsOn: Boolean,
    onToggleArrows: () -> Unit,
    expandPv: Boolean,
    onToggleExpandPv: () -> Unit,
    branchSnapshot: PlyBranchSnapshot? = null,
    isDeviatingPly: Boolean = false,
    atCourseForkMouth: Boolean = false,
    courseArrowMode: CourseArrowMode = CourseArrowMode.COURSE,
    onToggleCourseArrowMode: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val prefs = LocalAppPreferences.current
    val proMode = prefs.proMode
    val tone = prefs.coachTone
    val crimson = redSideAccent()
    val isLight = scheme.surface.luminance() > 0.5f
    val basisColor = if (isLight) Color(0xFF1B7A57) else Color(0xFF4CD4A0)
    val r = vm.record
    val ply = vm.ply
    val g = vm.game
    val report = vm.report
    val pa = report?.plies?.getOrNull(ply - 1)
    val ev = vm.evalCurve()
    val activeLesson = vm.lesson
    val activeVar = vm.currentVar

    val rawComment = if (!vm.branched) g?.comments?.get(ply) else null
    val parsedNote = remember(rawComment) { CourseStepNote.parse(rawComment) }
    val useAuthoritativeCourseNote = activeLesson != null && !vm.branched && report == null &&
        ply > 0 && parsedNote != null && parsedNote.source != StepNoteSource.PLAIN
    val isCourseStartOverview = activeLesson != null && !vm.branched && report == null &&
        ply == 0 && activeVar != null

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.92f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        // 顶部主标题行：步序招法 + 来源胶囊 + 性质胶囊（仅分叉拐点步或开局） + 局势简标
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                when {
                    isCourseStartOverview -> activeVar?.title ?: "开局局面"
                    ply == 0 -> "开局局面"
                    else -> r.label(ply)
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (useAuthoritativeCourseNote) {
                val isVoice = parsedNote!!.source == StepNoteSource.ORIGINAL_VOICE
                StatusPill(
                    if (isVoice) "黄丹青原声" else "开局承接",
                    color = if (isVoice) crimson else basisColor,
                )
                if (isDeviatingPly && activeVar != null) {
                    val nat = remember(activeVar.explanation) { VariationNature.parse(activeVar.explanation) }
                    if (nat != VariationNature.UNKNOWN) {
                        StatusPill("${nat.badge}${nat.shortLabel}", color = variationNatureColor(nat))
                    }
                }
            } else if (isCourseStartOverview) {
                val nat = remember(activeVar!!.explanation) { VariationNature.parse(activeVar.explanation) }
                if (nat != VariationNature.UNKNOWN) {
                    StatusPill("${nat.badge} ${nat.shortLabel}", color = variationNatureColor(nat))
                }
            }
            pa?.let { BadgeChip(it.badge) }
            val redCp = ev.getOrNull(ply)
            val evalLabel = if (proMode) {
                evalText(redCp)
            } else {
                when {
                    redCp == null -> null
                    abs(redCp) >= 1200 -> if (redCp > 0) "红胜势" else "黑胜势"
                    abs(redCp) >= 250 -> if (redCp > 0) "红大优" else "黑大优"
                    abs(redCp) >= 80 -> if (redCp > 0) "红占先" else "黑占先"
                    else -> "均势"
                }
            }
            if (evalLabel != null && (proMode || !useAuthoritativeCourseNote)) {
                Text(evalLabel, style = MaterialTheme.typography.labelLarge, color = scheme.primary, maxLines = 1)
            }
        }

        if (pa != null && proMode) {
            val before = r.positionAt(ply - 1)
            val best = pa.bestMove?.takeIf { it != pa.move && before.isLegal(it) }
            Text(
                buildString {
                    append("准确率 ${pa.accuracy.roundToInt()}%")
                    if (pa.cpLoss > 0) append(" · 损失 ${pa.cpLoss} 分")
                    if (pa.winDrop >= 0.02) append(" · 胜率 −${(pa.winDrop * 100).roundToInt()}%")
                    if (best != null) append(" · 引擎推荐 ${Notation.toChinese(before, best)}")
                },
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
        }

        when {
            // 场景 A：课程主线步命中回灌双层精讲（单一权威解说，严禁与 CoachNarrator / CourseNotesAnchor 叠床架屋）
            useAuthoritativeCourseNote -> {
                val note = parsedNote!!
                Spacer(Modifier.height(6.dp))
                Text(
                    note.summary,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                )
                val detail = note.detail?.takeIf { it.isNotBlank() && it != note.summary }
                if (detail != null) {
                    var expandDetail by remember(vm.game?.key, ply, proMode) { mutableStateOf(proMode) }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(scheme.primary.copy(alpha = 0.09f))
                            .clickable { expandDetail = !expandDetail }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (expandDetail) "收起详细棋理与后续步骤 ▴" else "展开详细棋理与后续步骤 ▾",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.primary,
                        )
                    }
                    if (expandDetail) {
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(scheme.surfaceContainerHigh.copy(alpha = 0.65f))
                                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurface,
                                lineHeight = 20.sp,
                            )
                        }
                    }
                }
                val lightMotifs = remember(r, ply) {
                    runCatching {
                        MotifExplainer.explain(
                            r.positionAt(ply - 1),
                            r.moves[ply - 1],
                            EngineContext(plannedMoves = r.moves.drop(ply).take(4), ply = ply),
                        ).motifs.take(3)
                    }.getOrDefault(emptyList())
                }
                if (lightMotifs.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        lightMotifs.forEach { StatusPill(it.motif.label, color = scheme.tertiary) }
                    }
                }
            }

            // 场景 B：课程开局局面（ply == 0）直接亮出本变性质要旨 + 精校版黄老师原话 + 开局分叉提示
            isCourseStartOverview -> {
                val v = activeVar!!
                val gist = remember(v.explanation) { VariationNature.gistText(v.explanation) }
                if (gist.isNotBlank() && gist != v.title.trim()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        gist,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                }
                val cleanedQuote = remember(v.quote) { v.quote?.let(CourseTranscriptSanitizer::sanitize).orEmpty() }
                if (cleanedQuote.isNotBlank()) {
                    var expandQuote by remember(v.id, proMode) { mutableStateOf(proMode) }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clickable { expandQuote = !expandQuote },
                    ) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(crimson.copy(alpha = 0.72f)))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "黄老师原话：$cleanedQuote",
                                style = MaterialTheme.typography.bodySmall,
                                fontStyle = FontStyle.Italic,
                                color = scheme.onSurfaceVariant,
                                lineHeight = 19.sp,
                                maxLines = if (expandQuote) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cleanedQuote.length > 72) {
                                Text(
                                    if (expandQuote) "收起原话 ▴" else "展开原话 ▾",
                                    fontSize = 11.sp,
                                    color = scheme.primary,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
                val openForkCnt = branchSnapshot?.nextBranches?.size ?: 0
                if (openForkCnt >= 2) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "开局有 $openForkCnt 种课程变招，点上方变招胶囊或棋盘箭头即刻步入学习。",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary,
                    )
                }
            }

            // 场景 C：自由变着 / 非课程棋局 / 已跑全盘复盘 → 沿用 CoachNarrator + OpeningIntentExplainer
            else -> {
                if (parsedNote != null && parsedNote.source == StepNoteSource.PLAIN) {
                    Spacer(Modifier.height(6.dp))
                    Text("棋谱注释：${parsedNote.summary}", style = MaterialTheme.typography.bodyMedium)
                }
                val anchoredNotes = remember(activeLesson?.id, r.notation, activeVar?.branchPly, vm.branched) {
                    if (activeLesson != null && !vm.branched && report == null) {
                        CourseNotesAnchor.anchor(
                            notes = activeLesson.notes,
                            chineseMoves = r.notation,
                            branchPly = activeVar?.branchPly ?: 0,
                            startSide = r.start.sideToMove,
                        )
                    } else {
                        emptyMap()
                    }
                }
                val anchoredNote = anchoredNotes[ply]
                var expandNote by remember(activeLesson?.id, ply) { mutableStateOf(false) }

                val coach = remember(r, ply, report, tone, proMode, anchoredNote?.text) {
                    when {
                        ply <= 0 || ply > r.size -> null
                        report != null && ply <= report.plies.size -> CoachNarrator.narratePly(report, ply - 1, tone, proMode)
                        else -> runCatching {
                            val planned = r.moves.drop(ply).take(5)
                            CoachNarrator.narrateMove(
                                before = r.positionAt(ply - 1),
                                move = r.moves[ply - 1],
                                badge = null,
                                ctx = EngineContext(
                                    plannedMoves = planned,
                                    ply = ply,
                                    anchoredNote = anchoredNote?.text,
                                ),
                                tone = tone,
                                proMode = proMode,
                            )
                        }.getOrNull()
                    }
                }
                if (coach != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        coach.headline,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (coach.isAlert || coach.isHighlight) crimson else scheme.tertiary,
                    )
                    if (coach.body.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(coach.body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface, lineHeight = 21.sp)
                    }
                    if (coach.motifs.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            coach.motifs.take(4).forEach { StatusPill(it.motif.label, color = if (coach.isAlert) crimson else scheme.tertiary) }
                        }
                    }
                    if (anchoredNote != null) {
                        Spacer(Modifier.height(8.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(crimson.copy(alpha = 0.07f))
                                .border(1.dp, crimson.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                                .clickable { expandNote = !expandNote }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (anchoredNote.heading.isNotBlank()) "黄老师讲义要点 · ${anchoredNote.heading}" else "黄老师讲义要点",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = crimson,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (anchoredNote.text.length > 52) {
                                    Text(
                                        if (expandNote) "收起" else "展开",
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                anchoredNote.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurface,
                                lineHeight = 19.sp,
                                maxLines = if (expandNote) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else if (ply == 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "左右滑动棋盘、按音量键或拖动底部时间轴翻步；在任意一步落子即可开辟变着研究。",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 引擎辅助栏：Pro 模式默认展开多变，标准模式折叠；在课程分叉口 + (Pro/展开多变) 时提供 课程箭头｜引擎箭头 切换
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                if (proMode) "引擎多变" else "引擎辅助",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
            if (atCourseForkMouth && (proMode || expandPv) && arrowsOn) {
                FilterChip(
                    selected = courseArrowMode == CourseArrowMode.COURSE,
                    onClick = onToggleCourseArrowMode,
                    label = {
                        Text(
                            if (courseArrowMode == CourseArrowMode.COURSE) "课程箭头" else "引擎箭头",
                            fontSize = 11.sp,
                        )
                    },
                )
            }
            if (!proMode) {
                FilterChip(
                    selected = expandPv,
                    onClick = onToggleExpandPv,
                    label = { Text(if (expandPv) "收起多变" else "展开引擎多变", fontSize = 11.sp) },
                )
            }
            FilterChip(
                selected = arrowsOn,
                onClick = onToggleArrows,
                label = { Text(if (arrowsOn) "箭头 开" else "箭头 关", fontSize = 11.sp) },
            )
        }
        if (proMode || expandPv) {
            val pos = r.positionAt(ply)
            val lines = liveLines.ifEmpty { vm.cachedLines(pos) }.sortedBy { it.multipv }
            if (!arrowsOn) {
                Text("已关闭实时分析。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            } else if (lines.isEmpty()) {
                Text(
                    if (vm.analysisRunning) "复盘进行中，完成后显示本步多变。" else if (pos.legalMoves().isEmpty()) "对局已结束。" else "引擎思考中…",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            } else {
                lines.take(3).forEachIndexed { i, l ->
                    val color = if (i == 0) Color(0xFF12A37A) else Color(0xFF3D6FE0)
                    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(color))
                        Spacer(Modifier.width(6.dp))
                        val stmCp = l.score.toCp()
                        val red = if (pos.sideToMove == Side.RED) stmCp else -stmCp
                        Text(
                            pvChinese(pos, l.pv),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            (if (l.score.isMate) "杀 ${l.score.mate}" else evalText(clampCp(red))) + " · d${l.depth}",
                            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- 复盘报告

@Composable
internal fun ReportPanel(
    vm: StudyViewModel,
    defaultSide: Side,
    onSelectPly: (Int) -> Unit,
    onOpenCourseVideo: (CourseOffBook) -> Unit,
    onPracticeCourseVar: (CourseOffBook) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val prefs = LocalAppPreferences.current
    val report = vm.report
    val g = vm.game
    val evals = vm.evalCurve()
    val turning = vm.turningPoints()
    val offBook = vm.courseOffBook
    var selectedSide by remember(vm.game?.key, g?.userSide, defaultSide) { mutableStateOf(g?.userSide ?: defaultSide) }
    var sharePayload by remember { mutableStateOf<SharePosterPayload?>(null) }
    val diagSide = selectedSide
    SectionCard(if (prefs.proMode) "专业复盘报告" else "私教复盘诊断") {
        // 顶部 C 位：一句话病根 + 显性红/黑视角切换 + 明日处方直达
        if (report != null) {
            val diag = remember(report, diagSide, offBook?.deviationPly, prefs.coachTone, prefs.proMode) {
                CoachNarrator.diagnoseGame(
                    report = report,
                    userSide = diagSide,
                    offBookPly = offBook?.deviationPly,
                    offBookName = offBook?.hit?.lessonTitle,
                    tone = prefs.coachTone,
                    proMode = prefs.proMode,
                )
            }
            val crimson = redSideAccent()
            val accent = if (diag.fatalPly != null) crimson else Color(0xFF3E8A68)
            val saved = vm.reportMistakeSaved[diagSide]
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.09f))
                    .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill("私教诊断 · ${prefs.coachTone.shortLabel}", color = accent)
                    Spacer(Modifier.weight(1f))
                    SideSwitchChip("我执红", selected = diagSide == Side.RED, accent = crimson) { selectedSide = Side.RED }
                    SideSwitchChip("我执黑", selected = diagSide == Side.BLACK, accent = scheme.onSurface) { selectedSide = Side.BLACK }
                }
                Text(diag.headline, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = scheme.onSurface, lineHeight = 21.sp)
                Text(diag.body, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, lineHeight = 19.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val fatalPly = diag.fatalPly
                    if (fatalPly != null) {
                        FilledTonalButton(onClick = { onSelectPly(fatalPly) }, modifier = Modifier.weight(1f)) {
                            Text("直达头号失误", maxLines = 1)
                        }
                    }
                    val totalBad = diag.blunderCount + diag.mistakeCount
                    if (totalBad > 0) {
                        OutlinedButton(
                            onClick = { vm.collectReportMistakes(diagSide) },
                            enabled = !vm.reportMistakeSaving && saved == null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (saved != null) "✓ 已收错题" else "收错题($totalBad)", maxLines = 1)
                        }
                    } else if (offBook != null) {
                        OutlinedButton(onClick = { onPracticeCourseVar(offBook) }, modifier = Modifier.weight(1f)) {
                            Text("去补脱谱开局", maxLines = 1)
                        }
                    }
                }
                // 显性「记为我的对局」持久认领栏（仅对个人/外部导入对局显示，名局/课程/打谱严禁展示）
                if (g != null && g.canClaimAsMine && !vm.branched) {
                    val alreadyClaimedSame = g.userSide == diagSide
                    val sideName = if (diagSide == Side.RED) "执红" else "执黑"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (alreadyClaimedSame) Color(0xFF3E8A68).copy(alpha = 0.12f)
                                else scheme.surface.copy(alpha = 0.72f),
                            )
                            .border(
                                1.dp,
                                if (alreadyClaimedSame) Color(0xFF3E8A68).copy(alpha = 0.45f)
                                else scheme.outlineVariant.copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (alreadyClaimedSame) "✓ 已记为我的对局（$sideName）"
                                else "记为我的对局（$sideName）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (alreadyClaimedSame) Color(0xFF3E8A68) else scheme.onSurface,
                            )
                            Text(
                                if (alreadyClaimedSame) "已计入「段位成长 · 跨盘涨棋体检」与复仇队列"
                                else "持久化执方，同步纳入涨棋趋势曲线与首页复仇战",
                                fontSize = 10.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!alreadyClaimedSame) {
                            FilledTonalButton(
                                onClick = { vm.claimGameAsMine(diagSide) },
                                enabled = !vm.claimingGameSide,
                            ) {
                                Text(if (vm.claimingGameSide) "保存中…" else "确认记入", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        EvalGraph(
            evals = evals,
            currentPly = vm.ply,
            modifier = Modifier.height(84.dp),
            turningPoints = turning,
            onSelectPly = onSelectPly,
        )
        Text(
            when {
                report != null -> "点击曲线任意处跳转；金色菱形为胜负手。"
                vm.analysisRunning -> "曲线随分析逐步绘制，可随时离开，回来后继续。"
                g?.presetEvals != null && !vm.branched -> "曲线为名局库预计算评估；一键复盘可得逐步徽章、准确率与段位表现。"
                else -> "尚未复盘。"
            },
            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
        )
        if (turning.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (turning.size > 1) {
                    AssistChip(
                        onClick = { TurningPoints.previous(turning, vm.ply)?.let(onSelectPly) },
                        label = { Text("◀ 上一个") },
                    )
                    AssistChip(
                        onClick = { TurningPoints.next(turning, vm.ply)?.let(onSelectPly) },
                        label = { Text("下一个 ▶") },
                    )
                }
                turning.forEach { t ->
                    val badge = report?.plies?.getOrNull(t - 1)?.badge
                    AssistChip(
                        onClick = { onSelectPly(t) },
                        label = { Text("胜负手 · ${vm.record.label(t)}" + (badge?.let { " ${it.symbol}" } ?: "")) },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            vm.analysisRunning -> {
                val total = vm.analysisTotal.coerceAtLeast(1)
                LinearProgressIndicator(progress = { vm.analysisDone / total.toFloat() }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Pikafish 复盘中 ${vm.analysisDone}/$total", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.toggleAnalysis() }) { Text("取消") }
                }
            }
            report == null -> {
                vm.analysisError?.let { Text("复盘失败：$it", color = scheme.error, style = MaterialTheme.typography.bodySmall) }
                Button(onClick = { vm.toggleAnalysis() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = vm.record.size > 0) {
                    Icon(StudyIcons.Analyze, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
                    Text("一键全盘复盘（后台运行）")
                }
            }
            else -> {
                ReportSummary(report, g)
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = {
                        sharePayload = SharePosterPayload.fromReviewReport(
                            report = report,
                            userSide = diagSide,
                            title = g?.title ?: "全盘复盘战报",
                            redPlayer = g?.redName,
                            blackPlayer = g?.blackName,
                            result = g?.result ?: "*",
                            tone = prefs.coachTone,
                            proMode = prefs.proMode,
                            offBookPly = offBook?.deviationPly,
                            offBookName = offBook?.hit?.lessonTitle,
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                ) {
                    Icon(YiJieIcons.Share, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("生成新中式复盘战报图", maxLines = 1)
                }
                Spacer(Modifier.height(10.dp))
                ReportMistakeCapture(vm, report, selectedSide = selectedSide, onSelectSide = { selectedSide = it })
            }
        }
        if (offBook != null) {
            Spacer(Modifier.height(10.dp))
            CourseOffBookCard(
                offBook = offBook,
                onJumpPly = { onSelectPly(offBook.deviationPly) },
                onWatchVideo = { onOpenCourseVideo(offBook) },
                onPractice = { onPracticeCourseVar(offBook) },
            )
        }
    }
    sharePayload?.let { payload ->
        SharePosterSheet(payload = payload, onDismiss = { sharePayload = null })
    }
}

@Composable
private fun SideSwitchChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else scheme.surface.copy(alpha = 0.72f))
            .border(1.dp, if (selected) accent else scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ReportMistakeCapture(
    vm: StudyViewModel,
    report: GameReport,
    selectedSide: Side,
    onSelectSide: (Side) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val badCount = remember(report, selectedSide) {
        report.plies.count { it.mover == selectedSide && (it.badge == MoveBadge.MISTAKE || it.badge == MoveBadge.BLUNDER) }
    }
    val saved = vm.reportMistakeSaved[selectedSide]
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("复盘收错题", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            FilterChip(
                selected = selectedSide == Side.RED,
                onClick = { onSelectSide(Side.RED) },
                label = { Text("我执红") },
            )
            FilterChip(
                selected = selectedSide == Side.BLACK,
                onClick = { onSelectSide(Side.BLACK) },
                label = { Text("我执黑") },
            )
        }
        if (badCount > 0) {
            Button(
                onClick = { vm.collectReportMistakes(selectedSide) },
                enabled = !vm.reportMistakeSaving,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
            ) {
                Text(
                    when {
                        vm.reportMistakeSaving -> "正在收入错题本…"
                        saved != null -> "✓ 已收入错题本（新增 ${saved.created} / 已有 ${saved.existing}）"
                        else -> "将我方 $badCount 处 ?/?? 收入错题本"
                    },
                )
            }
        } else {
            Text(
                "${if (selectedSide == Side.RED) "红方" else "黑方"}本局 0 处 ?/?? 失误，发挥稳健！",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF3E8A68),
            )
        }
    }
}

@Composable
private fun CourseOffBookCard(
    offBook: CourseOffBook,
    onJumpPly: () -> Unit,
    onWatchVideo: () -> Unit,
    onPractice: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val hit = offBook.hit
    val roundNo = (offBook.deviationPly + 1) / 2
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ink.copy(alpha = 0.08f))
            .border(1.dp, ink.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("开局补课推荐", style = MaterialTheme.typography.titleSmall, color = ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            AssistChip(
                onClick = onJumpPly,
                label = { Text("跳到第 ${offBook.deviationPly} 步") },
            )
        }
        Text(
            buildString {
                append("第 $roundNo 回合")
                offBook.playedChinese?.let { append("（$it）") }
                append("起脱离《布局一点通》第 ${hit.lessonNumber} 讲 · ${hit.lessonTitle}（${hit.varTitle}）")
                offBook.expectedChinese?.let { append("；课程推荐：$it") }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onWatchVideo, modifier = Modifier.weight(1f)) {
                Text("看第${hit.lessonNumber}讲视频", maxLines = 1)
            }
            OutlinedButton(onClick = onPractice, modifier = Modifier.weight(1f)) {
                Text("去背这条变化", maxLines = 1)
            }
        }
    }
}

@Composable
private fun ReportSummary(r: GameReport, g: StudyGame?) {
    val matchup = g?.subtitle?.substringBefore(" · ")?.takeIf { " 对 " in it }
    val redName = matchup?.substringBefore(" 对 ")?.trim()?.takeIf { it.isNotBlank() && it.length <= 12 && it != "红方" }
    val blackName = matchup?.substringAfter(" 对 ")?.trim()?.takeIf { it.isNotBlank() && it.length <= 12 && it != "黑方" }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideCard("红方", redName, r.red, redSideAccent(), Modifier.weight(1f), g?.userSide == Side.RED)
        SideCard("黑方", blackName, r.black, blackSideAccent(), Modifier.weight(1f), g?.userSide == Side.BLACK)
    }
}

@Composable
private fun SideCard(side: String, name: String?, s: SideStats, ink: Color, modifier: Modifier, isUser: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val proMode = LocalAppPreferences.current.proMode
    val badTotal = (s.counts[MoveBadge.MISTAKE] ?: 0) + (s.counts[MoveBadge.BLUNDER] ?: 0)
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = 0.06f)).border(1.dp, ink.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(10.dp),
    ) {
        Text(side + (if (isUser) "（我）" else "") + (name?.let { " · $it" } ?: ""), color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Text("${s.accuracy.roundToInt()}%", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            if (proMode) "准确率 · 平均损失 ${s.acpl} 分" else if (badTotal == 0) "准确率 · 全盘稳健" else "准确率 · 关键失误 $badTotal 处",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text("本局表现：${s.performance.label}", style = MaterialTheme.typography.titleSmall, color = ink)
        Spacer(Modifier.height(6.dp))
        val counts = MoveBadge.entries.mapNotNull { b -> s.counts[b]?.takeIf { it > 0 }?.let { b to it } }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            counts.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { row.forEach { (b, n) -> BadgeChip(b, count = n) } }
            }
        }
    }
}

// ---------------------------------------------------------------------- AI 教练

@Composable
internal fun CoachPanel(vm: StudyViewModel) {
    val scheme = MaterialTheme.colorScheme
    var q by rememberSaveable { mutableStateOf("") }
    SectionCard("AI 教练") {
        Text(
            "教练长评结合本步引擎多变、本地棋理母题与整盘复盘摘要；配置了自带密钥（BYOK）则调用远程大模型，离线或未配置时自动使用本地讲解。",
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { vm.askCoach(null) }, enabled = !vm.coachBusy) { Text(if (vm.ply > 0) "教练长评本步" else "教练长评") }
            Spacer(Modifier.width(10.dp))
            if (vm.coachBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        vm.coachThread.forEach { (label, reply) ->
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 2)
                StatusPill(if (reply.source == CoachSource.REMOTE) "远程教练 · BYOK" else "本地讲解", color = if (reply.source == CoachSource.REMOTE) scheme.primary else scheme.tertiary)
            }
            reply.error?.let { Text("远程不可用（$it），已切换本地讲解", style = MaterialTheme.typography.labelSmall, color = scheme.error) }
            Text(reply.text, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text("追问：这步为什么不走…？") },
            )
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = { vm.askCoach(q); q = "" }, enabled = q.isNotBlank() && !vm.coachBusy) { Text("发送") }
        }
    }
}

// ---------------------------------------------------------------------- 猜招

@Composable
internal fun GuessPanel(vm: StudyViewModel) {
    val scheme = MaterialTheme.colorScheme
    val t = vm.tally
    val r = vm.record
    SectionCard("猜招打谱 · ${vm.guessSides.label}") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ScoreCell("吻合度", "${t.matchRate}%", Modifier.weight(1f))
            ScoreCell("命中大师", "${t.hits}/${t.attempts}", Modifier.weight(1f))
            ScoreCell("同引擎", "${t.engineHits}", Modifier.weight(1f))
            ScoreCell("平均损失", t.avgLoss?.let { "$it" } ?: "—", Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        when (val ph = vm.guessPhase) {
            is GuessPhase.Waiting -> when {
                vm.ply >= r.size -> {
                    Text("整局猜招完成！共猜 ${t.attempts} 手，命中大师 ${t.hits} 手，大师思路吻合度 ${t.matchRate}%。", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        OutlinedButton(onClick = { vm.goTo(0); vm.startGuess(vm.guessSides) }) { Text("从头再猜") }
                        TextButton(onClick = { vm.exitGuess() }) { Text("退出猜招") }
                    }
                }
                vm.isGuessTurn() -> Text(
                    "轮到${if (r.positionAt(vm.ply).sideToMove == Side.RED) "红" else "黑"}方（第 ${vm.ply + 1} 步）：大师的下一着已隐藏，请在棋盘上走出你的选择。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                else -> Text("对方应着中…", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            is GuessPhase.Evaluating -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("引擎比对“你 vs 大师 vs 引擎一选”…", style = MaterialTheme.typography.bodyMedium)
            }
            is GuessPhase.Result -> {
                val revealReason = remember(vm.game?.key, ph.outcome.ply, vm.lesson?.id) {
                    if (vm.lesson != null) CourseStepNote.parse(vm.game?.comments?.get(ph.outcome.ply))?.summary else null
                }
                GuessResult(ph.outcome, revealReason)
            }
        }
    }
}

@Composable
private fun ScoreCell(label: String, value: String, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(scheme.surfaceVariant.copy(alpha = 0.6f)).padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun GuessResult(o: GuessOutcome, revealReason: String? = null) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalBoardPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (!o.revealed) CompareRow("你的选招", o.userChinese, cpText(o.userCp), Color(0xFFE0485A), o.matchedMaster || o.matchedEngine)
            CompareRow("大师选招", o.masterChinese, cpText(o.masterCp), Color(0xFF12A37A), false)
            if (o.engineChinese != null) CompareRow("引擎一选", o.engineChinese, cpText(o.bestCp), Color(0xFF3D6FE0), false)
        }
        if (!o.revealed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(start = 8.dp)) {
                Text("${o.similarity}%", fontSize = 24.sp, fontWeight = FontWeight.Black, color = if (o.similarity >= 80) Color(0xFF3C9A4E) else palette.redInk)
                Text("吻合度", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    Text(o.comment, style = MaterialTheme.typography.bodySmall)
    if (!revealReason.isNullOrBlank()) {
        Spacer(Modifier.height(3.dp))
        Text(
            "大师走此着原因：$revealReason",
            style = MaterialTheme.typography.bodySmall,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.primary,
        )
    }
    Spacer(Modifier.height(2.dp))
    Text("棋盘箭头：绿 = 大师 · 蓝 = 引擎 · 红 = 你", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
}

@Composable
private fun CompareRow(label: String, move: String, score: String, color: Color, tick: Boolean) {
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(64.dp))
        Text(move + if (tick) " ✓" else "", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(score, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 猜招模式下的底部操作条（替代播放控制）。 */
@Composable
internal fun GuessControls(vm: StudyViewModel) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(onClick = { vm.exitGuess() }, modifier = Modifier.heightIn(min = 52.dp)) { Text("退出") }
        when (vm.guessPhase) {
            is GuessPhase.Result -> Button(onClick = { vm.continueGuess() }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Icon(YiJieIcons.Next, null); Spacer(Modifier.width(6.dp)); Text("走出大师着法，继续")
            }
            is GuessPhase.Evaluating -> Button(onClick = {}, enabled = false, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("比对中…") }
            GuessPhase.Waiting -> FilledTonalButton(
                onClick = { vm.revealGuess() }, enabled = vm.isGuessTurn(),
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) { Text("想不出？揭晓大师着法", textAlign = TextAlign.Center) }
        }
    }
}

/** 选择猜哪一方。 */
@Composable
internal fun GuessSidePicker(onPick: (GuessSides) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("猜招打谱") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("隐藏大师的下一着，由你来走；引擎实时比对“你 vs 大师 vs 引擎一选”，给出吻合度与分差点评。", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                GuessSides.entries.forEach { s ->
                    Text(
                        s.label,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(s) }.padding(vertical = 12.dp, horizontal = 8.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
