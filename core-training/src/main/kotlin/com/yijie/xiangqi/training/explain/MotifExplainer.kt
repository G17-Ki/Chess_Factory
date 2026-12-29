package com.yijie.xiangqi.training.explain

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import kotlin.math.abs
import kotlin.math.roundToInt

/** 棋理母题。priority 越大越优先作为标题。 */
enum class Motif(val label: String, val priority: Int) {
    CHECKMATE("绝杀", 100),
    MATE_IRON_BOLT("铁门栓", 98),
    MATE_SMOTHERED("闷宫", 98),
    MATE_DOUBLE_ROOK("双车错", 98),
    MATE_DOUBLE_CANNON("重炮", 98),
    MATE_HORSE_CANNON("马后炮", 98),
    HEAVEN_EARTH_CANNON("天地炮", 80),
    DISCOVERED_CHECK("抽将", 90),
    SACRIFICE("弃子抢攻", 88),
    FORK("一子双捉", 84),
    PIN("牵制", 78),
    EMPTY_CANNON("空头炮", 82),
    WOCAO_HORSE("卧槽马", 76),
    GUAJIAO_HORSE("挂角马", 76),
    DISCOVERED_LINE_ATTACK("平炮亮车", 74),
    CENTRAL_CANNON("中炮", 72),
    CROSS_RIVER_ROOK("过河车", 69),
    INITIATIVE("先手夺势", 68),
    DEFEND_THREAT("护子解围", 67),
    FOLLOWUP_TRAP_SETUP("设伏反击", 66),
    BREAK_ADVISOR("破士", 66),
    CAPTURE("吃子", 65),
    BREAK_ELEPHANT("破象", 64),
    FOLLOWUP_SAME_PIECE("蓄势进击", 63),
    FOLLOWUP_UNBLOCK("腾位出子", 62),
    FOLLOWUP_HORSE_LANE("开路活马", 61),
    CHECK("将军", 60),
    BOTTOM_CANNON("沉底炮", 58),
    FOLLOWUP_COORDINATE("协同铺垫", 58),
    BLOCK_HORSE_LEG("蹩马腿", 55),
    BLOCK_ELEPHANT_EYE("塞象眼", 55),
    IMPLICIT_THREAT("暗伏攻势", 54),
    OPENING_FORMATION("经典布阵", 51),
    PANHE_HORSE("盘河马", 50),
    WEAK_DEFENSE("士象残缺", 50),
    TYRANT_ROOK("霸王车", 48),
    RIB_ROOK("肋道车", 46),
    PATROL_ROOK("巡河车", 46),
    OPENING_DEVELOPMENT("开局出子", 42),
    ESCAPE("避捉", 35),
    MOBILITY("子力活动性", 5),
}

data class MotifHit(val motif: Motif, val detail: String)

data class Explanation(
    val move: Move,
    val chinese: String,
    val motifs: List<MotifHit>,
    val headline: String,
    val text: String,
    val intents: List<OpeningIntent> = emptyList(),
)

/** 引擎上下文（可选）：评估均为走子方（着法执行方）视角 cp。 */
data class EngineContext(
    val evalBeforeCp: Int? = null,
    val evalAfterCp: Int? = null,
    val winBefore: Double? = null,
    val winAfter: Double? = null,
    val pvAfter: List<Move> = emptyList(),
    val bestMove: Move? = null,
    /** 已知的后续着法序列（不含本步，如谱线/课程/棋局的后续步），供离线意图前瞻使用。 */
    val plannedMoves: List<Move> = emptyList(),
    /** 当前步序（1-based，可选；用于区分开局步 ply <= 20 的解说策略与 MOBILITY 抑制）。 */
    val ply: Int? = null,
    /** 可选：该步锚定到的课程讲义原文（仅当 CourseNotesAnchor 高置信度命中时透传）。 */
    val anchoredNote: String? = null,
)

/**
 * 模型四：确定性中文棋理解说器。只依赖规则内核与（可选）引擎 PV，结果可复现。
 */
object MotifExplainer {

    fun explain(before: Position, move: Move, ctx: EngineContext = EngineContext()): Explanation {
        require(before.isLegal(move)) { "非法着法 ${move.uci}" }
        val mover = before.sideToMove
        val opp = mover.opponent
        val chinese = Notation.toChinese(before, move)
        val piece = before[move.from]
        val type = Piece.type(piece)
        val captured = before[move.to]
        val after = before.copy().also { it.makeMove(move) }
        val hits = ArrayList<MotifHit>()

        // ---- 将杀与杀法
        val inCheck = after.isInCheck(opp)
        val oppHasMove = after.hasLegalMove()
        if (!oppHasMove) {
            if (inCheck) {
                hits += MotifHit(Motif.CHECKMATE, "${chinese}将死对方")
                mateMotifs(after, move, mover)?.let { hits += it }
            } else {
                hits += MotifHit(Motif.CHECKMATE, "${chinese}后对方无子可动，困毙")
            }
        } else if (inCheck) {
            hits += MotifHit(Motif.CHECK, "${chinese}将军")
            val hanging = attackedTargets(after, mover).filter { it.second && Piece.type(after[it.first]) != PieceType.KING }
            if (hanging.isNotEmpty()) {
                val t = hanging.maxBy { Piece.type(after[it.first]).value }.first
                hits += MotifHit(Motif.DISCOVERED_CHECK, "将军的同时威胁对方${pieceName(after[t])}，形成抽将")
            }
        }

        // ---- 吃子 / 破士象
        if (captured != 0) {
            val ct = Piece.type(captured)
            hits += MotifHit(Motif.CAPTURE, "吃掉对方${pieceName(captured)}")
            if (ct == PieceType.ADVISOR) hits += MotifHit(Motif.BREAK_ADVISOR, "破去对方一士，九宫防守削弱")
            if (ct == PieceType.ELEPHANT) hits += MotifHit(Motif.BREAK_ELEPHANT, "破去对方一象，底线与河口出现空当")
        }
        val oppAdv = after.count(opp, PieceType.ADVISOR)
        val oppEle = after.count(opp, PieceType.ELEPHANT)
        if ((captured != 0 && (Piece.type(captured) == PieceType.ADVISOR || Piece.type(captured) == PieceType.ELEPHANT)) &&
            (oppAdv < 2 || oppEle < 2) && (after.count(mover, PieceType.ROOK) + after.count(mover, PieceType.HORSE)) > 0
        ) {
            val desc = buildString {
                if (oppAdv < 2) append(if (oppAdv == 0) "双士尽失" else "单缺士")
                if (oppAdv < 2 && oppEle < 2) append("、")
                if (oppEle < 2) append(if (oppEle == 0) "双象尽失" else "单缺象")
            }
            hits += MotifHit(Motif.WEAK_DEFENSE, "对方$desc，${if (oppAdv < 2) "缺士怕车马" else "缺象怕炮"}")
        }

        val isOpening = OpeningIntentExplainer.isOpeningPhase(before, ctx.ply)

        // ---- 一子双捉 / 先手
        val newTargets = attackedTargets(after, mover).filter { (sq, weak) ->
            val p = after[sq]
            Piece.type(p) != PieceType.KING && weak && !wasTargetBefore(before, mover, sq, move)
        }
        val byMoved = newTargets.filter { attacksFrom(after, move.to, it.first) }
        val majorNewTargets = newTargets.filter { Piece.type(after[it.first]).value >= PieceType.HORSE.value }
        if (byMoved.size >= 2) {
            hits += MotifHit(Motif.FORK, "此子同时捉${byMoved.joinToString("、") { pieceName(after[it.first]) }}")
        } else if (!inCheck && newTargets.isNotEmpty()) {
            // 开局阶段若只是顺手瞄一眼边兵/中卒（非大子），不让“先手夺势”劫持中炮、卒底炮或避捉让车
            val effectiveTargets = if (isOpening) majorNewTargets else newTargets
            if (effectiveTargets.isNotEmpty()) {
                val t = effectiveTargets.maxBy { Piece.type(after[it.first]).value }.first
                hits += MotifHit(Motif.INITIATIVE, "捉对方${pieceName(after[t])}，抢得先手")
            }
        }

        // ---- 牵制
        val pinsBefore = pinnedPieces(before.copy().also { it.makeNull() }, mover)
        val pinsAfter = pinnedPieces(after, mover)
        val newPins = pinsAfter - pinsBefore
        if (newPins.isNotEmpty()) {
            hits += MotifHit(Motif.PIN, "牵制住对方${newPins.joinToString("、") { pieceName(after[it]) }}，其不能轻易离线")
        }

        // ---- 避捉（即使逃跑后顺手瞄到对方边卒，依然是避捉为主）
        if (captured == 0 && type != PieceType.KING) {
            val wasHanging = isWeak(before, move.from, mover)
            val nowHanging = isWeak(after, move.to, mover)
            if (wasHanging && !nowHanging && !inCheck && majorNewTargets.isEmpty()) {
                hits += MotifHit(Motif.ESCAPE, "${pieceName(piece)}脱离对方攻击")
            }
        }

        // ---- 子力位置母题
        positional(before, after, move, mover, hits)

        // ---- 开局前瞻与意图解说器（5 层确定性推演，零引擎、< 1 ms）
        val intents = OpeningIntentExplainer.analyze(before, move, after, ctx)
        for (intent in intents) {
            if (intent.motif == Motif.CENTRAL_CANNON) {
                hits.removeAll { it.motif == Motif.CENTRAL_CANNON }
            }
            if (hits.none { it.motif == intent.motif }) {
                hits += MotifHit(intent.motif, intent.directDetail)
            }
        }

        // ---- 弃子抢攻（需 PV）
        if (ctx.pvAfter.isNotEmpty()) {
            val matBefore = before.material(mover) - before.material(opp)
            val p = after.copy()
            var minDiff = p.material(mover) - p.material(opp)
            for ((i, m) in ctx.pvAfter.take(4).withIndex()) {
                if (!p.isLegal(m)) break
                p.makeMove(m)
                if (i % 2 == 0) minDiff = minOf(minDiff, p.material(mover) - p.material(opp))
            }
            val drop = matBefore - minDiff
            val evalOk = ctx.evalAfterCp != null && ctx.evalBeforeCp != null && ctx.evalAfterCp >= ctx.evalBeforeCp - 30 && ctx.evalAfterCp > -50
            if (drop >= 200 && evalOk) hits += MotifHit(Motif.SACRIFICE, "主动弃${if (drop >= 400) "大子" else "子"}换取攻势，引擎认为补偿充分")
        }

        // ---- 机动性（仅非开局阶段且显著变化时作为最低优先级补充，严禁开局越权）
        if (!isOpening) {
            val mobBefore = mobility(before, mover)
            val mobAfter = mobility(after, mover)
            if (mobAfter - mobBefore >= 8) hits += MotifHit(Motif.MOBILITY, "己方出子空间明显打开（活动格 +${mobAfter - mobBefore}）")
            val oppMobBefore = mobility(before, opp)
            val oppMobAfter = mobility(after, opp)
            if (oppMobBefore - oppMobAfter >= 8 && hits.none { it.motif == Motif.CHECK }) {
                hits += MotifHit(Motif.MOBILITY, "有效压缩对方行棋空间（−${oppMobBefore - oppMobAfter}）")
            }
        }

        val sorted = hits.distinctBy { it.motif }.sortedByDescending { it.motif.priority }
        val topMotif = sorted.firstOrNull()
        val topIntent = intents.firstOrNull()
        val headline = when {
            topIntent != null && (topMotif == null || topIntent.motif == topMotif.motif || topIntent.priority >= topMotif.motif.priority) -> "${topIntent.directTag}：$chinese"
            topMotif != null -> "${topMotif.motif.label}：$chinese"
            else -> chinese
        }
        val text = synthesize(before, move, chinese, sorted, ctx, mover)
        return Explanation(move, chinese, sorted, headline, text, intents)
    }

    // ------------------------------------------------------------ 杀法分类

    private fun mateMotifs(after: Position, move: Move, mover: Side): MotifHit? {
        val opp = mover.opponent
        val k = after.kingSquare(opp)
        val checkers = checkersOf(after, k, mover)
        val checker = checkers.firstOrNull() ?: return null
        val ct = Piece.type(after[checker])
        if (ct == PieceType.CANNON) {
            val screen = screenBetween(after, checker, k)
            if (screen != null) {
                val sp = after[screen]
                if (Piece.belongsTo(sp, mover) && Piece.type(sp) == PieceType.CANNON) return MotifHit(Motif.MATE_DOUBLE_CANNON, "双炮同线，重炮成杀")
                if (Piece.belongsTo(sp, mover) && Piece.type(sp) == PieceType.HORSE) return MotifHit(Motif.MATE_HORSE_CANNON, "以马作炮架，马后炮成杀")
            }
            // 闷宫：将的九宫邻格全被己方子力堵塞
            val around = palaceNeighbors(k, opp)
            if (around.isNotEmpty() && around.all { after[it] != 0 && Piece.belongsTo(after[it], opp) }) {
                return MotifHit(Motif.MATE_SMOTHERED, "将被自家士象堵住去路，闷宫成杀")
            }
            // 马控出路 + 炮将
            if (after.squaresOf(mover, PieceType.HORSE).any { h -> around.any { attacksFrom(after, h, it) } }) {
                return MotifHit(Motif.MATE_HORSE_CANNON, "马封将门、炮来将军，马后炮成杀")
            }
        }
        if (ct == PieceType.ROOK) {
            val rooks = after.squaresOf(mover, PieceType.ROOK)
            val other = rooks.firstOrNull { it != checker }
            if (other != null) {
                val adj = abs(Square.file(other) - Square.file(checker)) == 1 || abs(Square.rank(other) - Square.rank(checker)) == 1
                if (adj) return MotifHit(Motif.MATE_DOUBLE_ROOK, "双车交替控线，双车错成杀")
            }
            // 铁门栓：中炮镇中封住中路，车在肋道/底线将军
            val centerCannon = after.squaresOf(mover, PieceType.CANNON).any { Square.file(it) == 4 }
            if (centerCannon && Square.file(k) != 4) {
                val toward = Square.of(4, Square.rank(k))
                if (after.isAttacked(toward, mover)) return MotifHit(Motif.MATE_IRON_BOLT, "中炮镇住中路，车占肋道叫杀，铁门栓")
            }
        }
        if (ct == PieceType.HORSE) {
            return when (horseSpot(checker, opp)) {
                1 -> MotifHit(Motif.WOCAO_HORSE, "卧槽马将军成杀")
                2 -> MotifHit(Motif.GUAJIAO_HORSE, "挂角马将军成杀")
                else -> null
            }
        }
        return null
    }

    // ------------------------------------------------------------ 子力位置

    private fun positional(before: Position, after: Position, move: Move, mover: Side, hits: MutableList<MotifHit>) {
        val opp = mover.opponent
        val piece = before[move.from]
        val to = move.to
        val f = Square.file(to)
        val r = Square.rank(to)
        val rel = if (mover == Side.RED) r else 9 - r // 己方视角的行
        when (Piece.type(piece)) {
            PieceType.HORSE -> {
                when (horseSpot(to, opp)) {
                    1 -> hits += MotifHit(Motif.WOCAO_HORSE, "马踏卧槽，直接威胁对方老将")
                    2 -> hits += MotifHit(Motif.GUAJIAO_HORSE, "马到九宫角，挂角叫将")
                }
                if (rel == 4 && (f == 2 || f == 3 || f == 5 || f == 6)) hits += MotifHit(Motif.PANHE_HORSE, "马盘河口，控制要道并伺机过河")
            }
            PieceType.ROOK -> {
                val fromRel = if (mover == Side.RED) Square.rank(move.from) else 9 - Square.rank(move.from)
                if ((f == 3 || f == 5) && Square.file(move.from) != f) hits += MotifHit(Motif.RIB_ROOK, "车占肋道，威胁对方九宫侧翼")
                if (rel == 4) hits += MotifHit(Motif.PATROL_ROOK, "车巡河口，攻守兼备、可左右策应")
                if (rel >= 5 && fromRel < 5) hits += MotifHit(Motif.CROSS_RIVER_ROOK, "车过河压境，压制对方子力")
                // 霸王车：车与己方中炮同处中路，车在炮前
                if (f == 4) {
                    val cannonBehind = after.squaresOf(mover, PieceType.CANNON).any { Square.file(it) == 4 && (if (mover == Side.RED) Square.rank(it) < r else Square.rank(it) > r) }
                    if (cannonBehind) hits += MotifHit(Motif.TYRANT_ROOK, "车炮同占中路，霸王车之势")
                }
            }
            PieceType.CANNON -> {
                val k = after.kingSquare(opp)
                if (f == 4 && Square.file(move.from) != 4) hits += MotifHit(Motif.CENTRAL_CANNON, "架起中炮，瞄准对方中路")
                if (Square.file(k) == f && between(after, to, k).isEmpty()) {
                    hits += MotifHit(Motif.EMPTY_CANNON, "炮与对方老将之间无子，空头炮威胁极大")
                }
                val oppBase = if (mover == Side.RED) 9 else 0
                if (r == oppBase) {
                    hits += MotifHit(Motif.BOTTOM_CANNON, "炮沉底线，牵制对方底线子力")
                    if (after.squaresOf(mover, PieceType.CANNON).any { it != to && Square.file(it) == 4 }) {
                        hits += MotifHit(Motif.HEAVEN_EARTH_CANNON, "一炮镇中、一炮沉底，天地炮控制中路与底线")
                    }
                } else if (f == 4 && after.squaresOf(mover, PieceType.CANNON).any { it != to && Square.rank(it) == oppBase }) {
                    hits += MotifHit(Motif.HEAVEN_EARTH_CANNON, "中炮与沉底炮配合，形成天地炮")
                }
            }
            else -> {}
        }
        // 蹩马腿 / 塞象眼
        val blockedHorses = before.squaresOf(opp, PieceType.HORSE).filter { h -> horseLegs(h).any { (leg, target) -> leg == to && before[leg] == 0 && isOnBoard(target) } }
        if (blockedHorses.isNotEmpty() && before[to] == 0) hits += MotifHit(Motif.BLOCK_HORSE_LEG, "占住对方马腿，蹩住其马")
        val blockedEle = before.squaresOf(opp, PieceType.ELEPHANT).filter { e -> elephantEyes(e).contains(to) }
        if (blockedEle.isNotEmpty() && before[to] == 0) hits += MotifHit(Motif.BLOCK_ELEPHANT_EYE, "塞住象眼，使对方象不能飞")
    }

    // ------------------------------------------------------------ 文本合成

    private fun synthesize(before: Position, move: Move, cn: String, motifs: List<MotifHit>, ctx: EngineContext, mover: Side): String {
        val sb = StringBuilder()
        if (motifs.isEmpty()) sb.append("${mover.short}方$cn，稳健过渡，保持阵型弹性，等待对手先表态。")
        else {
            val main = motifs.first()
            sb.append("${mover.short}方$cn，${main.detail}。")
            val extra = motifs.drop(1).take(2)
            if (extra.isNotEmpty()) sb.append("同时").append(extra.joinToString("；") { it.detail }).append("。")
        }
        if (ctx.winBefore != null && ctx.winAfter != null) {
            val b = (ctx.winBefore * 100).roundToInt()
            val a = (ctx.winAfter * 100).roundToInt()
            val verdict = when {
                a - b >= 8 -> "局势明显好转"
                a - b <= -20 -> "这是一步严重失误"
                a - b <= -8 -> "此着欠佳"
                else -> "局势基本平稳"
            }
            sb.append("引擎评估：${mover.short}方胜率 $b% → $a%，$verdict。")
        } else if (ctx.evalAfterCp != null) {
            sb.append("引擎评估 ${formatCp(ctx.evalAfterCp)}（${mover.short}方视角）。")
        }
        if (ctx.bestMove != null && ctx.bestMove != move && before.isLegal(ctx.bestMove)) {
            sb.append("引擎首选 ${Notation.toChinese(before, ctx.bestMove)}。")
        }
        if (ctx.pvAfter.isNotEmpty()) {
            val after = before.copy().also { it.makeMove(move) }
            val pv = runCatching { Notation.lineToChinese(after, ctx.pvAfter.take(4)) }.getOrNull()
            if (!pv.isNullOrEmpty()) sb.append("后续参考：").append(pv.joinToString(" ")).append("。")
        }
        return sb.toString()
    }

    fun formatCp(cp: Int): String = (if (cp >= 0) "+" else "") + String.format("%.2f", cp / 100.0)

    // ------------------------------------------------------------ 几何与攻击工具

    private fun isOnBoard(sq: Int) = sq in 0..89

    fun pieceName(p: Int): String = Piece.chineseName(p).toString()

    /** 返回 (目标格, 是否“弱”)：弱 = 无根或价值高于攻击者。 */
    fun attackedTargets(pos: Position, attacker: Side): List<Pair<Int, Boolean>> {
        val out = HashMap<Int, Boolean>()
        for (m in pos.pseudoLegalMoves(attacker, capturesOnly = true)) {
            val target = pos[m.to]
            if (target == 0) continue
            val weak = isWeakAgainst(pos, m.to, Piece.side(target), Piece.type(pos[m.from]))
            out[m.to] = (out[m.to] ?: false) || weak
        }
        return out.entries.map { it.key to it.value }
    }

    private fun isWeakAgainst(pos: Position, sq: Int, owner: Side, attackerType: PieceType): Boolean {
        val t = Piece.type(pos[sq])
        if (t == PieceType.KING) return true
        if (t.value > attackerType.value + 50) return true
        return !pos.isAttacked(sq, owner)
    }

    private fun isWeak(pos: Position, sq: Int, owner: Side): Boolean {
        if (pos[sq] == 0) return false
        val opp = owner.opponent
        for (m in pos.pseudoLegalMoves(opp, capturesOnly = true)) {
            if (m.to != sq) continue
            if (isWeakAgainst(pos, sq, owner, Piece.type(pos[m.from]))) return true
        }
        return false
    }

    private fun wasTargetBefore(before: Position, mover: Side, sq: Int, move: Move): Boolean {
        // 着法前该子（若未移动）是否已被同样威胁
        if (before[sq] == 0) return false
        return before.pseudoLegalMoves(mover, capturesOnly = true).any { it.to == sq && it.from != move.from }
    }

    private fun attacksFrom(pos: Position, from: Int, target: Int): Boolean =
        pos.pseudoLegalMovesFrom(from).any { it.to == target }

    private fun checkersOf(pos: Position, king: Int, by: Side): List<Int> =
        pos.pseudoLegalMoves(by, capturesOnly = true).filter { it.to == king }.map { it.from }

    /** 被 attacker 牵制的对方子：移开后其老将被将军。 */
    private fun pinnedPieces(pos: Position, attacker: Side): Set<Int> {
        val owner = attacker.opponent
        val k = pos.kingSquare(owner)
        if (k < 0) return emptySet()
        val out = HashSet<Int>()
        for (sq in 0 until 90) {
            val p = pos[sq]
            if (p == 0 || !Piece.belongsTo(p, owner) || Piece.type(p) == PieceType.KING) continue
            val sameFile = Square.file(sq) == Square.file(k)
            val sameRank = Square.rank(sq) == Square.rank(k)
            if (!sameFile && !sameRank) continue
            // 规则修正：未过河兵/卒在规则上本就不能横移离开所在纵线，与己方老将同列时绝不构成“牵制离线”
            if (Piece.type(p) == PieceType.PAWN && sameFile && Square.onOwnSide(sq, owner)) continue
            val saved = pos.board[sq]
            pos.board[sq] = 0
            val exposed = pos.isAttacked(k, attacker)
            pos.board[sq] = saved
            if (exposed && !pos.isAttacked(k, attacker)) out += sq
        }
        return out
    }

    private fun mobility(pos: Position, side: Side): Int {
        val p = if (pos.sideToMove == side) pos else pos.copy().also { it.makeNull() }
        return p.legalMoves().size
    }

    private fun between(pos: Position, a: Int, b: Int): List<Int> {
        val out = ArrayList<Int>()
        if (Square.file(a) == Square.file(b)) {
            val f = Square.file(a)
            val lo = minOf(Square.rank(a), Square.rank(b))
            val hi = maxOf(Square.rank(a), Square.rank(b))
            for (r in lo + 1 until hi) if (pos[Square.of(f, r)] != 0) out += Square.of(f, r)
        } else if (Square.rank(a) == Square.rank(b)) {
            val r = Square.rank(a)
            val lo = minOf(Square.file(a), Square.file(b))
            val hi = maxOf(Square.file(a), Square.file(b))
            for (f in lo + 1 until hi) if (pos[Square.of(f, r)] != 0) out += Square.of(f, r)
        }
        return out
    }

    private fun screenBetween(pos: Position, a: Int, b: Int): Int? = between(pos, a, b).singleOrNull()

    private fun palaceNeighbors(k: Int, side: Side): List<Int> {
        val f = Square.file(k)
        val r = Square.rank(k)
        return listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)
            .filter { (df, dr) -> Square.isValid(f + df, r + dr) }
            .map { (df, dr) -> Square.of(f + df, r + dr) }
            .filter { Square.inPalace(it, side) }
    }

    /** 1 = 卧槽位，2 = 挂角位（相对于被攻击方 defender 的九宫）。 */
    private fun horseSpot(sq: Int, defender: Side): Int {
        val f = Square.file(sq)
        val r = Square.rank(sq)
        val back = if (defender == Side.BLACK) 9 else 0
        val second = if (defender == Side.BLACK) 8 else 1
        val third = if (defender == Side.BLACK) 7 else 2
        if ((f == 2 || f == 6) && r == second) return 1
        if ((f == 3 || f == 5) && (r == third || r == back)) return 2
        return 0
    }

    /** (马腿, 目标) 列表。 */
    private fun horseLegs(h: Int): List<Pair<Int, Int>> {
        val f = Square.file(h)
        val r = Square.rank(h)
        val out = ArrayList<Pair<Int, Int>>()
        for ((df, dr) in listOf(1 to 2, -1 to 2, 1 to -2, -1 to -2, 2 to 1, 2 to -1, -2 to 1, -2 to -1)) {
            if (!Square.isValid(f + df, r + dr)) continue
            val leg = if (abs(dr) == 2) Square.of(f, r + dr / 2) else Square.of(f + df / 2, r)
            out += leg to Square.of(f + df, r + dr)
        }
        return out
    }

    private fun elephantEyes(e: Int): List<Int> {
        val f = Square.file(e)
        val r = Square.rank(e)
        return listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
            .filter { (df, dr) -> Square.isValid(f + 2 * df, r + 2 * dr) }
            .map { (df, dr) -> Square.of(f + df, r + dr) }
    }
}
