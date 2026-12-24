package com.yijie.xiangqi.ui.screens.spar

import com.yijie.xiangqi.core.GameResult
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Endgame

/** 残局家族：库内 category 是数百种细分子力组合，界面按来源大类归并。 */
enum class EndgameFamily(val label: String, val prefixes: List<String>) {
    PAWN("兵类巧胜", listOf("兵类")),
    HORSE_PAWN("马兵", listOf("马兵类")),
    CANNON_PAWN("炮兵", listOf("炮兵类")),
    ROOK_PAWN_CANNON("车兵·车炮", listOf("车兵类", "车炮类", "车炮兵类")),
    HORSE_CANNON("马炮", listOf("马炮类", "马炮兵类")),
    DOUBLE_ROOK("双车", listOf("双车类")),
    ROOK("单车·车马", listOf("车类", "车马类", "车马兵类")),
    OTHER("其他", emptyList());

    companion object {
        fun of(e: Endgame): EndgameFamily {
            val src = e.source.substringBefore('（').trim()
            return entries.firstOrNull { f -> f.prefixes.any { it == src } } ?: OTHER
        }
    }
}

enum class EndgameStatus { ONGOING, PASSED, FAILED }

data class EndgameVerdict(val status: EndgameStatus, val message: String)

/** 引擎实战防守通关制的规则（JVM 可测）。 */
object EndgameRules {
    /** 守和局默认需坚持的回合数（库中无此字段时）。 */
    const val DEFAULT_HOLD_MOVES = 40

    /**
     * 用户执哪一方：例胜局执先行方（进攻方）；例和局中“X难胜Y / X…胜…”表示先行方难以取胜，
     * 用户应执防守方（后手）守和，其余“巧和 / 和”由先行方守和。
     */
    fun userSide(e: Endgame): Side {
        val mover = e.side
        if (e.isWinGoal) return mover
        val title = e.title
        val attackerCannotWin = "难胜" in title || ("胜" in title && "和" !in title)
        return if (attackerCannotWin) mover.opponent else mover
    }

    /** 例胜局的步数限制（用户着法数）：有杀步数时 = 杀步 + 余量，否则按难度 30~45 步。 */
    fun moveBudget(e: Endgame): Int = e.mate?.let { it + maxOf(6, it / 2) } ?: (30 + 5 * (e.difficulty - 2).coerceIn(0, 3))

    /** 例和局需坚持的回合数。 */
    fun holdMoves(e: Endgame): Int = DEFAULT_HOLD_MOVES

    /**
     * 判定：在“轮到用户走”或对局结束时调用。[userMoves] = 用户已走步数。
     */
    fun judge(goalWin: Boolean, user: Side, result: GameResult, userMoves: Int, limit: Int): EndgameVerdict = when (result) {
        is GameResult.Win ->
            if (result.winner == user) EndgameVerdict(EndgameStatus.PASSED, "${result.reason.label}，通关！")
            else EndgameVerdict(EndgameStatus.FAILED, "被${result.reason.label}，闯关失败")
        is GameResult.Draw ->
            if (goalWin) EndgameVerdict(EndgameStatus.FAILED, "${result.reason.label}，未能取胜")
            else EndgameVerdict(EndgameStatus.PASSED, "${result.reason.label}，守和成功！")
        GameResult.Ongoing -> when {
            goalWin && userMoves >= limit -> EndgameVerdict(EndgameStatus.FAILED, "已用满 $limit 步仍未取胜")
            !goalWin && userMoves >= limit -> EndgameVerdict(EndgameStatus.PASSED, "坚守 $limit 回合不败，守和成功！")
            goalWin -> EndgameVerdict(EndgameStatus.ONGOING, "剩余 ${limit - userMoves} 步内将死或困毙对方")
            else -> EndgameVerdict(EndgameStatus.ONGOING, "再坚持 ${limit - userMoves} 回合不败")
        }
    }

    /** 星级：满分 3 星，每次提示或悔棋扣 1 星，通关最少 1 星。 */
    fun stars(hints: Int, undos: Int): Int = (3 - hints - undos).coerceIn(1, 3)
}
