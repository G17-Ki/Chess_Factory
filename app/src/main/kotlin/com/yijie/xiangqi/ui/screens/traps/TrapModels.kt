package com.yijie.xiangqi.ui.screens.traps

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.knowledge.TrapLines
import com.yijie.xiangqi.data.knowledge.lines
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.fsrs.CardKind

/**
 * 飞刀实验室的两个维度（用户视角）：
 * - [ACTIVE] 主动飞刀（设伏）：用户执设陷方，布下诱饵，对手贪吃即痛击；对手不上当则走“不上当预案”。
 * - [COUNTER] 排雷反飞刀（精准反杀）：用户执被设陷方，对手摆出诱饵，用户须看破、不吃诱饵并走出正招与后续。
 */
enum class TrapRole(val title: String, val tag: String, val cardKind: CardKind) {
    ACTIVE("主动飞刀", "设伏", CardKind.TRAP),
    COUNTER("排雷反飞刀", "精准反杀", CardKind.COUNTER_TRAP);

    /** 该维度下用户执的一方。 */
    fun userSide(trap: Trap): Side = if (this == ACTIVE) trap.trapper else trap.trapper.opponent

    /** 该维度下，用户执 [side] 时应查询的设陷方。 */
    fun trapperFor(side: Side): Side = if (this == ACTIVE) side else side.opponent

    /** 本维度是否可练这把飞刀（排雷需要知识库给出安全着）。 */
    fun supports(trap: Trap): Boolean = this == ACTIVE || trap.safeMove != null

    companion object {
        fun of(kind: CardKind): TrapRole? = entries.firstOrNull { it.cardKind == kind }
    }
}

/** 主动飞刀实战中对手的选择：上当（吃诱饵）或走安全着。 */
enum class DrillBranch { BAIT, SAFE }

/** 对手是否上当的设定。 */
enum class BaitMode(val label: String) { RANDOM("随机"), ALWAYS("必上当"), NEVER("不上当") }

/** 模拟对手可选段位（PROMPT：业6~业8）。 */
val OPPONENT_RANKS = listOf(Rank.L6, Rank.L7, Rank.L8)

/** 模拟对手吃诱饵的概率：段位越高越不容易上当（知识库挖掘未给出逐局上当率时的先验）。 */
fun baitProbability(rank: Rank): Double = when (rank) {
    Rank.L5 -> 0.8
    Rank.L6 -> 0.7
    Rank.L7 -> 0.55
    Rank.L8 -> 0.4
    Rank.L9 -> 0.3
}

enum class Actor { USER, OPPONENT }

enum class StepKind(val label: String) {
    SETUP("布局"),
    LURE("诱饵"),
    BAIT("贪吃"),
    REFUTATION("痛击"),
    FOLLOWUP("后续"),
    SAFE("正招"),
    SAFE_PLAN("预案"),
}

data class ScriptStep(val move: Move, val actor: Actor, val kind: StepKind)

/**
 * 一次高压训练的剧本：自 [startFen] 起 [steps] 全部为知识库着法。
 * - [0, animateFrom)：瞬间摆到位；[animateFrom, firstInteractive)：双方自动演示（带动画与音效）；
 * - 自 [firstInteractive] 起，USER 着法由用户走，OPPONENT 着法由模拟对手走；
 * - [keyIndex] 为计入 FSRS 的关键着（痛击 / 正招 / 预案首着）；用户须走满 [userMovesRequired] 步方算通过。
 */
data class DrillScript(
    val role: TrapRole,
    val branch: DrillBranch,
    val userSide: Side,
    val startFen: String,
    val steps: List<ScriptStep>,
    val animateFrom: Int,
    val firstInteractive: Int,
    val keyIndex: Int,
    val userMovesRequired: Int,
) {
    val keyStep: ScriptStep get() = steps[keyIndex]

    /** 本剧本的关键着是否对应一张 FSRS 卡（主动飞刀“对手不上当”分支没有对应卡片）。 */
    val recordsCard: Boolean get() = role == TrapRole.COUNTER || branch == DrillBranch.BAIT

    fun positionBefore(index: Int): Position {
        val p = Fen.parse(startFen, strict = false)
        for (i in 0 until index.coerceAtMost(steps.size)) p.makeMove(steps[i].move)
        return p
    }

    companion object {
        /** 关键着之后（含关键着）用户需连贯走对的步数。 */
        const val USER_MOVES_FROM_KEY = 3
        /** 主动飞刀中用户亲手布下的最后几步设伏着法。 */
        const val USER_SETUP_MOVES = 2
        /** 自动演示的最大半回合数（其余瞬间摆好）。 */
        const val ANIMATED_PLIES = 6

        fun build(trap: Trap, role: TrapRole, branch: DrillBranch, lines: TrapLines = trap.lines()): DrillScript {
            val userSide = role.userSide(trap)
            val start = Fen.parse(lines.startFen, strict = false)
            val setup = lines.setup
            fun sideAt(i: Int): Side = if (i % 2 == 0) start.sideToMove else start.sideToMove.opponent
            val effBranch = if (role == TrapRole.COUNTER || lines.safe.size <= setup.size) DrillBranch.BAIT else branch
            val tail: List<Move> = when {
                role == TrapRole.COUNTER -> lines.safe.drop(setup.size)
                effBranch == DrillBranch.BAIT -> lines.main.drop(setup.size)
                else -> lines.safe.drop(setup.size)
            }
            val steps = ArrayList<ScriptStep>(setup.size + tail.size)
            // 主动飞刀：用户亲手走最后 USER_SETUP_MOVES 步设伏着法
            val userSetupIdx = if (role == TrapRole.ACTIVE) {
                setup.indices.filter { sideAt(it) == userSide }.takeLast(USER_SETUP_MOVES)
            } else emptyList()
            val firstInteractive = when {
                role == TrapRole.COUNTER -> (setup.size - 1).coerceAtLeast(0) // 对手摆出诱饵的那一步起
                userSetupIdx.isNotEmpty() -> userSetupIdx.first()
                else -> setup.size
            }
            for ((i, m) in setup.withIndex()) {
                val actor = if (sideAt(i) == userSide) Actor.USER else Actor.OPPONENT
                val kind = if (i == setup.size - 1 && actor == Actor.OPPONENT) StepKind.LURE else StepKind.SETUP
                steps += ScriptStep(m, actor, kind)
            }
            var userMoves = steps.subList(firstInteractive.coerceAtMost(steps.size), steps.size).count { it.actor == Actor.USER }
            var keyIndex = -1
            var afterKey = 0
            for ((j, m) in tail.withIndex()) {
                val i = setup.size + j
                val actor = if (sideAt(i) == userSide) Actor.USER else Actor.OPPONENT
                val kind = when {
                    role == TrapRole.COUNTER -> if (j == 0) StepKind.SAFE else StepKind.SAFE_PLAN
                    effBranch == DrillBranch.BAIT -> when (j) { 0 -> StepKind.BAIT; 1 -> StepKind.REFUTATION; else -> StepKind.FOLLOWUP }
                    else -> if (j == 0) StepKind.SAFE else StepKind.SAFE_PLAN
                }
                if (actor == Actor.USER && keyIndex < 0) keyIndex = i
                steps += ScriptStep(m, actor, kind)
                if (actor == Actor.USER) {
                    userMoves++
                    afterKey++
                    if (afterKey >= USER_MOVES_FROM_KEY) break
                }
            }
            // 结尾停在用户着法上（不需要演示对手的下一手）
            while (steps.isNotEmpty() && steps.last().actor == Actor.OPPONENT && steps.size > firstInteractive + 1) steps.removeAt(steps.size - 1)
            if (keyIndex < 0) keyIndex = steps.indexOfLast { it.actor == Actor.USER }.coerceAtLeast(0)
            val animateFrom = (firstInteractive - ANIMATED_PLIES).coerceAtLeast(0)
            return DrillScript(role, effBranch, userSide, lines.startFen, steps, animateFrom, firstInteractive, keyIndex, userMoves)
        }
    }
}

/** 引擎对一着的判定：走子方视角的分差、最佳着、走后评分，以及对手的最佳应着（若已知）。 */
data class EngineVerdict(val lossCp: Int, val best: Move?, val moverCp: Int, val reply: Move? = null)

/** 判定容差（cp）。 */
object DrillTolerance {
    const val KEY_CP = 80
    const val CONTINUATION_CP = 60
    /** 已是压倒性优势（如另一条杀棋）时同样接受。 */
    const val OVERWHELMING_CP = 1500

    fun accepts(v: EngineVerdict, isKey: Boolean): Boolean =
        v.lossCp <= (if (isKey) KEY_CP else CONTINUATION_CP) || v.moverCp >= OVERWHELMING_CP
}

/** 训练失败原因。 */
enum class FailReason(val title: String) {
    TOOK_BAIT("中了圈套"),
    WRONG_SETUP("设伏次序有误"),
    WRONG_MOVE("未能看破"),
    TIMEOUT("超时"),
    ENGINE_UNAVAILABLE("无法判定"),
}

/** 一次训练的计分：每把飞刀按杀伤星级与剩余时间计分。 */
object DrillScoring {
    fun points(stars: Int, remainingFraction: Float, usedHint: Boolean, streak: Int): Int {
        if (usedHint) return 10 * stars
        val base = 60 + 20 * stars
        val speed = (40 * remainingFraction.coerceIn(0f, 1f)).toInt()
        val combo = 1.0 + 0.1 * (streak - 1).coerceIn(0, 10)
        return ((base + speed) * combo).toInt()
    }
}

/** 星级文本。 */
fun starsText(stars: Int): String = "★".repeat(stars.coerceIn(0, 5)) + "☆".repeat((5 - stars).coerceIn(0, 5))

/** 遭遇率百分比文本。 */
fun freqText(f: Double): String = when {
    f <= 0.0 -> "—"
    f < 0.001 -> "<0.1%"
    else -> String.format("%.1f%%", f * 100)
}

fun sideName(side: Side): String = if (side == Side.RED) "红方" else "黑方"
