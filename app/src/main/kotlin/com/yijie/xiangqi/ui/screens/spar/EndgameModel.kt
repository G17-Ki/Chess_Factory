package com.yijie.xiangqi.ui.screens.spar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.GameResult
import com.yijie.xiangqi.core.GameState
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.Endgame
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.user.CardSources
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.fsrs.Rating
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.GameRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 残局目标筛选。 */
enum class GoalFilter(val label: String, val goal: String?) { ALL("全部", null), WIN("例胜", "win"), DRAW("例和", "draw") }

/**
 * 业9 必会实用残局：引擎实战防守通关制（ViewModel 持有）。
 * 用户执进攻方（例胜）或守和方（例和），对手为满强度 Pikafish 最强应着。
 */
class EndgameModel {
    var all by mutableStateOf<List<Endgame>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var family by mutableStateOf<EndgameFamily?>(null)
    var goal by mutableStateOf(GoalFilter.ALL)
    var stars by mutableStateOf<Map<Long, Int>>(emptyMap())
        private set

    var current by mutableStateOf<Endgame?>(null)
        private set
    var record by mutableStateOf(GameRecord.of())
        private set
    var userSide by mutableStateOf(Side.RED)
        private set
    var result by mutableStateOf<GameResult>(GameResult.Ongoing)
        private set
    var verdict by mutableStateOf(EndgameVerdict(EndgameStatus.ONGOING, ""))
        private set
    var limit by mutableIntStateOf(0)
        private set
    var hints by mutableIntStateOf(0)
        private set
    var undos by mutableIntStateOf(0)
        private set
    var thinking by mutableStateOf(false)
        private set
    var arrows by mutableStateOf<List<BoardArrow>>(emptyList())
        private set
    var engineError by mutableStateOf<String?>(null)
        private set
    var earnedStars by mutableIntStateOf(0)
        private set
    var fsrsNote by mutableStateOf<String?>(null)
        private set
    /** 每次开局 / 悔棋 +1，作为引擎应着副作用的 key。 */
    var seq by mutableIntStateOf(0)
        private set

    private var game = GameState()
    private var startedAt = 0L
    private var firstUserMove: Move? = null
    private var firstLatency = 0L
    private var recorded = false

    val position: Position get() = record.positionAt(record.size)
    val inLevel: Boolean get() = current != null
    val ongoing: Boolean get() = current != null && verdict.status == EndgameStatus.ONGOING
    val userToMove: Boolean get() = ongoing && !thinking && position.sideToMove == userSide
    val userMoves: Int get() = (0 until record.size).count { record.positionAt(it).sideToMove == userSide }

    fun filtered(): List<Endgame> = all.filter { e ->
        (family == null || EndgameFamily.of(e) == family) && (goal.goal == null || e.goal == goal.goal)
    }

    fun familyCounts(): Map<EndgameFamily, Int> = all.groupingBy { EndgameFamily.of(it) }.eachCount()

    suspend fun load(kb: KnowledgeBase, store: SparProgressStore) {
        stars = store.endgameStars
        if (all.isNotEmpty()) return
        loading = true
        try {
            all = withContext(Dispatchers.IO) {
                kb.endgames().filter { e -> runCatching { Fen.parse(e.fen, strict = false).legalMoves().isNotEmpty() }.getOrDefault(false) }
                    .sortedWith(compareBy<Endgame> { EndgameFamily.of(it).ordinal }.thenBy { it.difficulty }.thenBy { it.id })
            }
            loadError = null
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            loadError = "残局库读取失败：${t.message}"
        } finally {
            loading = false
        }
    }

    fun open(e: Endgame) {
        current = e
        game = GameState(e.fen)
        record = GameRecord.of(Fen.parse(e.fen, strict = false))
        userSide = EndgameRules.userSide(e)
        limit = if (e.isWinGoal) EndgameRules.moveBudget(e) else EndgameRules.holdMoves(e)
        result = GameResult.Ongoing
        hints = 0
        undos = 0
        thinking = false
        arrows = emptyList()
        engineError = null
        earnedStars = 0
        fsrsNote = null
        firstUserMove = null
        firstLatency = 0L
        recorded = false
        startedAt = System.currentTimeMillis()
        verdict = EndgameRules.judge(e.isWinGoal, userSide, result, 0, limit)
        seq++
    }

    fun close() {
        current = null
        seq++
    }

    fun restart() { current?.let(::open) }

    /** 下一关：筛选列表中当前关之后的第一关。 */
    fun nextLevel(): Endgame? {
        val list = filtered()
        val i = list.indexOfFirst { it.id == current?.id }
        return list.getOrNull(i + 1) ?: list.firstOrNull { (stars[it.id] ?: 0) == 0 }
    }

    private fun apply(m: Move): Boolean {
        val e = current ?: return false
        if (!ongoing || !game.position.isLegal(m)) return false
        game.play(m)
        record = record.play(record.size, m)
        result = game.result
        arrows = emptyList()
        if (result.isOver || game.position.sideToMove == userSide) {
            verdict = EndgameRules.judge(e.isWinGoal, userSide, result, userMoves, limit)
        }
        return true
    }

    fun userMove(m: Move): Boolean {
        if (!userToMove) return false
        if (firstUserMove == null) {
            firstUserMove = m
            firstLatency = System.currentTimeMillis() - startedAt
        }
        return apply(m)
    }

    /** 满强度引擎应着（最强着）。 */
    suspend fun engineMove(graph: DataGraph, onPlayed: (Position, Move) -> Unit) {
        if (!ongoing || position.sideToMove == userSide) return
        val pos = position
        thinking = true
        try {
            val res = graph.engine.search(Fen.format(pos), emptyList(), SearchLimit(depth = 22, movetimeMs = 900), 1)
            val m = res.bestMove?.let(Move::parseOrNull)?.takeIf { pos.isLegal(it) } ?: pos.legalMoves().first()
            if (Fen.format(position) != Fen.format(pos)) return
            val before = pos.copy()
            if (apply(m)) onPlayed(before, m)
            engineError = null
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            engineError = "引擎不可用：${t.message ?: "未知错误"}"
        } finally {
            thinking = false
        }
    }

    /** 提示：引擎最佳着（扣一星）。 */
    suspend fun hint(graph: DataGraph) {
        if (!userToMove) return
        val pos = position
        try {
            val res = graph.engine.search(Fen.format(pos), emptyList(), SearchLimit(depth = 18, movetimeMs = 700), 1)
            val m = res.bestMove?.let(Move::parseOrNull)?.takeIf { pos.isLegal(it) } ?: return
            if (Fen.format(position) != Fen.format(pos)) return
            hints++
            arrows = listOf(BoardArrow(m, ArrowKind.PRIMARY))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            engineError = "引擎不可用：${t.message ?: "未知错误"}"
        }
    }

    /** 悔棋：退回到上一次轮到用户走的局面（扣一星）。 */
    fun undo() {
        if (!ongoing || thinking || record.size == 0) return
        val target = SparLogic.undoTarget({ record.positionAt(it).sideToMove }, record.size, userSide, 0)
        if (target >= record.size) return
        val keep = record.moves.take(target)
        record = record.truncate(target)
        game = GameState(current!!.fen).also { g -> keep.forEach { g.play(it) } }
        result = game.result
        arrows = emptyList()
        undos++
        verdict = EndgameRules.judge(current!!.isWinGoal, userSide, result, userMoves, limit)
        seq++
    }

    /** 结束时写入：星级（本地）+ FSRS 卡片作答日志。 */
    suspend fun recordResult(graph: DataGraph, store: SparProgressStore) {
        val e = current ?: return
        if (recorded || verdict.status == EndgameStatus.ONGOING) return
        recorded = true
        val passed = verdict.status == EndgameStatus.PASSED
        if (passed) {
            earnedStars = EndgameRules.stars(hints, undos)
            store.recordStars(e.id, earnedStars)
            stars = store.endgameStars
        }
        try {
            val rank = graph.settings.settings.first().trainingRank
            graph.training.addEndgames(listOf(e), rank)
            val item = graph.training.reviewItemFor(CardSources.ENDGAME, e.id) ?: return
            val o = graph.training.submit(
                item,
                playedMove = if (passed) (firstUserMove ?: item.expectedMove).uci else null,
                latencyMs = if (firstLatency > 0) firstLatency else System.currentTimeMillis() - startedAt,
                retries = undos, usedHint = hints > 0, engineAccepted = passed,
            )
            fsrsNote = "已记入复习 · FSRS 评级「${o.rating.chinese()}」"
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            fsrsNote = "写入复习记录失败：${t.message}"
        }
    }
}

/** FSRS 评级中文名。 */
fun Rating.chinese(): String = when (this) {
    Rating.AGAIN -> "重来"
    Rating.HARD -> "困难"
    Rating.GOOD -> "良好"
    Rating.EASY -> "轻松"
}
