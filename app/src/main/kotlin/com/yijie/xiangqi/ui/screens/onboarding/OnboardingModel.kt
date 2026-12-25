package com.yijie.xiangqi.ui.screens.onboarding

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.knowledge.lines
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.ui.board.GameRecord

/** 首次 3 秒破冰引导的棋力档位：点击即刻进入对应经典飞刀残阵。 */
enum class OnboardingRankTier(
    val title: String,
    val subtitle: String,
    val rank: Rank,
    val trapId: Long,
    val maxUserMoves: Int,
    val offerProMode: Boolean,
    val hook: String,
    val winLine: String,
) {
    L3_4(
        title = "业3 ~ 业4",
        subtitle = "初涉江湖 · 2 步破贪吃飞刀",
        rank = Rank.L5,
        trapId = 170L,
        maxUserMoves = 2,
        offerProMode = false,
        hook = "对手贪吃七路兵露了底线——两步底炮轰相，顺手抽死大车！",
        winLine = "底炮轰相再平边抽车，对手一上来就白丢大车！",
    ),
    L5_6(
        title = "业5 ~ 业6",
        subtitle = "中坚棋手 · 2 步双车错绝杀",
        rank = Rank.L6,
        trapId = 41L,
        maxUserMoves = 2,
        offerProMode = false,
        hook = "对手贪吃过河兵，中路空虚——请用双车交替叫杀！",
        winLine = "两步双车错直接将死，干净利落！",
    ),
    L7_PLUS(
        title = "业7 及以上",
        subtitle = "高段棋友 · 4 步弃子连环绝杀",
        rank = Rank.L7,
        trapId = 34L,
        maxUserMoves = 4,
        offerProMode = true,
        hook = "对手马八进七送来破绽——四步弃子入局，连环绝杀！",
        winLine = "四步连续弃子攻杀，这手棋力已够高段水准！",
    ),
}

enum class OnboardingStep {
    PICK_RANK,
    DEMO_LURE,
    USER_PLAY,
    COMPLETE,
}

sealed interface OnboardingMoveOutcome {
    data class Correct(val nextPly: Int, val finished: Boolean, val playedCn: String) : OnboardingMoveOutcome
    data class GentleRetry(val expected: Move, val expectedCn: String, val tip: String) : OnboardingMoveOutcome
}

/** 一次破冰飞刀的纯脚本（可直接在纯 JVM 单测）。 */
data class OnboardingPuzzleScript(
    val tier: OnboardingRankTier,
    val trap: Trap,
    val record: GameRecord,
    val demoStartPly: Int,
    val baitEndPly: Int,
    val targetEndPly: Int,
    val userSide: Side,
    val userMovesTotal: Int,
) {
    fun expectedMoveAt(ply: Int): Move? = record.moves.getOrNull(ply)

    fun userMovesDone(currentPly: Int): Int {
        var n = 0
        for (i in baitEndPly until currentPly.coerceAtMost(targetEndPly)) {
            if (record.positionAt(i).sideToMove == userSide) n++
        }
        return n
    }

    /** 校验用户落子：走错绝不判负，直接给出温柔提示与引导箭头让棋友立刻重试。 */
    fun evaluateMove(currentPly: Int, played: Move): OnboardingMoveOutcome {
        val pos = record.positionAt(currentPly)
        val expect = expectedMoveAt(currentPly)
            ?: return OnboardingMoveOutcome.Correct(targetEndPly, finished = true, playedCn = Notation.toChinese(pos, played))
        if (played == expect) {
            val next = currentPly + 1
            val finished = next >= targetEndPly
            return OnboardingMoveOutcome.Correct(
                nextPly = next,
                finished = finished,
                playedCn = Notation.toChinese(pos, played),
            )
        }
        val expectCn = Notation.toChinese(pos, expect)
        return OnboardingMoveOutcome.GentleRetry(
            expected = expect,
            expectedCn = expectCn,
            tip = "差一点！试试看绿金箭头指的「$expectCn」，直接掐住对手要害。",
        )
    }

    companion object {
        fun fromTrap(tier: OnboardingRankTier, trap: Trap): OnboardingPuzzleScript {
            val lines = trap.lines()
            val startPos = Fen.parse(lines.startFen, strict = false)
            val record = GameRecord.of(startPos, lines.main)
            val baitIndex = lines.baitIndex.coerceIn(0, (record.size - 1).coerceAtLeast(0))
            val demoStartPly = (baitIndex - 1).coerceAtLeast(0)
            val baitEndPly = (baitIndex + 1).coerceAtMost(record.size)
            val userSide = trap.trapper

            var userCount = 0
            var endPly = baitEndPly
            var i = baitEndPly
            while (i < record.size && userCount < tier.maxUserMoves) {
                val mover = record.positionAt(i).sideToMove
                i++
                if (mover == userSide) {
                    userCount++
                    endPly = i
                }
            }
            return OnboardingPuzzleScript(
                tier = tier,
                trap = trap,
                record = record,
                demoStartPly = demoStartPly,
                baitEndPly = baitEndPly,
                targetEndPly = endPly,
                userSide = userSide,
                userMovesTotal = userCount.coerceAtLeast(1),
            )
        }
    }
}
