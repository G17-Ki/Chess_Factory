package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.Endgame
import com.yijie.xiangqi.data.knowledge.Puzzle
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.opening.OpeningGraph

internal fun sideValue(s: Side): String = if (s == Side.RED) "red" else "black"
internal fun sideOf(s: String?): Side? = when (s) { "red" -> Side.RED; "black" -> Side.BLACK; else -> null }

/**
 * 从知识库条目构建 FSRS 卡片（纯函数）。每张卡的期望着法都经规则内核校验合法，否则抛出异常。
 *
 * @param graph 若给出，开局卡的遭遇率 = 沿线对手各着在业 r 的人类选择概率之积（到达该局面的概率）
 */
class CardFactory(private val rank: Rank, private val graph: OpeningGraph? = null) {

    /**
     * 开局线 → 用户一方每个着法一张卡。
     * @param mirrored 生成左右镜像版本（所有局面与着法镜像）
     */
    fun fromLine(
        line: BookLine,
        side: Side = line.userSide,
        mirrored: Boolean = false,
        now: Long,
        source: String = CardSources.LINE,
        sourceId: Long = line.id,
    ): List<CardEntity> = fromMoves(line.name, line.startFen, line.moves, side, mirrored, now, source, sourceId, CardKind.OPENING)

    fun fromMoves(
        title: String,
        startFen: String,
        moves: List<Move>,
        side: Side,
        mirrored: Boolean,
        now: Long,
        source: String,
        sourceId: Long,
        kind: CardKind = CardKind.OPENING,
    ): List<CardEntity> {
        val pos = Fen.parse(startFen, strict = false)
        val out = ArrayList<CardEntity>()
        var reach = 1.0
        for ((i, m) in moves.withIndex()) {
            require(pos.isLegal(m)) { "开局线「$title」第 ${i + 1} 手 ${m.uci} 不合法" }
            if (pos.sideToMove == side) {
                val shown = if (mirrored) pos.mirrored() else pos
                val mv = if (mirrored) m.mirror() else m
                out += CardEntity(
                    kind = kind.name,
                    source = source,
                    sourceId = sourceId,
                    step = i,
                    title = title,
                    fen = Fen.format(shown),
                    positionKey = pos.canonicalKey,
                    expectedMove = mv.uci,
                    mirrored = mirrored,
                    userSide = sideValue(side),
                    encounterFreq = reach.coerceIn(MIN_FREQ, 1.0),
                    createdAt = now,
                )
            } else if (graph != null) {
                // 对手着法：乘以其在业 r 的选择概率（不在书中则视为 1，保持不变）
                val look = graph.lookup(pos)
                if (look != null && look.moves.isNotEmpty()) {
                    val f = graph.rankFrequencies(look, rank)[m]
                    if (f != null) reach *= f
                }
            }
            pos.makeMove(m)
        }
        return out
    }

    /**
     * 飞刀 → 两张卡：设陷方在诱着后给出痛击（TRAP），被设陷方在陷阱局面走出安全着（COUNTER_TRAP）。
     */
    fun fromTrap(trap: Trap, mirrored: Boolean = false, now: Long): List<CardEntity> {
        val out = ArrayList<CardEntity>(2)
        val freq = trap.frequency(rank).takeIf { it > 0 } ?: (trap.baitPct / 100.0)
        val setup = Fen.parse(trap.setupFen, strict = false)
        require(setup.isLegal(trap.bait)) { "飞刀「${trap.name}」诱着不合法" }
        val bait = setup.copy().also { it.makeMove(trap.bait) }
        require(bait.isLegal(trap.refutation)) { "飞刀「${trap.name}」痛击着不合法" }
        out += single(
            CardKind.TRAP, CardSources.TRAP, trap.id, 0, trap.name, bait, trap.refutation, trap.trapper, mirrored, now,
            freq, trap.cpDrop, 0,
        )
        trap.safeMove?.let { safe ->
            require(setup.isLegal(safe)) { "飞刀「${trap.name}」安全着不合法" }
            out += single(
                CardKind.COUNTER_TRAP, CardSources.TRAP, trap.id, 1, "反飞刀：${trap.name}", setup, safe, trap.trapper.opponent, mirrored, now,
                freq, trap.cpDrop, 0,
            )
        }
        return out
    }

    fun fromPuzzle(p: Puzzle, mirrored: Boolean = false, now: Long): CardEntity {
        val pos = Fen.parse(p.fen, strict = false)
        val first = p.solution.firstOrNull() ?: throw IllegalArgumentException("题目 ${p.id} 无解答")
        require(pos.isLegal(first)) { "题目 ${p.id} 解答首着不合法" }
        return single(CardKind.TACTIC, CardSources.PUZZLE, p.id, 0, p.title, pos, first, pos.sideToMove, mirrored, now, 0.5, p.gapCp, p.rating)
    }

    fun fromEndgame(e: Endgame, now: Long): CardEntity {
        val pos = Fen.parse(e.fen, strict = false)
        val first = e.pv.firstOrNull() ?: throw IllegalArgumentException("残局 ${e.id} 无主变")
        require(pos.isLegal(first)) { "残局 ${e.id} 首着不合法" }
        return single(CardKind.ENDGAME, CardSources.ENDGAME, e.id, 0, e.title, pos, first, pos.sideToMove, false, now, 0.5, 300, e.difficulty)
    }

    fun fromMistake(m: MistakeEntity, now: Long): CardEntity? {
        val best = m.best?.let(Move::parseOrNull) ?: return null
        val pos = Fen.parse(m.fen, strict = false)
        if (!pos.isLegal(best)) return null
        return single(CardKind.MISTAKE, CardSources.MISTAKE, m.id, 0, "错题", pos, best, pos.sideToMove, false, now, 0.6, m.cpLoss, 0)
            .copy(wdlDrop = m.winDrop)
    }

    private fun single(
        kind: CardKind, source: String, sourceId: Long, step: Int, title: String,
        pos: Position, move: Move, side: Side, mirrored: Boolean, now: Long,
        freq: Double, cpDrop: Int, itemRating: Int,
    ): CardEntity {
        val shown = if (mirrored) pos.mirrored() else pos
        val mv = if (mirrored) move.mirror() else move
        return CardEntity(
            kind = kind.name,
            source = source,
            sourceId = sourceId,
            step = step,
            title = title,
            fen = Fen.format(shown),
            positionKey = pos.canonicalKey,
            expectedMove = mv.uci,
            mirrored = mirrored,
            userSide = sideValue(side),
            encounterFreq = freq.coerceIn(MIN_FREQ, 1.0),
            cpDrop = cpDrop,
            itemRating = itemRating,
            createdAt = now,
        )
    }

    companion object {
        const val MIN_FREQ = 0.02
    }
}
