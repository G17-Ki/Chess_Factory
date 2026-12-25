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
import com.yijie.xiangqi.core.WinReason
import com.yijie.xiangqi.core.DrawReason
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.user.ExamEntity
import com.yijie.xiangqi.data.user.MistakeCardsResult
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.UserGameEntity
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.PlyAnalysis
import com.yijie.xiangqi.training.mastery.RankModel
import com.yijie.xiangqi.training.sparring.ChoiceReason
import com.yijie.xiangqi.training.sparring.HumanLikePlayer
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.screens.common.passTurnFen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 陪练开局设定（来自界面选择或 NavRequest.Spar）。 */
data class SparSetup(
    val startFen: String = Position.START_FEN,
    val prefix: List<Move> = emptyList(),
    val title: String = "",
    val source: String = "",
    val referenceLine: List<Move> = emptyList(),
    val examId: Long? = null,
    /** null = 轮到谁走用户就执谁。 */
    val userSide: Side? = Side.RED,
    val rank: Rank = Rank.L5,
    val style: Style = Style.SOLID,
) {
    val isExam: Boolean get() = examId != null
    val fromPosition: Boolean get() = startFen != Position.START_FEN || prefix.isNotEmpty()

    fun startRecord(): GameRecord = GameRecord.of(Fen.parse(startFen, strict = false), prefix)

    fun resolvedUserSide(): Side = userSide ?: startRecord().positionAt(prefix.size).sideToMove
}

/** 当前局面的实时引擎评估（唯一胜率来源，口径同赛后复盘）。 */
data class LiveEval(val fen: String, val redWdl: Wdl?, val sideToMove: Side, val result: SearchResult) {
    val lines get() = result.lines
}

/** 考核局结果。 */
data class ExamOutcome(val exam: ExamEntity, val need: Int) {
    val played: Int get() = exam.resultList.size
    val points: Double get() = exam.resultList.sum()
}

/**
 * 定式断点实战陪练的状态机（保存在 ViewModel 中，切换 Tab 不丢局）。
 * 引擎相关的挂起操作由界面的 LaunchedEffect 驱动，离开页面即取消搜索。
 */
class SparringModel {
    enum class Phase { SETUP, PLAYING, FINISHED }

    var phase by mutableStateOf(Phase.SETUP)
    var setup by mutableStateOf(SparSetup())
    /** 每开一局 +1，作为副作用的 key。 */
    var seq by mutableIntStateOf(0)
        private set

    var record by mutableStateOf(GameRecord.of())
        private set
    var userSide by mutableStateOf(Side.RED)
        private set
    var orientation by mutableStateOf(Side.RED)
    var result by mutableStateOf<GameResult>(GameResult.Ongoing)
        private set
    private var game = GameState()

    var eval by mutableStateOf<LiveEval?>(null)
    var thinking by mutableStateOf(false)
    var lastReason by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    var engineError by mutableStateOf<String?>(null)
    var hintArrows by mutableStateOf<List<BoardArrow>>(emptyList())
    var hints by mutableIntStateOf(0)
        private set
    var undos by mutableIntStateOf(0)
        private set
    private var startedAt = 0L

    /** 本局陪练牵引用的局面键（每局加载一次）。 */
    private var keysSeq = -1
    private var weak: Set<Long> = emptySet()
    private var traps: Set<Long> = emptySet()

    suspend fun ensureKeys(graph: DataGraph, kb: KnowledgeBase?) {
        if (keysSeq == seq) return
        val s = seq
        val engineSide = userSide.opponent
        val rank = setup.rank
        weak = weakKeys(graph)
        traps = if (kb != null && setup.style == Style.TRAPPY) withContext(Dispatchers.IO) { trapKeys(kb, engineSide, rank) } else emptySet()
        keysSeq = s
    }

    suspend fun opponentMove(player: HumanLikePlayer, onPlayed: (Position, Move) -> Unit) = opponentMove(player, weak, traps, onPlayed)

    // ---- 赛后
    var analysisProgress by mutableStateOf<Pair<Int, Int>?>(null)
    var report by mutableStateOf<GameReport?>(null)
    var analysisFailed by mutableStateOf(false)
    var savedGameId by mutableStateOf<Long?>(null)
    var deviation by mutableStateOf<Deviation?>(null)
    var deviationChecked by mutableStateOf(false)
    var fatal by mutableStateOf<PlyAnalysis?>(null)
    var mistakeResult by mutableStateOf<MistakeCardsResult?>(null)
    var examOutcome by mutableStateOf<ExamOutcome?>(null)
    var reviewPly by mutableStateOf<Int?>(null)
    var postError by mutableStateOf<String?>(null)

    val prefixSize: Int get() = setup.prefix.size
    val position: Position get() = record.positionAt(record.size)
    val userToMove: Boolean get() = phase == Phase.PLAYING && result == GameResult.Ongoing && position.sideToMove == userSide

    // ------------------------------------------------------------ 对局

    fun start(s: SparSetup = setup) {
        setup = s
        record = s.startRecord()
        game = GameState(s.startFen).also { g -> s.prefix.forEach { g.play(it) } }
        userSide = s.resolvedUserSide()
        orientation = userSide
        result = game.result
        eval = null
        thinking = false
        lastReason = null
        message = null
        engineError = null
        hintArrows = emptyList()
        hints = 0
        undos = 0
        startedAt = System.currentTimeMillis()
        clearPost()
        phase = if (result.isOver) Phase.FINISHED else Phase.PLAYING
        seq++
    }

    fun backToSetup() {
        phase = Phase.SETUP
        record = setup.startRecord()
        result = GameResult.Ongoing
        eval = null
        hintArrows = emptyList()
        clearPost()
        seq++
    }

    private fun clearPost() {
        analysisProgress = null
        report = null
        analysisFailed = false
        savedGameId = null
        deviation = null
        deviationChecked = false
        fatal = null
        mistakeResult = null
        examOutcome = null
        reviewPly = null
        postError = null
    }

    /** 走一步（用户或陪练）。返回是否成功。 */
    fun play(m: Move): Boolean {
        if (phase != Phase.PLAYING || result.isOver || !game.position.isLegal(m)) return false
        game.play(m)
        record = record.play(record.size, m)
        result = game.result
        hintArrows = emptyList()
        message = null
        if (result.isOver) phase = Phase.FINISHED
        return true
    }

    fun undo() {
        if (setup.isExam || phase != Phase.PLAYING || thinking) return
        val target = SparLogic.undoTarget({ record.positionAt(it).sideToMove }, record.size, userSide, prefixSize)
        if (target >= record.size) return
        val keep = record.moves.take(target)
        record = record.truncate(target)
        game = GameState(setup.startFen).also { g -> keep.forEach { g.play(it) } }
        result = game.result
        undos++
        hintArrows = emptyList()
        eval = null
        message = "已悔棋（本局第 $undos 次）"
    }

    fun resign() {
        if (phase != Phase.PLAYING) return
        game.declare(GameResult.Win(userSide.opponent, WinReason.RESIGN))
        result = game.result
        phase = Phase.FINISHED
    }

    /** 求和：陪练按当前引擎评估决定是否接受。 */
    fun offerDraw() {
        if (phase != Phase.PLAYING) return
        val e = eval?.takeIf { it.fen == Fen.format(position) }
        val engineCp = e?.result?.best?.score?.let { SparLogic.cpFor(userSide.opponent, e.sideToMove, it) }
        if (SparLogic.acceptsDraw(engineCp, record.size - prefixSize)) {
            game.declare(GameResult.Draw(DrawReason.AGREEMENT))
            result = game.result
            phase = Phase.FINISHED
        } else {
            message = when {
                record.size - prefixSize < 20 -> "开局未满 20 手，陪练不接受求和"
                engineCp == null -> "陪练正在评估局面，稍后再提和"
                else -> "陪练认为自己局面占优，拒绝求和"
            }
        }
    }

    // ------------------------------------------------------------ 引擎驱动（由界面 LaunchedEffect 调用）

    /** 评估当前局面（multiPV 2，供胜率条与提示箭头使用）。 */
    suspend fun evaluate(graph: DataGraph) {
        val pos = position
        if (result.isOver) return
        val fen = Fen.format(pos)
        try {
            val res = graph.engine.search(fen, emptyList(), SearchLimit(depth = 14, movetimeMs = 500), multiPv = minOf(2, pos.legalMoves().size))
            if (Fen.format(position) == fen) {
                eval = LiveEval(fen, redWinWdl(res), pos.sideToMove, res)
                engineError = null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            engineError = t.message ?: "引擎不可用"
        }
    }

    /** 陪练走子：拟人化选择 + 思考延时。 */
    suspend fun opponentMove(player: HumanLikePlayer, weakKeys: Set<Long>, trapKeys: Set<Long>, onPlayed: (Position, Move) -> Unit) {
        val pos = position
        if (result.isOver || pos.sideToMove == userSide) return
        thinking = true
        try {
            val t0 = System.currentTimeMillis()
            val params = HumanLikePlayer.Params(setup.rank, setup.style, weakKeys, trapKeys, useBook = true)
            val choice = withContext(Dispatchers.Default) { player.choose(pos.copy(), params) }
            choice.search?.let { s -> eval = LiveEval(Fen.format(pos), redWinWdl(s), pos.sideToMove, s) }
            val want = SparLogic.thinkDelayMs(choice.complexity, pos.legalMoves().size, choice.reason == ChoiceReason.BOOK)
            val spent = System.currentTimeMillis() - t0
            if (spent < want) delay(want - spent)
            lastReason = choice.reason.label
            val before = pos.copy()
            if (play(choice.move)) onPlayed(before, choice.move)
            engineError = null
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            engineError = t.message ?: "陪练引擎不可用"
        } finally {
            thinking = false
        }
    }

    /** 提示：最佳着法（金）、次佳（青）、若对方先走的威胁（红）。 */
    suspend fun hint(graph: DataGraph) {
        if (setup.isExam || !userToMove) return
        val pos = position
        val fen = Fen.format(pos)
        val e = eval?.takeIf { it.fen == fen } ?: run { evaluate(graph); eval?.takeIf { it.fen == fen } } ?: return
        val arrows = ArrayList<BoardArrow>()
        e.lines.getOrNull(0)?.move?.let(Move::parseOrNull)?.takeIf { pos.isLegal(it) }?.let { arrows += BoardArrow(it, ArrowKind.PRIMARY) }
        e.lines.getOrNull(1)?.move?.let(Move::parseOrNull)?.takeIf { pos.isLegal(it) }?.let { arrows += BoardArrow(it, ArrowKind.SECONDARY) }
        passTurnFen(pos)?.let { tf ->
            runCatching {
                val r = graph.engine.search(tf, emptyList(), SearchLimit(depth = 10, movetimeMs = 250), 1)
                val threat = r.bestMove?.let(Move::parseOrNull)
                val passed = Fen.parse(tf, strict = false)
                val now = e.result.best?.score?.toCp() ?: 0
                val ifPass = -(r.best?.score?.toCp() ?: 0)
                if (threat != null && passed.isLegal(threat) && passed[threat.to] != 0 && now - ifPass >= 150) arrows += BoardArrow(threat, ArrowKind.THREAT)
            }.onFailure { if (it is CancellationException) throw it }
        }
        if (arrows.isNotEmpty()) {
            hints++
            hintArrows = arrows
            message = "提示：金色为最佳着，青色为次佳" + if (arrows.any { it.kind == ArrowKind.THREAT }) "，红色为对方威胁" else ""
        }
    }

    // ------------------------------------------------------------ 赛后

    fun gameEntity(): UserGameEntity {
        val red = if (userSide == Side.RED) "我" else "陪练${setup.rank.label}"
        val black = if (userSide == Side.BLACK) "我" else "陪练${setup.rank.label}"
        val title = setup.title.ifBlank { "陪练对局 · ${setup.rank.label}${setup.style.label}" }
        return UserGameEntity(
            title = title, red = red, black = black, result = result.pgn, startFen = setup.startFen,
            moves = record.moves.joinToString(" ") { it.uci }, source = if (setup.isExam) "exam" else "sparring",
            userSide = if (userSide == Side.RED) "red" else "black", rank = setup.rank.name, style = setup.style.name,
            playedAt = if (startedAt > 0) startedAt else System.currentTimeMillis(),
        )
    }

    /** 赛后流水线：复盘 → 保存（含错题自动入库）→ 脱谱点 / 转折点 → 考核记分。可重入（被取消后再次进入继续）。 */
    suspend fun postGame(graph: DataGraph, kb: KnowledgeBase?) {
        if (report == null && !analysisFailed) {
            try {
                analysisProgress = 0 to record.size
                report = graph.engine.analyzeGame(
                    setup.startFen, record.moves, SearchLimit(depth = 14, movetimeMs = 400),
                ) { d, t -> analysisProgress = d to t }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                analysisFailed = true
                postError = "复盘引擎不可用：${t.message ?: "未知错误"}（对局已保存，可稍后在打谱台复盘）"
            }
        }
        val r = report
        if (savedGameId == null) {
            savedGameId = try {
                graph.training.recordGame(gameEntity(), r)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                postError = "保存对局失败：${t.message}"
                return
            }
        }
        if (r != null) {
            fatal = SparLogic.fatalTurningPoint(r, userSide)
            if (reviewPly == null) reviewPly = fatal?.ply ?: r.turningPoints.firstOrNull()
        }
        if (!deviationChecked && kb != null) {
            val start = Fen.parse(setup.startFen, strict = false)
            deviation = withContext(Dispatchers.IO) {
                SparLogic.firstDeviation(start, record.moves, setup.referenceLine, lookup = { p ->
                    kb.graph.lookup(p)?.let { lk ->
                        // 对称局面（如初始局面）：规范着法的镜像同样是库着（炮二平五 ≡ 炮八平五）
                        val ms = lk.moves.map { it.move }
                        BookInfo(if (p.key == p.mirrorKey) (ms + ms.map { it.mirror() }).distinct() else ms, lk.best)
                    }
                })
            }
            deviationChecked = true
        }
        val exam = setup.examId
        val gid = savedGameId
        if (exam != null && gid != null && examOutcome == null) {
            val score = SparLogic.scoreFor(result, userSide) ?: 0.0
            val e = graph.mastery.recordExamGame(exam, gid, score)
            if (e != null) {
                val target = Rank.entries.firstOrNull { it.name == e.targetRank }
                examOutcome = ExamOutcome(e, target?.let { RankModel.requirementFor(it)?.examGames } ?: 5)
            }
        }
    }

    /** 一键收入错题的候选：用户的第一手脱谱点 + 致命转折点。 */
    fun keyMistakes(): List<MistakeEntity> {
        val now = System.currentTimeMillis()
        val out = ArrayList<MistakeEntity>(2)
        val r = report
        deviation?.takeIf { it.mover == userSide && it.expected != null }?.let { d ->
            val before = record.positionAt(d.ply - 1)
            val pa = r?.plies?.getOrNull(d.ply - 1)
            out += MistakeEntity(
                fen = Fen.format(before), positionKey = before.canonicalKey, played = d.played.uci, best = d.expected!!.uci,
                cpLoss = pa?.cpLoss ?: 0, winDrop = pa?.winDrop ?: 0.0, origin = "game", gameId = savedGameId, ply = d.ply,
                explanation = (if (d.againstReference) "第一手脱谱：参考主线为 " else "第一手脱谱：开局库主流为 ") +
                    runCatching { com.yijie.xiangqi.core.Notation.toChinese(before, d.expected) }.getOrDefault(d.expected.uci),
                createdAt = now, lastAt = now,
            )
        }
        fatal?.let { p ->
            if (p.bestMove != null && out.none { it.ply == p.ply }) {
                val before = Fen.parse(p.fenBefore, strict = false)
                out += MistakeEntity(
                    fen = p.fenBefore, positionKey = before.canonicalKey, played = p.move.uci, best = p.bestMove!!.uci,
                    cpLoss = p.cpLoss, winDrop = p.winDrop, origin = "game", gameId = savedGameId, ply = p.ply,
                    explanation = "致命转折点：" + (p.explanation?.text ?: "胜率下跌 ${(p.winDrop * 100).toInt()}%"),
                    createdAt = now, lastAt = now,
                )
            }
        }
        return out
    }

    suspend fun collectMistakes(graph: DataGraph) {
        if (mistakeResult != null) return
        val items = keyMistakes()
        if (items.isEmpty()) return
        mistakeResult = graph.training.addMistakeCards(items)
    }

    companion object {
        /** 陪练牵引用：用户未解决错题的局面键。 */
        suspend fun weakKeys(graph: DataGraph): Set<Long> =
            runCatching { graph.training.observeOpenMistakes().first().map { it.positionKey }.toSet() }.getOrDefault(emptySet())

        /** 陷阱型陪练用：陪练一方设陷的飞刀诱着局面键。 */
        fun trapKeys(kb: KnowledgeBase, engineSide: Side, rank: Rank): Set<Long> =
            runCatching { kb.traps(trapper = engineSide, rank = rank, limit = 500).map { Fen.parse(it.setupFen, strict = false).canonicalKey }.toSet() }
                .getOrDefault(emptySet())
    }
}
