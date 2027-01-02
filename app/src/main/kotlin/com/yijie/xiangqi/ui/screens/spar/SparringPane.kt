package com.yijie.xiangqi.ui.screens.spar

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.GameResult
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.settings.ClockPreset
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.sparring.HumanLikePlayer
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.EvalGraph
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.WdlBar
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardScrollColumn
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.HighlightSealOverlay
import com.yijie.xiangqi.ui.components.InfoLine
import com.yijie.xiangqi.ui.components.SealEvent
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun SparringPane(vm: SparViewModel, modifier: Modifier = Modifier) {
    when (vm.sparring.phase) {
        SparringModel.Phase.SETUP -> SparSetupView(vm, modifier)
        SparringModel.Phase.PLAYING -> SparPlayView(vm, modifier)
        SparringModel.Phase.FINISHED -> SparPostView(vm, modifier)
    }
}

private fun sideName(s: Side) = if (s == Side.RED) "红" else "黑"

// ---------------------------------------------------------------- 设定

@Composable
private fun SparSetupView(vm: SparViewModel, modifier: Modifier) {
    val m = vm.sparring
    val graph = LocalDataGraph.current
    val proMode = LocalAppPreferences.current.proMode
    LaunchedEffect(Unit) {
        if (!vm.sparSettingsLoaded) {
            runCatching { graph.settings.current() }.getOrNull()?.let { s ->
                if (!m.setup.fromPosition && !m.setup.isExam) {
                    m.setup = m.setup.copy(
                        rank = s.sparringRank,
                        style = s.sparringStyle,
                        blunderGuard = s.sparringBlunderGuard,
                        clock = s.sparringClock,
                        hideWdl = s.sparringHideWdl,
                    )
                }
            }
            vm.sparSettingsLoaded = true
        }
    }
    val s = m.setup
    val record = remember(s.startFen, s.prefix) { s.startRecord() }
    val pos = record.positionAt(record.size)
    val orient = s.userSide ?: pos.sideToMove

    fun update(next: SparSetup) {
        m.setup = next
        vm.persist {
            runCatching {
                graph.settings.update {
                    it.copy(
                        sparringRank = next.rank,
                        sparringStyle = next.style,
                        sparringBlunderGuard = next.blunderGuard,
                        sparringClock = next.clock,
                        sparringHideWdl = next.hideWdl,
                    )
                }
            }
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    val setupOptions: @Composable () -> Unit = {
        if (s.fromPosition) {
            Spacer(Modifier.height(6.dp))
            InfoLine(
                text = "从局面开打：${s.title.ifBlank { "自定义局面" }}" + (s.source.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                accent = "已走 ${s.prefix.size} 手",
            )
        } else {
            Spacer(Modifier.height(6.dp))
            InfoLine(
                text = "标准开局陪练 · 赛后自动定位第一手脱谱与胜负转折点",
                accent = "${s.rank.label}${s.style.label}",
            )
        }
        SetupLabel("陪练段位")
        ChoiceChips(Rank.entries, s.rank, { it.label }, { update(s.copy(rank = it)) })
        SetupLabel("陪练风格")
        ChoiceChips(Style.entries, s.style, { it.label }, { update(s.copy(style = it)) })
        SetupLabel("实战棋钟")
        ChoiceChips(ClockPreset.entries, s.clock, { it.label }, { update(s.copy(clock = it)) })
        SetupLabel("我执")
        val sides: List<Side?> = if (s.fromPosition) listOf(null, Side.RED, Side.BLACK) else listOf(Side.RED, Side.BLACK)
        ChoiceChips(sides, s.userSide, { it?.let { side -> "执" + sideName(side) } ?: "轮走方（${sideName(pos.sideToMove)}）" }, { m.setup = s.copy(userSide = it) })
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("大漏防漏自查", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        s.isExam -> "段位考核局强制关闭"
                        proMode -> "走子亏 ≥2.5 分时暂停拦截，养成扫描反击习惯"
                        else -> "走出严重漏着时暂停提醒，帮你养成扫雷习惯"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = s.effectiveBlunderGuard,
                onCheckedChange = { update(s.copy(blunderGuard = it)) },
                enabled = !s.isExam,
            )
        }
        if (proMode) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("竞技专注（隐藏实时胜率条）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Pro 专属：对局中隐藏侧边胜率条与胜率百分比，还原纯实战体感",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = s.hideWdl,
                    onCheckedChange = { update(s.copy(hideWdl = it)) },
                )
            }
        }
        Text(
            styleNote(s.style),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
        )
    }

    if (s.fromPosition && adaptive.useTwoPaneBoard) {
        AdaptiveBoardScaffold(
            modifier = modifier,
            hasSidebar = false,
            header = {},
            board = { maxBoard ->
                BoardWithSidebar(maxBoardHeight = maxBoard) { bm ->
                    XiangqiBoard(position = pos, modifier = bm, orientation = orient, lastMove = record.lastMoveAt(record.size), interactive = false)
                }
            },
            body = { setupOptions() },
            footer = {
                SealRow {
                    SealButton("改从初始局面", { m.setup = SparSetup(rank = s.rank, style = s.style, blunderGuard = s.blunderGuard, clock = s.clock) }, Modifier.weight(1f), secondary = true)
                    SealButton("开始对局", { m.start(s) }, Modifier.weight(1f))
                }
            },
        )
    } else {
        AdaptiveCenteredBox(modifier, maxWidth = 840.dp) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    if (s.fromPosition) {
                        BoardWithSidebar(maxBoardHeight = 270.dp) { bm ->
                            XiangqiBoard(position = pos, modifier = bm, orientation = orient, lastMove = record.lastMoveAt(record.size), interactive = false)
                        }
                    }
                    setupOptions()
                }
                SealRow {
                    if (s.fromPosition) SealButton("改从初始局面", { m.setup = SparSetup(rank = s.rank, style = s.style, blunderGuard = s.blunderGuard, clock = s.clock) }, Modifier.weight(1f), secondary = true)
                    SealButton("开始对局", { m.start(s) }, Modifier.weight(1f))
                }
            }
        }
    }
}

private fun styleNote(s: Style): String = when (s) {
    Style.AGGRESSIVE -> "激进攻杀：偏好弃子抢攻、直线进攻的着法，局面更尖锐。"
    Style.SOLID -> "稳健柔局：偏好稳固阵型与兑子，失误更少、节奏更慢。"
    Style.TRAPPY -> "飞刀陷阱：会主动走向开局库中的飞刀诱着局面，考验你的识陷能力。"
}

@Composable
private fun SetupLabel(text: String) {
    Text(
        text,
        fontFamily = BrandKaiFamily,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 2.dp),
    )
}

// ---------------------------------------------------------------- 对局

@Composable
private fun SparPlayView(vm: SparViewModel, modifier: Modifier) {
    val m = vm.sparring
    val graph = LocalDataGraph.current
    val feedback = LocalGameFeedback.current
    val haptic = LocalHapticFeedback.current
    val kb = vm.kb
    val player = remember(kb) { HumanLikePlayer(graph.engine.searcher(), kb?.graph) }
    val boardState = rememberBoardState()
    val scope = rememberCoroutineScope()
    var hintBusy by remember { mutableStateOf(false) }
    var confirmResign by remember { mutableStateOf(false) }
    var lastWarnSec by remember(m.seq) { mutableIntStateOf(-1) }
    val pos = m.position

    // 实战棋钟：100ms 精拍倒计时，≤10 秒关键读秒点轻触觉提醒，归零按棋规判负
    LaunchedEffect(m.seq, m.clockActive) {
        if (!m.clockActive) return@LaunchedEffect
        var prev = SystemClock.elapsedRealtime()
        while (isActive && m.clockActive) {
            delay(100)
            val now = SystemClock.elapsedRealtime()
            val dt = (now - prev).coerceIn(0L, 1000L)
            prev = now
            val timedOut = m.tickClock(dt)
            if (timedOut) {
                feedback.error()
                break
            }
            if (m.position.sideToMove == m.userSide) {
                val leftMs = m.clockMsOf(m.userSide)
                val sec = ((leftMs + 999L) / 1000L).toInt()
                if (leftMs in 1L..10_000L && sec != lastWarnSec) {
                    lastWarnSec = sec
                    if (sec == 10 || sec <= 5) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                } else if (leftMs > 10_000L) {
                    lastWarnSec = -1
                }
            }
        }
    }

    LaunchedEffect(m.seq, m.record.size, m.phase, m.blunderAlert, m.checkingBlunder) {
        if (m.phase != SparringModel.Phase.PLAYING || m.blunderAlert != null || m.checkingBlunder) return@LaunchedEffect
        if (m.position.sideToMove != m.userSide) {
            m.ensureKeys(graph, kb)
            m.opponentMove(player) { before, mv -> feedback.move(before, mv) }
        } else {
            m.evaluate(graph)
        }
    }

    val prefs = LocalAppPreferences.current
    val hideWdl = prefs.proMode && m.setup.hideWdl
    val userWin = if (hideWdl) null else m.eval?.redWdl?.redPercent()?.let { if (m.userSide == Side.RED) it else 100 - it }
    val alert = m.blunderAlert
    val adaptive = LocalAdaptiveLayout.current

    AdaptiveBoardScaffold(
        modifier = modifier,
        hasSidebar = !hideWdl,
        singlePaneBoardReserve = if (alert != null) 4.dp else 96.dp,
        header = {
            if (m.clockEnabled) {
                ClockStrip(
                    topSide = m.orientation.opponent,
                    bottomSide = m.orientation,
                    userSide = m.userSide,
                    activeSide = if (m.clockActive) pos.sideToMove else null,
                    redMs = m.redClockMs,
                    blackMs = m.blackClockMs,
                    presetLabel = m.setup.clock.label,
                )
            }
        },
        board = { maxBoard ->
            BoardWithSidebar(
                maxBoardHeight = maxBoard,
                sidebar = if (hideWdl) null else ({ sm -> WdlBar(m.eval?.redWdl, sm, m.orientation) }),
            ) { bm ->
                XiangqiBoard(
                    position = pos,
                    modifier = bm,
                    orientation = m.orientation,
                    lastMove = m.record.lastMoveAt(m.record.size),
                    arrows = m.hintArrows,
                    selectableSide = m.userSide,
                    interactive = m.phase == SparringModel.Phase.PLAYING,
                    inputLocked = !m.userToMove || m.thinking,
                    state = boardState,
                    onIllegalMove = { feedback.error() },
                    onMove = { mv ->
                        scope.launch {
                            m.submitUserMove(graph, mv) { before, played -> feedback.move(before, played) }
                        }
                    },
                )
            }
        },
        body = {
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    m.message ?: m.engineError?.let { "引擎异常：$it" } ?: when {
                        m.checkingBlunder -> "防漏自查中…"
                        alert != null -> "疑似大漏「${alert.playedChinese}」：请决定撤回重想或坚持走法"
                        m.thinking -> "陪练${m.setup.rank.label}思考中…"
                        m.userToMove -> m.lastReason?.let { "陪练上一手：$it · 轮到你走" } ?: "轮到你走（执${sideName(m.userSide)}）"
                        else -> "等待陪练…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                if (m.setup.effectiveBlunderGuard) {
                    StatusPill("防漏开", color = MaterialTheme.colorScheme.tertiary)
                }
                if (hideWdl) {
                    StatusPill("竞技专注", color = MaterialTheme.colorScheme.secondary)
                } else {
                    userWin?.let {
                        StatusPill("胜率 $it%", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            MoveListStrip(
                labels = (1..m.record.size).map { m.record.label(it) },
                currentPly = m.record.size,
                onSelectPly = {},
            )
            if (m.setup.isExam) {
                Text(
                    "段位考核局：不可悔棋、不可提示、关闭防漏自查；结束后自动计分。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
            }
        },
        footer = {
            if (alert != null) {
                BlunderGuardBanner(
                    alert = alert,
                    onRetract = { m.retractBlunder() },
                    onShowThreat = { m.revealBlunderThreat() },
                    onInsist = { m.insistBlunder() },
                )
            }
            ToolBar(Modifier.padding(bottom = if (adaptive.isShortHeight) 2.dp else 6.dp)) {
                if (!m.setup.isExam) {
                    ToolButton(YiJieIcons.Undo, "悔棋", onClick = { m.undo() }, enabled = !m.thinking && !m.checkingBlunder && m.record.size > m.prefixSize)
                    ToolButton(YiJieIcons.Hint, if (hintBusy) "计算中" else "提示", onClick = {
                        scope.launch { hintBusy = true; try { m.hint(graph) } finally { hintBusy = false } }
                    }, enabled = m.userToMove && !hintBusy)
                }
                ToolButton(SparIcons.Draw, "求和", onClick = { m.offerDraw() }, enabled = !m.thinking && alert == null)
                ToolButton(SparIcons.Resign, "认输", onClick = { confirmResign = true })
                ToolButton(YiJieIcons.Flip, "翻转", onClick = { m.orientation = m.orientation.opponent })
            }
        },
    )
    if (confirmResign) {
        AlertDialog(
            onDismissRequest = { confirmResign = false },
            title = { Text("认输") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(if (m.setup.isExam) "考核局认输记 0 分，确定吗？" else "确定认输并进入赛后复盘？")
                }
            },
            confirmButton = { TextButton(onClick = { confirmResign = false; m.resign() }) { Text("认输") } },
            dismissButton = { TextButton(onClick = { confirmResign = false }) { Text("继续下") } },
        )
    }
}

// ---------------------------------------------------------------- 赛后

@Composable
private fun SparPostView(vm: SparViewModel, modifier: Modifier) {
    val m = vm.sparring
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val feedback = LocalGameFeedback.current
    val kb = vm.kb
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val prefs = LocalAppPreferences.current
    val proMode = prefs.proMode
    val tone = prefs.coachTone
    val crimson = redSideAccent()
    var sealEvent by remember(m.seq) { mutableStateOf<SealEvent?>(null) }

    LaunchedEffect(m.seq) {
        if (vm.announcedSeq != m.seq) {
            vm.announcedSeq = m.seq
            val s = SparLogic.scoreFor(m.result, m.userSide)
            if (s == 1.0) {
                sealEvent = SealEvent(m.seq, "胜局告捷", resultReason(m.result))
                feedback.strike()
            } else if (s == 0.0) {
                feedback.error()
            }
        }
    }
    LaunchedEffect(m.seq, kb != null) { m.postGame(graph, kb) }

    val score = SparLogic.scoreFor(m.result, m.userSide)
    val report = m.report
    val user = report?.let { if (m.userSide == Side.RED) it.red else it.black }
    val reviewPly = (m.reviewPly ?: m.record.size).coerceIn(0, m.record.size)
    val reviewPos = m.record.positionAt(reviewPly)
    val plyInfo = report?.plies?.getOrNull(reviewPly - 1)
    val postScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val adaptive = LocalAdaptiveLayout.current
    val candidates = remember(m.report, m.deviation, m.fatal, m.savedGameId) { m.keyMistakes() }
    var sharePayload by remember { mutableStateOf<SharePosterPayload?>(null) }

    val resultHeaderBlock: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = if (adaptive.isShortHeight) 12.dp else 18.dp, vertical = 4.dp)) {
            Text(
                when (score) { 1.0 -> "胜"; 0.0 -> "负"; 0.5 -> "和"; else -> "终局" } + " · " + resultReason(m.result),
                fontFamily = BrandKaiFamily,
                fontSize = if (adaptive.isShortHeight) 20.sp else 26.sp,
                fontWeight = FontWeight.Bold,
                color = when (score) { 1.0 -> ink; 0.0 -> scheme.onSurfaceVariant; else -> scheme.primary },
            )
            Text(
                "${m.setup.title.ifBlank { "陪练对局" }} · 陪练${m.setup.rank.label}${m.setup.style.label} · 你执${sideName(m.userSide)} · 共 ${m.record.size - m.prefixSize} 手" +
                    (if (m.guardSaves > 0) " · 防漏 ${m.guardSaves} 次" else ""),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
        }
        m.analysisProgress?.takeIf { report == null && !m.analysisFailed }?.let { (d, t) ->
            Text("引擎复盘中 $d / $t …", style = MaterialTheme.typography.bodySmall, color = scheme.primary, modifier = Modifier.padding(horizontal = 18.dp))
            LinearProgressIndicator(progress = { if (t > 0) d.toFloat() / t else 0f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp))
        }
        m.postError?.let { Text(it, color = scheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) }
    }

    val reviewSummaryBlock: @Composable () -> Unit = {
        if (report != null) {
            val diag = remember(report, m.userSide, m.deviation?.ply, tone, proMode) {
                CoachNarrator.diagnoseGame(
                    report = report,
                    userSide = m.userSide,
                    offBookPly = m.deviation?.ply,
                    offBookName = null,
                    tone = tone,
                    proMode = proMode,
                )
            }
            val diagAccent = if (diag.fatalPly != null) crimson else Color(0xFF3E8A68)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(diagAccent.copy(alpha = 0.09f))
                    .border(1.dp, diagAccent.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill("私教复盘 · ${tone.shortLabel}", color = diagAccent)
                    Spacer(Modifier.weight(1f))
                    if (diag.fatalPly != null) {
                        TextButton(
                            onClick = { m.reviewPly = diag.fatalPly },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) { Text("看第${diag.fatalPly}手 ›", fontSize = 12.sp) }
                    }
                }
                Text(diag.headline, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                Text(diag.body, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        if (user != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCell("准确率", "${user.accuracy.toInt()}%", Modifier.weight(1f))
                if (proMode) {
                    StatCell("平均损失", "${user.acpl}", Modifier.weight(1f))
                } else {
                    StatCell("防漏救险", "${m.guardSaves}", Modifier.weight(1f))
                }
                StatCell("本局表现", user.performance.label, Modifier.weight(1f), valueColor = ink)
                StatCell("漏着", "${(user.counts[MoveBadge.MISTAKE] ?: 0) + (user.counts[MoveBadge.BLUNDER] ?: 0)}", Modifier.weight(1f))
            }
        }
        if (report != null) {
            EvalGraph(
                evals = report.evalCurve,
                currentPly = reviewPly,
                modifier = Modifier.fillMaxWidth().height(if (adaptive.isShortHeight) 68.dp else 84.dp).padding(horizontal = 14.dp),
                onSelectPly = { m.reviewPly = it },
            )
        }
    }

    val reviewDetailsBlock: @Composable () -> Unit = {
        MoveListStrip(
            labels = (1..m.record.size).map { m.record.label(it) },
            currentPly = reviewPly,
            onSelectPly = { m.reviewPly = it },
            badges = report?.plies?.associate { it.ply to it.badge }.orEmpty(),
        )
        plyInfo?.let { p ->
            val coach = remember(report, reviewPly, tone, proMode) {
                report?.let { CoachNarrator.narratePly(it, reviewPly - 1, tone, proMode) }
            }
            InfoLine(
                text = coach?.let { "${it.headline}。${it.body}" } ?: ("第${p.ply}手 ${p.chinese}" + (p.explanation?.text?.let { " · $it" } ?: "")),
                accent = p.badge.label,
                accentColor = if (p.badge.isError) crimson else scheme.primary,
            )
            if (p.badge.isError && p.bestMove != null) {
                val best = runCatching { Notation.toChinese(Fen.parse(p.fenBefore, strict = false), p.bestMove!!) }.getOrNull()
                if (best != null) {
                    InfoLine(
                        text = "金色箭头为推荐正着：$best",
                        accent = if (proMode) "-${(p.winDrop * 100).toInt()}%" else CoachNarrator.cpToShortLoss(p.cpLoss, p.cpLoss >= 1200),
                    )
                }
            }
        }
        DeviationCard(m) { m.reviewPly = it; scope.launch { postScroll.animateScrollTo(0) } }
        FatalCard(m) { m.reviewPly = it; scope.launch { postScroll.animateScrollTo(0) } }
        m.examOutcome?.let { ExamCard(it, score) }
        m.mistakeResult?.let { r ->
            InfoLine(
                text = "已收入错题：新建 ${r.created} 张 FSRS 错题卡" + (if (r.existing > 0) "，${r.existing} 张已在复习中" else "") + (if (r.skipped > 0) "，${r.skipped} 处无法建卡" else ""),
                accent = "去复习",
                modifier = Modifier.clickable { nav.open(NavRequest.Mastery(com.yijie.xiangqi.ui.nav.MasterySection.MISTAKES)) },
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    val postToolBar: @Composable () -> Unit = {
        ToolBar(Modifier.padding(bottom = if (adaptive.isShortHeight) 2.dp else 4.dp)) {
            ToolButton(
                YiJieIcons.Share,
                "战报图",
                onClick = {
                    val rep = m.report ?: return@ToolButton
                    sharePayload = SharePosterPayload.fromReviewReport(
                        report = rep,
                        userSide = m.userSide,
                        title = m.setup.title.ifBlank { "${m.setup.rank.label} 实战陪练" },
                        redPlayer = if (m.userSide == Side.RED) "我（执红）" else "陪练 ${m.setup.rank.label}",
                        blackPlayer = if (m.userSide == Side.BLACK) "我（执黑）" else "陪练 ${m.setup.rank.label}",
                        result = when (val r = m.result) {
                            is GameResult.Win -> if (r.winner == Side.RED) "1-0" else "0-1"
                            is GameResult.Draw -> "1/2-1/2"
                            GameResult.Ongoing -> "*"
                        },
                        tone = tone,
                        proMode = proMode,
                        offBookPly = m.deviation?.ply,
                        offBookName = m.setup.source.takeIf { it.isNotBlank() },
                        guardSaves = m.guardSaves,
                    )
                },
                enabled = m.report != null,
            )
            ToolButton(
                YiJieIcons.Check,
                when {
                    m.mistakeResult != null -> "已收入 ${m.mistakeResult!!.created}"
                    else -> "收入错题" + if (candidates.isNotEmpty()) "·${candidates.size}" else ""
                },
                onClick = { vm.persist { runCatching { m.collectMistakes(graph) }.onFailure { m.postError = "收入错题失败：${it.message}" } } },
                enabled = m.mistakeResult == null && m.savedGameId != null && candidates.isNotEmpty(),
            )
            ToolButton(YiJieIcons.Study, "打谱复盘", onClick = {
                m.savedGameId?.let { id -> nav.open(NavRequest.Study(userGameId = id, startPly = m.reviewPly ?: 0)) }
            }, enabled = m.savedGameId != null)
            ToolButton(YiJieIcons.Restart, "再来一局", onClick = {
                val exam = m.examOutcome
                m.start(if (exam != null && exam.exam.finishedAt != null) m.setup.copy(examId = null) else m.setup)
            })
            ToolButton(SparIcons.List, "返回", onClick = {
                if (m.setup.isExam && m.examOutcome?.exam?.finishedAt != null) m.setup = m.setup.copy(examId = null)
                m.backToSetup()
            })
        }
    }

    if (adaptive.useTwoPaneBoard) {
        AdaptiveBoardScaffold(
            modifier = modifier,
            hasSidebar = false,
            scrollState = postScroll,
            header = { resultHeaderBlock() },
            board = { maxBoard ->
                BoardWithSidebar(maxBoardHeight = maxBoard) { bm ->
                    Box(bm) {
                        XiangqiBoard(
                            position = reviewPos,
                            modifier = Modifier.fillMaxSize(),
                            orientation = m.orientation,
                            lastMove = m.record.lastMoveAt(reviewPly),
                            arrows = listOfNotNull(
                                plyInfo?.takeIf { it.badge.isError }?.bestMove
                                    ?.takeIf { reviewPly > 0 && m.record.positionAt(reviewPly - 1).isLegal(it) }
                                    ?.let { BoardArrow(it, ArrowKind.PRIMARY) },
                            ),
                            badges = listOfNotNull(plyInfo?.let { BoardBadge(it.move.to, it.badge) }),
                            interactive = false,
                        )
                        HighlightSealOverlay(
                            event = sealEvent,
                            modifier = Modifier.fillMaxSize(),
                            avoidSquare = m.record.lastMoveAt(reviewPly)?.to,
                            orientation = m.orientation,
                        )
                    }
                }
            },
            body = {
                reviewSummaryBlock()
                reviewDetailsBlock()
            },
            footer = { postToolBar() },
        )
    } else {
        Column(modifier) {
            Column(Modifier.weight(1f).verticalScroll(postScroll)) {
                resultHeaderBlock()
                reviewSummaryBlock()
                BoardWithSidebar(maxBoardHeight = if (adaptive.isSinglePaneWide) (adaptive.singlePaneWideMaxBoardHeightDp()?.dp ?: 460.dp) else 340.dp) { bm ->
                    Box(bm) {
                        XiangqiBoard(
                            position = reviewPos,
                            modifier = Modifier.fillMaxSize(),
                            orientation = m.orientation,
                            lastMove = m.record.lastMoveAt(reviewPly),
                            arrows = listOfNotNull(
                                plyInfo?.takeIf { it.badge.isError }?.bestMove
                                    ?.takeIf { reviewPly > 0 && m.record.positionAt(reviewPly - 1).isLegal(it) }
                                    ?.let { BoardArrow(it, ArrowKind.PRIMARY) },
                            ),
                            badges = listOfNotNull(plyInfo?.let { BoardBadge(it.move.to, it.badge) }),
                            interactive = false,
                        )
                        HighlightSealOverlay(
                            event = sealEvent,
                            modifier = Modifier.fillMaxSize(),
                            avoidSquare = m.record.lastMoveAt(reviewPly)?.to,
                            orientation = m.orientation,
                        )
                    }
                }
                reviewDetailsBlock()
            }
            postToolBar()
        }
    }
    sharePayload?.let { payload ->
        SharePosterSheet(payload = payload, onDismiss = { sharePayload = null })
    }
}

private fun resultReason(r: GameResult): String = when (r) {
    is GameResult.Win -> r.reason.label
    is GameResult.Draw -> r.reason.label
    GameResult.Ongoing -> "未完"
}

@Composable
private fun DeviationCard(m: SparringModel, onView: (Int) -> Unit) {
    SectionCard("第一手脱谱点") {
        val d = m.deviation
        val style = MaterialTheme.typography.bodyMedium
        when {
            !m.deviationChecked -> Text("正在比对参考主线与开局库…", style = style)
            d == null -> Text(
                if (m.setup.referenceLine.isNotEmpty()) "全程未偏离参考主线，之后也未走出开局库外的着法。" else "开局阶段始终在开局库内，没有脱谱。",
                style = style,
            )
            else -> {
                val before = m.record.positionAt(d.ply - 1)
                val played = runCatching { Notation.toChinese(before, d.played) }.getOrDefault(d.played.uci)
                val expected = d.expected?.let { runCatching { Notation.toChinese(before, it) }.getOrDefault(it.uci) }
                val who = if (d.mover == m.userSide) "你" else "陪练"
                Text(
                    "第 ${d.ply} 手（$who）走「$played」，脱离了" + (if (d.againstReference) "参考主线" else "开局库") +
                        (expected?.let { "，主流应着「$it」" } ?: "") + "。",
                    style = style,
                )
                if (d.bookMoves.size > 1) {
                    val alts = d.bookMoves.take(5).mapNotNull { mv -> runCatching { Notation.toChinese(before, mv) }.getOrNull() }
                    Text("库中着法：" + alts.joinToString("、"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onView(d.ply) }) { Text("在棋盘上查看") }
            }
        }
    }
}

@Composable
private fun FatalCard(m: SparringModel, onView: (Int) -> Unit) {
    val prefs = LocalAppPreferences.current
    SectionCard("致命转折点") {
        val style = MaterialTheme.typography.bodyMedium
        val f = m.fatal
        when {
            m.report == null -> Text(if (m.analysisFailed) "引擎复盘不可用，无法定位转折点。" else "等待引擎复盘…", style = style)
            f == null -> Text("本局你没有严重失误，守得很稳。", style = style)
            else -> {
                val coach = remember(m.report, f.ply, prefs.coachTone, prefs.proMode) {
                    m.report?.let { CoachNarrator.narratePly(it, f.ply - 1, prefs.coachTone, prefs.proMode) }
                }
                if (coach != null) {
                    Text(coach.headline, style = style, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(coach.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val best = f.bestMove?.let { b -> runCatching { Notation.toChinese(Fen.parse(f.fenBefore, strict = false), b) }.getOrNull() }
                    Text(
                        "第 ${f.ply} 手「${f.chinese}」" + (best?.let { "，应走「$it」" } ?: "") + "。",
                        style = style,
                    )
                }
                TextButton(onClick = { onView(f.ply) }) { Text("在棋盘上查看") }
            }
        }
    }
}

@Composable
private fun ExamCard(o: ExamOutcome, score: Double?) {
    SectionCard("段位考核 · ${Rank.entries.firstOrNull { it.name == o.exam.targetRank }?.label ?: o.exam.targetRank}") {
        val scheme = MaterialTheme.colorScheme
        Text(
            "本局得分 ${score?.let { if (it == 0.5) "0.5" else it.toInt().toString() } ?: "-"} · 进度 ${o.played}/${o.need} 局 · 累计 ${o.points} 分",
            style = MaterialTheme.typography.bodyMedium,
        )
        when (o.exam.passed) {
            true -> Text("考核通过！段位认证已记录。", color = scheme.primary, fontWeight = FontWeight.Bold)
            false -> Text("考核未通过，回到段位成长查看薄弱项后再报名。", color = scheme.error, fontWeight = FontWeight.Bold)
            null -> Text("还需再下 ${(o.need - o.played).coerceAtLeast(0)} 局，点「再来一局」继续考核。", color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ClockStrip(
    topSide: Side,
    bottomSide: Side,
    userSide: Side,
    activeSide: Side?,
    redMs: Long,
    blackMs: Long,
    presetLabel: String,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ClockPill(
            label = (if (topSide == userSide) "我" else "陪练") + "·" + sideName(topSide),
            ms = if (topSide == Side.RED) redMs else blackMs,
            active = activeSide == topSide,
            modifier = Modifier.weight(1f),
        )
        Text(
            presetLabel,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        ClockPill(
            label = (if (bottomSide == userSide) "我" else "陪练") + "·" + sideName(bottomSide),
            ms = if (bottomSide == Side.RED) redMs else blackMs,
            active = activeSide == bottomSide,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ClockPill(label: String, ms: Long, active: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val vermilion = redSideAccent()
    val low = ms in 1L..10_000L
    val shape = RoundedCornerShape(12.dp)
    val bg = when {
        low && active -> vermilion.copy(alpha = 0.16f)
        active -> scheme.primaryContainer.copy(alpha = 0.7f)
        else -> scheme.surfaceContainerHigh.copy(alpha = 0.55f)
    }
    val border = when {
        low -> vermilion.copy(alpha = 0.7f)
        active -> scheme.primary.copy(alpha = 0.65f)
        else -> scheme.outlineVariant.copy(alpha = 0.45f)
    }
    Row(
        modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 12.sp, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1)
        Text(
            SparringModel.formatClock(ms),
            fontFamily = FontFamily.Monospace,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = if (low) vermilion else if (active) scheme.onPrimaryContainer else scheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun BlunderGuardBanner(
    alert: BlunderAlert,
    onRetract: () -> Unit,
    onShowThreat: () -> Unit,
    onInsist: () -> Unit,
) {
    val vermilion = redSideAccent()
    val prefs = LocalAppPreferences.current
    val copy = remember(alert, prefs.coachTone, prefs.proMode) {
        CoachNarrator.narrateBlunderGuard(
            before = alert.beforePos,
            played = alert.played,
            cpLoss = alert.cpLoss,
            threatMove = alert.threatMove,
            showThreat = alert.showThreat,
            tone = prefs.coachTone,
            proMode = prefs.proMode,
        )
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(shape)
            .background(vermilion.copy(alpha = 0.10f))
            .border(1.5.dp, vermilion.copy(alpha = 0.55f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            copy.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = vermilion,
        )
        Text(
            copy.body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onRetract,
                colors = ButtonDefaults.buttonColors(containerColor = vermilion, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("撤回重想", fontSize = 12.sp, maxLines = 1)
            }
            FilledTonalButton(
                onClick = onShowThreat,
                enabled = !alert.showThreat && alert.threatMove != null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(if (alert.showThreat) "已显威胁" else "看威胁箭头", fontSize = 12.sp, maxLines = 1)
            }
            TextButton(
                onClick = onInsist,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text("坚持这样走", fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
