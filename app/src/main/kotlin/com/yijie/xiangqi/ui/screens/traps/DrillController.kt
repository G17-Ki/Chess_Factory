package com.yijie.xiangqi.ui.screens.traps

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.ui.board.GameRecord
import kotlinx.coroutines.delay

/** 训练所需的引擎能力（生产实现见 [EngineDrillEngine]，测试中可替换）。 */
interface DrillEngine {
    /** 判定 [move] 相对最佳着的分差；引擎不可用时返回 null。 */
    suspend fun judge(pos: Position, move: Move): EngineVerdict?

    /** 最佳着（超时 / 提示时使用）。 */
    suspend fun best(pos: Position): Move?

    /** 模拟 [rank] 段位对手的应着（脱谱后使用）。 */
    suspend fun reply(pos: Position, rank: Rank): Move?
}

enum class DrillPhase { AUTO, OPPONENT, AWAIT_USER, CHECKING, FAILED, SUCCESS }

/** 失败详情：棋盘回到 [beforePly]，以主选箭头标出 [correct]、猩红箭头标出用户的 [played]；[punish] 为对手的惩罚应着。 */
data class DrillFailure(
    val reason: FailReason,
    val beforePly: Int,
    val played: Move?,
    val correct: Move?,
    val punish: Move?,
    val lossCp: Int?,
    val atKey: Boolean,
)

/** 一次训练（一个剧本的一次尝试）的结果，用于 FSRS 记录与计分。 */
data class DrillResult(
    val success: Boolean,
    /** 是否已走到（或越过）关键着；未到关键着就失败（如设伏次序错误）不计入 FSRS。 */
    val reachedKey: Boolean,
    /** 计入 FSRS 的着法：关键着上的用户着法（超时为 null）。 */
    val keyPlayed: Move?,
    val keyLatencyMs: Long,
    val keyEngineAccepted: Boolean,
    val timedOut: Boolean,
    val usedHint: Boolean,
    /** 关键着正确但后续失误。 */
    val continuationFailed: Boolean,
    val cpLoss: Int?,
    val keyRemainingFraction: Float,
)

/**
 * 高压实战诱导训练的状态机（与界面解耦，便于单元测试）。
 * 界面按 [phase] 驱动：AUTO → [runAuto]，OPPONENT → [runOpponent]，AWAIT_USER → 倒计时（超时调 [onTimeout]），
 * CHECKING → [runCheck]；用户落子调 [onUserMove]。所有对手着法要么来自知识库剧本，要么来自引擎（拟人化段位）。
 */
@Stable
class DrillController(
    val trap: Trap,
    val role: TrapRole,
    val opponentRank: Rank,
    branch: DrillBranch,
    val timeLimitMs: Long,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    val script: DrillScript = DrillScript.build(trap, role, branch)
    private val start: Position = Fen.parse(script.startFen, strict = false)

    var record: GameRecord by mutableStateOf(GameRecord.of(start, script.steps.take(script.animateFrom).map { it.move }))
        private set
    var phase: DrillPhase by mutableStateOf(DrillPhase.AUTO)
        private set
    var offScript: Boolean by mutableStateOf(false)
        private set
    var userMovesDone: Int by mutableIntStateOf(0)
        private set
    var failure: DrillFailure? by mutableStateOf(null)
        private set
    /** 提示等级：0 无，1 高亮起点格，2 显示箭头。 */
    var hintLevel: Int by mutableIntStateOf(0)
        private set
    var hintMove: Move? by mutableStateOf(null)
        private set
    /** 当前等待用户走子的截止时刻（[now] 时间基准）。 */
    var deadline: Long by mutableStateOf(0L)
        private set
    /** 最近一步对手着法（用于提示文案）。 */
    var lastOpponentMove: Move? by mutableStateOf(null)
        private set
    var lastOpponentKind: StepKind? by mutableStateOf(null)
        private set

    /** 结果是否已上报（计分 / FSRS），保证每次尝试只上报一次。 */
    internal var reported = false

    private var moveStartedAt = 0L
    private var pending: Move? = null
    private var pendingLatency = 0L
    private var usedHint = false
    private var keyPlayed: Move? = null
    private var keyLatency = 0L
    private var keyEngine = false
    private var keyRemaining = 0f
    private var keyPassed = false

    val position: Position get() = record.positionAt(record.size)
    val userSide get() = script.userSide

    /** 当前（剧本内）待走的步。 */
    val currentStep: ScriptStep? get() = if (offScript) null else script.steps.getOrNull(record.size)

    /** 当前用户着法是否为关键着。 */
    val atKey: Boolean get() = !offScript && record.size == script.keyIndex

    val finished: Boolean get() = phase == DrillPhase.FAILED || phase == DrillPhase.SUCCESS

    fun remainingMs(): Long = (deadline - now()).coerceAtLeast(0)

    // ------------------------------------------------------------------ 驱动

    /** 自动演示 [animateFrom, firstInteractive) 的着法。 */
    suspend fun runAuto(stepDelayMs: Long = AUTO_STEP_MS, onMove: (Position, Move) -> Unit = { _, _ -> }) {
        if (phase != DrillPhase.AUTO) return
        while (record.size < script.firstInteractive) {
            delay(stepDelayMs)
            val m = script.steps[record.size].move
            onMove(position, m)
            record = record.play(record.size, m)
        }
        advance()
    }

    /** 对手走一步：剧本内照谱，脱谱后由引擎模拟 [opponentRank] 段位应着。 */
    suspend fun runOpponent(engine: DrillEngine, thinkMs: Long = OPPONENT_THINK_MS, onMove: (Position, Move) -> Unit = { _, _ -> }) {
        if (phase != DrillPhase.OPPONENT) return
        delay(thinkMs)
        val pos = position
        val step = currentStep
        val move = if (step != null) step.move else {
            (engine.reply(pos, opponentRank) ?: engine.best(pos))?.takeIf { pos.isLegal(it) }
        }
        if (move == null) {
            // 引擎不可用：用户此前的着法均已通过验算，按通过处理
            succeed()
            return
        }
        onMove(pos, move)
        lastOpponentMove = move
        lastOpponentKind = step?.kind
        record = record.play(record.size, move)
        advance()
    }

    /**
     * 用户落子。剧本着法立即通过；设伏次序错误 / 排雷时吃诱饵立即判负；其余交给引擎验算（[runCheck]）。
     * @return 着法是否被暂时接受到棋盘上（用于播放落子音效）
     */
    fun onUserMove(m: Move): Boolean {
        if (phase != DrillPhase.AWAIT_USER) return false
        val pos = position
        if (!pos.isLegal(m)) return false
        val latency = now() - moveStartedAt
        val step = currentStep
        val isKey = atKey
        if (step != null) {
            if (m == step.move) {
                record = record.play(record.size, m)
                accept(m, latency, isKey, engine = false)
                return true
            }
            if (step.kind == StepKind.SETUP) {
                fail(FailReason.WRONG_SETUP, m, step.move, null, null, record.size)
                return false
            }
            if (role == TrapRole.COUNTER && isKey && m == trap.bait) {
                recordKey(m, latency, engine = false)
                fail(FailReason.TOOK_BAIT, m, step.move, trap.refutation, trap.cpDrop, record.size)
                return false
            }
        }
        pending = m
        pendingLatency = latency
        record = record.play(record.size, m)
        phase = DrillPhase.CHECKING
        return true
    }

    /** 引擎验算用户的非谱着。 */
    suspend fun runCheck(engine: DrillEngine) {
        if (phase != DrillPhase.CHECKING) return
        val m = pending ?: return
        val beforePly = record.size - 1
        val before = record.positionAt(beforePly)
        val step = if (offScript) null else script.steps.getOrNull(beforePly)
        val isKey = !offScript && beforePly == script.keyIndex
        val v = engine.judge(before, m)
        pending = null
        if (v == null) {
            record = record.truncate(beforePly)
            if (isKey) recordKey(m, pendingLatency, engine = false)
            fail(FailReason.ENGINE_UNAVAILABLE, m, step?.move, null, null, beforePly)
            return
        }
        if (DrillTolerance.accepts(v, isKey)) {
            offScript = true
            accept(m, pendingLatency, isKey, engine = true)
        } else {
            record = record.truncate(beforePly)
            if (isKey) recordKey(m, pendingLatency, engine = false)
            fail(FailReason.WRONG_MOVE, m, step?.move ?: v.best, v.reply, v.lossCp, beforePly)
        }
    }

    /** 倒计时结束。 */
    suspend fun onTimeout(engine: DrillEngine) {
        if (phase != DrillPhase.AWAIT_USER) return
        val pos = position
        val correct = currentStep?.move ?: engine.best(pos)
        if (phase != DrillPhase.AWAIT_USER) return
        if (atKey) { keyPlayed = null; keyLatency = timeLimitMs; keyRemaining = 0f }
        fail(FailReason.TIMEOUT, null, correct, null, null, record.size)
    }

    /** 提示：第一次高亮起点格，第二次显示箭头（计入“用过提示”，FSRS 评为“困难”）。 */
    suspend fun hint(engine: DrillEngine) {
        if (phase != DrillPhase.AWAIT_USER) return
        val target = currentStep?.move ?: engine.best(position)
        if (phase != DrillPhase.AWAIT_USER || target == null) return
        usedHint = true
        hintMove = target
        hintLevel = (hintLevel + 1).coerceAtMost(2)
    }

    // ------------------------------------------------------------------ 结果

    fun result(): DrillResult {
        val f = failure
        val success = phase == DrillPhase.SUCCESS
        val reachedKey = success || keyPassed || (f?.atKey == true)
        return DrillResult(
            success = success,
            reachedKey = reachedKey,
            keyPlayed = keyPlayed,
            keyLatencyMs = keyLatency,
            keyEngineAccepted = keyEngine,
            timedOut = f?.reason == FailReason.TIMEOUT && f.atKey,
            usedHint = usedHint,
            continuationFailed = !success && keyPassed && f?.atKey == false,
            cpLoss = f?.lossCp,
            keyRemainingFraction = keyRemaining,
        )
    }

    // ------------------------------------------------------------------ 内部

    private fun recordKey(m: Move?, latency: Long, engine: Boolean) {
        keyPlayed = m
        keyLatency = latency
        keyEngine = engine
        keyRemaining = if (timeLimitMs > 0) (1f - latency.toFloat() / timeLimitMs).coerceIn(0f, 1f) else 0f
    }

    private fun accept(m: Move, latency: Long, isKey: Boolean, engine: Boolean) {
        if (isKey) {
            recordKey(m, latency, engine)
            keyPassed = true
        }
        userMovesDone++
        hintLevel = 0
        hintMove = null
        advance()
    }

    private fun advance() {
        val pos = position
        if (userMovesDone >= script.userMovesRequired && keyPassed) { succeed(); return }
        if (pos.terminalStatus() != null) {
            // 用户一方走成杀棋 / 困毙即通过
            if (keyPassed && pos.sideToMove != userSide) succeed() else fail(FailReason.WRONG_MOVE, null, null, null, null, record.size)
            return
        }
        if (!offScript) {
            val step = script.steps.getOrNull(record.size)
            if (step == null) { if (keyPassed) succeed() else fail(FailReason.WRONG_MOVE, null, null, null, null, record.size); return }
            if (step.actor == Actor.USER) await() else phase = DrillPhase.OPPONENT
        } else {
            if (pos.sideToMove == userSide) await() else phase = DrillPhase.OPPONENT
        }
    }

    private fun await() {
        moveStartedAt = now()
        deadline = moveStartedAt + timeLimitMs
        phase = DrillPhase.AWAIT_USER
    }

    private fun succeed() {
        phase = DrillPhase.SUCCESS
    }

    private fun fail(reason: FailReason, played: Move?, correct: Move?, punish: Move?, loss: Int?, beforePly: Int) {
        val atKeyNow = !offScript && beforePly == script.keyIndex
        failure = DrillFailure(reason, beforePly, played, correct, punish, loss, atKeyNow)
        phase = DrillPhase.FAILED
    }

    companion object {
        const val AUTO_STEP_MS = 520L
        const val OPPONENT_THINK_MS = 700L
    }
}
