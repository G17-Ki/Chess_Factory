package com.yijie.xiangqi.ui.screens.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.TrapHitStage
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalAppTheme
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.launch

/**
 * 极简摆盘 & 3~6 步查野路子飞刀复仇全屏工作台：
 * - 单手切换「走步查谱」与「自由摆盘」；
 * - 实时四层镜像无关查谱（321 飞刀 → 48 讲课程 → 27,659 节点开局树 → 本地 Pikafish 1.5s 破招）；
 * - 3 条直接复仇出口：练这把飞刀/看第 XX 讲视频 · 送进打谱台深析 · 立刻复仇陪练。
 */
@Composable
fun BoardEditorOverlay(
    seed: BoardEditorSeed,
    onDismiss: () -> Unit,
    onRequestReCrop: (() -> Unit)? = null,
) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val feedback = LocalGameFeedback.current
    val theme = LocalAppTheme.current
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val prefs = LocalAppPreferences.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val model = remember(seed) { BoardEditorModel(graph, scope, seed) }
    var showTurnConfirmHint by remember(seed) { mutableStateOf(seed.fromOcr) }
    val boardState = rememberBoardState()
    BackHandler(onBack = onDismiss)
    DisposableEffect(model) {
        onDispose { model.close() }
    }

    val pos = model.position
    val lookup = model.lookup
    val topTrap = lookup?.traps?.firstOrNull()
    val topCourse = lookup?.courses?.firstOrNull()
    val counter = model.engineCounter
    val revengeCand = model.recommendedRevengeCandidate(prefs.coachTone, prefs.proMode)

    fun saveRevengeMistake() {
        scope.launch {
            val ok = model.saveCurrentAsRevengeMistake(prefs.coachTone, prefs.proMode)
            Toast.makeText(
                context,
                if (ok) "已收入首页「昨日大漏复仇战」" else "当前局面暂无可收录的推荐着法",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val arrows = remember(pos.key, topTrap, topCourse, counter, model.mode) {
        buildList {
            if (counter != null && pos.isLegal(counter.bestMove)) {
                add(BoardArrow(counter.bestMove, ArrowKind.PRIMARY))
            } else if (topTrap != null && topTrap.backPlies == 0) {
                when (topTrap.stage) {
                    TrapHitStage.AFTER_BAIT -> {
                        if (pos.isLegal(topTrap.refutation)) add(BoardArrow(topTrap.refutation, ArrowKind.PRIMARY))
                    }
                    TrapHitStage.ON_SETUP -> {
                        if (pos.isLegal(topTrap.bait)) add(BoardArrow(topTrap.bait, ArrowKind.THREAT))
                        topTrap.safeMove?.takeIf { pos.isLegal(it) }?.let { add(BoardArrow(it, ArrowKind.PRIMARY)) }
                    }
                }
            } else if (topCourse?.actualNextMove != null) {
                val courseMove = topCourse.actualNextMove
                if (courseMove != null && pos.isLegal(courseMove)) {
                    add(BoardArrow(courseMove, ArrowKind.PRIMARY))
                }
            } else {
                lookup?.opening?.moves?.firstOrNull()?.move?.takeIf { pos.isLegal(it) }?.let {
                    add(BoardArrow(it, ArrowKind.SECONDARY))
                }
            }
        }
    }

    fun copyFen() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("YiJie FEN", model.currentFen))
        Toast.makeText(context, "已复制当前 FEN 到剪贴板", Toast.LENGTH_SHORT).show()
    }

    fun openInStudy() {
        if (!model.isValid) {
            Toast.makeText(context, model.issues.firstOrNull()?.message ?: "盘面尚未合法", Toast.LENGTH_SHORT).show()
            return
        }
        if (model.walkMoves.isNotEmpty()) {
            nav.open(
                NavRequest.Study(
                    startFen = model.walkBaseFen,
                    moves = model.walkMoves.map { it.uci },
                    title = "摆盘查招（${model.walkMoves.size} 步）",
                    startPly = model.walkMoves.size,
                ),
            )
        } else {
            nav.open(NavRequest.Study(startFen = model.currentFen, title = "自定义摆盘分析"))
        }
        onDismiss()
    }

    fun openRevengeSpar() {
        if (!model.isValid) {
            Toast.makeText(context, model.issues.firstOrNull()?.message ?: "盘面尚未合法", Toast.LENGTH_SHORT).show()
            return
        }
        nav.open(
            NavRequest.Spar(
                startFen = if (model.walkMoves.isNotEmpty()) model.walkBaseFen else model.currentFen,
                moves = if (model.walkMoves.isNotEmpty()) model.walkMoves.map { it.uci } else emptyList(),
                title = topTrap?.let { "复仇陪练 · ${it.trap.name.take(12)}" } ?: "摆盘复仇陪练",
                source = "摆盘查飞刀",
                userSide = model.orientation,
            ),
        )
        onDismiss()
    }

    val adaptive = LocalAdaptiveLayout.current
    AdaptiveBoardScaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(theme.backdrop))
            .windowInsetsPadding(WindowInsets.safeDrawing),
        header = {
            ScreenHeader(
                title = if (seed.fromOcr) "截屏识盘核对" else "摆盘查飞刀",
                subtitle = model.headerSubtitle,
                onBack = onDismiss,
            ) {
                if (seed.ocrImagePath != null && onRequestReCrop != null) {
                    EditorPill(
                        text = "重框棋盘",
                        selected = false,
                        accent = scheme.tertiary,
                        onClick = onRequestReCrop,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                StatusPill(
                    if (model.sideToMove == Side.RED) "红先" else "黑先",
                    color = if (model.sideToMove == Side.RED) crimson else scheme.onSurface,
                )
            }

            // 双模式切换条 + 预设快捷按钮
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EditorMode.entries.forEach { m ->
                    val selected = model.mode == m
                    val enabled = m != EditorMode.WALK_OPENING || model.isValid
                    EditorPill(
                        text = m.label,
                        selected = selected,
                        accent = if (m == EditorMode.WALK_OPENING) crimson else scheme.primary,
                        enabled = enabled,
                        onClick = { model.switchMode(m) },
                    )
                }
                EditorPill(
                    text = if (model.sideToMove == Side.RED) "换黑先" else "换红先",
                    selected = showTurnConfirmHint,
                    accent = if (showTurnConfirmHint) crimson else scheme.tertiary,
                    onClick = {
                        showTurnConfirmHint = false
                        model.toggleSideToMove()
                    },
                )
                EditorPill(
                    text = "清空",
                    selected = false,
                    accent = scheme.outline,
                    onClick = { model.clearKeepKings() },
                )
            }

            if (showTurnConfirmHint) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(crimson.copy(alpha = 0.11f))
                        .border(1.dp, crimson.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        buildString {
                            append(if (seed.autoFlipped) "已自动翻转黑下视角" else "识盘初稿已就绪")
                            append(" · 请核对当前「")
                            append(if (model.sideToMove == Side.RED) "红先" else "黑先")
                            append("」")
                        },
                        fontSize = 11.sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "确认",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = crimson,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showTurnConfirmHint = false }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        },
        board = { maxBoard ->
            BoardWithSidebar(maxBoardHeight = maxBoard) { bm ->
                XiangqiBoard(
                    position = pos,
                    modifier = bm,
                    orientation = model.orientation,
                    lastMove = model.lastWalkMove,
                    arrows = arrows,
                    warningSquares = model.warningSquares,
                    selectableSide = if (model.mode == EditorMode.WALK_OPENING && model.isValid) pos.sideToMove else null,
                    interactive = model.mode == EditorMode.WALK_OPENING && model.isValid,
                    animateMoves = model.mode == EditorMode.WALK_OPENING,
                    state = boardState,
                    onIllegalMove = { feedback.error() },
                    onEditTap = if (model.mode == EditorMode.SETUP_POSITION) ({ sq -> model.onEditSquareTap(sq) }) else null,
                    onEditDrag = if (model.mode == EditorMode.SETUP_POSITION) ({ from, to -> model.onEditSquareDrag(from, to) }) else null,
                    onMove = { mv ->
                        val before = model.position
                        if (model.playWalkMove(mv)) feedback.move(before, mv)
                    },
                )
            }
        },
        body = {
            Spacer(Modifier.height(6.dp))

            // 自由摆盘态：单手红 7 / 黑 7 + 橡皮擦子力托盘
            if (model.mode == EditorMode.SETUP_POSITION) {
                PiecePalette(model = model, crimson = crimson)
                Spacer(Modifier.height(4.dp))
            } else if (model.walkNotations.isNotEmpty()) {
                Text(
                    "已走 ${model.walkNotations.size} 步：${model.walkNotations.joinToString(" ")}",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

            // 合法性实时纠错卡（或 2C 低置信度核对提示）
            if (model.issues.isNotEmpty()) {
                val warnColor = Color(0xFFD97706)
                SectionCard("盘面待修正（琥珀环已标出）") {
                    model.issues.distinctBy { it.message }.take(4).forEach { issue ->
                        Text("• ${issue.message}", fontSize = 13.sp, color = warnColor, modifier = Modifier.padding(vertical = 2.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("修正后即可自动检索 321 把飞刀、48 讲课程与本地引擎破招。", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            } else {
                if (model.uncertainSquares.isNotEmpty()) {
                    Text(
                        "琥珀环标注了 ${model.uncertainSquares.size} 处低置信度位置，点选或拖动修正后环标自动消除。",
                        fontSize = 12.sp,
                        color = Color(0xFFD97706),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
                LookupResultCard(
                    model = model,
                    crimson = crimson,
                    tone = prefs.coachTone,
                    proMode = prefs.proMode,
                    onOpenTrap = { id -> nav.open(NavRequest.Trap(id)); onDismiss() },
                    onOpenCourse = { lessonId, varId ->
                        nav.open(NavRequest.Course(lessonId = lessonId, variationId = varId, autoSeek = true))
                        onDismiss()
                    },
                    onPlayMove = { mv ->
                        if (model.mode == EditorMode.SETUP_POSITION) model.switchMode(EditorMode.WALK_OPENING)
                        val before = model.position
                        if (model.playWalkMove(mv)) feedback.move(before, mv)
                    },
                )
                if (revengeCand != null) {
                    val savedNow = model.isCurrentRevengeSaved
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background((if (savedNow) Color(0xFF2E7D56) else crimson).copy(alpha = 0.09f))
                            .border(
                                1.dp,
                                (if (savedNow) Color(0xFF2E7D56) else crimson).copy(alpha = 0.36f),
                                RoundedCornerShape(14.dp),
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (savedNow) "已入首页复仇队列" else "收入复仇错题（正解：${revengeCand.bestCn}）",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (savedNow) Color(0xFF2E7D56) else scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (savedNow) "回到首页即可 10 秒报仇，刻进肌肉记忆" else "写进错题本并自动挂到首页「昨日大漏复仇战」",
                                fontSize = 11.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = ::saveRevengeMistake,
                            enabled = !model.savingRevenge && !savedNow,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                when {
                                    model.savingRevenge -> "收录中…"
                                    savedNow -> "✓ 已收入"
                                    else -> "收入复仇错题"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (savedNow) Color(0xFF2E7D56) else crimson,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        },
        footer = {
            // 底部单手工具栏 + 复仇出口
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = if (adaptive.isShortHeight) 4.dp else 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolBar(Modifier.weight(1f), horizontalPadding = 0.dp) {
                    ToolButton(
                        YiJieIcons.Undo,
                        if (model.mode == EditorMode.WALK_OPENING) "悔步" else "标准",
                        onClick = { if (model.mode == EditorMode.WALK_OPENING) model.undoWalkMove() else model.resetStandard() },
                        enabled = model.mode == EditorMode.SETUP_POSITION || model.walkMoves.isNotEmpty(),
                    )
                    ToolButton(YiJieIcons.Flip, "翻转", onClick = { model.flipBoard() })
                    ToolButton(YiJieIcons.Hint, "破招", onClick = { model.runEngineCounter(1500L) }, enabled = model.isValid && !model.engineSearching)
                    ToolButton(YiJieIcons.Study, "打谱", onClick = ::openInStudy, enabled = model.isValid)
                }
                val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
                Button(
                    onClick = ::openRevengeSpar,
                    enabled = model.isValid,
                    colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = if (adaptive.isShortHeight) 8.dp else 10.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("复仇开打", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            // 复制 FEN 轻量尾条
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (model.mode == EditorMode.WALK_OPENING) "点选棋子走出对手野路子，随时点「破招」" else "点空位落子 · 点同子清除 · 拖出盘外删除",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "复制 FEN",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = ::copyFen)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        },
        singlePaneBoardReserve = 224.dp,
    )
}

@Composable
private fun PiecePalette(model: BoardEditorModel, crimson: Color) {
    val scheme = MaterialTheme.colorScheme
    val redPieces = listOf(Piece.R_KING, Piece.R_ADVISOR, Piece.R_ELEPHANT, Piece.R_HORSE, Piece.R_ROOK, Piece.R_CANNON, Piece.R_PAWN)
    val blackPieces = listOf(Piece.B_KING, Piece.B_ADVISOR, Piece.B_ELEPHANT, Piece.B_HORSE, Piece.B_ROOK, Piece.B_CANNON, Piece.B_PAWN)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            redPieces.forEach { p ->
                PieceBrushCell(
                    label = Piece.chineseName(p).toString(),
                    remaining = model.remainingCount(p),
                    selected = model.selectedBrush == p,
                    fg = crimson,
                    modifier = Modifier.weight(1f),
                    onClick = { model.selectedBrush = p },
                )
            }
            PieceBrushCell(
                label = "擦",
                remaining = -1,
                selected = model.selectedBrush == Piece.EMPTY,
                fg = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                onClick = { model.selectedBrush = Piece.EMPTY },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            blackPieces.forEach { p ->
                PieceBrushCell(
                    label = Piece.chineseName(p).toString(),
                    remaining = model.remainingCount(p),
                    selected = model.selectedBrush == p,
                    fg = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                    onClick = { model.selectedBrush = p },
                )
            }
            PieceBrushCell(
                label = "归位",
                remaining = -1,
                selected = false,
                fg = scheme.tertiary,
                modifier = Modifier.weight(1f),
                onClick = { model.resetStandard() },
            )
        }
    }
}

@Composable
private fun PieceBrushCell(
    label: String,
    remaining: Int,
    selected: Boolean,
    fg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val bg = if (selected) fg.copy(alpha = 0.16f) else scheme.surfaceContainer.copy(alpha = 0.88f)
    val borderColor = if (selected) fg else scheme.outlineVariant.copy(alpha = 0.55f)
    Column(
        modifier
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            fontFamily = if (label.length == 1) BrandKaiFamily else null,
            fontSize = if (label.length == 1) 16.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (remaining == 0) fg.copy(alpha = 0.42f) else fg,
            maxLines = 1,
        )
        if (remaining >= 0) {
            Text(
                "$remaining",
                fontSize = 10.sp,
                color = if (remaining == 0) scheme.outline else scheme.onSurfaceVariant,
                maxLines = 1,
            )
        } else {
            Text("·", fontSize = 10.sp, color = Color.Transparent)
        }
    }
}

@Composable
private fun LookupResultCard(
    model: BoardEditorModel,
    crimson: Color,
    tone: com.yijie.xiangqi.training.explain.CoachTone,
    proMode: Boolean,
    onOpenTrap: (Long) -> Unit,
    onOpenCourse: (String, String) -> Unit,
    onPlayMove: (com.yijie.xiangqi.core.Move) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val pos = model.position
    val lookup = model.lookup
    val counter = model.engineCounter

    // 第 1 层：命中飞刀库（支持左右镜像 & 历史回溯 2 步）
    val trapHit = lookup?.traps?.firstOrNull()
    if (trapHit != null) {
        val trap = trapHit.trap
        val isAfterBait = trapHit.stage == TrapHitStage.AFTER_BAIT
        val keyMoveCn = if (trapHit.backPlies == 0) {
            if (isAfterBait && pos.isLegal(trapHit.refutation)) Notation.toChinese(pos, trapHit.refutation)
            else if (!isAfterBait && pos.isLegal(trapHit.bait)) Notation.toChinese(pos, trapHit.bait)
            else null
        } else null
        val safeCn = if (trapHit.backPlies == 0 && !isAfterBait) {
            trapHit.safeMove?.takeIf { pos.isLegal(it) }?.let { Notation.toChinese(pos, it) }
        } else null
        SectionCard(
            if (trapHit.backPlies > 0) "刚才第 ${trapHit.backPlies} 步前擦过经典飞刀"
            else if (trapHit.mirrored) "⚡ 命中飞刀库（镜像对称）"
            else "⚡ 命中飞刀库",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    trap.name,
                    fontFamily = BrandKaiFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = crimson,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                StatusPill(CoachNarrator.cpToShortLoss(trap.cpDrop, trap.cpDrop >= 1200), color = crimson)
            }
            Spacer(Modifier.height(4.dp))
            val tip = when {
                trapHit.backPlies > 0 -> "刚才这路变化藏着经典陷阱，点下方直接进去演练防反招法。"
                isAfterBait && keyMoveCn != null -> "对手刚落套！绿金箭头「$keyMoveCn」即为痛击反杀正着。"
                !isAfterBait && keyMoveCn != null -> {
                    val verb = if (trap.baitCaptures) "贪吃" else "误走"
                    "高危警戒：红箭头「$keyMoveCn」是诱着（一旦$verb 即中伏）" +
                        (safeCn?.let { "；稳妥正着走绿金箭头「$it」" } ?: "")
                }
                else -> CoachNarrator.narrateTrapPreview(trap.explanation, trap.cpDrop, tone, proMode, trap.baitCaptures)
            }
            Text(tip, fontSize = 13.sp, lineHeight = 18.sp, color = scheme.onSurface)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onOpenTrap(trap.id) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("练这把飞刀 ›", fontSize = 12.sp, color = crimson, fontWeight = FontWeight.SemiBold)
                }
                if (trapHit.backPlies == 0 && isAfterBait && pos.isLegal(trapHit.refutation)) {
                    OutlinedButton(
                        onClick = { onPlayMove(trapHit.refutation) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text("走反杀着 ${keyMoveCn ?: ""}", fontSize = 12.sp)
                    }
                }
            }
        }
    }

    // 第 2 层：命中《布局一点通》48 讲视频课程
    val courseHit = lookup?.courses?.firstOrNull()
    if (courseHit != null) {
        val nextCn = courseHit.actualNextMove?.takeIf { pos.isLegal(it) }?.let { Notation.toChinese(pos, it) }
        SectionCard("命中《布局一点通》第 ${courseHit.hit.lessonNumber} 讲") {
            Text(
                "${courseHit.hit.lessonTitle} · ${courseHit.hit.varTitle}",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = scheme.onSurface,
            )
            if (nextCn != null) {
                Spacer(Modifier.height(3.dp))
                Text(
                    "老师推荐续着：「$nextCn」${if (courseHit.mirrored) "（已自动按左右镜像对齐）" else ""}",
                    fontSize = 13.sp,
                    color = scheme.tertiary,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onOpenCourse(courseHit.hit.lessonId, courseHit.hit.varId) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("看第 ${courseHit.hit.lessonNumber} 讲视频 ›", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                val courseNextMove = courseHit.actualNextMove
                if (courseNextMove != null && pos.isLegal(courseNextMove)) {
                    OutlinedButton(
                        onClick = { onPlayMove(courseNextMove) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("跟走 $nextCn", fontSize = 12.sp)
                    }
                }
            }
        }
    }

    // 第 3 层：命中开局树（非飞刀非课程时展示前 3 条高频谱着）
    val openingMoves = lookup?.opening?.moves.orEmpty().filter { pos.isLegal(it.move) }.take(3)
    if (trapHit == null && courseHit == null && openingMoves.isNotEmpty()) {
        SectionCard("开局谱高频应着（共 ${lookup?.opening?.games ?: 0} 局）") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                openingMoves.forEach { bm ->
                    val cn = Notation.toChinese(pos, bm.move)
                    EditorPill(
                        text = "$cn ${(bm.pct).toInt()}%",
                        selected = false,
                        accent = scheme.primary,
                        onClick = { onPlayMove(bm.move) },
                    )
                }
            }
        }
    }

    // 第 4 层：野路子脱谱（或用户主动点「破招」）→ 本地 Pikafish 1.5s 实时破招
    if (model.engineSearching || counter != null || model.engineError != null || (lookup != null && lookup.isOffBook)) {
        SectionCard(if (lookup?.isOffBook == true) "野路子脱谱 · 本地引擎破招" else "本地引擎破招参考") {
            when {
                model.engineSearching -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = crimson)
                        Spacer(Modifier.width(8.dp))
                        Text("Pikafish 正在推演第一反击着（约 1.5 秒）…", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    }
                }
                counter != null -> {
                    Text(
                        counter.plainSummary(pos.sideToMove, tone, proMode),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        lineHeight = 20.sp,
                    )
                    if (counter.pvCn.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text("后续变化：${counter.pvCn}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                    if (pos.isLegal(counter.bestMove)) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { onPlayMove(counter.bestMove) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("走出破招「${counter.bestCn}」", fontSize = 12.sp, color = crimson, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                model.engineError != null -> {
                    Text(model.engineError!!, fontSize = 12.sp, color = scheme.error)
                }
                else -> {
                    Text("已离开常规开局库，点击下方「破招」立即由本地引擎算出最佳反击。", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun EditorPill(
    text: String,
    selected: Boolean,
    accent: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else scheme.surfaceContainer.copy(alpha = 0.85f))
            .border(1.dp, if (selected) accent else scheme.outlineVariant.copy(alpha = 0.55f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                !enabled -> scheme.outline
                selected -> accent
                else -> scheme.onSurface
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}
