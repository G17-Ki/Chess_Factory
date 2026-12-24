package com.yijie.xiangqi.ui.screens.spar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.GameResult
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.sparring.HumanLikePlayer
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.EvalGraph
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.WdlBar
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.InfoLine
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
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
    LaunchedEffect(Unit) {
        if (!vm.sparSettingsLoaded) {
            runCatching { graph.settings.current() }.getOrNull()?.let { s ->
                if (!m.setup.fromPosition && !m.setup.isExam) m.setup = m.setup.copy(rank = s.sparringRank, style = s.sparringStyle)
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
        vm.persist { runCatching { graph.settings.setSparring(next.rank, next.style) } }
    }

    Column(modifier) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            BoardWithSidebar(maxBoardHeight = 330.dp) { bm ->
                XiangqiBoard(position = pos, modifier = bm, orientation = orient, lastMove = record.lastMoveAt(record.size), interactive = false)
            }
            Spacer(Modifier.height(6.dp))
            InfoLine(
                text = if (s.fromPosition) "从局面开打：${s.title.ifBlank { "自定义局面" }}" + (s.source.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                else "从初始局面开局；赛后定位你的第一手脱谱点与致命转折点",
                accent = if (s.fromPosition) "已走 ${s.prefix.size} 手" else null,
            )
            SetupLabel("陪练段位")
            ChoiceChips(Rank.entries, s.rank, { it.label }, { update(s.copy(rank = it)) })
            SetupLabel("陪练风格")
            ChoiceChips(Style.entries, s.style, { it.label }, { update(s.copy(style = it)) })
            SetupLabel("我执")
            val sides: List<Side?> = if (s.fromPosition) listOf(null, Side.RED, Side.BLACK) else listOf(Side.RED, Side.BLACK)
            ChoiceChips(sides, s.userSide, { it?.let { side -> "执" + sideName(side) } ?: "轮走方（${sideName(pos.sideToMove)}）" }, { m.setup = s.copy(userSide = it) })
            Text(
                styleNote(s.style),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
        SealRow {
            if (s.fromPosition) SealButton("改从初始局面", { m.setup = SparSetup(rank = s.rank, style = s.style) }, Modifier.weight(1f), secondary = true)
            SealButton("开始对局", { m.start(s) }, Modifier.weight(1f))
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
    val kb = vm.kb
    val player = remember(kb) { HumanLikePlayer(graph.engine.searcher(), kb?.graph) }
    val boardState = rememberBoardState()
    val scope = rememberCoroutineScope()
    var hintBusy by remember { mutableStateOf(false) }
    var confirmResign by remember { mutableStateOf(false) }
    val pos = m.position

    LaunchedEffect(m.seq, m.record.size, m.phase) {
        if (m.phase != SparringModel.Phase.PLAYING) return@LaunchedEffect
        if (m.position.sideToMove != m.userSide) {
            m.ensureKeys(graph, kb)
            m.opponentMove(player) { before, mv -> feedback.move(before, mv) }
        } else {
            m.evaluate(graph)
        }
    }

    val userWin = m.eval?.redWdl?.redPercent()?.let { if (m.userSide == Side.RED) it else 100 - it }
    Column(modifier) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            BoardWithSidebar(sidebar = { sm -> WdlBar(m.eval?.redWdl, sm, m.orientation) }) { bm ->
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
                        val before = pos.copy()
                        if (m.play(mv)) feedback.move(before, mv)
                    },
                )
            }
            Spacer(Modifier.height(4.dp))
            InfoLine(
                text = m.message ?: m.engineError?.let { "引擎异常：$it" } ?: when {
                    m.thinking -> "陪练${m.setup.rank.label}思考中…"
                    m.userToMove -> m.lastReason?.let { "陪练上一手：$it · 轮到你走" } ?: "轮到你走（执${sideName(m.userSide)}）"
                    else -> "等待陪练…"
                },
                accent = userWin?.let { "我方胜率 $it%" },
            )
            MoveListStrip(
                labels = (1..m.record.size).map { m.record.label(it) },
                currentPly = m.record.size,
                onSelectPly = {},
            )
            if (m.setup.isExam) {
                Text(
                    "段位考核局：不可悔棋、不可提示；结束后自动计分。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
            }
        }
        ToolBar(Modifier.padding(bottom = 6.dp)) {
            if (!m.setup.isExam) {
                ToolButton(YiJieIcons.Undo, "悔棋", onClick = { m.undo() }, enabled = !m.thinking && m.record.size > m.prefixSize)
                ToolButton(YiJieIcons.Hint, if (hintBusy) "计算中" else "提示", onClick = {
                    scope.launch { hintBusy = true; try { m.hint(graph) } finally { hintBusy = false } }
                }, enabled = m.userToMove && !hintBusy)
            }
            ToolButton(SparIcons.Draw, "求和", onClick = { m.offerDraw() }, enabled = !m.thinking)
            ToolButton(SparIcons.Resign, "认输", onClick = { confirmResign = true })
            ToolButton(YiJieIcons.Flip, "翻转", onClick = { m.orientation = m.orientation.opponent })
        }
    }
    if (confirmResign) {
        AlertDialog(
            onDismissRequest = { confirmResign = false },
            title = { Text("认输") },
            text = { Text(if (m.setup.isExam) "考核局认输记 0 分，确定吗？" else "确定认输并进入赛后复盘？") },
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

    LaunchedEffect(m.seq) {
        if (vm.announcedSeq != m.seq) {
            vm.announcedSeq = m.seq
            if (SparLogic.scoreFor(m.result, m.userSide) == 1.0) feedback.success() else if (SparLogic.scoreFor(m.result, m.userSide) == 0.0) feedback.error()
        }
    }
    LaunchedEffect(m.seq, kb != null) { m.postGame(graph, kb) }

    val score = SparLogic.scoreFor(m.result, m.userSide)
    val report = m.report
    val user = report?.let { if (m.userSide == Side.RED) it.red else it.black }
    val reviewPly = (m.reviewPly ?: m.record.size).coerceIn(0, m.record.size)
    val reviewPos = m.record.positionAt(reviewPly)
    val plyInfo = report?.plies?.getOrNull(reviewPly - 1)

    Column(modifier) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // 结果
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
                Text(
                    when (score) { 1.0 -> "胜"; 0.0 -> "负"; 0.5 -> "和"; else -> "终局" } + " · " + resultReason(m.result),
                    fontFamily = BrandKaiFamily, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    color = when (score) { 1.0 -> ink; 0.0 -> scheme.onSurfaceVariant; else -> scheme.primary },
                )
                Text(
                    "${m.setup.title.ifBlank { "陪练对局" }} · 陪练${m.setup.rank.label}${m.setup.style.label} · 你执${sideName(m.userSide)} · 共 ${m.record.size - m.prefixSize} 手",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
            m.analysisProgress?.takeIf { report == null && !m.analysisFailed }?.let { (d, t) ->
                Text("引擎复盘中 $d / $t …", style = MaterialTheme.typography.bodySmall, color = scheme.primary, modifier = Modifier.padding(horizontal = 18.dp))
                LinearProgressIndicator(progress = { if (t > 0) d.toFloat() / t else 0f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp))
            }
            m.postError?.let { Text(it, color = scheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) }

            if (user != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCell("准确率", "${user.accuracy.toInt()}%", Modifier.weight(1f))
                    StatCell("平均损失", "${user.acpl}", Modifier.weight(1f))
                    StatCell("本局表现", user.performance.label, Modifier.weight(1f), valueColor = ink)
                    StatCell("漏着", "${(user.counts[MoveBadge.MISTAKE] ?: 0) + (user.counts[MoveBadge.BLUNDER] ?: 0)}", Modifier.weight(1f))
                }
            }
            if (report != null) {
                EvalGraph(
                    evals = report.evalCurve,
                    currentPly = reviewPly,
                    modifier = Modifier.fillMaxWidth().height(84.dp).padding(horizontal = 14.dp),
                    onSelectPly = { m.reviewPly = it },
                )
            }
            BoardWithSidebar(maxBoardHeight = 340.dp) { bm ->
                XiangqiBoard(
                    position = reviewPos,
                    modifier = bm,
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
            }
            MoveListStrip(
                labels = (1..m.record.size).map { m.record.label(it) },
                currentPly = reviewPly,
                onSelectPly = { m.reviewPly = it },
                badges = report?.plies?.associate { it.ply to it.badge }.orEmpty(),
            )
            plyInfo?.let { p ->
                InfoLine(
                    text = "第${p.ply}手 ${p.chinese}" + (p.explanation?.text?.let { " · $it" } ?: ""),
                    accent = p.badge.label,
                    accentColor = if (p.badge.isError) scheme.error else scheme.primary,
                )
                if (p.badge.isError && p.bestMove != null) {
                    val best = runCatching { Notation.toChinese(Fen.parse(p.fenBefore, strict = false), p.bestMove!!) }.getOrNull()
                    if (best != null) InfoLine(text = "金色箭头为引擎推荐：$best", accent = "-${(p.winDrop * 100).toInt()}%")
                }
            }

            DeviationCard(m) { m.reviewPly = it }
            FatalCard(m) { m.reviewPly = it }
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
        val candidates = remember(m.report, m.deviation, m.fatal, m.savedGameId) { m.keyMistakes() }
        ToolBar(Modifier.padding(bottom = 4.dp)) {
            ToolButton(
                YiJieIcons.Check,
                when {
                    m.mistakeResult != null -> "已收入 ${m.mistakeResult!!.created}"
                    else -> "收入错题" + if (candidates.isNotEmpty()) "·${candidates.size}" else ""
                },
                onClick = { vm.persist { runCatching { m.collectMistakes(graph) }.onFailure { m.postError = "收入错题失败：${it.message}" } } },
                enabled = m.mistakeResult == null && m.savedGameId != null && candidates.isNotEmpty(),
            )
            ToolButton(YiJieIcons.Study, "打谱台复盘", onClick = {
                m.savedGameId?.let { id -> nav.open(NavRequest.Study(userGameId = id, startPly = m.reviewPly ?: 0)) }
            }, enabled = m.savedGameId != null)
            ToolButton(YiJieIcons.Restart, "再来一局", onClick = {
                val exam = m.examOutcome
                m.start(if (exam != null && exam.exam.finishedAt != null) m.setup.copy(examId = null) else m.setup)
            })
            ToolButton(SparIcons.List, "返回设置", onClick = {
                if (m.setup.isExam && m.examOutcome?.exam?.finishedAt != null) m.setup = m.setup.copy(examId = null)
                m.backToSetup()
            })
        }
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
    SectionCard("致命转折点") {
        val style = MaterialTheme.typography.bodyMedium
        val f = m.fatal
        when {
            m.report == null -> Text(if (m.analysisFailed) "引擎复盘不可用，无法定位转折点。" else "等待引擎复盘…", style = style)
            f == null -> Text("本局你没有胜率骤降 8% 以上的失误，守得很稳。", style = style)
            else -> {
                val best = f.bestMove?.let { b -> runCatching { Notation.toChinese(Fen.parse(f.fenBefore, strict = false), b) }.getOrNull() }
                Text(
                    "第 ${f.ply} 手「${f.chinese}」，你的胜率 ${(f.winBefore * 100).toInt()}% → ${(f.winAfter * 100).toInt()}%（-${(f.winDrop * 100).toInt()}%）" +
                        (best?.let { "，应走「$it」" } ?: "") + "。",
                    style = style,
                )
                f.explanation?.text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
