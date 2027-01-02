package com.yijie.xiangqi.ui.screens.traps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.WdlBar
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.HighlightSealOverlay
import com.yijie.xiangqi.ui.components.InfoLine
import com.yijie.xiangqi.ui.components.SealEvent
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 高压实战诱导训练。 */
@Composable
internal fun TrapDrill(vm: TrapLabViewModel, modifier: Modifier = Modifier) {
    val session = vm.session
    val c = vm.controller
    if (session == null) {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    if (session.finished || c == null) {
        SessionSummary(vm, session, modifier)
        return
    }
    DrillBoard(vm, session, c, modifier)
}

@Composable
private fun DrillBoard(vm: TrapLabViewModel, session: DrillSession, c: DrillController, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val crimson = cinnabar()
    val graph = LocalDataGraph.current
    val feedback = LocalGameFeedback.current
    val scope = rememberCoroutineScope()
    val engine = remember(graph) { EngineDrillEngine(graph.engine) { runCatching { graph.knowledge().graph }.getOrNull() } }
    val settings by vm.settings.collectAsState()
    var remaining by remember(c) { mutableLongStateOf(c.timeLimitMs) }
    var live by remember(c) { mutableStateOf(false) }
    var sealEvent by remember(c) { mutableStateOf<SealEvent?>(null) }
    var sealCounter by remember(c) { mutableIntStateOf(0) }
    val boardState = rememberBoardState()

    // 状态机驱动：离开页面即取消（引擎搜索随协程取消而停止）
    LaunchedEffect(c, c.phase) {
        when (c.phase) {
            DrillPhase.AUTO -> c.runAuto { p, m -> feedback.move(p, m) }
            DrillPhase.OPPONENT -> c.runOpponent(engine) { p, m -> feedback.move(p, m) }
            DrillPhase.CHECKING -> c.runCheck(engine)
            DrillPhase.AWAIT_USER -> {
                while (isActive && c.phase == DrillPhase.AWAIT_USER) {
                    remaining = c.remainingMs()
                    if (remaining <= 0L) { c.onTimeout(engine); break }
                    delay(100)
                }
            }
            DrillPhase.FAILED, DrillPhase.SUCCESS -> if (!c.reported) {
                vm.report(c)
                if (c.phase == DrillPhase.SUCCESS) {
                    sealCounter++
                    val label = when {
                        c.role == TrapRole.COUNTER -> "排雷成功"
                        c.script.branch == DrillBranch.BAIT -> "飞刀命中 ⚡"
                        else -> "预案稳妥"
                    }
                    sealEvent = SealEvent(sealCounter, label)
                    feedback.strike()
                } else {
                    feedback.error()
                }
            }
        }
    }

    val script = c.script
    val pos = c.position
    val failure = c.failure
    val analysis = rememberLiveAnalysis(live && c.finished, pos)
    val keyBadge = if (script.role == TrapRole.ACTIVE && script.branch == DrillBranch.BAIT) MoveBadge.STRIKE else MoveBadge.GOOD
    val listBadges: Map<Int, MoveBadge> = buildMap {
        val k = script.keyIndex
        if (script.role == TrapRole.ACTIVE && script.branch == DrillBranch.BAIT && k >= 1 && c.record.size >= k) put(k, MoveBadge.BLUNDER)
        if (c.record.size > k) put(k + 1, keyBadge)
    }
    val arrows: List<BoardArrow> = buildList {
        when {
            failure != null -> {
                failure.played?.takeIf { pos.isLegal(it) }?.let { add(BoardArrow(it, ArrowKind.THREAT)) }
                failure.correct?.takeIf { pos.isLegal(it) }?.let { add(BoardArrow(it, ArrowKind.PRIMARY)) }
            }
            analysis != null -> addAll(analysis.arrows())
            c.phase == DrillPhase.AWAIT_USER && c.hintLevel >= 2 -> c.hintMove?.takeIf { pos.isLegal(it) }?.let { add(BoardArrow(it, ArrowKind.PRIMARY)) }
        }
    }
    val lastMove = c.record.lastMoveAt(c.record.size)
    val boardBadges = listOfNotNull(lastMove?.let { m -> listBadges[c.record.size]?.let { BoardBadge(m.to, it) } })
    val hints = if (c.phase == DrillPhase.AWAIT_USER && c.hintLevel >= 1) setOfNotNull(c.hintMove?.from) else emptySet()

    val adaptive = LocalAdaptiveLayout.current
    AdaptiveBoardScaffold(
        modifier = modifier,
        hasSidebar = live && c.finished,
        header = {
            // ---------------------------------------------------------------- 顶部 HUD
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = if (adaptive.isShortHeight) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        cleanTrapTitle(c.trap.name),
                        fontFamily = BrandKaiFamily,
                        fontSize = if (adaptive.isShortHeight) 17.sp else 19.sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        "${session.title} · 第 ${session.index + 1}/${session.tasks.size} 题 · ${c.role.title}",
                        fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1,
                    )
                }
                StatBlock("得分", "${session.score}", Modifier.padding(horizontal = 6.dp))
                StatBlock("连击", "${session.streak}", color = if (session.streak >= 3) crimson else scheme.primary)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = if (adaptive.isShortHeight) 3.dp else 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrapChip("对手 ${vm.opponentRank.label}", true, { vm.cycleOpponentRank() }, accent = scheme.tertiary)
                if (c.role == TrapRole.ACTIVE) TrapChip("上当：${vm.baitMode.label}", vm.baitMode != BaitMode.RANDOM, { vm.cycleBaitMode() })
                TrapChip("−", false, { vm.setTimeLimit(settings.reflexTimeLimitSec - 1) })
                Text("限时 ${settings.reflexTimeLimitSec}s", fontSize = 13.sp, color = scheme.onSurface)
                TrapChip("＋", false, { vm.setTimeLimit(settings.reflexTimeLimitSec + 1) })
            }
        },
        board = { maxBoard ->
            if (!adaptive.useTwoPaneBoard) {
                PromptPanel(c, remaining, crimson)
            }
            BoardWithSidebar(
                maxBoardHeight = maxBoard,
                sidebar = if (live && c.finished) ({ m -> WdlBar(analysis?.redWdl, m, script.userSide) }) else null,
            ) { m ->
                Box(m) {
                    XiangqiBoard(
                        position = pos,
                        modifier = Modifier.fillMaxSize(),
                        orientation = script.userSide,
                        lastMove = lastMove,
                        arrows = arrows,
                        badges = boardBadges,
                        hints = hints,
                        selectableSide = if (c.phase == DrillPhase.AWAIT_USER) script.userSide else null,
                        inputLocked = c.phase != DrillPhase.AWAIT_USER,
                        state = boardState,
                        onIllegalMove = { feedback.error() },
                        onMove = { mv ->
                            val before = c.position
                            if (c.onUserMove(mv)) feedback.move(before, mv)
                        },
                    )
                    HighlightSealOverlay(
                        event = sealEvent,
                        modifier = Modifier.fillMaxSize(),
                        avoidSquare = lastMove?.to,
                        orientation = script.userSide,
                    )
                }
            }
        },
        body = {
            if (adaptive.useTwoPaneBoard) {
                PromptPanel(c, remaining, crimson)
            }
            Spacer(Modifier.height(4.dp))
            MoveListStrip(
                labels = (1..c.record.size).map { c.record.label(it) },
                currentPly = c.record.size,
                onSelectPly = {},
                badges = listBadges,
            )
            if (c.finished) ResultPanel(vm, session, c)
            if (analysis != null) InfoLine(analysis.summary() ?: "推演中…", accent = "实时", accentColor = scheme.tertiary)
            Spacer(Modifier.height(8.dp))
        },
        footer = {
            // ---------------------------------------------------------------- 底部操作栏
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (adaptive.isShortHeight) 4.dp else 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolBar(Modifier.weight(1f), horizontalPadding = 0.dp) {
                    ToolButton(YiJieIcons.Undo, "退出", onClick = { vm.back() })
                    ToolButton(YiJieIcons.Hint, "提示", onClick = { scope.launch { c.hint(engine) } }, enabled = c.phase == DrillPhase.AWAIT_USER)
                    ToolButton(YiJieIcons.Restart, "重练", onClick = { vm.retry() })
                    ToolButton(YiJieIcons.Decisive, "分析", onClick = { live = !live }, selected = live, enabled = c.finished)
                }
                val last = session.index + 1 >= session.tasks.size
                PrimaryAction(
                    if (c.finished) (if (last) "总结" else "下一题") else "跳过",
                    YiJieIcons.Next,
                    onClick = { vm.next() },
                    color = if (c.finished) scheme.primary else scheme.outline,
                )
            }
        },
        singlePaneBoardReserve = 140.dp,
    )
}

@Composable
private fun PromptPanel(c: DrillController, remaining: Long, crimson: Color) {
    val scheme = MaterialTheme.colorScheme
    val script = c.script
    val step = c.currentStep
    val oppNote = c.record.notation.lastOrNull()?.takeIf { c.lastOpponentMove != null && c.lastOpponentMove == c.record.moves.lastOrNull() }
    val left = (script.userMovesRequired - c.userMovesDone).coerceAtLeast(0)
    val (title, sub, color) = when (c.phase) {
        DrillPhase.AUTO -> Triple("布局演示中…", "${c.opponentRank.label}对手 · ${sideName(script.userSide)}由你执掌", scheme.onSurfaceVariant)
        DrillPhase.OPPONENT -> Triple("对手思考中…", if (c.offScript) "已脱谱：${c.opponentRank.label}拟人应着" else "${c.opponentRank.label}对手", scheme.onSurfaceVariant)
        DrillPhase.CHECKING -> Triple("引擎验算中…", "非谱着由 Pikafish 判定是否同样成立", scheme.onSurfaceVariant)
        DrillPhase.AWAIT_USER -> when {
            step?.kind == StepKind.SETUP -> Triple("亲手布下埋伏", "按谱走出设伏着，引对手入彀（还需 $left 步）", scheme.primary)
            c.atKey && c.role == TrapRole.COUNTER -> Triple("对手摆出诱饵${oppNote?.let { " $it" } ?: ""} — 看破它！", "不吃诱饵，走出正着与后续（还需 $left 步）", crimson)
            c.atKey && script.branch == DrillBranch.BAIT -> Triple(
                "对手${if (c.trap.baitCaptures) "贪吃" else "误走"}${oppNote?.let { " $it" } ?: ""} — 致命一击！",
                "痛击并连贯扩大优势（还需 $left 步）",
                crimson,
            )
            c.atKey -> Triple("对手不上当${oppNote?.let { "（$it）" } ?: ""}", "按“不上当预案”平稳衔接（还需 $left 步）", scheme.tertiary)
            else -> Triple("继续连贯走对", "${oppNote?.let { "对手 $it · " } ?: ""}还需 $left 步${if (c.offScript) " · 已脱谱，引擎验算" else ""}", scheme.primary)
        }
        DrillPhase.SUCCESS -> Triple(
            when {
                c.role == TrapRole.COUNTER -> "看破诱饵，精准反杀！"
                script.branch == DrillBranch.BAIT -> "飞刀命中！"
                else -> "预案衔接成功"
            },
            "",
            scheme.tertiary,
        )
        DrillPhase.FAILED -> Triple(c.failure?.reason?.title ?: "未通过", "金色箭头为正着，猩红为你的着法", crimson)
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(shape)
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.45f), shape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontFamily = BrandKaiFamily, fontSize = 18.sp, color = color, modifier = Modifier.weight(1f), maxLines = 1)
            if (c.phase == DrillPhase.AWAIT_USER) {
                Text(String.format("%.1fs", remaining / 1000f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (remaining < c.timeLimitMs * 0.3) crimson else scheme.onSurface)
            }
        }
        if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1)
        if (c.phase == DrillPhase.AWAIT_USER) {
            Spacer(Modifier.height(5.dp))
            val frac = if (c.timeLimitMs > 0) (remaining.toFloat() / c.timeLimitMs).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(
                progress = { frac },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = if (frac < 0.3f) crimson else scheme.primary,
                trackColor = scheme.outlineVariant.copy(alpha = 0.4f),
            )
        }
    }
}

@Composable
private fun ResultPanel(vm: TrapLabViewModel, session: DrillSession, c: DrillController) {
    val scheme = MaterialTheme.colorScheme
    val crimson = cinnabar()
    val f = c.failure
    val pos = c.position
    var sharePayload by remember { mutableStateOf<SharePosterPayload?>(null) }
    val prefs = LocalAppPreferences.current
    SectionCard(if (f == null) "本题 +${session.lastPoints} 分" else "复盘 · ${f.reason.title}") {
        if (f != null) {
            chinese(pos, f.correct)?.let { InfoLine("正着（金色箭头）", accent = it, accentColor = scheme.primary) }
            chinese(pos, f.played)?.let { InfoLine("你的着法（猩红箭头）", accent = it, accentColor = crimson) }
            val punish = f.played?.takeIf { pos.isLegal(it) }?.let { p -> pos.copy().also { it.makeMove(p) } }?.let { chinese(it, f.punish) }
            punish?.let { InfoLine("对手的惩罚", accent = it, accentColor = crimson) }
            f.lossCp?.let {
                val proMode = LocalAppPreferences.current.proMode
                InfoLine(
                    if (proMode) "局势损失" else "战场代偿",
                    accent = if (proMode) "$it cp" else CoachNarrator.cpToShortLoss(it, it >= 1200),
                    accentColor = crimson,
                )
            }
            if (f.reason == FailReason.ENGINE_UNAVAILABLE) InfoLine("引擎暂不可用，非谱着无法判定；请按谱走或稍后重练")
            Spacer(Modifier.height(6.dp))
        }
        val outcome = session.lastOutcome
        if (outcome != null) {
            InfoLine("复习记录：${ratingLabel(outcome.rating)}", accent = "下次 ${relativeDue(outcome.card.due)}", accentColor = scheme.tertiary)
        }
        session.outcomeNote?.let { InfoLine(it) }
        Spacer(Modifier.height(6.dp))
        Text(c.trap.explanation, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp, color = scheme.onSurface)
        if (f == null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    val lastMove = c.record.lastMoveAt(c.record.size)
                    val before = if (c.record.size > 0) c.record.positionAt(c.record.size - 1) else null
                    val seal = when {
                        c.role == TrapRole.COUNTER -> "排雷成功"
                        c.script.branch == DrillBranch.BAIT -> "飞刀命中"
                        else -> "稳妥化解"
                    }
                    sharePayload = SharePosterPayload.fromStrike(
                        title = cleanTrapTitle(c.trap.name),
                        subtitle = "${c.role.title} · ${c.opponentRank.label}对手 · 连击 ${session.streak}",
                        sealTitle = seal,
                        sealSubtitle = "飞刀演练",
                        position = pos,
                        orientation = c.script.userSide,
                        fatalMove = lastMove,
                        badge = MoveBadge.STRIKE,
                        tags = listOf(
                            "杀伤：${CoachNarrator.cpToShortLoss(c.trap.cpDrop, c.trap.cpDrop >= 1200)}",
                            if (c.hintLevel == 0) "无提示通关" else "提示 ${c.hintLevel} 次",
                            "本题 +${session.lastPoints} 分",
                        ),
                        coachQuote = CoachNarrator.narrateTrapPreview(c.trap.explanation, c.trap.cpDrop, prefs.coachTone, prefs.proMode, c.trap.baitCaptures),
                        beforePosition = before,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("生成飞刀战报图", fontWeight = FontWeight.SemiBold)
            }
        }
    }
    sharePayload?.let { payload ->
        SharePosterSheet(payload = payload, onDismiss = { sharePayload = null })
    }
}

@Composable
private fun SessionSummary(vm: TrapLabViewModel, session: DrillSession, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val crimson = cinnabar()
    AdaptiveCenteredBox(modifier.fillMaxSize(), maxWidth = 760.dp) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(28.dp))
                Text("本轮完成", fontFamily = BrandKaiFamily, fontSize = 30.sp, color = scheme.primary)
                Text(session.title, fontSize = 13.sp, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(18.dp))
                SectionCard("战绩") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        StatBlock("得分", "${session.score}")
                        StatBlock("正确率", "${(session.accuracy * 100).toInt()}%", color = if (session.accuracy >= 0.8f) scheme.tertiary else crimson)
                        StatBlock("最佳连击", "${session.bestStreak}")
                        StatBlock("尝试 / 通过", "${session.attempts}/${session.solved}")
                    }
                }
                SectionCard("题目") {
                    session.tasks.forEach { t ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            SideDot(t.role.userSide(t.trap))
                            Spacer(Modifier.width(8.dp))
                            Text(cleanTrapTitle(t.trap.name), fontSize = 14.sp, color = scheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
                            val rec = (t.trap.id to t.role) in session.submitted
                            Text(if (rec) "已记入复习" else t.role.tag, fontSize = 12.sp, color = if (rec) scheme.tertiary else scheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryAction("返回飞刀库", YiJieIcons.Traps, onClick = { vm.back() }, modifier = Modifier.weight(1f))
                PrimaryAction("再练一轮", YiJieIcons.Restart, onClick = { vm.restartSession() }, modifier = Modifier.weight(1f))
            }
        }
    }
}
