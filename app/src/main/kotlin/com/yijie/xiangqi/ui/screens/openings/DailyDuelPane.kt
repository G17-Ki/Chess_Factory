package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.ui.screens.traps.cleanTrapTitle
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.data.user.ReviewItem
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.HighlightSealOverlay
import com.yijie.xiangqi.ui.components.SealEvent
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.screens.traps.TrapRole
import com.yijie.xiangqi.ui.screens.traps.starsText
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首页直达单题「昨日大漏复仇战」：零列表跳转、直接落子报仇。
 * - 走对：朱砂方印「一雪前耻」、标记 `resolved = true`、提交 FSRS 并立刻点亮当日连胜火种；
 * - 走错：红箭头标出失招与对手惩罚解释，要求亲手走对 1 次才算过关。
 */
@Composable
internal fun RevengeDuelPane(
    model: OpeningsModel,
    initialMistake: MistakeEntity,
    onBack: () -> Unit,
    onOpenNextRevenge: (MistakeEntity) -> Unit,
    onOpenDailyTrap: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val prefs = LocalAppPreferences.current
    val feedback = LocalGameFeedback.current
    val scope = rememberCoroutineScope()

    val mistake = initialMistake
    val basePos = remember(mistake.id) { runCatching { Fen.parse(mistake.fen, strict = false) }.getOrNull() }
    val bestMove = remember(mistake.id) { mistake.best?.let(Move::parseOrNull)?.takeIf { basePos != null && basePos.isLegal(it) } }
    val prevBadMove = remember(mistake.id) { Move.parseOrNull(mistake.played)?.takeIf { basePos != null && basePos.isLegal(it) } }
    val boardState = rememberBoardState()

    var reviewItem by remember(mistake.id) { mutableStateOf<ReviewItem?>(null) }
    var solved by remember(mistake.id) { mutableStateOf(false) }
    var solvedMove by remember(mistake.id) { mutableStateOf<Move?>(null) }
    var wrongMove by remember(mistake.id) { mutableStateOf<Move?>(null) }
    var wrongFeedback by remember(mistake.id) { mutableStateOf<String?>(null) }
    var wrongAttempts by remember(mistake.id) { mutableIntStateOf(0) }
    var hintLevel by remember(mistake.id) { mutableIntStateOf(0) }
    var sealEvent by remember(mistake.id) { mutableStateOf<SealEvent?>(null) }
    var sealSeq by remember { mutableIntStateOf(0) }
    val startedAt = remember(mistake.id) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(mistake.id) {
        reviewItem = withContext(Dispatchers.IO) {
            runCatching { model.graph.training.mistakeReviewItem(mistake) }.getOrNull()
        }
    }

    if (basePos == null || bestMove == null) {
        Column(Modifier.fillMaxSize()) {
            PaneHeader("昨日大漏复仇战", "该局面数据已失效", onBack = onBack)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OutlinedButton(onClick = onBack) { Text("返回首页") }
            }
        }
        return
    }

    val userSide = basePos.sideToMove
    val bestCn = remember(mistake.id) { Notation.toChinese(basePos, bestMove) }
    val prevBadCn = remember(mistake.id) { prevBadMove?.let { Notation.toChinese(basePos, it) } }
    val shownPos = remember(basePos.key, solved, solvedMove) {
        if (solved && solvedMove != null) basePos.copy().also { it.makeMove(solvedMove!!) } else basePos
    }

    val arrows = remember(solved, solvedMove, wrongMove, hintLevel, bestMove) {
        buildList {
            if (solved && solvedMove != null) {
                add(BoardArrow(solvedMove!!, ArrowKind.PRIMARY))
            } else {
                wrongMove?.let { add(BoardArrow(it, ArrowKind.THREAT)) }
                if (hintLevel >= 2) add(BoardArrow(bestMove, ArrowKind.PRIMARY))
            }
        }
    }
    val badges = remember(solved, solvedMove) {
        if (solved && solvedMove != null) listOf(BoardBadge(solvedMove!!.to, MoveBadge.GOOD)) else emptyList()
    }

    fun onUserMove(move: Move) {
        if (solved || !basePos.isLegal(move)) return
        val accepted = reviewItem?.accepted.orEmpty() + bestMove.uci
        if (move.uci in accepted) {
            feedback.move(basePos, move)
            feedback.success()
            solved = true
            solvedMove = move
            wrongMove = null
            wrongFeedback = null
            sealEvent = SealEvent(++sealSeq, "一雪前耻", "复仇成功")
            val latency = (System.currentTimeMillis() - startedAt.longValue).coerceAtLeast(300L)
            val retries = wrongAttempts
            val usedHint = hintLevel > 0
            scope.launch {
                withContext(Dispatchers.IO) {
                    val item = reviewItem ?: runCatching { model.graph.training.mistakeReviewItem(mistake) }.getOrNull()
                    if (item != null) {
                        runCatching {
                            model.graph.training.submit(
                                item,
                                move.uci,
                                latency,
                                retries = retries,
                                usedHint = usedHint,
                                engineAccepted = true,
                            )
                        }
                    }
                    runCatching { model.graph.training.setMistakeResolved(mistake.id, true) }
                }
                model.refreshDailyQuota()
            }
        } else {
            feedback.error()
            wrongAttempts += 1
            wrongMove = move
            val after = basePos.copy().also { it.makeMove(move) }
            val refutation = quickTacticalReply(after)
            val comment = CoachNarrator.narrateMove(
                before = basePos,
                move = move,
                badge = MoveBadge.BLUNDER,
                ctx = EngineContext(
                    evalBeforeCp = 0,
                    evalAfterCp = -mistake.cpLoss.coerceAtLeast(350),
                    pvAfter = listOfNotNull(refutation),
                    bestMove = null, // 暂不剧透正解，要求再试一次亲手走对
                ),
                tone = prefs.coachTone,
                proMode = prefs.proMode,
            )
            wrongFeedback = "${comment.headline} ${comment.body}"
        }
    }

    val originSub = when (mistake.origin) {
        MistakeOrigins.OCR -> "截屏识盘复仇 · 10 秒一雪前耻"
        MistakeOrigins.EDITOR -> "摆盘查招复仇 · 10 秒一雪前耻"
        MistakeOrigins.SURVIVAL -> "连杀排雷绊脚石 · 10 秒一雪前耻"
        MistakeOrigins.GAME -> if (mistake.ply > 0) "实战第 ${mistake.ply} 手大漏 · 10 秒报仇" else "实战大漏复仇"
        else -> "错题复仇"
    }
    val nextMistake = remember(model.openMistakes, mistake.id, solved) {
        RevengeMistakePicker.pickOrdered(model.openMistakes, System.currentTimeMillis())
            .firstOrNull { it.id != mistake.id }
    }

    AdaptiveBoardScaffold(
        header = {
            PaneHeader("昨日大漏复仇战", originSub, onBack = onBack) {
                StatusPill(
                    if (solved) "已复仇 ✓" else CoachNarrator.cpToShortLoss(mistake.cpLoss, mistake.cpLoss >= 1200),
                    color = if (solved) OpeningColors.Pine else crimson,
                )
            }
        },
        board = { maxBoard ->
            BoardWithSidebar(maxBoardHeight = maxBoard) { bm ->
                Box(bm) {
                    XiangqiBoard(
                        position = shownPos,
                        modifier = Modifier.fillMaxSize(),
                        orientation = userSide,
                        lastMove = solvedMove,
                        arrows = arrows,
                        badges = badges,
                        hints = if (!solved && hintLevel == 1) setOf(bestMove.from) else emptySet(),
                        selectableSide = if (!solved) userSide else null,
                        interactive = !solved,
                        state = boardState,
                        onIllegalMove = { feedback.error() },
                        onMove = ::onUserMove,
                    )
                    HighlightSealOverlay(
                        event = sealEvent,
                        modifier = Modifier.matchParentSize(),
                        avoidSquare = solvedMove?.to,
                        orientation = userSide,
                    )
                }
            }
        },
        body = {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainer.copy(alpha = 0.94f))
                    .border(
                        1.dp,
                        when {
                            solved -> OpeningColors.Pine.copy(alpha = 0.5f)
                            wrongFeedback != null -> crimson.copy(alpha = 0.55f)
                            else -> scheme.outlineVariant.copy(alpha = 0.6f)
                        },
                        RoundedCornerShape(16.dp),
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    solved -> {
                        val exp = remember(mistake.id) {
                            runCatching { MotifExplainer.explain(basePos, bestMove) }.getOrNull()
                        }
                        Text(
                            "一雪前耻！正解正是「$bestCn」",
                            fontFamily = BrandKaiFamily,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = OpeningColors.Pine,
                        )
                        val detail = mistake.explanation.ifBlank { exp?.let { "${it.headline}。${it.text}" }.orEmpty() }
                        if (detail.isNotBlank()) {
                            Text(
                                detail,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = scheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text("已从复仇队列消账，并同步点亮今日打卡火种！", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
                            if (nextMistake != null) {
                                Button(
                                    onClick = { onOpenNextRevenge(nextMistake) },
                                    colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("继续报仇下一题", fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            } else {
                                Button(
                                    onClick = onOpenDailyTrap,
                                    colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("顺手接「今日一刀」", fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = onBack,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text("返回首页", maxLines = 1)
                            }
                        }
                    }
                    wrongFeedback != null -> {
                        Text("这步还没过关，再算一步！", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = crimson)
                        Text(wrongFeedback!!, fontSize = 13.sp, lineHeight = 19.sp, color = scheme.onSurface)
                        Text("红箭头标出了刚才的失招，直接在棋盘上重新落子即可重试。", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                    }
                    else -> {
                        Text(
                            if (prevBadCn != null) "上次走「$prevBadCn」吃了大亏，这次轮到${userSide.chineseName}——找出正解！"
                            else "轮到${userSide.chineseName}走子，请直接走出破招正解！",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                        )
                        Text(
                            if (hintLevel == 1) "已高亮起子位置，再点一次「提示」可显示方向箭头。"
                            else "找准关键一手即立刻消账，走错可继续重试直到亲手做对。",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        },
        footer = if (!solved) {
            {
                ToolBar(Modifier.padding(bottom = 6.dp)) {
                    ToolButton(YiJieIcons.Undo, "返回", onClick = onBack)
                    ToolButton(
                        YiJieIcons.Hint,
                        when (hintLevel) {
                            0 -> "提示起子"
                            1 -> "显示箭头"
                            else -> "已提示"
                        },
                        enabled = hintLevel < 2,
                        selected = hintLevel > 0,
                        onClick = { hintLevel = (hintLevel + 1).coerceAtMost(2) },
                    )
                }
            }
        } else null,
        singlePaneBoardReserve = if (solved) 248.dp else 210.dp,
    )
}

/**
 * 首页直达单把「今日一刀 · 30 秒接招」：
 * - 自动演示对手诱饵/贪吃关键一步，直奔核心反杀/排雷瞬间；
 * - 走对即落朱砂方印「今日已破」、写入 30 天去重历史与 FSRS、点亮今日连胜，并一键生成「今日破刀图」。
 */
@Composable
internal fun DailyTrapDuelPane(
    model: OpeningsModel,
    pick: DailyTrapPick,
    onBack: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val prefs = LocalAppPreferences.current
    val feedback = LocalGameFeedback.current
    val nav = LocalAppNavigator.current
    val scope = rememberCoroutineScope()

    val trap = pick.trap
    val role = pick.role
    val userSide = pick.userSide
    val setupPos = remember(trap.id) { runCatching { Fen.parse(trap.setupFen, strict = false) }.getOrNull() }
    val challengePos = remember(trap.id, role) { runCatching { Fen.parse(pick.challengeFen, strict = false) }.getOrNull() }
    val expected = pick.expectedMove
    val boardState = rememberBoardState()

    var ready by remember(trap.id, role) { mutableStateOf(role == TrapRole.COUNTER) }
    var solved by remember(trap.id, role) { mutableStateOf(false) }
    var wrongMove by remember(trap.id, role) { mutableStateOf<Move?>(null) }
    var wrongFeedback by remember(trap.id, role) { mutableStateOf<String?>(null) }
    var wrongAttempts by remember(trap.id, role) { mutableIntStateOf(0) }
    var hintLevel by remember(trap.id, role) { mutableIntStateOf(0) }
    var sealEvent by remember(trap.id, role) { mutableStateOf<SealEvent?>(null) }
    var sealSeq by remember { mutableIntStateOf(0) }
    var sharePayload by remember(trap.id, role) { mutableStateOf<SharePosterPayload?>(null) }
    val startedAt = remember(trap.id, role) { mutableLongStateOf(System.currentTimeMillis()) }

    // 设伏模式：先展示 setupFen 420ms，随后流畅动画演示对手贪吃/误走 bait 落套
    LaunchedEffect(trap.id, role) {
        if (role == TrapRole.ACTIVE && setupPos != null) {
            ready = false
            delay(420L)
            feedback.move(setupPos, trap.bait)
            ready = true
            startedAt.longValue = System.currentTimeMillis()
        } else {
            ready = true
            startedAt.longValue = System.currentTimeMillis()
        }
    }

    if (setupPos == null || challengePos == null || !challengePos.isLegal(expected)) {
        Column(Modifier.fillMaxSize()) {
            PaneHeader("今日一刀", "该飞刀数据暂不可用", onBack = onBack)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OutlinedButton(onClick = onBack) { Text("返回首页") }
            }
        }
        return
    }

    val baitCn = remember(trap.id) { if (setupPos.isLegal(trap.bait)) Notation.toChinese(setupPos, trap.bait) else trap.bait.uci }
    val refCn = remember(trap.id) {
        val bp = setupPos.copy().also { if (it.isLegal(trap.bait)) it.makeMove(trap.bait) }
        if (bp.isLegal(trap.refutation)) Notation.toChinese(bp, trap.refutation) else trap.refutation.uci
    }
    val safeCn = remember(trap.id) {
        trap.safeMove?.takeIf { setupPos.isLegal(it) }?.let { Notation.toChinese(setupPos, it) }
    }
    val expectedCn = remember(trap.id, role) { Notation.toChinese(challengePos, expected) }

    val displayPos = remember(ready, solved, setupPos.key, challengePos.key) {
        when {
            !ready -> setupPos
            solved -> challengePos.copy().also { it.makeMove(expected) }
            else -> challengePos
        }
    }
    val lastMove = when {
        solved -> expected
        ready && role == TrapRole.ACTIVE -> trap.bait
        else -> null
    }
    val arrows = remember(ready, solved, wrongMove, hintLevel, role, expected) {
        buildList {
            if (solved) {
                add(BoardArrow(expected, ArrowKind.PRIMARY))
            } else if (ready) {
                wrongMove?.let { add(BoardArrow(it, ArrowKind.THREAT)) }
                if (hintLevel >= 2) add(BoardArrow(expected, ArrowKind.PRIMARY))
            }
        }
    }
    val badges = remember(solved, expected) {
        if (solved) listOf(BoardBadge(expected.to, MoveBadge.STRIKE)) else emptyList()
    }

    val cleanTitle = remember(trap.id) { cleanTrapTitle(trap.name) }
    val solvedQuote = remember(trap.id, role, prefs.coachTone, prefs.proMode) {
        if (role == TrapRole.COUNTER) {
            val verb = if (runCatching { trap.baitCaptures }.getOrDefault(false)) "贪吃" else "误走"
            if (prefs.coachTone == com.yijie.xiangqi.training.explain.CoachTone.DIRECT) {
                "看破诱饵！稳走「$expectedCn」彻底化解暗箭，一旦$verb「$baitCn」就会吃「$refCn」重锤。"
            } else {
                "准确识破对手诱饵，以「$expectedCn」稳健化解「$baitCn」背后的反击陷阱。"
            }
        } else {
            CoachNarrator.narrateTrap(
                rawExplanation = trap.explanation,
                baitCn = baitCn,
                safeCn = safeCn,
                refutationCn = refCn,
                cpDrop = trap.cpDrop,
                safeTab = false,
                tone = prefs.coachTone,
                proMode = prefs.proMode,
                baitCaptures = runCatching { trap.baitCaptures }.getOrDefault(false),
            ).hook
        }
    }

    fun buildPoster(): SharePosterPayload {
        val afterPos = challengePos.copy().also { it.makeMove(expected) }
        return SharePosterPayload.fromStrike(
            title = "今日一刀 · $cleanTitle",
            subtitle = "${pick.tier.label} · ${role.tag} · ${starsText(trap.stars)}",
            sealTitle = "今日已破",
            sealSubtitle = pick.tier.label,
            position = afterPos,
            orientation = userSide,
            fatalMove = expected,
            badge = MoveBadge.STRIKE,
            tags = listOf(
                pick.tier.label,
                role.tag,
                CoachNarrator.cpToShortLoss(trap.cpDrop, trap.cpDrop >= 1200),
            ),
            coachQuote = solvedQuote,
            beforePosition = challengePos,
        )
    }

    fun onUserMove(move: Move) {
        if (!ready || solved || !challengePos.isLegal(move)) return
        if (move == expected) {
            feedback.move(challengePos, move)
            feedback.success()
            solved = true
            wrongMove = null
            wrongFeedback = null
            sealEvent = SealEvent(++sealSeq, "今日已破", "${pick.tier.label} · ${role.tag}")
            val latency = (System.currentTimeMillis() - startedAt.longValue).coerceAtLeast(300L)
            val retries = wrongAttempts
            val usedHint = hintLevel > 0
            val rank = model.settings.trainingRank
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        model.graph.settings.update { DailyDuelLogic.markDailyTrapSolved(it, trap.id, pick.epochDay) }
                    }
                    runCatching {
                        val cards = model.graph.training.ensureTrapCards(trap, rank)
                        val targetKind = if (role == TrapRole.ACTIVE) CardKind.TRAP else CardKind.COUNTER_TRAP
                        val card = cards.firstOrNull { it.cardKind == targetKind && !it.mirrored }
                            ?: cards.firstOrNull { !it.mirrored }
                        if (card != null) {
                            val item = model.graph.training.reviewItemOf(card)
                            model.graph.training.submit(
                                item,
                                move.uci,
                                latency,
                                retries = retries,
                                usedHint = usedHint,
                                engineAccepted = true,
                            )
                        }
                    }
                }
                model.refreshDailyQuota()
            }
        } else {
            feedback.error()
            wrongAttempts += 1
            wrongMove = move
            val verb = if (runCatching { trap.baitCaptures }.getOrDefault(false)) "贪吃" else "误走"
            wrongFeedback = if (role == TrapRole.COUNTER && move == trap.bait) {
                "正中圈套！一旦$verb「$baitCn」，对手反手「$refCn」痛击，${CoachNarrator.cpToBattlefield(trap.cpDrop, trap.cpDrop >= 1200)}！避开诱饵再走一步。"
            } else {
                val playedCn = Notation.toChinese(challengePos, move)
                if (role == TrapRole.ACTIVE) {
                    "「$playedCn」力度不够，放对手逃出生天了！抓住对手刚落套的瞬间再算一步。"
                } else {
                    "「$playedCn」未能稳妥化解暗箭，再看看哪步能把对手飞刀彻底按死。"
                }
            }
        }
    }

    val narration = remember(trap.id, role, prefs.coachTone, prefs.proMode) {
        CoachNarrator.narrateTrap(
            rawExplanation = trap.explanation,
            baitCn = baitCn,
            safeCn = safeCn,
            refutationCn = refCn,
            cpDrop = trap.cpDrop,
            safeTab = role == TrapRole.COUNTER,
            tone = prefs.coachTone,
            proMode = prefs.proMode,
            baitCaptures = runCatching { trap.baitCaptures }.getOrDefault(false),
        )
    }

    AdaptiveBoardScaffold(
        header = {
            PaneHeader(
                title = "今日一刀 · ${pick.tier.label}",
                subtitle = "$cleanTitle · ${role.tag}",
                onBack = onBack,
            ) {
                StatusPill(
                    if (solved) "今日已破 ✓" else starsText(trap.stars).take(trap.stars),
                    color = if (solved) OpeningColors.Pine else OpeningColors.Ochre,
                )
            }
        },
        board = { maxBoard ->
            BoardWithSidebar(maxBoardHeight = maxBoard) { bm ->
                Box(bm) {
                    XiangqiBoard(
                        position = displayPos,
                        modifier = Modifier.fillMaxSize(),
                        orientation = userSide,
                        lastMove = lastMove,
                        arrows = arrows,
                        badges = badges,
                        hints = if (ready && !solved && hintLevel == 1) setOf(expected.from) else emptySet(),
                        selectableSide = if (ready && !solved) userSide else null,
                        interactive = ready && !solved,
                        state = boardState,
                        onIllegalMove = { feedback.error() },
                        onMove = ::onUserMove,
                    )
                    HighlightSealOverlay(
                        event = sealEvent,
                        modifier = Modifier.matchParentSize(),
                        avoidSquare = expected.to,
                        orientation = userSide,
                    )
                }
            }
        },
        body = {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainer.copy(alpha = 0.94f))
                    .border(
                        1.dp,
                        when {
                            solved -> OpeningColors.Pine.copy(alpha = 0.52f)
                            wrongFeedback != null -> crimson.copy(alpha = 0.55f)
                            else -> scheme.outlineVariant.copy(alpha = 0.6f)
                        },
                        RoundedCornerShape(16.dp),
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    solved -> {
                        Text(
                            "今日已破！关键招「$expectedCn」一击命中",
                            fontFamily = BrandKaiFamily,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = OpeningColors.Pine,
                        )
                        Text(solvedQuote, fontSize = 13.sp, lineHeight = 19.sp, color = scheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
                            Button(
                                onClick = { sharePayload = buildPoster() },
                                colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("晒今日破刀图", fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { nav.open(NavRequest.Trap(trap.id)); onBack() },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text("看全谱", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onBack,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text("回首页", maxLines = 1)
                            }
                        }
                    }
                    wrongFeedback != null -> {
                        Text("差之毫厘，再试一次！", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = crimson)
                        Text(wrongFeedback!!, fontSize = 13.sp, lineHeight = 19.sp, color = scheme.onSurface)
                    }
                    !ready -> {
                        Text("对手正在走子…", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                    }
                    else -> {
                        val prompt = if (role == TrapRole.ACTIVE) {
                            val verb = if (runCatching { trap.baitCaptures }.getOrDefault(false)) "贪吃" else "误走"
                            "对手刚$verb「$baitCn」落入圈套！请用${userSide.chineseName}一记重锤反杀！"
                        } else {
                            "对手暗藏飞刀陷阱！请用${userSide.chineseName}看破诱饵、走出化解正招！"
                        }
                        Text(prompt, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                        Text(
                            if (hintLevel == 1) "已高亮起子位置，再点一次「提示」显示方向箭头。"
                            else "直接拖动或点选棋子走对即可点亮今日连胜火种。",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        },
        footer = if (!solved) {
            {
                ToolBar(Modifier.padding(bottom = 6.dp)) {
                    ToolButton(YiJieIcons.Undo, "返回", onClick = onBack)
                    ToolButton(
                        YiJieIcons.Hint,
                        when (hintLevel) {
                            0 -> "提示起子"
                            1 -> "显示箭头"
                            else -> "已提示"
                        },
                        enabled = ready && hintLevel < 2,
                        selected = hintLevel > 0,
                        onClick = { hintLevel = (hintLevel + 1).coerceAtMost(2) },
                    )
                    ToolButton(YiJieIcons.Traps, "看全谱", onClick = { nav.open(NavRequest.Trap(trap.id)); onBack() })
                }
            }
        } else null,
        singlePaneBoardReserve = 215.dp,
    )

    sharePayload?.let { payload ->
        SharePosterSheet(payload = payload, onDismiss = { sharePayload = null })
    }
}

/** 轻量无引擎快检对手在 [after] 局面最直接的惩罚应着（绝杀 > 吃车 > 吃马炮 > 将军）。 */
private fun quickTacticalReply(after: Position): Move? {
    val legal = after.legalMoves()
    if (legal.isEmpty()) return null
    var best: Move? = null
    var bestScore = 0
    for (m in legal) {
        val cap = after[m.to]
        var score = when (if (cap != 0) Piece.type(cap) else null) {
            PieceType.ROOK -> 900
            PieceType.CANNON, PieceType.HORSE -> 450
            PieceType.ADVISOR, PieceType.ELEPHANT -> 200
            PieceType.PAWN -> 120
            else -> 0
        }
        val next = after.copy().also { it.makeMove(m) }
        if (next.inCheck) {
            score += if (next.legalMoves().isEmpty()) 5000 else 280
        }
        if (score > bestScore) {
            bestScore = score
            best = m
        }
    }
    return best
}
