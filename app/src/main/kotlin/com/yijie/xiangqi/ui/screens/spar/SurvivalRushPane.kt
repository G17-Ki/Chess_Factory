package com.yijie.xiangqi.ui.screens.spar

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.Puzzle
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.share.SharePosterPayload
import com.yijie.xiangqi.ui.share.SharePosterSheet
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 连杀排雷生存赛 ViewModel 状态容器（切 Tab 不丢局，绝不触碰 puzzleRating）。
 */
class SurvivalRushModel {
    var state by mutableStateOf(SurvivalRushState())
        private set
    var loading by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var poolSize by mutableIntStateOf(0)
        private set
    var bestForCurrent by mutableIntStateOf(0)
        private set
    var collectedMistakes by mutableStateOf(false)
        private set
    var collectedNote by mutableStateOf<String?>(null)
        private set
    var collecting by mutableStateOf(false)
        private set

    private var rawLoaded = false
    private var rawPuzzles: List<Puzzle> = emptyList()
    private var rawTraps: List<Trap> = emptyList()
    private var cachedTheme: SurvivalTheme? = null
    private var basePool: List<SurvivalItem> = emptyList()
    private val usedUids = HashSet<String>()
    private var recordedFinal = false

    suspend fun ensureLoaded(kb: KnowledgeBase, store: SparProgressStore) {
        if (!rawLoaded) {
            loading = true
            loadError = null
            try {
                val (ps, ts) = withContext(Dispatchers.IO) {
                    kb.puzzles(limit = 5000) to kb.traps(limit = 500)
                }
                rawPuzzles = ps
                rawTraps = ts
                rawLoaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                loadError = "连杀题池加载失败：${t.message}"
                loading = false
                return
            }
            loading = false
        }
        if (state.phase == SurvivalPhase.IDLE) {
            startRun(state.preset, state.theme, store)
        } else {
            bestForCurrent = store.survivalBest(state.recordKey)
        }
    }

    fun startRun(preset: SurvivalPreset, theme: SurvivalTheme, store: SparProgressStore) {
        if (!rawLoaded) {
            state = state.copy(preset = preset, theme = theme)
            return
        }
        if (cachedTheme != theme || basePool.isEmpty()) {
            basePool = SurvivalRushEngine.buildBasePool(rawPuzzles, rawTraps, theme)
            cachedTheme = theme
            poolSize = basePool.size
        }
        usedUids.clear()
        collectedMistakes = false
        collectedNote = null
        recordedFinal = false
        val key = SurvivalRushState.recordKey(preset, theme)
        val prevBest = store.survivalBest(key)
        bestForCurrent = prevBest
        val first = SurvivalRushEngine.pickNextItem(basePool, usedUids, 0, theme)
        if (first != null) usedUids += first.uid
        state = SurvivalRushEngine.startSession(preset, theme, first, previousBest = prevBest)
        loadError = if (first == null) "当前主题暂无可用题目" else null
    }

    fun submitMove(move: Move): Pair<Position, SurvivalMoveFeedback>? {
        val before = runCatching { Fen.parse(state.currentFen, strict = false) }.getOrNull() ?: return null
        val (next, fb) = SurvivalRushEngine.submitMove(state, move)
        if (fb == SurvivalMoveFeedback.IGNORED) return null
        state = next
        return before to fb
    }

    fun tick(deltaMs: Long, store: SparProgressStore) {
        val next = SurvivalRushEngine.tick(state, deltaMs)
        if (next !== state) {
            state = next
            if (next.phase == SurvivalPhase.FINISHED) finalizeIfNeeded(store)
        }
    }

    fun playOpponentReply(): Pair<Position, Move>? {
        val res = SurvivalRushEngine.applyOpponentReply(state) ?: return null
        state = res.first
        return res.second to res.third
    }

    fun finishTransition(store: SparProgressStore) {
        val needsNext = state.lives > 0 && (!state.preset.isTimed || state.remainingMs > 0L)
        val nextItem = if (needsNext) {
            SurvivalRushEngine.pickNextItem(basePool, usedUids, state.attemptedCount, state.theme)
                ?.also { usedUids += it.uid }
        } else null
        val next = SurvivalRushEngine.advanceAfterTransition(state, nextItem)
        state = next
        if (next.phase == SurvivalPhase.FINISHED) finalizeIfNeeded(store)
    }

    fun quit(store: SparProgressStore) {
        val next = SurvivalRushEngine.quit(state)
        state = next
        if (next.phase == SurvivalPhase.FINISHED) finalizeIfNeeded(store)
    }

    private fun finalizeIfNeeded(store: SparProgressStore) {
        if (recordedFinal) return
        recordedFinal = true
        val isNew = store.recordSurvivalResult(state.recordKey, state.solvedCount, state.maxStreak)
        bestForCurrent = store.survivalBest(state.recordKey)
        state = state.copy(isNewRecord = isNew)
    }

    suspend fun collectAllMisses(graph: DataGraph) {
        if (collecting || collectedMistakes || state.misses.isEmpty()) return
        collecting = true
        try {
            var saved = 0
            for (miss in state.misses) {
                val desc = buildString {
                    append("连杀排雷绊脚石（").append(miss.item.title).append("）：")
                    append("误走「").append(miss.wrongChinese).append("」，正解「").append(miss.expectedChinese).append("」。")
                    if (miss.item.explanation.isNotBlank()) append(miss.item.explanation.take(120))
                }
                val id = graph.training.recordRevengeMistake(
                    fen = miss.fenAtFail,
                    bestMove = miss.expectedMove,
                    playedMove = miss.wrongMove,
                    cpLoss = maxOf(450, miss.item.cpDrop),
                    winDrop = 0.25,
                    origin = MistakeOrigins.SURVIVAL,
                    explanation = desc,
                )
                if (id != null) saved++
            }
            collectedMistakes = true
            collectedNote = if (saved > 0) {
                "已将 $saved 块绊脚石收进复仇错题（FSRS），回首页「昨日大漏复仇战」即可立刻报仇！"
            } else {
                "这些局面已收录在你的复仇错题中。"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            collectedNote = "收纳失败：${t.message}"
        } finally {
            collecting = false
        }
    }
}

private val WarmGold = Color(0xFFC58A1E)
private val JadeGreen = Color(0xFF2E7D52)

@Composable
fun SurvivalRushPane(
    vm: SparViewModel,
    store: SparProgressStore,
    modifier: Modifier = Modifier,
    twoPaneTopHeader: (@Composable () -> Unit)? = null,
) {
    val model = vm.survival
    val kb = vm.kb
    val graph = LocalDataGraph.current
    val feedback = LocalGameFeedback.current
    val scope = rememberCoroutineScope()
    val state = model.state
    val adaptive = LocalAdaptiveLayout.current

    var pendingSwitch by remember { mutableStateOf<Pair<SurvivalPreset, SurvivalTheme>?>(null) }

    LaunchedEffect(kb) {
        if (kb != null) model.ensureLoaded(kb, store)
    }

    // 公平停表核心循环：仅在 phase == PLAYING && preset.isTimed 时启动协程，其余冻结阶段立刻取消，0ms 偷跑！
    LaunchedEffect(state.phase, state.preset) {
        if (!state.clockRunning) return@LaunchedEffect
        var lastWall = SystemClock.elapsedRealtime()
        while (isActive && model.state.clockRunning) {
            delay(50L)
            val now = SystemClock.elapsedRealtime()
            val dt = (now - lastWall).coerceIn(0L, 500L)
            lastWall = now
            model.tick(dt, store)
        }
    }

    // 对手 220ms 自动应着 / 0.65s 错着红箭头提示 / 220ms 过题过渡（全期间钟表严格冻结）
    LaunchedEffect(state.phase, state.currentStep, state.attemptedCount) {
        when (state.phase) {
            SurvivalPhase.OPPONENT_AUTO_MOVE -> {
                delay(SurvivalRushState.OPPONENT_REPLY_DELAY_MS)
                model.playOpponentReply()?.let { (before, mv) -> feedback.move(before, mv) }
            }
            SurvivalPhase.WRONG_FEEDBACK -> {
                delay(SurvivalRushState.WRONG_FEEDBACK_DELAY_MS)
                model.finishTransition(store)
            }
            SurvivalPhase.SOLVED_TRANSITION -> {
                delay(SurvivalRushState.SOLVED_TRANSITION_DELAY_MS)
                model.finishTransition(store)
            }
            else -> Unit
        }
    }

    fun requestSwitch(preset: SurvivalPreset, theme: SurvivalTheme) {
        if (preset == state.preset && theme == state.theme) return
        val inActiveRun = state.phase != SurvivalPhase.IDLE &&
            state.phase != SurvivalPhase.WAITING_FIRST_MOVE &&
            state.phase != SurvivalPhase.FINISHED &&
            (state.solvedCount > 0 || state.attemptedCount > 0)
        if (inActiveRun) {
            pendingSwitch = preset to theme
        } else {
            model.startRun(preset, theme, store)
        }
    }

    val configBar: @Composable () -> Unit = {
        SurvivalConfigBar(
            preset = state.preset,
            theme = state.theme,
            onPreset = { requestSwitch(it, state.theme) },
            onTheme = { requestSwitch(state.preset, it) },
        )
    }
    val activeTwoPane = adaptive.useTwoPaneBoard && state.phase != SurvivalPhase.FINISHED && !model.loading && state.phase != SurvivalPhase.IDLE && vm.kbError == null && model.loadError == null

    Column(modifier.fillMaxSize()) {
        if (!activeTwoPane) {
            if (adaptive.useTwoPaneBoard) twoPaneTopHeader?.invoke()
            configBar()
        }

        when {
            vm.kbError != null -> Text(vm.kbError!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(18.dp))
            model.loadError != null -> Text(model.loadError!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(18.dp))
            model.loading || state.phase == SurvivalPhase.IDLE -> {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("正在装填 2,400+ 道零延迟排雷题池…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            state.phase == SurvivalPhase.FINISHED -> {
                AdaptiveCenteredBox(Modifier.weight(1f).fillMaxWidth(), maxWidth = 760.dp) {
                    SurvivalSummaryView(
                        state = state,
                        bestForCurrent = model.bestForCurrent,
                        collected = model.collectedMistakes,
                        collecting = model.collecting,
                        collectedNote = model.collectedNote,
                        onCollectAll = { scope.launch { model.collectAllMisses(graph) } },
                        onRestart = { model.startRun(state.preset, state.theme, store) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            else -> {
                SurvivalActiveView(
                    state = state,
                    bestForCurrent = model.bestForCurrent,
                    twoPaneHeader = if (activeTwoPane) {
                        {
                            twoPaneTopHeader?.invoke()
                            configBar()
                        }
                    } else null,
                    onMove = { mv ->
                        val res = model.submitMove(mv) ?: return@SurvivalActiveView
                        val (before, fb) = res
                        when (fb) {
                            SurvivalMoveFeedback.CORRECT_STEP -> feedback.streakMove(before, mv, model.state.streak)
                            SurvivalMoveFeedback.CORRECT_STEP_WITH_BONUS -> {
                                feedback.streakMove(before, mv, model.state.streak)
                                feedback.timeBonus()
                            }
                            SurvivalMoveFeedback.ITEM_SOLVED -> feedback.streakMove(before, mv, model.state.streak)
                            SurvivalMoveFeedback.ITEM_SOLVED_WITH_BONUS -> {
                                feedback.streakMove(before, mv, model.state.streak)
                                feedback.timeBonus()
                            }
                            SurvivalMoveFeedback.WRONG -> feedback.error()
                            SurvivalMoveFeedback.IGNORED -> Unit
                        }
                    },
                    onRestart = { model.startRun(state.preset, state.theme, store) },
                    onQuit = { model.quit(store) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }

    pendingSwitch?.let { (nextPreset, nextTheme) ->
        AlertDialog(
            onDismissRequest = { pendingSwitch = null },
            title = { Text("切换排雷赛制") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("当前本局已连杀 ${state.solvedCount} 题，切换至「${nextPreset.label} · ${nextTheme.label}」将重新开局，确定切换吗？")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingSwitch = null
                    model.startRun(nextPreset, nextTheme, store)
                }) { Text("重新开局") }
            },
            dismissButton = { TextButton(onClick = { pendingSwitch = null }) { Text("继续当前局") } },
        )
    }
}

/** 1 行轻量胶囊条：左 3 档节奏（3分快闪 / 5分标准 / 无限时3命）+ 分隔符 + 3 档主题（综合排雷 / 纯杀法冲刺 / 飞刀排雷）。 */
@Composable
private fun SurvivalConfigBar(
    preset: SurvivalPreset,
    theme: SurvivalTheme,
    onPreset: (SurvivalPreset) -> Unit,
    onTheme: (SurvivalTheme) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SurvivalPreset.entries.forEach { p ->
            CompactPill(
                label = p.label,
                selected = p == preset,
                accent = crimson,
                onClick = { onPreset(p) },
            )
        }
        Text("·", color = scheme.outlineVariant, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 2.dp))
        SurvivalTheme.entries.forEach { t ->
            CompactPill(
                label = t.label,
                selected = t == theme,
                accent = scheme.primary,
                onClick = { onTheme(t) },
            )
        }
    }
}

@Composable
private fun CompactPill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else scheme.surfaceContainer.copy(alpha = 0.72f))
            .border(1.dp, if (selected) accent.copy(alpha = 0.75f) else scheme.outlineVariant.copy(alpha = 0.55f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SurvivalActiveView(
    state: SurvivalRushState,
    bestForCurrent: Int,
    twoPaneHeader: (@Composable () -> Unit)? = null,
    onMove: (Move) -> Unit,
    onRestart: () -> Unit,
    onQuit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val feedback = LocalGameFeedback.current
    val boardState = rememberBoardState()
    val scroll = rememberScrollState()
    val item = state.currentItem ?: return
    val position = remember(state.currentFen) {
        runCatching { Fen.parse(state.currentFen, strict = false) }.getOrElse { Position.startpos() }
    }

    // 每次触发加时/扣时，在顶栏轻飘 1.1s 提示后淡出
    var showTimeDelta by remember { mutableStateOf(false) }
    LaunchedEffect(state.timeDeltaSeq) {
        if (state.timeDeltaSeq > 0 && state.lastTimeDeltaSec != 0) {
            showTimeDelta = true
            delay(1100L)
            showTimeDelta = false
        }
    }

    val arrows = remember(state.phase, state.wrongMove, state.expectedMove) {
        if (state.phase == SurvivalPhase.WRONG_FEEDBACK) {
            buildList {
                state.wrongMove?.let { add(BoardArrow(it, ArrowKind.THREAT)) }
                state.expectedMove?.let { add(BoardArrow(it, ArrowKind.PRIMARY)) }
            }
        } else emptyList()
    }

    AdaptiveBoardScaffold(
        modifier = modifier,
        hasSidebar = false,
        singlePaneBoardReserve = 104.dp,
        scrollState = scroll,
        header = {
            twoPaneHeader?.invoke()
            // 实时仪表盘：3 条命 + 连杀题数 + 连击徽标 + 倒计时（含停表标与暖金加时飘字）
            SurvivalHudCard(
                state = state,
                bestForCurrent = bestForCurrent,
                showTimeDelta = showTimeDelta,
            )
            // 单行题头胶囊
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    (if (item.solverSide == Side.RED) "红先" else "黑先") +
                        (SurvivalRushEngine.formatMateSteps(item.mate)?.let { " · $it" }
                            ?: if (item.kind != SurvivalItemKind.PUZZLE) " · 飞刀" else ""),
                    color = if (item.solverSide == Side.RED) crimson else scheme.primary,
                )
                StatusPill("第 ${state.displayQuestionNumber} 题 · ${item.rating}", color = scheme.tertiary)
                Text(
                    item.title,
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        },
        board = { maxBoard ->
            BoardWithSidebar(maxBoardHeight = maxBoard) { bm ->
                XiangqiBoard(
                    position = position,
                    modifier = bm,
                    orientation = item.solverSide,
                    lastMove = state.lastMove,
                    arrows = arrows,
                    selectableSide = item.solverSide,
                    interactive = state.canUserMove,
                    inputLocked = !state.canUserMove,
                    state = boardState,
                    onIllegalMove = { feedback.error() },
                    onMove = onMove,
                )
            }
        },
        body = {
            // 底部极简提示行 + 重开/提前结算
            val statusLine = when (state.phase) {
                SurvivalPhase.WAITING_FIRST_MOVE ->
                    if (state.preset.isTimed) "首手启表 · 5连+8s · 12连+12s · 20连+15s"
                    else "无限时 3 命冲极 · 沉心算清每一步绝杀"
                SurvivalPhase.WRONG_FEEDBACK -> {
                    val miss = state.misses.lastOrNull()
                    if (miss != null) {
                        val pen = if (state.preset.isTimed) "（-5秒）" else ""
                        "失手$pen：正解「${miss.expectedChinese}」"
                    } else "失手，切入下一题…"
                }
                SurvivalPhase.SOLVED_TRANSITION -> "漂亮！+${item.solverMovesCount} 步拿下"
                SurvivalPhase.OPPONENT_AUTO_MOVE -> "对方应着…"
                else -> {
                    val nextMilestone = nextBonusMilestone(state.streak)
                    if (state.preset.isTimed && state.streak > 0 && nextMilestone != null) {
                        val (target, sec) = nextMilestone
                        "当前 ${state.streak} 连击 · 再对 ${target - state.streak} 步 +${sec}s"
                    } else {
                        item.subtitle
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    statusLine,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (state.phase == SurvivalPhase.WRONG_FEEDBACK) FontWeight.Bold else FontWeight.Medium,
                    color = when (state.phase) {
                        SurvivalPhase.WRONG_FEEDBACK -> crimson
                        SurvivalPhase.SOLVED_TRANSITION -> JadeGreen
                        else -> scheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (state.attemptedCount > 0 || state.solvedCount > 0) {
                    TextButton(onClick = onQuit, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                        Text("结算", fontSize = 12.sp)
                    }
                }
                TextButton(onClick = onRestart, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                    Text("重开", fontSize = 12.sp)
                }
            }
        },
    )
}

@Composable
private fun SurvivalHudCard(
    state: SurvivalRushState,
    bestForCurrent: Int,
    showTimeDelta: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val lowTime = state.preset.isTimed && state.remainingMs <= 20_000L && state.phase != SurvivalPhase.WAITING_FIRST_MOVE

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.92f))
            .border(1.dp, if (lowTime) crimson.copy(alpha = 0.65f) else scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 3 条命（朱砂实心 vs 暗朱砂碎心）
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(state.maxLives) { idx ->
                val alive = idx < state.lives
                Text(
                    if (alive) "♥" else "♡",
                    fontSize = 18.sp,
                    color = if (alive) crimson else scheme.outlineVariant,
                )
            }
        }

        // 连杀题数 + 连击胶囊
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "连杀 ${state.solvedCount}",
                fontFamily = BrandKaiFamily,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            if (state.streak >= 2) {
                StatusPill("${state.streak}连击", color = WarmGold)
            } else if (bestForCurrent > 0) {
                Text(
                    "最佳 $bestForCurrent",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // 加时/扣时暖金/朱砂飘字
        AnimatedVisibility(visible = showTimeDelta, enter = fadeIn(), exit = fadeOut()) {
            val d = state.lastTimeDeltaSec
            val positive = d > 0
            Text(
                if (positive) "+${d}s" else "${d}s",
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (positive) WarmGold else crimson,
                maxLines = 1,
                softWrap = false,
            )
        }

        // 倒计时 / 无限时标
        if (state.preset.isTimed) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    formatClock(state.remainingMs),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = when {
                        lowTime -> crimson
                        !state.clockRunning -> scheme.onSurfaceVariant
                        else -> scheme.onSurface
                    },
                    maxLines = 1,
                    softWrap = false,
                )
                val freezeTag = when (state.phase) {
                    SurvivalPhase.WAITING_FIRST_MOVE -> "首手启表"
                    SurvivalPhase.OPPONENT_AUTO_MOVE, SurvivalPhase.WRONG_FEEDBACK, SurvivalPhase.SOLVED_TRANSITION -> "已停表"
                    else -> null
                }
                // 固定预留 1 行占位高度，避免首手启表/已停表显隐切换时 HUD 跳动带动棋盘上下抖动
                Text(
                    freezeTag ?: " ",
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = if (freezeTag != null) WarmGold else Color.Transparent,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        } else {
            StatusPill("无限时", color = scheme.primary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SurvivalSummaryView(
    state: SurvivalRushState,
    bestForCurrent: Int,
    collected: Boolean,
    collecting: Boolean,
    collectedNote: String?,
    onCollectAll: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val prefs = LocalAppPreferences.current
    var showPoster by remember { mutableStateOf(false) }
    var expandedMissIndex by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. 新中式朱砂称号方印结算卡
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(scheme.surfaceContainer.copy(alpha = 0.94f))
                .border(1.dp, crimson.copy(alpha = 0.42f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StatusPill("${state.preset.label} · ${state.theme.label}", color = scheme.primary)
                    if (state.isNewRecord) {
                        StatusPill("破纪录", color = WarmGold)
                    }
                }
                Text(
                    "连杀 ${state.solvedCount} 题",
                    fontFamily = BrandKaiFamily,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                Text(
                    "最高 ${state.maxStreak} 连击 · 正确率 ${state.accuracyPct}% · ${state.endReason?.label ?: "已结算"}",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (state.isNewRecord) "刷新本档个人纪录（原最佳 ${state.previousBest} 题）"
                    else "本档历史最佳：$bestForCurrent 题 · 不影响战术等级分",
                    fontSize = 11.sp,
                    color = if (state.isNewRecord) WarmGold else scheme.onSurfaceVariant,
                )
            }

            // 右侧旋转朱砂方印
            Box(
                Modifier
                    .rotate(-5f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(crimson.copy(alpha = 0.09f))
                    .border(2.2.dp, crimson, RoundedCornerShape(10.dp))
                    .padding(4.dp)
                    .border(1.dp, crimson.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        state.titleTier.name,
                        fontFamily = BrandKaiFamily,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = crimson,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        state.preset.shortLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = crimson.copy(alpha = 0.85f),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // 2. 双主操作：晒连杀战报图 + 再来一局
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
            Button(
                onClick = { showPoster = true },
                colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("晒连杀战报图", fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            FilledTonalButton(
                onClick = onRestart,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("再来一局", fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }

        // 3. 本局绊脚石（1~3 道失误题缩略复盘 + 一键收进复仇错题 FSRS）
        if (state.misses.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainer.copy(alpha = 0.9f))
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "本局绊脚石（${state.misses.size} 题）",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "点开逐步看正解，一键收进 FSRS 明日首页报仇",
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }

                state.misses.forEachIndexed { idx, miss ->
                    StumblingBlockItem(
                        index = idx + 1,
                        miss = miss,
                        expanded = expandedMissIndex == idx,
                        onToggle = { expandedMissIndex = if (expandedMissIndex == idx) null else idx },
                    )
                }

                OutlinedButton(
                    onClick = onCollectAll,
                    enabled = !collected && !collecting,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            collecting -> "正在收入复仇错题…"
                            collected -> "已全收进复仇错题（FSRS）✓"
                            else -> "全收进复仇错题（FSRS）"
                        },
                        fontWeight = FontWeight.Bold,
                        color = if (collected) JadeGreen else crimson,
                    )
                }
                collectedNote?.let {
                    Text(it, fontSize = 12.sp, color = JadeGreen, textAlign = TextAlign.Start)
                }
            }
        } else {
            Text(
                "本局零失误！${state.titleTier.blurb}。",
                style = MaterialTheme.typography.bodyMedium,
                color = JadeGreen,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
    }

    if (showPoster) {
        val payload = remember(state, prefs.coachTone) {
            SharePosterPayload.fromSurvivalRush(state, prefs.coachTone)
        }
        SharePosterSheet(payload = payload, onDismiss = { showPoster = false })
    }
}

@Composable
private fun StumblingBlockItem(
    index: Int,
    miss: SurvivalMiss,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val remainingSol = remember(miss) { miss.item.solution.drop(miss.failStep) }
    val record = remember(miss) {
        val start = runCatching { Fen.parse(miss.fenAtFail, strict = false) }.getOrElse { Position.startpos() }
        var rec = GameRecord.of(start)
        for (m in remainingSol) {
            val pos = rec.positionAt(rec.size)
            if (!pos.isLegal(m)) break
            rec = rec.play(rec.size, m)
        }
        rec
    }
    var ply by remember(miss) { mutableIntStateOf(0) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surface.copy(alpha = 0.85f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "$index. ${miss.item.title}（${miss.item.rating}）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "误走「${miss.wrongChinese}」 → 正解「${miss.expectedChinese}」",
                    fontSize = 12.sp,
                    color = crimson,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (expanded) "收起" else "看正解 ›",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.primary,
                maxLines = 1,
                softWrap = false,
            )
        }

        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val pos = record.positionAt(ply)
                val arrows = if (ply == 0) {
                    listOf(
                        BoardArrow(miss.wrongMove, ArrowKind.THREAT),
                        BoardArrow(miss.expectedMove, ArrowKind.PRIMARY),
                    )
                } else emptyList()
                BoardWithSidebar(maxBoardHeight = 360.dp) { bm ->
                    XiangqiBoard(
                        position = pos,
                        modifier = bm,
                        orientation = miss.item.solverSide,
                        lastMove = record.lastMoveAt(ply),
                        arrows = arrows,
                        selectableSide = null,
                        interactive = false,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (ply == 0) "失误现场（红箭=误着，金箭=正解）"
                        else "演示第 $ply/${record.size} 步：${record.label(ply)}",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { if (ply > 0) ply-- },
                            enabled = ply > 0,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) { Text("上一步", fontSize = 12.sp) }
                        FilledTonalButton(
                            onClick = { if (ply < record.size) ply++ else ply = 0 },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) { Text(if (ply < record.size) "走正解" else "重看", fontSize = 12.sp) }
                    }
                }
                if (miss.item.explanation.isNotBlank()) {
                    Text(miss.item.explanation, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun formatClock(ms: Long): String {
    val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}

private fun nextBonusMilestone(streak: Int): Pair<Int, Int>? = when {
    streak < 5 -> 5 to 8
    streak < 12 -> 12 to 12
    streak < 20 -> 20 to 15
    else -> (((streak / 10) + 1) * 10) to 15
}
