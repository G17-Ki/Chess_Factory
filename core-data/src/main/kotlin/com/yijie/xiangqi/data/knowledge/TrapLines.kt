package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position

/**
 * 飞刀的可回放线路（飞刀实验室 / 陪练 / 打谱台共用）。
 *
 * - [startFen] + [setup] 走到 setupFen（setup 能从标准开局合法走到 setupFen 时起点为开局，否则退化为以 setupFen 为起点、无前置着法）；
 * - [main] = setup + 诱着 + 痛击 + 后续；[safe] = setup + 安全着 + 不上当预案。
 * 所有着法逐步经规则内核校验，遇到非法着法即截断（知识库已验证，这里只是防御）。
 */
data class TrapLines(
    val startFen: String,
    val setup: List<Move>,
    val main: List<Move>,
    val safe: List<Move>,
) {
    /** 诱着在 [main] 中的下标（= setup.size）。 */
    val baitIndex: Int get() = setup.size

    /** 起点即开局（可在开局树 / 陪练中自然复现）。 */
    val fromStart: Boolean get() = startFen == Position.START_FEN
}

/** 人工整理的名家陷阱谱（经典），其余为开局库挖掘。 */
val Trap.isClassic: Boolean get() = source.contains("名家")

/** 挖掘来源中的实战局数（“开局库贪吃诱着挖掘（22 局）”→ 22）；经典陷阱为 null。 */
val Trap.minedGames: Int? get() = Regex("（(\\d+) 局）").find(source)?.groupValues?.get(1)?.toIntOrNull()

fun Trap.lines(): TrapLines {
    val target = Fen.boardKey(Fen.parse(setupFen, strict = false))
    val p = Position.startpos()
    var ok = true
    for (m in setup) {
        if (!p.isLegal(m)) { ok = false; break }
        p.makeMove(m)
    }
    val fromStart = ok && Fen.boardKey(p) == target
    val startFen = if (fromStart) Position.START_FEN else setupFen
    val pre = if (fromStart) setup else emptyList()
    val main = legalPrefix(startFen, pre + bait + refutation + followup)
    val safe = safeMove?.let { legalPrefix(startFen, pre + it + safePlan) } ?: pre
    return TrapLines(startFen, pre, main, safe)
}

/** 自 [fen] 起逐步校验，返回最长合法前缀。 */
fun legalPrefix(fen: String, moves: List<Move>): List<Move> {
    val p = Fen.parse(fen, strict = false)
    val out = ArrayList<Move>(moves.size)
    for (m in moves) {
        if (!p.isLegal(m)) break
        p.makeMove(m)
        out += m
    }
    return out
}
