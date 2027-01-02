package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.CardEntity
import com.yijie.xiangqi.data.user.DrillBatch
import com.yijie.xiangqi.data.user.RepertoireEntity
import com.yijie.xiangqi.data.user.ReviewItem
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.fsrs.Rating
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.MasterySection
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import com.yijie.xiangqi.ui.theme.sideAccent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** 盲背范围。 */
sealed interface DrillScope {
    /** 到期复习（含未学新卡），FSRS 优先级排序。 */
    data object Due : DrillScope

    /** 武器库中的一条线（逐步全背）。 */
    data class Entity(val entity: RepertoireEntity) : DrillScope
}

/** 走错后的反馈：对手惩罚着（THREAT）、正着（PRIMARY）与中文棋理解说。 */
internal data class Refutation(
    /** 走错的着法；超时为 null。 */
    val wrong: Move?,
    val wrongChinese: String,
    val reply: Move?,
    val replyChinese: String?,
    val replySource: String,
    val evalBeforeRed: Int?,
    val evalAfterRed: Int?,
    val cpLoss: Int?,
    val headline: String,
    val text: String,
    val replyText: String?,
    val inBookNote: String?,
)

private enum class DrillPhase { LOADING, ANSWER, CHECKING, WRONG, RETRY, CORRECT, SUMMARY, EMPTY }

private data class DrillStats(
    val total: Int = 0,
    val firstTry: Int = 0,
    val timeouts: Int = 0,
    val newLearned: Int = 0,
    val latencySum: Long = 0,
)

internal fun flipItem(card: CardEntity, flip: Boolean, priority: Double = 0.0): ReviewItem {
    if (!flip) return ReviewItem(card, card.fen, card.acceptedMoves, false, priority)
    val pos = Fen.parse(card.fen, strict = false).mirrored()
    val acc = card.acceptedMoves.mapNotNull { Move.parseOrNull(it)?.mirror()?.uci }.toSet()
    return ReviewItem(card, Fen.format(pos), acc, true, priority)
}

/**
 * FSRS 盲背：从卡片局面走出谱着。走错立即用红色箭头标出对手的惩罚着（Pikafish PV），
 * 绿色箭头标出正着，并给出中文棋理解说；随后「错步重练」直到走对。支持随机左右镜像、
 * 限时反射模式（倒计时环）与盲棋显示。
 */
@Composable
internal fun DrillPane(model: OpeningsModel, page: OpeningsPage.Drill, onBack: () -> Unit, onOpenTree: (OpeningsPage.Tree) -> Unit) {
    val feedback = LocalGameFeedback.current
    val nav = LocalAppNavigator.current
    val scope = rememberCoroutineScope()
    val graph = model.graph
    var mirrorOn by remember(page) { mutableStateOf(model.settings.mirrorRandom) }
    var reflex by remember(page) { mutableStateOf(false) }
    var blind by remember(page) { mutableStateOf(false) }
    val queue = remember(page) { mutableStateListOf<ReviewItem>() }
    var index by remember(page) { mutableIntStateOf(0) }
    var phase by remember(page) { mutableStateOf(DrillPhase.LOADING) }
    var practice by remember(page) { mutableStateOf(false) }
    var round by remember(page) { mutableIntStateOf(0) }
    var extraNewRequest by remember(page) { mutableIntStateOf(0) }
    var lastBatch by remember(page) { mutableStateOf<DrillBatch?>(null) }
    val wrongItems = remember(page) { mutableStateListOf<ReviewItem>() }
    var stats by remember(page) { mutableStateOf(DrillStats()) }
    var refutation by remember(page) { mutableStateOf<Refutation?>(null) }
    var timedOutNow by remember(page) { mutableStateOf(false) }
    var hint by remember(page) { mutableStateOf(false) }
    var usedHint by remember(page) { mutableStateOf(false) }
    var readyAt by remember(page) { mutableLongStateOf(0L) }
    var remainingMs by remember(page) { mutableLongStateOf(0L) }
    var lastRating by remember(page) { mutableStateOf<Rating?>(null) }
    var lastCorrectMove by remember(page) { mutableStateOf<Move?>(null) }
    val limitMs = model.settings.reflexTimeLimitSec.coerceIn(2, 60) * 1000L

    // 载入队列
    LaunchedEffect(page, round) {
        if (round > 0 && practice) return@LaunchedEffect
        phase = DrillPhase.LOADING
        val items = try {
            when (val s = page.scope) {
                DrillScope.Due -> {
                    val batch = graph.training.drillWithQuota(
                        kinds = setOf(CardKind.OPENING),
                        dailyNewLimit = model.settings.dailyNewCardLimit,
                        limit = 20,
                        mirrorRandom = mirrorOn,
                        extraNew = extraNewRequest,
                    )
                    lastBatch = batch
                    extraNewRequest = 0
                    model.learnedNewOpeningToday = batch.learnedNewToday
                    batch.items
                }
                is DrillScope.Entity -> withContext(Dispatchers.Default) {
                    model.cards.cardsFor(s.entity).filter { !it.suspended }.sortedWith(compareBy({ it.mirrored }, { it.step }))
                        .map { flipItem(it, mirrorOn && Random.nextBoolean()) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            model.toast("载入卡片失败：${e.message}")
            emptyList()
        }
        queue.clear()
        queue.addAll(items)
        index = 0
        stats = DrillStats()
        wrongItems.clear()
        phase = if (items.isEmpty()) DrillPhase.EMPTY else DrillPhase.ANSWER
    }

    val item = queue.getOrNull(index)
    val pos: Position? = remember(item) { item?.let { runCatching { Fen.parse(it.fen, strict = false) }.getOrNull() } }
    val userSide = pos?.sideToMove ?: Side.RED

    // 每张卡开始计时
    LaunchedEffect(item, phase == DrillPhase.ANSWER) {
        if (phase == DrillPhase.ANSWER) {
            readyAt = System.currentTimeMillis()
            remainingMs = limitMs
            hint = false
            usedHint = false
            refutation = null
            timedOutNow = false
            lastCorrectMove = null
        }
    }

    fun advance() {
        if (index + 1 < queue.size) {
            index++
            phase = DrillPhase.ANSWER
        } else {
            phase = DrillPhase.SUMMARY
        }
    }

    fun submit(it: ReviewItem, played: String?, latency: Long, timedOut: Boolean, cpLoss: Int?) {
        if (practice) return
        model.launch {
            val o = graph.training.submit(it, played, latency, 0, usedHint, timedOut, cpLoss, false)
            lastRating = o.rating
            if (o.wasNew) {
                stats = stats.copy(newLearned = stats.newLearned + 1)
                model.learnedNewOpeningToday++
            }
        }
    }

    fun analyzeWrong(it: ReviewItem, before: Position, wrong: Move?, latency: Long, timedOut: Boolean) {
        phase = DrillPhase.CHECKING
        val expected = it.expectedMove
        scope.launch {
            val r = try {
                buildRefutation(model, before, wrong, expected)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            refutation = r
            submit(it, wrong?.uci, latency, timedOut, r?.cpLoss)
            if (!practice) wrongItems += it
            phase = DrillPhase.WRONG
        }
    }

    // 限时反射：倒计时
    LaunchedEffect(item, phase, reflex) {
        if (!reflex || phase != DrillPhase.ANSWER || item == null || pos == null) return@LaunchedEffect
        val deadline = readyAt + limitMs
        while (isActive) {
            val left = deadline - System.currentTimeMillis()
            remainingMs = left.coerceAtLeast(0)
            if (left <= 0) {
                feedback.error()
                timedOutNow = true
                stats = stats.copy(total = stats.total + 1, timeouts = stats.timeouts + 1)
                analyzeWrong(item, pos, null, limitMs, timedOut = true)
                break
            }
            delay(100)
        }
    }

    fun onBoardMove(m: Move) {
        val it = item ?: return
        val before = pos ?: return
        val latency = System.currentTimeMillis() - readyAt
        val correct = m.uci in it.accepted
        when (phase) {
            DrillPhase.ANSWER -> {
                stats = stats.copy(total = stats.total + 1)
                if (correct) {
                    feedback.move(before, m)
                    feedback.success()
                    stats = stats.copy(firstTry = stats.firstTry + 1, latencySum = stats.latencySum + latency)
                    lastCorrectMove = m
                    submit(it, m.uci, latency, false, 0)
                    phase = DrillPhase.CORRECT
                } else {
                    feedback.error()
                    analyzeWrong(it, before, m, latency, timedOut = false)
                }
            }
            DrillPhase.RETRY -> {
                if (correct) {
                    feedback.move(before, m)
                    feedback.success()
                    lastCorrectMove = m
                    phase = DrillPhase.CORRECT
                } else {
                    feedback.error()
                    hint = true
                }
            }
            else -> Unit
        }
    }

    // 走对后短暂停留再进入下一张
    LaunchedEffect(phase, index) {
        if (phase == DrillPhase.CORRECT) {
            delay(750)
            advance()
        }
    }

    val proMode = LocalAppPreferences.current.proMode
    val title = when (val s = page.scope) {
        DrillScope.Due -> if (practice) "错步重练" else if (proMode) "FSRS 盲背" else "抗遗忘盲背"
        is DrillScope.Entity -> s.entity.name
    }

    val adaptive = LocalAdaptiveLayout.current
    val dailyLimit = model.settings.dailyNewCardLimit
    val learnedNew = model.learnedNewOpeningToday
    val quotaReached = page.scope is DrillScope.Due && learnedNew >= dailyLimit && model.openingNew() > 0

    val headerBlock: @Composable () -> Unit = {
        PaneHeader(
            title,
            when (phase) {
                DrillPhase.LOADING -> "正在排队…"
                DrillPhase.EMPTY -> if (page.scope is DrillScope.Due) "今日新卡 $learnedNew/$dailyLimit" else "暂无卡片"
                DrillPhase.SUMMARY -> if (page.scope is DrillScope.Due) "本组完成 · 今日新卡 $learnedNew/$dailyLimit" else "本组完成"
                else -> "第 ${index + 1}/${queue.size} 张 · ${item?.card?.title.orEmpty()}" + if (item?.flipped == true || item?.card?.mirrored == true) " · 镜像" else ""
            },
            onBack,
        ) {
            if (reflex && phase == DrillPhase.ANSWER) {
                CountdownRing(remainingMs.toFloat() / limitMs, "${(remainingMs + 999) / 1000}")
            } else if (item != null && phase != DrillPhase.SUMMARY) {
                StatusPill(if (userSide == Side.RED) "执红" else "执黑", color = sideAccent(userSide))
            }
        }
    }

    val footerBlock: @Composable () -> Unit = {
        ToolBar(Modifier.padding(bottom = 6.dp)) {
            when (phase) {
                DrillPhase.WRONG -> {
                    ToolButton(YiJieIcons.Restart, "错步重练", onClick = { hint = false; readyAt = System.currentTimeMillis(); phase = DrillPhase.RETRY }, selected = true)
                    ToolButton(OpeningIcons.Tree, "星图查看", onClick = {
                        item?.let { onOpenTree(OpeningsPage.Tree(it.fen, emptyList(), preferMirror = true, orientation = userSide)) }
                    })
                    ToolButton(YiJieIcons.Next, "跳过", onClick = { advance() })
                }
                DrillPhase.SUMMARY, DrillPhase.EMPTY -> {
                    if (quotaReached && model.openingDue() == 0) {
                        ToolButton(YiJieIcons.Play, "加练5新卡", onClick = { practice = false; extraNewRequest = 5; round++ })
                    } else {
                        ToolButton(YiJieIcons.Restart, "再来一组", onClick = { practice = false; round++ }, enabled = phase == DrillPhase.SUMMARY || page.scope is DrillScope.Due)
                    }
                    ToolButton(YiJieIcons.Undo, "错题重练", onClick = {
                        val again = wrongItems.toList()
                        practice = true
                        queue.clear()
                        queue.addAll(again)
                        wrongItems.clear()
                        stats = DrillStats()
                        index = 0
                        round++
                        phase = DrillPhase.ANSWER
                    }, enabled = wrongItems.isNotEmpty())
                    ToolButton(YiJieIcons.Check, "返回", onClick = onBack)
                }
                else -> {
                    ToolButton(YiJieIcons.Hint, "提示", onClick = { hint = true; usedHint = true }, enabled = phase == DrillPhase.ANSWER || phase == DrillPhase.RETRY)
                    ToolButton(YiJieIcons.Blind, "盲棋", onClick = { blind = !blind }, selected = blind)
                    ToolButton(YiJieIcons.Mirror, "镜像", onClick = {
                        mirrorOn = !mirrorOn
                        // 重新随机后续卡片的左右朝向
                        for (i in (index + 1) until queue.size) {
                            val c = queue[i].card
                            queue[i] = flipItem(c, mirrorOn && Random.nextBoolean(), queue[i].priority)
                        }
                        model.toast(if (mirrorOn) "随机左右镜像：开（从下一张起）" else "随机左右镜像：关")
                    }, selected = mirrorOn)
                    ToolButton(OpeningIcons.Timer, "限时", onClick = {
                        reflex = !reflex
                        if (reflex) {
                            readyAt = System.currentTimeMillis()
                            remainingMs = limitMs
                        }
                    }, selected = reflex)
                }
            }
        }
    }

    if (phase == DrillPhase.LOADING || phase == DrillPhase.EMPTY || phase == DrillPhase.SUMMARY || item == null || pos == null) {
        Column(Modifier.fillMaxSize()) {
            headerBlock()
            when (phase) {
                DrillPhase.LOADING -> LoadingBox("正在从 FSRS 取卡…", Modifier.weight(1f))
                DrillPhase.EMPTY -> AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 760.dp) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp)) {
                        val batch = lastBatch
                        if (page.scope is DrillScope.Due && batch != null && batch.newQuotaExhausted) {
                            NoteBlock(
                                "今日新卡配额已达 ${batch.learnedNewToday}/${batch.dailyNewLimit}，避免过载",
                                "今日到期复习已清空！为防止明天复习爆仓，系统已暂缓其余 ${batch.totalNewAvailable} 张未学新卡的释放。精力充沛时可手动加练。",
                                accent = OpeningColors.Pine,
                            )
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                SmallAction(
                                    "手动加练 5 张新卡",
                                    onClick = {
                                        practice = false
                                        extraNewRequest = 5
                                        round++
                                    },
                                    icon = YiJieIcons.Play,
                                    color = OpeningColors.Ochre,
                                    filled = true,
                                )
                                SmallAction(
                                    "调整每日上限",
                                    onClick = { nav.open(NavRequest.Mastery(MasterySection.SETTINGS, settingsTab = "TRAINING")) },
                                    color = OpeningColors.Indigo,
                                )
                            }
                        } else {
                            NoteBlock(
                                "今日无到期开局卡",
                                if (page.scope is DrillScope.Entity) "这条线没有可背的卡（可能已剪枝，或你执的一方在此线无应着）。"
                                else "所有开局卡都还没到复习时间。可以去「课程」或「骨架速背」学新变化，或在「武器库」启用业5~业9 推荐套餐。",
                                accent = OpeningColors.Pine,
                            )
                        }
                    }
                }
                DrillPhase.SUMMARY -> AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 760.dp) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        SummaryView(stats, wrongItems, practice)
                        if (!practice && quotaReached && model.openingDue() == 0) {
                            NoteBlock(
                                "今日新卡配额已达 $learnedNew/$dailyLimit，避免过载",
                                "到期复习已清空，另有 ${model.openingNew()} 张未学新卡待后续按天消化。",
                                accent = OpeningColors.Pine,
                            )
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                                SmallAction(
                                    "手动加练 5 张新卡",
                                    onClick = {
                                        practice = false
                                        extraNewRequest = 5
                                        round++
                                    },
                                    icon = YiJieIcons.Play,
                                    color = OpeningColors.Ochre,
                                    filled = true,
                                )
                            }
                        }
                    }
                }
                else -> Spacer(Modifier.weight(1f))
            }
            footerBlock()
        }
    } else {
        val ref = refutation
        val wrongMove = ref?.wrong?.takeIf { phase == DrillPhase.WRONG && pos.isLegal(it) }
        val showWrongBoard = wrongMove != null
        val shownPos = if (wrongMove != null) pos.copy().also { it.makeMove(wrongMove) } else pos
        val expected = item.expectedMove
        val arrows = buildList {
            if (phase == DrillPhase.WRONG) {
                ref?.reply?.let { add(BoardArrow(it, ArrowKind.THREAT)) }
                add(BoardArrow(expected, ArrowKind.PRIMARY))
            } else if (hint && (phase == DrillPhase.ANSWER || phase == DrillPhase.RETRY)) {
                add(BoardArrow(expected, ArrowKind.PRIMARY))
            }
        }
        val badges = if (phase == DrillPhase.CORRECT) lastCorrectMove?.let { listOf(BoardBadge(it.to, MoveBadge.GOOD)) }.orEmpty() else emptyList()

        AdaptiveBoardScaffold(
            header = headerBlock,
            board = { maxBoard ->
                BoardWithSidebar(maxBoardHeight = maxBoard) { m ->
                    XiangqiBoard(
                        position = if (phase == DrillPhase.CORRECT && lastCorrectMove != null) pos.copy().also { it.makeMove(lastCorrectMove!!) } else shownPos,
                        modifier = m,
                        orientation = userSide,
                        lastMove = when {
                            phase == DrillPhase.CORRECT -> lastCorrectMove
                            showWrongBoard -> wrongMove
                            else -> null
                        },
                        arrows = arrows,
                        badges = badges,
                        selectableSide = userSide,
                        interactive = phase == DrillPhase.ANSWER || phase == DrillPhase.RETRY,
                        blind = blind && phase != DrillPhase.WRONG,
                        state = rememberBoardState(),
                        onIllegalMove = { feedback.error() },
                        onMove = { onBoardMove(it) },
                    )
                }
            },
            body = {
                val quotaHint = if (page.scope is DrillScope.Due && !practice) "今日新卡 $learnedNew/$dailyLimit" else null
                if (adaptive.useTwoPaneBoard) {
                    DrillNotes(phase, item, pos, ref, timedOutNow, hint, lastRating, practice, quotaHint)
                } else {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        DrillNotes(phase, item, pos, ref, timedOutNow, hint, lastRating, practice, quotaHint)
                    }
                }
            },
            footer = footerBlock,
            singlePaneBoardHeightProvider = { viewportH ->
                adaptive.singlePaneStudyBoardBudgetDp(viewportH.value, 0.54f, 220f, 410f).dp
            },
            scrollableSinglePane = false,
            scrollableTwoPaneBody = true,
        )
    }
}

internal suspend fun buildRefutation(model: OpeningsModel, before: Position, wrong: Move?, expected: Move): Refutation = withContext(Dispatchers.Default) {
    val kb = model.kb
    val mover = before.sideToMove
    val sign = if (mover == Side.RED) 1 else -1
    val evalBeforeRed = kb?.graph?.lookup(before)?.evalCpRed
        ?: kb?.graph?.lookup(before.copy().also { it.makeMove(expected) })?.evalCpRed
    val correctEx = MotifExplainer.explain(before, expected)
    if (wrong == null || !before.isLegal(wrong)) {
        return@withContext Refutation(
            wrong = null, wrongChinese = "", reply = null, replyChinese = null, replySource = "",
            evalBeforeRed = evalBeforeRed, evalAfterRed = null, cpLoss = null,
            headline = "超时：正着是「${correctEx.chinese}」", text = correctEx.text, replyText = null, inBookNote = null,
        )
    }
    val after = before.copy().also { it.makeMove(wrong) }
    val afterFen = Fen.format(after)
    val bookLook = kb?.graph?.lookup(before)
    val inBook = bookLook?.moves?.firstOrNull { OpeningLogic.canonicalMove(before, it.move) == OpeningLogic.canonicalMove(before, wrong) }
    // 对手惩罚着：优先 Pikafish PV（短时搜索），引擎不可用时退回开局库实战最多的应着
    val engine = try {
        withTimeoutOrNull(4000) { model.graph.engine.search(afterFen, emptyList(), SearchLimit(movetimeMs = 900), 1) }
    } catch (e: CancellationException) {
        model.graph.engine.stop()
        throw e
    } catch (e: Exception) {
        null
    }
    val pv = engine?.best?.pv?.mapNotNull(Move::parseOrNull)?.let { OpeningLogic.legalPrefix(afterFen, it) }.orEmpty()
    val bookReply = kb?.graph?.lookup(after)?.moves?.firstOrNull { it.games > 0 }?.move
    val reply = pv.firstOrNull() ?: bookReply
    val replySource = when {
        pv.isNotEmpty() -> "Pikafish"
        bookReply != null -> "开局库实战"
        else -> ""
    }
    val evalAfterRed = engine?.redCp() ?: kb?.graph?.lookup(after)?.evalCpRed
    val cpLoss = if (evalBeforeRed != null && evalAfterRed != null) ((evalBeforeRed - evalAfterRed) * sign).coerceAtLeast(0) else null
    val ex = MotifExplainer.explain(
        before, wrong,
        EngineContext(
            evalBeforeCp = evalBeforeRed?.let { it * sign },
            evalAfterCp = evalAfterRed?.let { it * sign },
            pvAfter = pv,
            bestMove = expected,
            plannedMoves = pv,
            ply = (before.fullmoveNumber - 1) * 2 + if (mover == Side.RED) 1 else 2,
        ),
    )
    val replyEx = reply?.let {
        MotifExplainer.explain(
            after, it,
            EngineContext(
                pvAfter = pv.drop(1),
                plannedMoves = pv.drop(1),
                ply = (after.fullmoveNumber - 1) * 2 + if (after.sideToMove == Side.RED) 1 else 2,
            ),
        )
    }
    val pvText = if (pv.size > 1) "，续着 " + Notation.lineToChinese(after, pv.take(5)).joinToString(" ") else ""
    Refutation(
        wrong = wrong,
        wrongChinese = Notation.toChinese(before, wrong),
        reply = reply,
        replyChinese = reply?.let { Notation.toChinese(after, it) },
        replySource = replySource,
        evalBeforeRed = evalBeforeRed,
        evalAfterRed = evalAfterRed,
        cpLoss = cpLoss,
        headline = ex.headline,
        text = ex.text,
        replyText = replyEx?.let { "${it.headline}$pvText。${it.text}" },
        inBookNote = inBook?.let { "「${Notation.toChinese(before, wrong)}」在谱中也有人走（实战 ${OpeningLogic.pctText(it.pct)}），但你的武器库这里走「${correctEx.chinese}」。" },
    )
}

@Composable
private fun DrillNotes(
    phase: DrillPhase,
    item: ReviewItem,
    pos: Position,
    ref: Refutation?,
    timedOut: Boolean,
    hint: Boolean,
    lastRating: Rating?,
    practice: Boolean,
    quotaHint: String? = null,
) {
    val expected = item.expectedMove
    val expectedChinese = remember(item) { runCatching { Notation.toChinese(pos, expected) }.getOrDefault(expected.uci) }
    val crimson = redSideAccent()
    when (phase) {
        DrillPhase.ANSWER -> {
            val turnSuffix = quotaHint?.let { " · $it" } ?: ""
            NoteBlock(
                if (practice) "错步重练" else "该你走了",
                "在此局面走出你的谱着（${if (pos.sideToMove == Side.RED) "红方" else "黑方"}第 ${item.card.step / 2 + 1} 回合$turnSuffix）。" +
                    if (hint) "\n提示：箭头所示即谱着「$expectedChinese」。" else "",
                accent = if (hint) OpeningColors.Ochre else OpeningColors.Indigo,
            )
        }
        DrillPhase.CHECKING -> LoadingBox(if (timedOut) "超时！正在分析…" else "正在找出对手的惩罚着…", Modifier.height(120.dp))
        DrillPhase.WRONG -> {
            if (ref == null) {
                NoteBlock("走错了", "正着是「$expectedChinese」（绿色箭头）。", accent = crimson)
            } else if (timedOut) {
                NoteBlock("超时", "${ref.headline}。${ref.text}", accent = crimson)
            } else {
                val proMode = LocalAppPreferences.current.proMode
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(ref.wrongChinese, fontFamily = BrandKaiFamily, fontSize = 22.sp, color = crimson)
                    Spacer(Modifier.width(8.dp))
                    Text("✗", fontSize = 20.sp, color = crimson)
                    Spacer(Modifier.width(12.dp))
                    Text("正着 $expectedChinese", fontFamily = BrandKaiFamily, fontSize = 20.sp, color = OpeningColors.Pine)
                    Spacer(Modifier.weight(1f))
                    if (ref.cpLoss != null) {
                        StatusPill(
                            if (proMode) "损 ${ref.cpLoss}" else CoachNarrator.cpToShortLoss(ref.cpLoss, ref.cpLoss >= 1200),
                            color = crimson,
                        )
                    }
                }
                if (ref.reply != null) {
                    NoteBlock(
                        "对手惩罚：${ref.replyChinese}（红色箭头 · ${ref.replySource}）",
                        ref.replyText.orEmpty(),
                        accent = crimson,
                    )
                }
                if (proMode || ref.reply == null) {
                    NoteBlock("棋理 · ${ref.headline}", ref.text, accent = OpeningColors.Ochre)
                }
                ref.inBookNote?.let { NoteBlock(null, it, accent = OpeningColors.Indigo) }
            }
            if (LocalAppPreferences.current.proMode) {
                Text(
                    "评估 ${OpeningLogic.evalText(ref?.evalBeforeRed)} → ${OpeningLogic.evalText(ref?.evalAfterRed)}（红方视角）· 点「错步重练」重走此步",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
            } else {
                Text(
                    "点下方「错步重练」再走一遍，把正着刻进手感里。",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
            }
        }
        DrillPhase.RETRY -> NoteBlock(
            "错步重练",
            "重新走出谱着" + if (hint) "（箭头为正着「$expectedChinese」）" else "。走错会显示箭头提示。",
            accent = OpeningColors.Ochre,
        )
        DrillPhase.CORRECT -> NoteBlock(
            "正确 ✓",
            "「$expectedChinese」" + (lastRating?.takeIf { !practice }?.let { " · 评为${ratingLabel(it)}" } ?: ""),
            accent = OpeningColors.Pine,
        )
        else -> Unit
    }
}

private fun ratingLabel(r: Rating) = when (r) {
    Rating.AGAIN -> "重来"
    Rating.HARD -> "困难"
    Rating.GOOD -> "良好"
    Rating.EASY -> "轻松"
}

@Composable
private fun SummaryView(stats: DrillStats, wrong: List<ReviewItem>, practice: Boolean) {
    val acc = if (stats.total == 0) 0 else stats.firstTry * 100 / stats.total
    val avg = if (stats.firstTry == 0) 0L else stats.latencySum / stats.firstTry
    NoteBlock(
        if (practice) "错步重练完成" else "本组小结",
        "共 ${stats.total} 张 · 一次走对 ${stats.firstTry}（$acc%）· 超时 ${stats.timeouts}\n" +
            "平均反应 ${String.format("%.1f", avg / 1000.0)} 秒 · 新学 ${stats.newLearned} 张" +
            if (practice) "\n（重练不重复记分）" else "",
        accent = if (acc >= 80) OpeningColors.Pine else OpeningColors.Ochre,
    )
    if (wrong.isNotEmpty()) {
        NoteBlock(
            "待重练 ${wrong.size} 张",
            wrong.joinToString("\n") { w ->
                val p = runCatching { Fen.parse(w.fen, strict = false) }.getOrNull()
                val mv = p?.let { runCatching { Notation.toChinese(it, w.expectedMove) }.getOrNull() } ?: w.expectedMove.uci
                "· ${w.card.title}：$mv"
            },
            accent = redSideAccent(),
        )
    }
    Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("答错的卡已按「重来」排期，约 5 分钟后再次到期。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
