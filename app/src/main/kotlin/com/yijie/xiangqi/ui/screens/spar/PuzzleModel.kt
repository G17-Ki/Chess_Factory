package com.yijie.xiangqi.ui.screens.spar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.Puzzle
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.data.user.CardSources
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.GameRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 中局审局与战术专题的做题状态机（ViewModel 持有）。
 * 引擎复核 / 写库等挂起操作由界面协程驱动。
 */
class PuzzleModel {
    enum class Status { SOLVING, SOLVED, REVEALED }

    var kind by mutableStateOf(PuzzleKindFilter.ALL)
        private set
    var theme by mutableStateOf<PuzzleTheme?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    /** 当前题型下的题池（真实题库），及各题专题。 */
    private var pool: List<Puzzle> = emptyList()
    private var poolKind: PuzzleKindFilter? = null
    private val themeCache = HashMap<Long, Set<PuzzleTheme>>()
    var poolSize by mutableIntStateOf(0)
        private set
    var themeCounts by mutableStateOf<Map<PuzzleTheme, Int>>(emptyMap())
        private set

    var puzzle by mutableStateOf<Puzzle?>(null)
        private set
    var puzzleThemes by mutableStateOf<Set<PuzzleTheme>>(emptySet())
        private set
    var record by mutableStateOf(GameRecord.of())
        private set
    var status by mutableStateOf(Status.SOLVING)
        private set
    var verifying by mutableStateOf(false)
        private set
    var arrows by mutableStateOf<List<BoardArrow>>(emptyList())
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var wrong by mutableIntStateOf(0)
        private set
    var usedHint by mutableStateOf(false)
        private set
    var ratingDelta by mutableStateOf<Int?>(null)
        private set
    /** 当前战术等级分（持久化于 SparProgressStore）。 */
    var rating by mutableIntStateOf(0)
        private set
    var attempts by mutableIntStateOf(0)
        private set

    /** 标准私教模式的自然语言复习反馈（隐藏冷冰冰的 FSRS 评级术语）。 */
    var plainReviewNote by mutableStateOf<String?>(null)
        private set

    fun syncStore(store: SparProgressStore) {
        rating = store.puzzleRating
        attempts = store.puzzleAttempts
    }
    var fsrsNote by mutableStateOf<String?>(null)
        private set
    /** 引擎认可的非标准解（结束于用户着法）。 */
    var alternativeAccepted by mutableStateOf(false)
        private set
    /** 递增以触发对方自动应着 / 揭晓答案的副作用。 */
    var tick by mutableIntStateOf(0)
        private set

    private var firstMove: Move? = null
    private var firstAccepted = false
    private var startedAt = 0L
    private var firstLatency = 0L
    private var recorded = false
    private val recent = ArrayDeque<Long>()

    val position: Position get() = record.positionAt(record.size)
    val step: Int get() = record.size
    val solverSide get() = record.positionAt(0).sideToMove
    val userToMove: Boolean
        get() = status == Status.SOLVING && !verifying && puzzle != null && position.sideToMove == solverSide
    val opponentPending: Boolean
        get() {
            val p = puzzle ?: return false
            return status != Status.SOLVED && step < p.solution.size && position.sideToMove != solverSide && !alternativeAccepted
        }
    val revealPending: Boolean get() = status == Status.REVEALED && puzzle?.let { step < it.solution.size } == true

    // ------------------------------------------------------------ 题池

    fun chooseKind(k: PuzzleKindFilter) { kind = k; theme = null }
    fun chooseTheme(t: PuzzleTheme?) { theme = t }

    private suspend fun ensurePool(kb: KnowledgeBase) {
        if (poolKind == kind && pool.isNotEmpty()) return
        loading = true
        loadError = null
        try {
            val k = kind
            val list = withContext(Dispatchers.IO) {
                val raw = kb.puzzles(kind = k.kind, limit = 5000)
                raw.filter { p -> p.solution.isNotEmpty() && runCatching { Fen.parse(p.fen, strict = false).isLegal(p.solution.first()) }.getOrDefault(false) }
                    .onEach { p -> themeCache.getOrPut(p.id) { PuzzleLogic.themesOf(p) } }
            }
            pool = list
            poolKind = k
            poolSize = list.size
            themeCounts = PuzzleTheme.entries.associateWith { t -> list.count { themeCache[it.id]?.contains(t) == true } }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            loadError = "题库读取失败：${t.message}"
        } finally {
            loading = false
        }
    }

    /** 按当前筛选与等级分取下一题。 */
    suspend fun next(kb: KnowledgeBase, store: SparProgressStore) {
        syncStore(store)
        ensurePool(kb)
        val t = theme
        val filtered = if (t == null) pool else pool.filter { themeCache[it.id]?.contains(t) == true }
        val p = PuzzleLogic.pick(filtered, store.puzzleRating, store.solvedPuzzles, recent.toList())
        if (p == null) {
            if (loadError == null) loadError = "当前筛选下没有题目"
            return
        }
        load(p)
    }

    /** 同类型再练 1 题：按当前题的母题标签 / 专题 / 题型与相近等级分抽取同类题巩固。 */
    suspend fun nextSameTheme(kb: KnowledgeBase, store: SparProgressStore) {
        val cur = puzzle ?: run { next(kb, store); return }
        syncStore(store)
        val curThemes = puzzleThemes
        val curRawTags = cur.themes.toSet()
        val sameKindPool = withContext(Dispatchers.IO) {
            val source = if (pool.isNotEmpty() && (poolKind == PuzzleKindFilter.ALL || poolKind?.kind == cur.kind)) {
                pool.filter { it.kind == cur.kind }
            } else {
                kb.puzzles(kind = cur.kind, limit = 5000).filter { p ->
                    p.solution.isNotEmpty() && runCatching { Fen.parse(p.fen, strict = false).isLegal(p.solution.first()) }.getOrDefault(false)
                }
            }
            source.onEach { p -> themeCache.getOrPut(p.id) { PuzzleLogic.themesOf(p) } }
        }
        val others = sameKindPool.filter { it.id != cur.id }
        val byRawTag = if (curRawTags.isNotEmpty()) others.filter { p -> p.themes.any { it in curRawTags } } else emptyList()
        val byTheme = if (curThemes.isNotEmpty()) others.filter { p -> themeCache[p.id]?.any { it in curThemes } == true } else emptyList()
        val candidates = when {
            byRawTag.isNotEmpty() -> byRawTag
            byTheme.isNotEmpty() -> byTheme
            others.isNotEmpty() -> others
            else -> pool.filter { it.id != cur.id }
        }
        val picked = PuzzleLogic.pick(candidates, cur.rating, store.solvedPuzzles, recent.toList())
        if (picked == null) {
            next(kb, store)
            return
        }
        val tagName = picked.themes.firstOrNull { it in curRawTags }
            ?: (themeCache[picked.id].orEmpty().firstOrNull { it in curThemes }?.label)
            ?: when (cur.kind) {
                PuzzleKinds.MATE -> "杀法"
                PuzzleKinds.TACTIC -> "战术"
                PuzzleKinds.PUNISH -> "抓失误"
                else -> "同类"
            }
        load(picked)
        message = "同类型巩固（$tagName · 评分 ${picked.rating}）"
    }

    private fun load(p: Puzzle) {
        puzzle = p
        puzzleThemes = themeCache[p.id] ?: PuzzleLogic.themesOf(p)
        record = GameRecord.of(Fen.parse(p.fen, strict = false))
        status = Status.SOLVING
        verifying = false
        arrows = emptyList()
        message = null
        wrong = 0
        usedHint = false
        ratingDelta = null
        fsrsNote = null
        plainReviewNote = null
        alternativeAccepted = false
        firstMove = null
        firstAccepted = false
        startedAt = System.currentTimeMillis()
        firstLatency = 0L
        recorded = false
        recent.addLast(p.id)
        while (recent.size > 30) recent.removeFirst()
        loadError = null
    }

    /** 重做本题（不再计分）。 */
    fun retry() {
        val p = puzzle ?: return
        val wasRecorded = recorded
        load(p)
        recent.removeLast()
        recorded = wasRecorded
        message = if (wasRecorded) "重做本题（本次不再计分）" else null
    }

    // ------------------------------------------------------------ 作答

    /** 用户着法的判定结果。 */
    sealed interface Answer {
        data object Correct : Answer
        data object Solved : Answer
        data object Wrong : Answer
        data object Ignored : Answer
    }

    /** 用户走子：与解答一致直接通过；否则交引擎复核（杀法题须仍保持连杀）。 */
    suspend fun answer(graph: DataGraph, move: Move): Answer {
        val p = puzzle ?: return Answer.Ignored
        if (!userToMove) return Answer.Ignored
        val before = position
        if (!before.isLegal(move)) return Answer.Ignored
        val s = step
        if (firstMove == null) {
            firstMove = move
            firstLatency = System.currentTimeMillis() - startedAt
        }
        arrows = emptyList()
        if (PuzzleLogic.checkStep(p, s, move) == PuzzleLogic.StepVerdict.MATCH) {
            record = record.play(s, move)
            return if (record.size >= p.solution.size) finishSolved("正解！") else { message = "正确，继续"; tick++; Answer.Correct }
        }
        // 直接将死 / 困毙对方：一定是好棋
        val after = before.copy().also { it.makeMove(move) }
        if (after.terminalStatus() != null) {
            if (s == 0) firstAccepted = true
            record = record.play(s, move)
            alternativeAccepted = true
            return finishSolved("绝杀！与参考解不同，但同样制胜")
        }
        verifying = true
        message = "引擎复核中…"
        try {
            val isMate = p.kind == PuzzleKinds.MATE || p.mate != null
            val limit = SearchLimit(depth = 14, movetimeMs = 600)
            val userRes = graph.engine.search(Fen.format(after), emptyList(), limit, 1)
            val sol = p.solution.getOrNull(s)
            val solAfter = sol?.takeIf { before.isLegal(it) }?.let { m -> before.copy().also { it.makeMove(m) } }
            val solRes = solAfter?.let { graph.engine.search(Fen.format(it), emptyList(), limit, 1) }
            val userScore = userRes.best?.score
            val accepted = userScore != null && PuzzleLogic.acceptAlternative(isMate, userScore, solRes?.best?.score)
            if (accepted) {
                if (s == 0) firstAccepted = true
                record = record.play(s, move)
                alternativeAccepted = true
                return finishSolved(if (isMate) "引擎确认：此着仍保持连杀，通过！" else "引擎确认：此着同样大优，通过！")
            }
            wrong++
            val refute = userRes.bestMove?.let(Move::parseOrNull)?.takeIf { after.isLegal(it) }
            arrows = listOfNotNull(BoardArrow(move, ArrowKind.SECONDARY), refute?.let { BoardArrow(it, ArrowKind.THREAT) })
            val ctx = EngineContext(
                evalBeforeCp = solRes?.best?.score?.let { -it.toCp() },
                evalAfterCp = userScore?.let { -it.toCp() },
                pvAfter = userRes.best?.pv.orEmpty().mapNotNull(Move::parseOrNull),
                bestMove = sol,
            )
            val text = runCatching { MotifExplainer.explain(before, move, ctx).text }.getOrNull()
            val reply = refute?.let { runCatching { Notation.toChinese(after, it) }.getOrNull() }
            message = buildString {
                append("不对。")
                if (reply != null) append("对方可应「").append(reply).append("」（红箭头）。")
                if (!text.isNullOrBlank()) append(text)
            }
            return Answer.Wrong
        } catch (e: CancellationException) {
            message = null
            throw e
        } catch (t: Throwable) {
            wrong++
            message = "与参考解不同（引擎暂不可用，无法复核）：${t.message ?: ""}"
            arrows = listOf(BoardArrow(move, ArrowKind.SECONDARY))
            return Answer.Wrong
        } finally {
            verifying = false
        }
    }

    private fun finishSolved(text: String): Answer {
        status = Status.SOLVED
        val p = puzzle
        val expl = p?.explanation?.takeIf { it.isNotBlank() }
        message = text + (expl?.let { "\n$it" } ?: "")
        return Answer.Solved
    }

    /** 对方按解答自动应着（或揭晓答案时逐步演示）。返回所走着法与走前局面。 */
    fun autoStep(): Pair<Position, Move>? {
        val p = puzzle ?: return null
        val m = p.solution.getOrNull(step) ?: return null
        val before = position
        if (!before.isLegal(m)) return null
        record = record.play(step, m)
        arrows = emptyList()
        if (status == Status.REVEALED && step >= p.solution.size) {
            message = "答案演示完毕。" + (p.explanation.takeIf { it.isNotBlank() } ?: "")
        }
        return before.copy() to m
    }

    fun hint() {
        val p = puzzle ?: return
        if (!userToMove) return
        val m = p.solution.getOrNull(step) ?: return
        usedHint = true
        arrows = listOf(BoardArrow(m, ArrowKind.PRIMARY))
        message = "提示：金色箭头为参考着法"
    }

    fun reveal() {
        val p = puzzle ?: return
        if (status != Status.SOLVING || verifying) return
        status = Status.REVEALED
        arrows = emptyList()
        val first = p.solution.getOrNull(step)
        message = "揭晓答案" + (first?.let { m -> runCatching { "：" + Notation.toChinese(position, m) }.getOrDefault("") } ?: "")
        tick++
    }

    /** 首次完成本题时写入：等级分、FSRS 卡片与作答日志（错着自动进错题本）。 */
    suspend fun recordResult(graph: DataGraph, store: SparProgressStore) {
        val p = puzzle ?: return
        if (recorded || status == Status.SOLVING) return
        recorded = true
        val solved = status == Status.SOLVED
        val clean = solved && wrong == 0 && !usedHint
        val old = store.puzzleRating
        val new = PuzzleLogic.updateRating(old, p.rating, clean)
        store.puzzleRating = new
        store.puzzleAttempts = store.puzzleAttempts + 1
        if (solved) store.markSolved(p.id)
        ratingDelta = new - old
        syncStore(store)
        try {
            val rank = graph.settings.settings.first().trainingRank
            val added = graph.training.addPuzzles(listOf(p), rank)
            val item = graph.training.reviewItemFor(CardSources.PUZZLE, p.id)
            if (item != null) {
                val o = graph.training.submit(
                    item, playedMove = firstMove?.uci, latencyMs = if (firstLatency > 0) firstLatency else System.currentTimeMillis() - startedAt,
                    retries = wrong, usedHint = usedHint, engineAccepted = firstAccepted,
                )
                fsrsNote = (if (added > 0) "已加入复习卡 · " else "") + "FSRS 评级「${o.rating.chinese()}」" +
                    if (!o.correct && firstMove != null) " · 错着已记入错题本" else ""
                plainReviewNote = when {
                    !o.correct && firstMove != null -> "已收进错题本，明天再回来把这题稳稳拿下"
                    o.correct && wrong == 0 && !usedHint -> "一气呵成！已排入抗遗忘巩固计划"
                    else -> "已记入复习计划，过几天再来巩固一遍"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            fsrsNote = "写入复习记录失败：${t.message}"
            plainReviewNote = null
        }
    }
}
