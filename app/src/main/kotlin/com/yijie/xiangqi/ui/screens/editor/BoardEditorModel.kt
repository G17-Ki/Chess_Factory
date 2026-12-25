package com.yijie.xiangqi.ui.screens.editor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.PositionIssue
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.PositionLookupResult
import com.yijie.xiangqi.data.knowledge.TrapHitStage
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CoachTone
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 本地 Pikafish 破招推演结果（第 4 层：野路子脱谱时的 1.5 秒即时反击解说）。 */
data class WildTrapCounter(
    val fen: String,
    val bestMove: Move,
    val bestCn: String,
    val pvCn: String,
    val scoreCpForMover: Int,
    val isMate: Boolean,
    val scoreDisplay: String,
    val depth: Int,
) {
    fun plainSummary(mover: Side, tone: CoachTone, proMode: Boolean): String {
        val evalText = if (proMode) {
            "评估 $scoreDisplay（深 $depth）"
        } else {
            when {
                isMate && scoreCpForMover > 0 -> "可直接连将入杀！"
                isMate && scoreCpForMover < 0 -> "己方已告急，这是最顽强的防守"
                scoreCpForMover >= 900 -> "净赚一车，胜势在握"
                scoreCpForMover >= 500 -> "净赚大子，优势巨大"
                scoreCpForMover >= 180 -> "能稳稳抢占明显优势"
                scoreCpForMover <= -300 -> "局面偏危，这是最抗揍的化解招"
                else -> "两边大抵均势，稳住阵脚即可"
            }
        }
        return when (tone) {
            CoachTone.DIRECT -> "野路子破招：${mover.chineseName}立刻走「$bestCn」，$evalText。"
            CoachTone.CALM -> "此局已脱出常规谱线，推荐${mover.chineseName}走「$bestCn」，$evalText。"
        }
    }
}

/** 从识盘/摆盘当前局面的查谱或引擎结果中提取的「收入复仇错题」候选。 */
data class RevengeCandidate(
    val bestMove: Move,
    val bestCn: String,
    val playedMove: Move?,
    val cpLoss: Int,
    val explanation: String,
)

/**
 * 极简摆盘与 3~6 步查野路子飞刀的状态控制器：
 * - 单手切换 `WALK_OPENING`（走步查谱）与 `SETUP_POSITION`（自由摆盘）；
 * - 每次盘面变化同步执行 [Fen.diagnose]（实时琥珀警戒环）；
 * - 合法局面即时触发三层 O(1) 镜像无关知识库反查（飞刀 → 48 讲课程 → 开局树）；
 * - 脱谱时（或用户点“引擎算破招”）自动调用本地 Pikafish（~1.5s）给出绿金主箭头与大白话破招。
 */
@Stable
class BoardEditorModel internal constructor(
    private val graph: DataGraph?,
    private val scope: CoroutineScope,
    seed: BoardEditorSeed,
) {

    var mode: EditorMode by mutableStateOf(seed.startMode)
        private set
    var orientation: Side by mutableStateOf(Side.RED)
        private set
    var sideToMove: Side by mutableStateOf(Side.RED)
        private set
    var selectedBrush: Int by mutableIntStateOf(Piece.R_ROOK)
    var uncertainSquares: Set<Int> by mutableStateOf(seed.uncertainSquares)
        private set
    val sourceLabel: String? = seed.sourceLabel
    val fromOcr: Boolean = seed.fromOcr
    private val initialUncertainCount: Int = seed.uncertainSquares.size

    /** 当前盘面（自由摆盘态允许暂时不合法，由 [issues] 标出）。 */
    var position: Position by mutableStateOf(Position.startpos())
        private set

    /** 走步查谱历史（底盘 FEN + 已走步序列 + 对应局面快照）。 */
    var walkBaseFen: String by mutableStateOf(Position.START_FEN)
        private set
    var walkMoves: List<Move> by mutableStateOf(emptyList())
        private set
    var walkNotations: List<String> by mutableStateOf(emptyList())
        private set
    private var walkHistory: List<Position> = listOf(Position.startpos())

    var issues: List<PositionIssue> by mutableStateOf(emptyList())
        private set
    var lookup: PositionLookupResult? by mutableStateOf(null)
        private set
    var lookingUp: Boolean by mutableStateOf(false)
        private set

    var engineCounter: WildTrapCounter? by mutableStateOf(null)
        private set
    var engineSearching: Boolean by mutableStateOf(false)
        private set
    var engineError: String? by mutableStateOf(null)
        private set
    var savingRevenge: Boolean by mutableStateOf(false)
        private set
    var revengeSavedFen: String? by mutableStateOf(null)
        private set

    private var lookupJob: Job? = null
    private var engineJob: Job? = null

    init {
        val initPos = runCatching { Fen.parseRaw(seed.initialFen) }.getOrElse { Position.startpos() }
        position = initPos
        sideToMove = initPos.sideToMove
        walkBaseFen = Fen.format(initPos)
        walkMoves = emptyList()
        walkNotations = emptyList()
        walkHistory = listOf(initPos.copy())
        refreshDiagnosticsAndLookup(autoEngineIfOffBook = seed.startMode == EditorMode.SETUP_POSITION || seed.initialFen != Position.START_FEN)
        if (issues.isNotEmpty() && mode == EditorMode.WALK_OPENING) {
            mode = EditorMode.SETUP_POSITION
        }
    }

    /** 顶栏动态副标题：识盘态实时反映剩余 [uncertainSquares] 数量，清零后自动显示「已核清」。 */
    val headerSubtitle: String
        get() {
            val base = sourceLabel
            if (fromOcr && base != null) {
                val remaining = uncertainSquares.size
                return when {
                    remaining > 0 -> "$base · ${remaining}格待核"
                    initialUncertainCount > 0 -> "$base · 已核清"
                    else -> base
                }
            }
            return base ?: if (mode == EditorMode.WALK_OPENING) "连走 3~6 步查飞刀与破招" else "点选棋子摆盘 · 拖动移位"
        }

    val isValid: Boolean get() = issues.isEmpty()

    val warningSquares: Set<Int>
        get() = buildSet {
            for (i in issues) i.square?.let(::add)
            addAll(uncertainSquares)
        }

    val currentFen: String get() = Fen.format(position)

    val isCurrentRevengeSaved: Boolean get() = revengeSavedFen == currentFen

    /**
     * 提取当前合法局面的最佳复仇正解（优先级：本地引擎破招 > 飞刀反杀/安全着 > 48 讲课程推荐着 > 开局高频着）。
     * 有推荐着即支持 1 键「收入复仇错题」，直通首页「昨日大漏复仇战」。
     */
    fun recommendedRevengeCandidate(tone: CoachTone, proMode: Boolean): RevengeCandidate? {
        if (!isValid) return null
        val pos = position
        val counter = engineCounter
        if (counter != null && pos.isLegal(counter.bestMove)) {
            return RevengeCandidate(
                bestMove = counter.bestMove,
                bestCn = counter.bestCn,
                playedMove = null,
                cpLoss = maxOf(450, abs(counter.scoreCpForMover).coerceIn(300, 1200)),
                explanation = counter.plainSummary(pos.sideToMove, tone, proMode),
            )
        }
        val topTrap = lookup?.traps?.firstOrNull()?.takeIf { it.backPlies == 0 }
        if (topTrap != null) {
            when (topTrap.stage) {
                TrapHitStage.AFTER_BAIT -> if (pos.isLegal(topTrap.refutation)) {
                    val cn = Notation.toChinese(pos, topTrap.refutation)
                    return RevengeCandidate(
                        bestMove = topTrap.refutation,
                        bestCn = cn,
                        playedMove = null,
                        cpLoss = topTrap.trap.cpDrop.coerceAtLeast(350),
                        explanation = "飞刀「${topTrap.trap.name}」反杀正着：$cn",
                    )
                }
                TrapHitStage.ON_SETUP -> {
                    val safe = topTrap.safeMove?.takeIf { pos.isLegal(it) }
                    if (safe != null) {
                        val cn = Notation.toChinese(pos, safe)
                        val bait = topTrap.bait.takeIf { pos.isLegal(it) }
                        return RevengeCandidate(
                            bestMove = safe,
                            bestCn = cn,
                            playedMove = bait,
                            cpLoss = topTrap.trap.cpDrop.coerceAtLeast(350),
                            explanation = "避开飞刀「${topTrap.trap.name}」圈套的正招：$cn",
                        )
                    }
                }
            }
        }
        val topCourse = lookup?.courses?.firstOrNull()
        val courseMove = topCourse?.actualNextMove?.takeIf { pos.isLegal(it) }
        if (topCourse != null && courseMove != null) {
            val cn = Notation.toChinese(pos, courseMove)
            return RevengeCandidate(
                bestMove = courseMove,
                bestCn = cn,
                playedMove = null,
                cpLoss = 350,
                explanation = "《布局一点通》第${topCourse.hit.lessonNumber}讲「${topCourse.hit.lessonTitle}」推荐续着：$cn",
            )
        }
        val openingMove = lookup?.opening?.moves?.firstOrNull()?.move?.takeIf { pos.isLegal(it) }
        if (openingMove != null) {
            val cn = Notation.toChinese(pos, openingMove)
            return RevengeCandidate(
                bestMove = openingMove,
                bestCn = cn,
                playedMove = null,
                cpLoss = 300,
                explanation = "开局谱高频正着：$cn",
            )
        }
        return null
    }

    /** 将当前识盘/摆盘局面及推荐破招写入错题本 + FSRS，立刻冒泡到首页「昨日大漏复仇战」。 */
    suspend fun saveCurrentAsRevengeMistake(tone: CoachTone, proMode: Boolean): Boolean {
        val g = graph ?: return false
        val cand = recommendedRevengeCandidate(tone, proMode) ?: return false
        if (savingRevenge) return false
        val fen = currentFen
        val origin = if (fromOcr) MistakeOrigins.OCR else MistakeOrigins.EDITOR
        savingRevenge = true
        return try {
            val id = withContext(Dispatchers.IO) {
                g.training.recordRevengeMistake(
                    fen = fen,
                    bestMove = cand.bestMove,
                    playedMove = cand.playedMove,
                    cpLoss = cand.cpLoss,
                    origin = origin,
                    explanation = cand.explanation,
                )
            }
            if (id != null && id > 0L) {
                revengeSavedFen = fen
                true
            } else false
        } finally {
            savingRevenge = false
        }
    }

    val lastWalkMove: Move? get() = if (mode == EditorMode.WALK_OPENING) walkMoves.lastOrNull() else null

    /** 某棋子在当前盘面上剩余可摆数量（用于子力托盘计数徽标）。 */
    fun remainingCount(piece: Int): Int {
        if (piece == Piece.EMPTY) return 0
        val side = Piece.side(piece)
        val type = Piece.type(piece)
        return (Fen.maxCount(type) - position.count(side, type)).coerceAtLeast(0)
    }

    fun switchMode(target: EditorMode) {
        if (mode == target) return
        if (target == EditorMode.WALK_OPENING) {
            if (!isValid) return
            walkBaseFen = Fen.format(position)
            walkMoves = emptyList()
            walkNotations = emptyList()
            walkHistory = listOf(position.copy())
        }
        mode = target
        refreshDiagnosticsAndLookup(autoEngineIfOffBook = target == EditorMode.SETUP_POSITION)
    }

    fun flipBoard() {
        orientation = orientation.opponent
    }

    fun toggleSideToMove() {
        val nextSide = sideToMove.opponent
        sideToMove = nextSide
        val nextPos = Position.fromBoard(position.board, nextSide)
        position = nextPos
        if (mode == EditorMode.WALK_OPENING) {
            walkBaseFen = Fen.format(nextPos)
            walkMoves = emptyList()
            walkNotations = emptyList()
            walkHistory = listOf(nextPos.copy())
        }
        refreshDiagnosticsAndLookup(autoEngineIfOffBook = true)
    }

    fun resetStandard() {
        val start = Position.startpos()
        position = start
        sideToMove = Side.RED
        uncertainSquares = emptySet()
        walkBaseFen = Position.START_FEN
        walkMoves = emptyList()
        walkNotations = emptyList()
        walkHistory = listOf(start.copy())
        refreshDiagnosticsAndLookup(autoEngineIfOffBook = false)
    }

    /** 清空棋盘（仅保留标准九宫红帅黑将，方便 10 秒速摆残局）。 */
    fun clearKeepKings() {
        val board = IntArray(Square.COUNT)
        board[Square.of(4, 0)] = Piece.R_KING
        board[Square.of(4, 9)] = Piece.B_KING
        val next = Position.fromBoard(board, Side.RED)
        position = next
        sideToMove = Side.RED
        mode = EditorMode.SETUP_POSITION
        uncertainSquares = emptySet()
        walkBaseFen = Fen.format(next)
        walkMoves = emptyList()
        walkNotations = emptyList()
        walkHistory = listOf(next.copy())
        refreshDiagnosticsAndLookup(autoEngineIfOffBook = false)
    }

    /** 走步查谱：执行一步合法棋并追加到历史。 */
    fun playWalkMove(move: Move): Boolean {
        if (mode != EditorMode.WALK_OPENING || !isValid) return false
        if (!position.isLegal(move)) return false
        val cn = Notation.toChinese(position, move)
        val next = position.copy().also { it.makeMove(move) }
        position = next
        sideToMove = next.sideToMove
        walkMoves = walkMoves + move
        walkNotations = walkNotations + cn
        walkHistory = walkHistory + next.copy()
        refreshDiagnosticsAndLookup(autoEngineIfOffBook = true)
        return true
    }

    /** 走步查谱：悔一步。 */
    fun undoWalkMove() {
        if (mode != EditorMode.WALK_OPENING || walkMoves.isEmpty()) return
        val newMoves = walkMoves.dropLast(1)
        val newNotations = walkNotations.dropLast(1)
        val newHistory = walkHistory.dropLast(1)
        val prev = newHistory.last().copy()
        position = prev
        sideToMove = prev.sideToMove
        walkMoves = newMoves
        walkNotations = newNotations
        walkHistory = newHistory
        refreshDiagnosticsAndLookup(autoEngineIfOffBook = newMoves.isNotEmpty())
    }

    /** 自由摆盘：点格落子 / 同子轻触清除 / 橡皮擦清除。 */
    fun onEditSquareTap(sq: Int) {
        if (mode != EditorMode.SETUP_POSITION || sq !in 0 until Square.COUNT) return
        val board = position.board.copyOf()
        val cur = board[sq]
        val brush = selectedBrush
        val touched = ArrayList<Int>(2).apply { add(sq) }
        if (brush == Piece.EMPTY) {
            board[sq] = Piece.EMPTY
        } else if (cur == brush) {
            board[sq] = Piece.EMPTY
        } else {
            // 若摆将/帅且盘上已有该方将帅，自动平移至新格，省去手动擦除
            if (Piece.type(brush) == PieceType.KING) {
                for (i in board.indices) {
                    if (board[i] == brush) {
                        board[i] = Piece.EMPTY
                        touched += i
                    }
                }
            }
            board[sq] = brush
        }
        applyEditedBoard(board, touchedSquares = touched)
    }

    /** 自由摆盘：拖动盘上棋子移位；拖出盘外（to == null）即直接移走。 */
    fun onEditSquareDrag(from: Int, to: Int?) {
        if (mode != EditorMode.SETUP_POSITION || from !in 0 until Square.COUNT) return
        val board = position.board.copyOf()
        val piece = board[from]
        if (piece == Piece.EMPTY) return
        board[from] = Piece.EMPTY
        val touched = ArrayList<Int>(2).apply { add(from) }
        if (to != null && to in 0 until Square.COUNT) {
            board[to] = piece
            touched += to
        }
        applyEditedBoard(board, touchedSquares = touched)
    }

    private fun applyEditedBoard(board: IntArray, touchedSquares: Collection<Int>) {
        val next = Position.fromBoard(board, sideToMove)
        position = next
        if (touchedSquares.isNotEmpty() && uncertainSquares.isNotEmpty()) {
            val remaining = uncertainSquares - touchedSquares.toSet()
            if (remaining.size != uncertainSquares.size) {
                uncertainSquares = remaining
            }
        }
        walkBaseFen = Fen.format(next)
        walkMoves = emptyList()
        walkNotations = emptyList()
        walkHistory = listOf(next.copy())
        refreshDiagnosticsAndLookup(autoEngineIfOffBook = false)
    }

    /** 手动触发（或刷新）本地 Pikafish 1.5s 破招计算。 */
    fun runEngineCounter(budgetMs: Long = 1500L) {
        val g = graph ?: return
        if (!isValid) return
        val targetPos = position.copy()
        val targetFen = Fen.format(targetPos)
        engineJob?.cancel()
        engineSearching = true
        engineError = null
        engineJob = scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    g.engine.search(
                        fen = targetFen,
                        moves = emptyList(),
                        limit = SearchLimit(movetimeMs = budgetMs),
                        multiPv = 2,
                    )
                }
                val bestLine = res.best
                val bestMove = (bestLine?.move ?: res.bestMove)?.let(Move::parseOrNull)?.takeIf { targetPos.isLegal(it) }
                if (position.key != targetPos.key) return@launch
                if (bestMove == null) {
                    engineError = "当前局面无合法应对着法"
                    engineCounter = null
                } else {
                    val bestCn = Notation.toChinese(targetPos, bestMove)
                    val pvMoves = bestLine?.pv.orEmpty().take(5)
                    val pvCn = buildPvChinese(targetPos, pvMoves)
                    val score = bestLine?.score
                    engineCounter = WildTrapCounter(
                        fen = targetFen,
                        bestMove = bestMove,
                        bestCn = bestCn,
                        pvCn = pvCn,
                        scoreCpForMover = score?.toCp() ?: 0,
                        isMate = score?.isMate == true,
                        scoreDisplay = score?.display() ?: "0.00",
                        depth = bestLine?.depth ?: 0,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                engineError = e.message?.take(48) ?: "本地引擎暂不可用"
            } finally {
                engineSearching = false
            }
        }
    }

    fun close() {
        lookupJob?.cancel()
        engineJob?.cancel()
        graph?.engine?.stop()
    }

    private fun refreshDiagnosticsAndLookup(autoEngineIfOffBook: Boolean) {
        val pos = position.copy()
        val diag = Fen.diagnose(pos)
        issues = diag
        engineError = null
        engineJob?.cancel()
        engineSearching = false
        if (engineCounter?.fen != Fen.format(pos)) engineCounter = null

        lookupJob?.cancel()
        lookup = null
        val g = graph
        if (diag.isNotEmpty() || g == null) {
            lookingUp = false
            return
        }
        val historySnapshot = walkHistory.map { it.copy() }
        val inWalkMode = mode == EditorMode.WALK_OPENING
        lookingUp = true
        lookupJob = scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    val kb = g.knowledge()
                    if (inWalkMode && historySnapshot.size >= 2) kb.lookupWalkHistory(historySnapshot)
                    else kb.lookupPosition(pos)
                }
                if (position.key != pos.key) return@launch
                lookup = res
                lookingUp = false
                if (autoEngineIfOffBook && res.isOffBook && (walkMoves.isNotEmpty() || !inWalkMode)) {
                    delay(260)
                    if (position.key == pos.key) runEngineCounter(1500L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                lookingUp = false
            }
        }
    }

    private fun buildPvChinese(startPos: Position, ucis: List<String>): String {
        val p = startPos.copy()
        val out = ArrayList<String>(ucis.size)
        for (u in ucis) {
            val m = Move.parseOrNull(u) ?: break
            if (!p.isLegal(m)) break
            out += Notation.toChinese(p, m)
            p.makeMove(m)
        }
        return out.joinToString(" → ")
    }

    companion object {
        /** 仅供 JVM 单元测试直接构造不依赖本地库/引擎的编辑器状态机。 */
        internal fun forTest(scope: CoroutineScope, seed: BoardEditorSeed): BoardEditorModel =
            BoardEditorModel(graph = null, scope = scope, seed = seed)
    }
}
