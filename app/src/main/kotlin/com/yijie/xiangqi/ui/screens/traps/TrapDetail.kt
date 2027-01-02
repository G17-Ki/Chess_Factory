package com.yijie.xiangqi.ui.screens.traps

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.knowledge.TrapLines
import com.yijie.xiangqi.data.knowledge.isClassic
import com.yijie.xiangqi.data.knowledge.minedGames
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.PlaybackControls
import com.yijie.xiangqi.ui.board.AutoplayEffect
import com.yijie.xiangqi.ui.board.PlaybackSpeed
import com.yijie.xiangqi.ui.board.VolumeKeyStepper
import com.yijie.xiangqi.ui.board.WdlBar
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.InfoLine
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily

/** 当前半回合在飞刀线中的角色。 */
internal fun stepKindAt(lines: TrapLines, safeTab: Boolean, index: Int): StepKind {
    val b = lines.baitIndex
    return when {
        index < b -> if (index == b - 1) StepKind.LURE else StepKind.SETUP
        safeTab -> if (index == b) StepKind.SAFE else StepKind.SAFE_PLAN
        index == b -> StepKind.BAIT
        index == b + 1 -> StepKind.REFUTATION
        else -> StepKind.FOLLOWUP
    }
}

/** 飞刀详情：主线 / 不上当预案 两个页签逐步回放 + 讲解 + 实战入口。 */
@Composable
internal fun TrapDetail(vm: TrapLabViewModel, trap: Trap, modifier: Modifier = Modifier) {
    val lines = vm.detailLines ?: return
    val scheme = MaterialTheme.colorScheme
    val crimson = cinnabar()
    val feedback = LocalGameFeedback.current
    val nav = LocalAppNavigator.current
    val settings by vm.settings.collectAsState()
    val safeTab = vm.detailSafeTab
    val hasSafe = trap.safeMove != null && lines.safe.size > lines.baitIndex
    val moves = if (safeTab) lines.safe else lines.main
    val record = remember(lines, safeTab) { GameRecord.of(Fen.parse(lines.startFen, strict = false), moves) }
    val ply = vm.detailPly.coerceIn(0, record.size)
    val position = record.positionAt(ply)
    val orientation = vm.detailRole.userSide(trap)
    var live by rememberSaveable { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(PlaybackSpeed.NORMAL) }
    val boardState = rememberBoardState()
    val analysis = rememberLiveAnalysis(live, position)

    fun goto(p: Int) {
        val np = p.coerceIn(0, record.size)
        if (np == ply + 1) record.lastMoveAt(np)?.let { feedback.move(record.positionAt(ply), it) }
        vm.detailPly = np
    }

    AutoplayEffect(playing, speed, ply, record.size, onAdvance = { goto(ply + 1) }, onFinished = { playing = false })
    VolumeKeyStepper(enabled = settings.volumeKeyStepping) { d -> goto(ply + d) }

    val b = lines.baitIndex
    val next: Move? = record.moves.getOrNull(ply)
    val arrows: List<BoardArrow> = if (analysis != null) analysis.arrows() else buildList {
        if (ply == b) {
            // 关键局面：猩红为诱饵（贪吃即中计），翡翠金为正着
            add(BoardArrow(trap.bait, ArrowKind.THREAT))
            trap.safeMove?.takeIf { position.isLegal(it) }?.let { add(BoardArrow(it, ArrowKind.PRIMARY)) }
        } else if (next != null) {
            add(BoardArrow(next, if (ply > b) ArrowKind.PRIMARY else ArrowKind.SECONDARY))
        }
    }.filter { position.isLegal(it.move) }
    val listBadges: Map<Int, MoveBadge> = buildMap {
        if (safeTab) {
            if (record.size > b) put(b + 1, MoveBadge.GOOD)
        } else {
            if (record.size > b) put(b + 1, MoveBadge.BLUNDER)
            if (record.size > b + 1) put(b + 2, MoveBadge.STRIKE)
        }
    }
    val lastMove = record.lastMoveAt(ply)
    val boardBadges = listOfNotNull(lastMove?.let { m -> listBadges[ply]?.let { BoardBadge(m.to, it) } })

    val adaptive = LocalAdaptiveLayout.current
    val cleanName = remember(trap.name) { cleanTrapTitle(trap.name) }
    val chipStrip: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrapChip("飞刀主线", !safeTab, { vm.detailSafeTab = false; vm.detailPly = b; playing = false }, accent = crimson)
            TrapChip("不上当预案", safeTab, { vm.detailSafeTab = true; vm.detailPly = b; playing = false }, enabled = hasSafe, accent = scheme.tertiary)
            TrapChip("设伏视角", vm.detailRole == TrapRole.ACTIVE, { vm.detailRole = TrapRole.ACTIVE })
            TrapChip("排雷视角", vm.detailRole == TrapRole.COUNTER, { vm.detailRole = TrapRole.COUNTER }, enabled = TrapRole.COUNTER.supports(trap))
        }
    }

    AdaptiveBoardScaffold(
        modifier = modifier,
        hasSidebar = live,
        header = {
            ScreenHeader(
                title = cleanName,
                subtitle = "${vm.systemName(trap.systemId)} · ${if (trap.isClassic) "名家经典" else "实战挖掘${trap.minedGames?.let { "（$it 局）" } ?: ""}"}",
                onBack = { vm.back() },
            ) {
                StatusPill(starsText(trap.stars), color = crimson)
            }
            if (adaptive.useTwoPaneBoard) {
                chipStrip()
            }
        },
        board = { maxBoard ->
            if (!adaptive.useTwoPaneBoard) {
                chipStrip()
                Spacer(Modifier.height(4.dp))
            }
            BoardWithSidebar(maxBoardHeight = maxBoard, sidebar = if (live) ({ m -> WdlBar(analysis?.redWdl, m, orientation) }) else null) { m ->
                XiangqiBoard(
                    position = position,
                    modifier = m,
                    orientation = orientation,
                    lastMove = lastMove,
                    arrows = arrows,
                    badges = boardBadges,
                    interactive = false,
                    state = boardState,
                    onSwipe = { d -> goto(ply + d) },
                )
            }
        },
        body = {
            Spacer(Modifier.height(4.dp))
            MoveListStrip(
                labels = (1..record.size).map { record.label(it) },
                currentPly = ply,
                onSelectPly = { vm.detailPly = it; playing = false },
                badges = listBadges,
            )
            PlaybackControls(
                ply = ply,
                maxPly = record.size,
                onPlyChange = { vm.detailPly = it.coerceIn(0, record.size) },
                playing = playing,
                onPlayingChange = { playing = it },
                speed = speed,
                onSpeedChange = { speed = it },
                showTimeline = false,
            )
            StepCaption(trap, lines, safeTab, record, ply)
            if (analysis != null) {
                InfoLine(analysis.summary() ?: "推演中…", accent = "实时", accentColor = scheme.tertiary)
            } else if (live) {
                InfoLine(engineStateText())
            }
            SectionCard("飞刀讲解") {
                val prefs = LocalAppPreferences.current
                val setupPos = record.positionAt(b)
                val baitCaptures = setupPos[trap.bait.to] != 0
                val baitCn = chinese(setupPos, trap.bait)
                val safeCn = chinese(setupPos, trap.safeMove)
                val refCn = record.moves.getOrNull(b + 1)?.let { m -> chinese(record.positionAt(b + 1), m) }
                val nar = remember(trap.id, safeTab, prefs.coachTone, prefs.proMode) {
                    CoachNarrator.narrateTrap(
                        rawExplanation = trap.explanation,
                        baitCn = baitCn,
                        safeCn = safeCn,
                        refutationCn = refCn,
                        cpDrop = trap.cpDrop,
                        safeTab = safeTab,
                        tone = prefs.coachTone,
                        proMode = prefs.proMode,
                        baitCaptures = baitCaptures,
                    )
                }
                Text(nar.hook, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp, color = scheme.onSurface)
                Spacer(Modifier.height(10.dp))
                if (prefs.proMode) {
                    InfoLine(if (baitCaptures) "诱饵（被设陷方贪吃）" else "诱着（被设陷方易误走）", accent = baitCn ?: "—", accentColor = crimson)
                    InfoLine("稳妥应法", accent = safeCn ?: "知识库未给出", accentColor = scheme.tertiary)
                    InfoLine("设伏局面评估（设陷方）", accent = cpText(trap.evalSetupCp))
                    InfoLine(if (baitCaptures) "贪吃后评估（设陷方）" else "误走后评估（设陷方）", accent = cpText(trap.evalAfterCp), accentColor = crimson)
                    InfoLine("局势骤降 · 杀伤评级", accent = "${trap.cpDrop} · ${trap.stars} 星", accentColor = crimson)
                } else {
                    InfoLine(if (baitCaptures) "贪吃后果" else "误走后果", accent = CoachNarrator.cpToShortLoss(trap.cpDrop, trap.cpDrop >= 1200), accentColor = crimson)
                    Text(nar.baitWarning, fontSize = 13.sp, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp))
                    Spacer(Modifier.height(4.dp))
                    InfoLine("不上当预案", accent = safeCn ?: "稳步出子", accentColor = scheme.tertiary)
                    Text(nar.safePlan, fontSize = 13.sp, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp))
                    if (lines.fromStart) {
                        Spacer(Modifier.height(8.dp))
                        SecondaryAction("在开局树中定位", YiJieIcons.Openings, onClick = {
                            nav.open(NavRequest.Opening(lines.startFen, record.moves.take(b).map { it.uci }))
                        })
                    }
                }
            }
            if (LocalAppPreferences.current.proMode) {
                SectionCard("各段位遭遇率") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Rank.entries.forEach { r ->
                            StatBlock(r.label, freqText(trap.frequency(r)), color = if (r == vm.rank) crimson else scheme.primary)
                        }
                    }
                    if (trap.frequencies.all { it <= 0.0 }) {
                        Spacer(Modifier.height(6.dp))
                        Text("名家谱陷阱不在实战对局库统计范围内，遭遇率以“—”表示。", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                    if (lines.fromStart) {
                        Spacer(Modifier.height(8.dp))
                        SecondaryAction("在开局树中定位", YiJieIcons.Openings, onClick = {
                            nav.open(NavRequest.Opening(lines.startFen, record.moves.take(b).map { it.uci }))
                        })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        },
        footer = {
            // 底部操作栏：返回键已上移至页头，底栏仅放 4 键 + 主操作键，确保「分析」完整可点
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (adaptive.isShortHeight) 4.dp else 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolBar(Modifier.weight(1f), horizontalPadding = 0.dp) {
                    ToolButton(YiJieIcons.Check, "复习", onClick = { vm.addToReview(trap) })
                    ToolButton(YiJieIcons.Spar, "开打", onClick = {
                        val m = if (safeTab) lines.safe else lines.safe.take(b)
                        nav.open(
                            NavRequest.Spar(
                                startFen = lines.startFen,
                                moves = m.map { it.uci },
                                title = "飞刀实战 · $cleanName",
                                source = "飞刀 · $cleanName",
                                referenceLine = (if (hasSafe) lines.safe else lines.main).map { it.uci },
                                userSide = vm.detailRole.userSide(trap),
                            ),
                        )
                    })
                    ToolButton(YiJieIcons.Study, "打谱", onClick = {
                        nav.open(NavRequest.Study(startFen = lines.startFen, moves = record.moves.map { it.uci }, title = "$cleanName${if (safeTab) " · 不上当预案" else ""}", startPly = ply))
                    })
                    ToolButton(YiJieIcons.Hint, "分析", onClick = { live = !live }, selected = live)
                }
                PrimaryAction(
                    if (vm.detailRole == TrapRole.ACTIVE) "设伏" else "排雷",
                    YiJieIcons.Decisive,
                    onClick = { vm.drillSingle(trap, vm.detailRole) },
                    color = if (vm.detailRole == TrapRole.ACTIVE) crimson else scheme.tertiary,
                )
            }
        },
        singlePaneBoardReserve = 186.dp,
    )
}

@Composable
private fun StepCaption(trap: Trap, lines: TrapLines, safeTab: Boolean, record: GameRecord, ply: Int) {
    val scheme = MaterialTheme.colorScheme
    val crimson = cinnabar()
    val b = lines.baitIndex
    val victim = sideName(trap.trapper.opponent)
    val trapper = sideName(trap.trapper)
    val pos = record.positionAt(ply)
    val baitCaptures = remember(trap.id, lines) { record.positionAt(b)[trap.bait.to] != 0 }
    val (tag, text, color) = when {
        ply == b -> Triple(
            "关键局面",
            if (safeTab) "$victim 看破圈套，走 ${chinese(pos, trap.safeMove) ?: "正着"}；切忌 ${chinese(pos, trap.bait) ?: if (baitCaptures) "贪吃" else "误走"}"
            else "$victim 若${if (baitCaptures) "贪吃" else "误走"} ${chinese(pos, trap.bait) ?: "诱着"} 即中圈套",
            crimson,
        )
        ply == 0 -> Triple("起始", "共 ${record.size} 手 · 第 ${b} 手后进入关键局面（音量键 / 左右滑动逐步）", scheme.onSurfaceVariant)
        else -> {
            val k = stepKindAt(lines, safeTab, ply - 1)
            val who = if (record.positionAt(ply - 1).sideToMove == trap.trapper) trapper else victim
            val desc = when (k) {
                StepKind.SETUP -> "布局"
                StepKind.LURE -> "$trapper 摆出诱饵"
                StepKind.BAIT -> if (baitCaptures) "$victim 贪吃中计" else "$victim 误走落套"
                StepKind.REFUTATION -> if (LocalAppPreferences.current.proMode) {
                    "$trapper 痛击！局势骤降 ${trap.cpDrop}"
                } else {
                    "$trapper 痛击！对手${CoachNarrator.cpToBattlefield(trap.cpDrop, trap.cpDrop >= 1200)}"
                }
                StepKind.FOLLOWUP -> "乘胜扩大优势"
                StepKind.SAFE -> "$victim 不上当，稳妥应对"
                StepKind.SAFE_PLAN -> "预案衔接：平稳过渡到中局"
            }
            Triple(k.label, "$who ${record.notation[ply - 1]} · $desc", if (k == StepKind.REFUTATION || k == StepKind.BAIT) crimson else scheme.onSurface)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusPill(tag, color = color)
        Spacer(Modifier.padding(start = 8.dp))
        Text(text, fontFamily = BrandKaiFamily, fontSize = 16.sp, color = color, fontWeight = FontWeight.Medium, maxLines = 2)
    }
}
