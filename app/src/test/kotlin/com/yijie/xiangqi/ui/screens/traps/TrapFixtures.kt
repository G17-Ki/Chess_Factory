package com.yijie.xiangqi.ui.screens.traps

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.training.Rank

/** 测试用飞刀：自开局的合法着法序列（只用于验证状态机，不代表真实陷阱）。 */
internal object TrapFixtures {
    private fun mv(s: String) = Move.parse(s)

    val SETUP = listOf("h2e2", "h9g7", "h0g2", "i9h9", "i0h0").map(::mv)
    val BAIT = mv("b9c7")
    val REFUTATION = mv("b0c2")
    val FOLLOWUP = listOf("a9b9", "a0b0", "g6g5", "c3c4").map(::mv)
    val SAFE = mv("c6c5")
    val SAFE_PLAN = listOf("b0c2", "b9c7", "a0b0", "a9b9", "c3c4").map(::mv)

    fun trap(safe: Boolean = true): Trap {
        val p = Position.startpos()
        for (m in SETUP) p.makeMove(m)
        return Trap(
            id = 900,
            systemId = "zhongpao",
            name = "测试飞刀",
            setup = SETUP,
            setupFen = p.toFen(),
            bait = BAIT,
            refutation = REFUTATION,
            followup = FOLLOWUP,
            safeMove = if (safe) SAFE else null,
            safePlan = if (safe) SAFE_PLAN else emptyList(),
            trapper = Side.RED,
            cpDrop = 700,
            gapCp = 300,
            baitPct = 0.0,
            evalSetupCp = 30,
            evalAfterCp = 730,
            frequencies = listOf(0.01, 0.01, 0.01, 0.01, 0.01),
            explanation = "测试讲解",
            source = "开局库贪吃诱着挖掘（3 局）",
        )
    }
}

/** 可编程的假引擎。 */
internal class FakeDrillEngine(
    var verdict: (Position, Move) -> EngineVerdict? = { _, _ -> EngineVerdict(0, null, 50) },
) : DrillEngine {
    var replies = 0
    override suspend fun judge(pos: Position, move: Move): EngineVerdict? = verdict(pos, move)
    override suspend fun best(pos: Position): Move? = pos.legalMoves().firstOrNull()
    override suspend fun reply(pos: Position, rank: Rank): Move? { replies++; return pos.legalMoves().firstOrNull() }
}
