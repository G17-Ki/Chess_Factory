package com.yijie.xiangqi.ui.screens.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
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
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalAppTheme
import com.yijie.xiangqi.ui.theme.redSideAccent
import com.yijie.xiangqi.training.analysis.MoveBadge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 零问卷 · 3 秒见棋盘破飞刀首启破冰体验（同时支持从设置页/飞刀库进入的「重温体验」模式）。
 * @param isReplay true 时仅体验破冰流程，不覆写用户现有段位、武器库或 Pro Mode 设置。
 */
@Composable
fun OnboardingOverlay(
    isReplay: Boolean,
    onDismiss: () -> Unit,
) {
    val graph = LocalDataGraph.current
    val feedback = LocalGameFeedback.current
    val theme = LocalAppTheme.current
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val scope = rememberCoroutineScope()

    var step by remember { mutableStateOf(OnboardingStep.PICK_RANK) }
    var loadingTier by remember { mutableStateOf<OnboardingRankTier?>(null) }
    var script by remember { mutableStateOf<OnboardingPuzzleScript?>(null) }
    var ply by remember { mutableIntStateOf(0) }
    var hintMove by remember { mutableStateOf<Move?>(null) }
    var coachMsg by remember { mutableStateOf<String?>(null) }
    var sealEvent by remember { mutableStateOf<SealEvent?>(null) }
    var sealCounter by remember { mutableIntStateOf(0) }
    var enableProOnFinish by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var appliedStarterCount by remember { mutableIntStateOf(0) }
    var waitingOpponent by remember { mutableStateOf(false) }
    var sharePayload by remember { mutableStateOf<SharePosterPayload?>(null) }
    val boardState = rememberBoardState()

    // 预演示：自动走出诱导着与对手贪吃着
    LaunchedEffect(step, script) {
        val sc = script ?: return@LaunchedEffect
        if (step != OnboardingStep.DEMO_LURE) return@LaunchedEffect
        ply = sc.demoStartPly
        hintMove = null
        coachMsg = "看好了：对手刚要贪子落套…"
        delay(380)
        while (ply < sc.baitEndPly) {
            val pos = sc.record.positionAt(ply)
            val m = sc.record.moves[ply]
            feedback.move(pos, m)
            ply++
            delay(560)
        }
        coachMsg = sc.tier.hook
        step = OnboardingStep.USER_PLAY
    }

    // 对手自动应着
    LaunchedEffect(step, ply, script) {
        val sc = script ?: return@LaunchedEffect
        if (step != OnboardingStep.USER_PLAY) return@LaunchedEffect
        if (ply >= sc.targetEndPly) return@LaunchedEffect
        val pos = sc.record.positionAt(ply)
        if (pos.sideToMove != sc.userSide) {
            waitingOpponent = true
            delay(480)
            val oppMove = sc.record.moves.getOrNull(ply)
            if (oppMove != null) {
                feedback.move(pos, oppMove)
                ply++
            }
            waitingOpponent = false
        }
    }

    fun selectTier(tier: OnboardingRankTier) {
        if (loadingTier != null) return
        loadingTier = tier
        enableProOnFinish = false
        scope.launch {
            val trap = withContext(Dispatchers.IO) {
                val kb = graph.knowledge()
                kb.trap(tier.trapId) ?: kb.traps(minStars = 4, limit = 1).firstOrNull() ?: kb.traps(limit = 1).firstOrNull()
            }
            loadingTier = null
            if (trap == null) {
                if (!isReplay) graph.settings.update { it.copy(onboarded = true) }
                onDismiss()
                return@launch
            }
            script = OnboardingPuzzleScript.fromTrap(tier, trap)
            step = OnboardingStep.DEMO_LURE
        }
    }

    fun skipAndEnter() {
        if (finishing) return
        finishing = true
        scope.launch {
            if (!isReplay) graph.settings.update { it.copy(onboarded = true) }
            onDismiss()
        }
    }

    fun completeAndEnter() {
        if (finishing) return
        finishing = true
        val sc = script
        scope.launch {
            if (!isReplay && sc != null) {
                val rank = sc.tier.rank
                withContext(Dispatchers.IO) {
                    runCatching { graph.training.ensureTrapCards(sc.trap, rank) }
                    val added = runCatching { graph.training.enableStarterSkeletons(rank, count = 3) }.getOrDefault(0)
                    appliedStarterCount = added
                }
                graph.settings.update { cur ->
                    cur.copy(
                        onboarded = true,
                        trainingRank = rank,
                        sparringRank = rank,
                        proMode = if (sc.tier.offerProMode && enableProOnFinish) true else cur.proMode,
                    )
                }
            }
            onDismiss()
        }
    }

    val previewPos = remember { Position.startpos() }
    val curScript = script
    val boardPos = curScript?.record?.positionAt(ply.coerceIn(0, curScript.record.size)) ?: previewPos
    val orientation = curScript?.userSide ?: Side.RED
    val lastMove = curScript?.record?.lastMoveAt(ply.coerceIn(0, curScript.record.size))
    val arrows = remember(hintMove, step, ply, curScript) {
        buildList {
            if (step == OnboardingStep.USER_PLAY && hintMove != null && boardPos.isLegal(hintMove!!)) {
                add(BoardArrow(hintMove!!, ArrowKind.PRIMARY))
            }
        }
    }
    val badges = remember(step, ply, lastMove) {
        if (step == OnboardingStep.COMPLETE && lastMove != null) {
            listOf(BoardBadge(lastMove.to, MoveBadge.STRIKE))
        } else {
            emptyList()
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    AdaptiveBoardScaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(theme.backdrop))
            .windowInsetsPadding(WindowInsets.safeDrawing),
        header = {
            // 顶部轻栏：品牌印记 + 随时跳过
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = if (adaptive.isShortHeight) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (isReplay) "弈阶 · 破冰" else "弈阶",
                    fontFamily = BrandKaiFamily,
                    fontSize = if (adaptive.isShortHeight) 18.sp else 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    when (step) {
                        OnboardingStep.PICK_RANK -> "3 秒开局"
                        OnboardingStep.DEMO_LURE -> "演示中"
                        OnboardingStep.USER_PLAY -> {
                            val done = curScript?.userMovesDone(ply) ?: 0
                            val total = curScript?.userMovesTotal ?: 2
                            "破局 ${(done + 1).coerceAtMost(total)}/$total"
                        }
                        OnboardingStep.COMPLETE -> "初战告捷"
                    },
                    color = crimson,
                )
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { skipAndEnter() },
                    enabled = !finishing,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        when {
                            isReplay -> "关闭 ›"
                            step == OnboardingStep.PICK_RANK -> "跳过，直接进首页 ›"
                            else -> "跳过 ›"
                        },
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        },
        board = { maxBoard ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                BoardWithSidebar(maxBoardHeight = maxBoard) { m ->
                    Box(m) {
                        XiangqiBoard(
                            position = boardPos,
                            modifier = Modifier.fillMaxSize(),
                            orientation = orientation,
                            lastMove = lastMove,
                            arrows = arrows,
                            badges = badges,
                            selectableSide = if (step == OnboardingStep.USER_PLAY && !waitingOpponent) orientation else null,
                            interactive = step == OnboardingStep.USER_PLAY && !waitingOpponent && curScript != null && boardPos.sideToMove == orientation,
                            state = boardState,
                            onIllegalMove = { feedback.error() },
                            onMove = { mv ->
                                val sc = curScript ?: return@XiangqiBoard
                                when (val res = sc.evaluateMove(ply, mv)) {
                                    is OnboardingMoveOutcome.Correct -> {
                                        hintMove = null
                                        feedback.move(boardPos, mv)
                                        ply = res.nextPly
                                        if (res.finished) {
                                            coachMsg = sc.tier.winLine
                                            sealCounter++
                                            sealEvent = SealEvent(sealCounter, "飞刀命中 ⚡", "初战告捷")
                                            feedback.strike()
                                            scope.launch {
                                                delay(950)
                                                step = OnboardingStep.COMPLETE
                                            }
                                        } else {
                                            coachMsg = "好棋「${res.playedCn}」！对手被迫应招，继续乘胜追击！"
                                        }
                                    }
                                    is OnboardingMoveOutcome.GentleRetry -> {
                                        feedback.error()
                                        hintMove = res.expected
                                        coachMsg = res.tip
                                    }
                                }
                            },
                        )
                        HighlightSealOverlay(
                            event = sealEvent,
                            modifier = Modifier.fillMaxSize(),
                            avoidSquare = lastMove?.to,
                            orientation = orientation,
                        )
                    }
                }
            }
        },
        body = {
            // 下半屏 / 右栏：动态互动区
            AnimatedContent(
                targetState = step,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "onboardingStep",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { current ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (current) {
                        OnboardingStep.PICK_RANK -> {
                            Text(
                                "选一个接近你现在棋力的印章，3 秒破掉第一把实战飞刀",
                                fontFamily = BrandKaiFamily,
                                fontSize = 19.sp,
                                lineHeight = 26.sp,
                                color = scheme.onSurface,
                            )
                            Text(
                                "无需填问卷：点选后直接开打，破冰完成即为你校准陪练与入门开局。",
                                fontSize = 13.sp,
                                color = scheme.onSurfaceVariant,
                            )
                            OnboardingRankTier.entries.forEach { tier ->
                                val busy = loadingTier == tier
                                val shape = RoundedCornerShape(16.dp)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(shape)
                                        .background(scheme.surfaceContainer.copy(alpha = 0.94f))
                                        .border(1.2.dp, crimson.copy(alpha = 0.42f), shape)
                                        .clickable(enabled = loadingTier == null) { selectTier(tier) }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            tier.title,
                                            fontFamily = BrandKaiFamily,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = crimson,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            tier.subtitle,
                                            fontSize = 13.sp,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                    if (busy) {
                                        CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                                    } else {
                                        StatusPill("立即破局 ›", color = crimson)
                                    }
                                }
                            }
                        }

                        OnboardingStep.DEMO_LURE, OnboardingStep.USER_PLAY -> {
                            val sc = curScript
                            val shape = RoundedCornerShape(16.dp)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(crimson.copy(alpha = 0.09f))
                                    .border(1.dp, crimson.copy(alpha = 0.42f), shape)
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    if (current == OnboardingStep.DEMO_LURE) "对手正贪吃落套…" else "轮到你痛击！（你执${if (orientation == Side.RED) "红" else "黑"}）",
                                    fontFamily = BrandKaiFamily,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = crimson,
                                )
                                Text(
                                    coachMsg ?: sc?.tier?.hook.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    lineHeight = 22.sp,
                                    color = scheme.onSurface,
                                )
                            }
                            if (current == OnboardingStep.USER_PLAY && sc != null) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val exp = sc.expectedMoveAt(ply)
                                            if (exp != null && boardPos.isLegal(exp)) {
                                                hintMove = exp
                                                coachMsg = "提示：试试绿金箭头指的「${com.yijie.xiangqi.core.Notation.toChinese(boardPos, exp)}」！"
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("给我指路")
                                    }
                                    OutlinedButton(
                                        onClick = { step = OnboardingStep.PICK_RANK; script = null; hintMove = null },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("换个档位")
                                    }
                                }
                            }
                        }

                        OnboardingStep.COMPLETE -> {
                            val sc = curScript
                            val tier = sc?.tier ?: OnboardingRankTier.L3_4
                            val shape = RoundedCornerShape(18.dp)
                            val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(scheme.surfaceContainer.copy(alpha = 0.95f))
                                    .border(1.2.dp, crimson.copy(alpha = 0.45f), shape)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "漂亮！你已破掉第一把实战飞刀",
                                    fontFamily = BrandKaiFamily,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = crimson,
                                )
                                Text(
                                    tier.winLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurface,
                                )
                                if (isReplay) {
                                    Text(
                                        "当前为「重温破冰体验」模式，退出后不会改动你的现有段位、武器库与学习进度。",
                                        fontSize = 12.sp,
                                        color = scheme.onSurfaceVariant,
                                    )
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("✓ 已将这把飞刀加入抗遗忘复习队列", fontSize = 13.sp, color = scheme.tertiary)
                                        Text("✓ 陪练与训练已按「${tier.rank.label}」自动校准", fontSize = 13.sp, color = scheme.tertiary)
                                        Text("✓ 已为你精选 3 条高频骨架开局（随时可增删）", fontSize = 13.sp, color = scheme.tertiary)
                                    }
                                    if (tier.offerProMode) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(scheme.surfaceVariant.copy(alpha = 0.55f))
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text("开启专业棋手模式（Pro Mode）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                                                Text("直出引擎多变、精确 cp/ACPL 与全部高阶筛选（随时可在设置切回）", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                                            }
                                            Switch(checked = enableProOnFinish, onCheckedChange = { enableProOnFinish = it })
                                        }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                OutlinedButton(
                                    onClick = {
                                        val before = if (sc != null && ply > 0) sc.record.positionAt(ply - 1) else null
                                        sharePayload = SharePosterPayload.fromStrike(
                                            title = sc?.trap?.name ?: "初战破飞刀",
                                            subtitle = "弈阶破冰挑战 · ${tier.title}",
                                            sealTitle = "飞刀命中",
                                            sealSubtitle = "初战告捷",
                                            position = boardPos,
                                            orientation = orientation,
                                            fatalMove = lastMove,
                                            badge = MoveBadge.STRIKE,
                                            tags = listOf(tier.title, "${sc?.userMovesTotal ?: 2} 步破局", "首战告捷"),
                                            coachQuote = tier.winLine,
                                            beforePosition = before,
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                ) {
                                    Text("分享首胜战报图", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Button(
                                    onClick = { completeAndEnter() },
                                    enabled = !finishing,
                                    colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        if (finishing) "正在准备首页…" else if (isReplay) "完成体验，返回页面" else "进入弈阶首页",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        singlePaneBoardHeightProvider = { viewportH ->
            val compactH = when (step) {
                OnboardingStep.PICK_RANK -> 260f
                OnboardingStep.COMPLETE -> 250f
                else -> 380f
            }
            if (adaptive.isSinglePaneWide) {
                adaptive.singlePaneStudyBoardBudgetDp(viewportH.value, 0.50f, compactH, 600f).dp
            } else {
                compactH.dp
            }
        },
        scrollableSinglePane = false,
        scrollableTwoPaneBody = false,
    )
    sharePayload?.let { payload ->
        SharePosterSheet(payload = payload, onDismiss = { sharePayload = null })
    }
}
