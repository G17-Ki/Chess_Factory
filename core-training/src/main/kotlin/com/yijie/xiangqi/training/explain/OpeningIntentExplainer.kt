package com.yijie.xiangqi.training.explain

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import kotlin.math.abs

/** 纯离线开局/前瞻意图分类（确定性、零引擎、零幻觉）。 */
enum class OpeningIntentKind {
    DISCOVERED_LINE_ATTACK,
    CENTRAL_CANNON,
    DEFEND_THREAT,
    FOLLOWUP_TRAP_SETUP,
    FOLLOWUP_SAME_PIECE_PLAN,
    FOLLOWUP_UNBLOCK_PIECE,
    FOLLOWUP_UNBLOCK_HORSE,
    FOLLOWUP_COORDINATE,
    IMPLICIT_THREAT,
    FORMATION_SCREEN_HORSE,
    FORMATION_SANDWICH_HORSE,
    FORMATION_TWO_HEADED_SNAKE,
    FORMATION_SINGLE_HORSE,
    OPENING_PALACE_CANNON,
    OPENING_ADVISOR_CANNON,
    OPENING_ANGEL_GUIDE,
    OPENING_PAWN_CANNON,
    DEV_STRAIGHT_ROOK,
    DEV_LATERAL_ROOK,
    DEV_CENTER_HORSE,
    DEV_EDGE_HORSE,
    DEV_PAWN_LANE,
    DEV_ADVISOR_SOLID,
    DEV_ELEPHANT_LINK,
    DEV_FLANK_CANNON,
    DEV_HORSE_ADVANCE,
    TRANSITION_NEXT,
}

/** 结构化开局与后续意图，供 MotifExplainer 与 CoachNarrator 双风格渲染。 */
data class OpeningIntent(
    val kind: OpeningIntentKind,
    val priority: Int,
    val motif: Motif,
    val directTag: String,
    val calmTag: String,
    val directDetail: String,
    val calmDetail: String,
    val followupMoveCn: String? = null,
    val threatMoveCn: String? = null,
    val targetPieceCn: String? = null,
    val formationName: String? = null,
)

/**
 * 纯离线「开局前瞻与意图解说器」：
 * 基于规则内核、已知后续着法序列（plannedMoves / pvAfter）与 1-ply 空步威胁推演，
 * 识别亮子伏击、当头炮发难、应手护子解围、设伏反击、同子二连计划、腾位出子、清腿活马、
 * 协同铺垫与经典中国象棋开局布阵，彻底根治“调整子力位置 / 子力更为灵活”复读。
 */
object OpeningIntentExplainer {

    /** 开局判定：明确传入 ply <= 20，或棋盘大子仍在原始位置 >= 4 枚且总子力 >= 26。 */
    fun isOpeningPhase(pos: Position, ply: Int?): Boolean {
        if (ply != null) return ply <= 20
        return pos.pieceCount() >= 26 && homeMajorCount(pos) >= 4
    }

    /** 按优先级返回当前着法命中的所有结构化意图（已去重、按优先级降序）。 */
    fun analyze(
        before: Position,
        move: Move,
        after: Position,
        ctx: EngineContext,
    ): List<OpeningIntent> {
        val mover = before.sideToMove
        val opp = mover.opponent
        val piece = before[move.from]
        val type = Piece.type(piece)
        val captured = before[move.to]
        val inCheck = after.isInCheck(opp)
        val opening = isOpeningPhase(before, ctx.ply)
        val future = legalPrefix(after, ctx.plannedMoves.ifEmpty { ctx.pvAfter }.take(5))
        val out = ArrayList<OpeningIntent>(6)

        // ---- Tier 1 补强：亮子伏击（如炮8平9闪出底车邀兑）
        detectDiscoveredLineAttack(before, move, after, mover, opp)?.let { out += it }

        // ---- Tier 1 补强：应手护子解围（如炮二平五→马8进7护中卒，车二平三→象7进5飞象保卒）
        val defend = detectDefendThreat(before, move, after, mover, opp, captured)

        // ---- Tier 2：显式后续铺垫（基于 plannedMoves / pvAfter）
        val trapSetup = if (captured == 0 && !inCheck) detectTrapSetup(before, move, after, mover, future) else null
        val samePiece = detectSamePiecePlan(before, move, after, mover, future)
        val unblockPiece = detectUnblockPiece(before, move, after, mover, future)
        val unblockHorse = detectUnblockHorse(before, move, after, mover, future)
        val coordinate = detectCoordinate(before, move, after, mover, future)

        // ---- Tier 3：1-ply 空步暗伏威胁
        val implicitThreat = if (!inCheck) detectImplicitThreat(before, move, after, mover, opp) else null

        // ---- Tier 1 升级：中炮发难（结合 1-ply 暗伏如炮五进四，避免把炮二平五说成假牵制/单纯捉卒）
        if (type == PieceType.CANNON && Square.file(move.to) == 4 && Square.file(move.from) != 4) {
            val isOpeningFirst = (ctx.ply ?: 1) <= 2 && homeMajorCount(before) >= 8
            val threatSuffixD = implicitThreat?.let { "；对手若不防，下步「${it.threatMoveCn}」即可${it.targetPieceCn}" } ?: ""
            val threatSuffixC = implicitThreat?.let { "；若对方疏于照应，下步「${it.threatMoveCn}」可${it.targetPieceCn}" } ?: ""
            val directTag = if (isOpeningFirst) "中炮发难" else "还架中炮"
            val calmTag = if (isOpeningFirst) "当头炮局" else "架炮镇中"
            val directDetail = if (isOpeningFirst) {
                "架起当头炮直指中路抢先发难$threatSuffixD"
            } else {
                "平炮镇住中路发起对攻$threatSuffixD"
            }
            val calmDetail = if (isOpeningFirst) {
                "架起中炮瞄准中路要冲，先声夺人$threatSuffixC"
            } else {
                "还架中炮抢占中线，兼顾攻守与中路控制$threatSuffixC"
            }
            out += OpeningIntent(
                kind = OpeningIntentKind.CENTRAL_CANNON,
                priority = Motif.CENTRAL_CANNON.priority,
                motif = Motif.CENTRAL_CANNON,
                directTag = directTag,
                calmTag = calmTag,
                directDetail = directDetail,
                calmDetail = calmDetail,
                threatMoveCn = implicitThreat?.threatMoveCn,
            )
        }

        // 护子解围若同时命中「腾位出子」（如马8进7护中卒兼为车9平8让道），合并成高密度复合句
        if (defend != null) {
            val merged = if (unblockPiece?.followupMoveCn != null) {
                defend.copy(
                    directDetail = "${defend.directDetail}，同时给直车让出通道，下步紧接「${unblockPiece.followupMoveCn}」",
                    calmDetail = "${defend.calmDetail}，又为同侧直车腾出出路，顺势衔接下步「${unblockPiece.followupMoveCn}」",
                    followupMoveCn = unblockPiece.followupMoveCn,
                )
            } else defend
            out += merged
        }

        trapSetup?.let { out += it }

        // ---- Tier 4A：经典中国象棋开局阵型成型（若与清腿活马同时命中如兵三进一两头蛇+马三进四，合并输出！）
        val formation = if (opening) detectFormation(before, move, after, mover, ctx.ply) else null
        if (formation != null) {
            val mergedFormation = if (formation.kind == OpeningIntentKind.FORMATION_TWO_HEADED_SNAKE && unblockHorse?.followupMoveCn != null) {
                formation.copy(
                    priority = 65,
                    directTag = "两头蛇开路",
                    calmTag = "两头蛇阵",
                    directDetail = "摆出两头蛇阵势，顺手给马清开马腿，下步直接「${unblockHorse.followupMoveCn}」跃马冲锋",
                    calmDetail = "挺兵成两头蛇结构兼制对方双马，同时畅通己方马路，为下步「${unblockHorse.followupMoveCn}」创造条件",
                    followupMoveCn = unblockHorse.followupMoveCn,
                )
            } else formation
            out += mergedFormation
        }

        samePiece?.let { out += it }
        if (unblockPiece != null && defend == null) out += unblockPiece
        if (unblockHorse != null && formation?.kind != OpeningIntentKind.FORMATION_TWO_HEADED_SNAKE) out += unblockHorse
        coordinate?.let { out += it }

        // 若未作为中炮补充输出，则独立加入隐含威胁
        if (implicitThreat != null && out.none { it.kind == OpeningIntentKind.CENTRAL_CANNON && it.threatMoveCn != null }) {
            out += implicitThreat
        }

        // ---- Tier 4B：开局常规出子意图（兜底前保证每步安静开局步言之有棋理）
        if (opening) {
            detectOpeningDevelopment(before, move, after, mover)?.let { out += it }
        }

        // ---- Tier 5：非开局安静步若仍有己方后续着法，衔接后续步绝不说废话
        if (out.isEmpty() && future.size >= 2) {
            val posAfterOpp = after.copy().also { it.makeMove(future[0]) }
            val nextOwn = future[1]
            if (posAfterOpp.isLegal(nextOwn)) {
                val nextCn = Notation.toChinese(posAfterOpp, nextOwn)
                out += OpeningIntent(
                    kind = OpeningIntentKind.TRANSITION_NEXT,
                    priority = 28,
                    motif = Motif.FOLLOWUP_COORDINATE,
                    directTag = "顺势过渡",
                    calmTag = "蓄力衔接",
                    directDetail = "顺势调形抢节奏，紧接下步「$nextCn」展开后续攻防",
                    calmDetail = "稳步理顺子力次序，为下步「$nextCn」做好衔接准备",
                    followupMoveCn = nextCn,
                )
            }
        }

        return out.distinctBy { it.kind }.sortedByDescending { it.priority }
    }

    // ------------------------------------------------------------ Tier 1 补强

    private fun detectDiscoveredLineAttack(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        opp: Side,
    ): OpeningIntent? {
        val from = move.from
        val f0 = Square.file(from)
        val r0 = Square.rank(from)
        val dirs = listOf(0 to 1, 1 to 0) // 纵线 / 横线成对扫描
        var bestTargetSq = -1
        var bestTargetVal = -1
        var uncoveredSq = -1

        for ((df, dr) in dirs) {
            val sideA = firstPieceAlong(after, f0, r0, df, dr)
            val sideB = firstPieceAlong(after, f0, r0, -df, -dr)
            if (sideA < 0 || sideB < 0) continue
            val pA = after[sideA]
            val pB = after[sideB]
            val pair = when {
                Piece.belongsTo(pA, mover) && Piece.belongsTo(pB, opp) -> sideA to sideB
                Piece.belongsTo(pB, mover) && Piece.belongsTo(pA, opp) -> sideB to sideA
                else -> null
            } ?: continue
            val (friendlySq, enemySq) = pair
            val fType = Piece.type(after[friendlySq])
            if (fType != PieceType.ROOK && fType != PieceType.CANNON) continue
            val eType = Piece.type(after[enemySq])
            if (eType == PieceType.KING) continue // 抽将已由 DISCOVERED_CHECK 处理
            val attacksNow = after.pseudoLegalMovesFrom(friendlySq).any { it.to == enemySq }
            val attackedBefore = before.pseudoLegalMovesFrom(friendlySq).any { it.to == enemySq }
            if (!attacksNow || attackedBefore) continue
            val worthReporting = eType == PieceType.ROOK || eType == PieceType.HORSE || eType == PieceType.CANNON || !after.isAttacked(enemySq, opp)
            if (worthReporting && eType.value > bestTargetVal) {
                bestTargetVal = eType.value
                bestTargetSq = enemySq
                uncoveredSq = friendlySq
            }
        }
        if (bestTargetSq < 0) return null

        val movedType = Piece.type(before[from])
        val uncType = Piece.type(after[uncoveredSq])
        val tgtType = Piece.type(after[bestTargetSq])
        val uncName = MotifExplainer.pieceName(after[uncoveredSq])
        val tgtName = MotifExplainer.pieceName(after[bestTargetSq])

        return if (movedType == PieceType.CANNON && uncType == PieceType.ROOK && tgtType == PieceType.ROOK) {
            val crossWord = if (isAcrossRiver(bestTargetSq, opp)) "过河车" else "大车"
            OpeningIntent(
                kind = OpeningIntentKind.DISCOVERED_LINE_ATTACK,
                priority = Motif.DISCOVERED_LINE_ATTACK.priority,
                motif = Motif.DISCOVERED_LINE_ATTACK,
                directTag = "平炮亮车",
                calmTag = "亮车邀兑",
                directDetail = "闪开炮位亮出直车，正面邀兑对方$crossWord，逼对手先表态",
                calmDetail = "平炮让开纵线，借直车正面邀兑对方$crossWord，意在消解对手前线攻势",
                targetPieceCn = crossWord,
            )
        } else {
            OpeningIntent(
                kind = OpeningIntentKind.DISCOVERED_LINE_ATTACK,
                priority = Motif.DISCOVERED_LINE_ATTACK.priority,
                motif = Motif.DISCOVERED_LINE_ATTACK,
                directTag = "闪击亮子",
                calmTag = "亮子施压",
                directDetail = "移子让开线路，亮出后方${uncName}直指对方${tgtName}抢占先手",
                calmDetail = "腾开直线通道，借助后方${uncName}瞄准对方${tgtName}施加压力",
                targetPieceCn = tgtName,
            )
        }
    }

    private fun detectDefendThreat(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        opp: Side,
        captured: Int,
    ): OpeningIntent? {
        if (captured != 0) return null
        val movedPiece = before[move.from]
        val movedType = Piece.type(movedPiece)
        // 若走完后自己白送了更高价值的子，不算稳妥护子
        val savedTargets = ArrayList<Int>()
        for (sq in 0 until 90) {
            if (sq == move.from) continue
            val p = before[sq]
            if (p == 0 || !Piece.belongsTo(p, mover) || Piece.type(p) == PieceType.KING) continue
            if (isWeak(before, sq, mover) && after[sq] == p && !isWeak(after, sq, mover)) {
                savedTargets += sq
            }
        }
        if (savedTargets.isEmpty()) return null
        val bestSq = savedTargets.maxBy { Piece.type(after[it]).value }
        val targetPiece = after[bestSq]
        val targetType = Piece.type(targetPiece)
        val targetName = MotifExplainer.pieceName(targetPiece)
        val isCenterPawn = targetType == PieceType.PAWN && Square.file(bestSq) == 4
        val fileLabel = fileLabelFor(bestSq, mover)

        val (directTag, calmTag, directDetail, calmDetail) = when {
            movedType == PieceType.HORSE && isCenterPawn -> Quad(
                "跳马护中",
                "正马固中",
                "正马护住中${targetName}稳住阵脚，化解对方当头炮威胁",
                "跳正马护住中${targetName}以解中路压力，阵型更加严密",
            )
            movedType == PieceType.ELEPHANT && targetType == PieceType.PAWN -> Quad(
                if (mover == Side.RED) "飞相保兵" else "飞象保卒",
                if (mover == Side.RED) "飞相固防" else "飞象固防",
                "飞${if (mover == Side.RED) "相" else "象"}生根护住${fileLabel}路${targetName}，稳稳接住对方捉${targetName}攻势",
                "飞${if (mover == Side.RED) "相" else "象"}护住${fileLabel}路${targetName}并巩固河口防线，及时化解对方施压",
            )
            movedType == PieceType.ADVISOR -> Quad(
                "补士护子",
                "补士固防",
                "补士生根护住${targetName}并加固九宫，彻底封住对手突破口",
                "支士加固防线并照应受攻的${targetName}，化险为夷",
            )
            else -> Quad(
                "护子解围",
                "应手护子",
                "及时生根护住受攻的${targetName}，不给对手白占便宜的机会",
                "从容照应受威胁的${targetName}，稳住防线并保持反击余地",
            )
        }
        return OpeningIntent(
            kind = OpeningIntentKind.DEFEND_THREAT,
            priority = Motif.DEFEND_THREAT.priority,
            motif = Motif.DEFEND_THREAT,
            directTag = directTag,
            calmTag = calmTag,
            directDetail = directDetail,
            calmDetail = calmDetail,
            targetPieceCn = targetName,
        )
    }

    // ------------------------------------------------------------ Tier 2：显式后续计划

    private fun detectTrapSetup(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        future: List<Move>,
    ): OpeningIntent? {
        if (future.size < 2) return null
        val oppMove = future[0]
        val oppCap = after[oppMove.to]
        val oppDeep = relRank(oppMove.to, mover) <= 1 && Piece.type(after[oppMove.from]).value >= PieceType.HORSE.value
        if (oppCap == 0 && !oppDeep) return null

        val oppCn = Notation.toChinese(after, oppMove)
        val afterOpp = after.copy().also { it.makeMove(oppMove) }
        val reply1 = future[1]
        val reply1Cn = Notation.toChinese(afterOpp, reply1)
        val afterReply1 = afterOpp.copy().also { it.makeMove(reply1) }

        val reply1AttacksInvader = afterReply1.isAttacked(oppMove.to, mover)
        val reply1CheckOrCap = afterReply1.isInCheck(mover.opponent) || afterOpp[reply1.to] != 0

        var counter2Cn: String? = null
        var recapturesInvader = false
        if (future.size >= 4) {
            val afterOpp2 = afterReply1.copy().also { it.makeMove(future[2]) }
            val reply2 = future[3]
            val oppPieceDest = if (future[2].from == oppMove.to) future[2].to else oppMove.to
            if (reply2.to == oppPieceDest || afterOpp2[reply2.to] != 0) {
                recapturesInvader = true
                counter2Cn = Notation.toChinese(afterOpp2, reply2)
            }
        }
        if (!reply1AttacksInvader && !reply1CheckOrCap && !recapturesInvader) return null
        // 避免简单互吃误报成陷阱：只有对手先吃士/象/兵或深入底线而我方靠后续连招反制时触发
        if (oppCap != 0 && afterOpp[reply1.to] != 0 && reply1.to == oppMove.to) return null

        val followPhraseD = if (counter2Cn != null) {
            "故意引对方走「$oppCn」，随后用「$reply1Cn」衔接「$counter2Cn」连环反制，把对手深入之子反扣袋中"
        } else {
            "暗藏后手！引对方走「$oppCn」后，紧接「$reply1Cn」反手发力，顺势抢回主动权"
        }
        val followPhraseC = if (counter2Cn != null) {
            "此着意在诱敌深入，待对方「$oppCn」后，以「$reply1Cn」与「$counter2Cn」展开连环反制"
        } else {
            "此着暗设伏笔，若对方顺势「$oppCn」，我方即以「$reply1Cn」展开针对性反击"
        }
        return OpeningIntent(
            kind = OpeningIntentKind.FOLLOWUP_TRAP_SETUP,
            priority = Motif.FOLLOWUP_TRAP_SETUP.priority,
            motif = Motif.FOLLOWUP_TRAP_SETUP,
            directTag = "暗伏陷阱",
            calmTag = "暗设伏笔",
            directDetail = followPhraseD,
            calmDetail = followPhraseC,
            followupMoveCn = reply1Cn,
        )
    }

    private fun detectSamePiecePlan(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        future: List<Move>,
    ): OpeningIntent? {
        if (future.size < 2) return null
        val afterOpp = after.copy().also { it.makeMove(future[0]) }
        val nextOwn = future[1]
        if (nextOwn.from != move.to || !afterOpp.isLegal(nextOwn)) return null

        val nextCn = Notation.toChinese(afterOpp, nextOwn)
        val piece = afterOpp[nextOwn.from]
        val type = Piece.type(piece)
        val nextCap = afterOpp[nextOwn.to]
        val afterNext = afterOpp.copy().also { it.makeMove(nextOwn) }
        val opp = mover.opponent

        val nextCrossRiver = relRank(nextOwn.to, mover) >= 5 && relRank(nextOwn.from, mover) < 5
        val nextPatrol = type == PieceType.ROOK && relRank(nextOwn.to, mover) == 4 && relRank(nextOwn.from, mover) < 4
        val nextRib = type == PieceType.ROOK && (Square.file(nextOwn.to) == 3 || Square.file(nextOwn.to) == 5) && Square.file(nextOwn.from) != Square.file(nextOwn.to)
        val nextAttacksRook = afterNext.squaresOf(opp, PieceType.ROOK).any { rSq ->
            afterNext.pseudoLegalMovesFrom(nextOwn.to).any { it.to == rSq }
        }
        val nextAttacksMajor = afterNext.pseudoLegalMovesFrom(nextOwn.to).any { m ->
            val t = afterNext[m.to]
            t != 0 && Piece.belongsTo(t, opp) && Piece.type(t).value >= PieceType.HORSE.value
        }
        val nextCheck = afterNext.isInCheck(opp)
        val nextPanhe = type == PieceType.HORSE && relRank(nextOwn.to, mover) == 4

        val purpose = when {
            nextCheck -> "直接将军抢攻"
            type == PieceType.CANNON && nextAttacksRook -> "打车反击"
            nextCrossRiver && type == PieceType.ROOK -> "过河压境抢占卒林线"
            nextPatrol -> "抢占巡河要道"
            nextRib -> "平占肋道施压"
            nextCap != 0 && type == PieceType.PAWN -> "兑${MotifExplainer.pieceName(nextCap)}活子"
            nextCap != 0 -> "吃掉对方${MotifExplainer.pieceName(nextCap)}"
            nextAttacksMajor -> "瞄准对方大子反击"
            nextPanhe -> "跃马盘河施压"
            else -> null
        } ?: return null

        val isRetreat = relRank(move.to, mover) < relRank(move.from, mover)
        val (dTag, cTag, dDetail, cDetail) = when {
            type == PieceType.CANNON && isRetreat && nextAttacksRook -> Quad(
                "退炮伏打车",
                "退炮谋反",
                "绝非闲退！这步直指下步「$nextCn」打车反击，顺势卸压抢先",
                "此退看似退让，实为下步「$nextCn」打车反击做铺垫，借先手争夺主动",
            )
            type == PieceType.ROOK && relRank(move.to, mover) == 0 && nextCrossRiver -> Quad(
                "出车待过河",
                "直车待发",
                "抢先亮出直车占据要道，直接为下步「$nextCn」${purpose}做好铺垫",
                "出直车占据纵线通道，衔接下步「$nextCn」${purpose}，步调紧凑",
            )
            type == PieceType.ROOK && relRank(move.to, mover) == 0 && nextPatrol -> Quad(
                "出车谋巡河",
                "直车蓄势",
                "亮出直车占据纵线，衔接下步「$nextCn」${purpose}，攻守兼备",
                "出直车占住要道，准备下步「$nextCn」${purpose}以控制河口",
            )
            type == PieceType.PAWN && nextCap != 0 -> Quad(
                if (mover == Side.RED) "挺兵兑卒" else "挺卒兑兵",
                if (mover == Side.RED) "进兵挑兑" else "进卒挑兑",
                "主动挺起${MotifExplainer.pieceName(piece)}挑起对抗，准备下步「$nextCn」${purpose}抢先手",
                "先挺一步试探对手，衔接下步「$nextCn」${purpose}以打开局势",
            )
            else -> Quad(
                "蓄势进击",
                "二连构思",
                "先占位蓄势，直接瞄着下步「$nextCn」$purpose，连贯发力",
                "此着为连续计划的先手铺垫，衔接下步「$nextCn」$purpose",
            )
        }
        return OpeningIntent(
            kind = OpeningIntentKind.FOLLOWUP_SAME_PIECE_PLAN,
            priority = Motif.FOLLOWUP_SAME_PIECE.priority,
            motif = Motif.FOLLOWUP_SAME_PIECE,
            directTag = dTag,
            calmTag = cTag,
            directDetail = dDetail,
            calmDetail = cDetail,
            followupMoveCn = nextCn,
        )
    }

    private fun detectUnblockPiece(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        future: List<Move>,
    ): OpeningIntent? {
        if (future.size < 2) return null
        val vacated = move.from
        val movedType = Piece.type(before[move.from])
        var posCur = after.copy()
        for (idx in future.indices) {
            val m = future[idx]
            if (!posCur.isLegal(m)) break
            if (idx % 2 == 1 && m.from != move.to) { // 己方的第 1 或第 2 个后续着法，且是另一枚子
                val nextType = Piece.type(posCur[m.from])
                if (nextType == PieceType.ROOK || nextType == PieceType.CANNON || nextType == PieceType.HORSE) {
                    val passesVacated = m.to == vacated || isStrictlyBetweenOrthogonal(m.from, m.to, vacated)
                    if (passesVacated) {
                        val nextCn = Notation.toChinese(posCur, m)
                        val nextName = MotifExplainer.pieceName(posCur[m.from])
                        val isEdgeHorse = movedType == PieceType.HORSE && (Square.file(move.to) == 0 || Square.file(move.to) == 8)
                        val horseLive = movedType == PieceType.HORSE && isOwnWingPawnPushed(after, move.to, mover)
                        val (dTag, cTag, dDetail, cDetail) = when {
                            isEdgeHorse && nextType == PieceType.ROOK -> Quad(
                                "边马腾车",
                                "边马让道",
                                "跳边马快让直车通道，为下步「$nextCn」抢先出车铺路",
                                "先跳边马腾开角车通道，衔接下步「$nextCn」迅速出动大车",
                            )
                            movedType == PieceType.HORSE && horseLive && nextType == PieceType.ROOK -> Quad(
                                "活马腾车",
                                "活马让车",
                                "借已挺起的兵卒跃出活马占领要津，顺手为下步「$nextCn」腾出通道",
                                "挺卒后跳正马畅通马路，同时给同侧直车让道，衔接下步「$nextCn」",
                            )
                            movedType == PieceType.HORSE && nextType == PieceType.ROOK -> Quad(
                                "跳马腾车",
                                "正马让车",
                                "正马照应中路与河口，同时给直车腾开要道，为下步「$nextCn」抢先出车铺路",
                                "跳正马兼顾中路防守，并腾出直车纵线，顺势衔接下步「$nextCn」",
                            )
                            movedType == PieceType.ADVISOR && nextType == PieceType.ROOK -> Quad(
                                "补士腾肋",
                                "支士让肋",
                                "补士加固九宫防线，同时腾出士角位给下步「$nextCn」抢占肋道",
                                "补士稳固中路，兼为下步「$nextCn」平占肋道腾出通道",
                            )
                            else -> Quad(
                                "腾位出子",
                                "让道出子",
                                "主动腾出要位，给己方${nextName}让开通道，直接衔接下步「$nextCn」",
                                "先让开关键通道，便于己方${nextName}顺势走出「$nextCn」",
                            )
                        }
                        return OpeningIntent(
                            kind = OpeningIntentKind.FOLLOWUP_UNBLOCK_PIECE,
                            priority = Motif.FOLLOWUP_UNBLOCK.priority,
                            motif = Motif.FOLLOWUP_UNBLOCK,
                            directTag = dTag,
                            calmTag = cTag,
                            directDetail = dDetail,
                            calmDetail = cDetail,
                            followupMoveCn = nextCn,
                        )
                    }
                }
            }
            posCur.makeMove(m)
        }
        return null
    }

    private fun detectUnblockHorse(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        future: List<Move>,
    ): OpeningIntent? {
        val movedType = Piece.type(before[move.from])
        if (movedType != PieceType.PAWN) return null
        val vacated = move.from
        val forwardDr = if (mover == Side.RED) 1 else -1
        // 检查被腾空格是否为己方某匹马向前跳跃的马腿
        val unblockedHorse = after.squaresOf(mover, PieceType.HORSE).firstOrNull { h ->
            Square.file(h) == Square.file(vacated) && Square.rank(h) + forwardDr == Square.rank(vacated)
        } ?: return null

        // 查找后续 plannedMoves 中该匹马是否真的顺势跳出
        var jumpCn: String? = null
        var posCur = after.copy()
        for (idx in future.indices) {
            val m = future[idx]
            if (!posCur.isLegal(m)) break
            if (idx % 2 == 1 && m.from == unblockedHorse && relRank(m.to, mover) > relRank(m.from, mover)) {
                jumpCn = Notation.toChinese(posCur, m)
                break
            }
            posCur.makeMove(m)
        }
        val pawnWord = if (mover == Side.RED) "兵" else "卒"
        val (dDetail, cDetail) = if (jumpCn != null) {
            "挺${pawnWord}直接清开马腿，下步顺势「$jumpCn」跃马出击" to
                "挺${pawnWord}活通己方马路，为下步「$jumpCn」进马创造条件"
        } else {
            "先挺${pawnWord}活通己方马路，同时顺手压制对方对应路正马" to
                "挺${pawnWord}畅通己方正马前路，兼制对手同侧马位"
        }
        return OpeningIntent(
            kind = OpeningIntentKind.FOLLOWUP_UNBLOCK_HORSE,
            priority = if (jumpCn != null) Motif.FOLLOWUP_HORSE_LANE.priority else 45,
            motif = Motif.FOLLOWUP_HORSE_LANE,
            directTag = if (mover == Side.RED) "挺兵活马" else "挺卒活马",
            calmTag = if (mover == Side.RED) "进兵通马" else "进卒通马",
            directDetail = dDetail,
            calmDetail = cDetail,
            followupMoveCn = jumpCn,
        )
    }

    private fun detectCoordinate(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        future: List<Move>,
    ): OpeningIntent? {
        if (future.size < 2) return null
        val afterOpp = after.copy().also { it.makeMove(future[0]) }
        val nextOwn = future[1]
        if (nextOwn.from == move.to || !afterOpp.isLegal(nextOwn)) return null
        val nextType = Piece.type(afterOpp[nextOwn.from])
        val afterNext = afterOpp.copy().also { it.makeMove(nextOwn) }
        val nextCn = Notation.toChinese(afterOpp, nextOwn)

        // 1) move.to 成为下步己方炮攻击/将军的炮架
        if (nextType == PieceType.CANNON) {
            val screensCannon = isStrictlyBetweenOrthogonal(nextOwn.to, afterNext.kingSquare(mover.opponent), move.to)
            if (screensCannon) {
                return OpeningIntent(
                    kind = OpeningIntentKind.FOLLOWUP_COORDINATE,
                    priority = Motif.FOLLOWUP_COORDINATE.priority,
                    motif = Motif.FOLLOWUP_COORDINATE,
                    directTag = "架桥配炮",
                    calmTag = "协同配炮",
                    directDetail = "抢先卡位充当炮架，衔接下步「$nextCn」瞄准对方中路发难",
                    calmDetail = "落子为己方火炮架设炮台，配合下步「$nextCn」加强中路攻势",
                    followupMoveCn = nextCn,
                )
            }
        }
        // 2) move.to 为下步己方大子落点提供保护
        if (nextType.value >= PieceType.HORSE.value && afterNext[move.to] == before[move.from]) {
            val protectsNext = afterNext.pseudoLegalMovesFrom(move.to).any { it.to == nextOwn.to } ||
                (Piece.type(before[move.from]) == PieceType.HORSE && horseControls(afterNext, move.to, nextOwn.to))
            if (protectsNext && afterNext.isAttacked(nextOwn.to, mover.opponent)) {
                return OpeningIntent(
                    kind = OpeningIntentKind.FOLLOWUP_COORDINATE,
                    priority = Motif.FOLLOWUP_COORDINATE.priority,
                    motif = Motif.FOLLOWUP_COORDINATE,
                    directTag = "子力策应",
                    calmTag = "协同呼应",
                    directDetail = "先落子照应要点，为下步「$nextCn」挺进提供稳固根基",
                    calmDetail = "子力提前呼应关键格，支撑下步「$nextCn」从容进击",
                    followupMoveCn = nextCn,
                )
            }
        }
        return null
    }

    // ------------------------------------------------------------ Tier 3：1-ply 空步暗伏威胁

    private fun detectImplicitThreat(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        opp: Side,
    ): OpeningIntent? {
        if (after.isInCheck(mover) || after.isInCheck(opp)) return null
        val nullPos = after.copy().also { it.makeNull() }
        var bestMove: Move? = null
        var bestScore = 0
        var bestDesc = ""
        val movedPiece = after[move.to]

        for (m2 in nullPos.legalMoves()) {
            val fromMoved = m2.from == move.to
            val cap = nullPos[m2.to]
            // 仅考察与本步强相关的威胁：由本步棋子发起，或是被本步腾空/改变的线路发起
            val related = fromMoved ||
                (cap != 0 && isStrictlyBetweenOrthogonal(m2.from, m2.to, move.from)) ||
                (cap != 0 && isStrictlyBetweenOrthogonal(m2.from, m2.to, move.to))
            if (!related) continue

            val a2 = nullPos.copy().also { it.makeMove(m2) }
            val givesCheck = a2.isInCheck(opp)
            val isMate = !a2.hasLegalMove()
            var score = 0
            var desc = ""
            if (isMate) {
                score = 10_000
                desc = "直接叫杀"
            } else if (cap != 0) {
                val capType = Piece.type(cap)
                val atkType = Piece.type(nullPos[m2.from])
                val capName = MotifExplainer.pieceName(cap)
                val undefended = !nullPos.isAttacked(m2.to, opp)
                val winExchange = capType.value > atkType.value + 50
                val isEmptyCenterCannon = atkType == PieceType.CANNON &&
                    capType == PieceType.PAWN &&
                    Square.file(m2.to) == 4 &&
                    Square.file(a2.kingSquare(opp)) == 4 &&
                    undefended
                if (givesCheck && (undefended || winExchange)) {
                    score = 5000 + capType.value
                    desc = "吃${capName}并将军"
                } else if (isEmptyCenterCannon) {
                    score = 3200
                    desc = "打中${capName}架成空头炮"
                } else if (undefended || winExchange) {
                    score = 2000 + capType.value + if (fromMoved) 200 else 0
                    desc = "白吃对方${capName}"
                }
            } else if (fromMoved && Piece.type(movedPiece).value >= PieceType.HORSE.value) {
                val forkedMajors = a2.pseudoLegalMovesFrom(m2.to).count { fm ->
                    val t = a2[fm.to]
                    t != 0 && Piece.belongsTo(t, opp) && Piece.type(t).value >= PieceType.HORSE.value && !a2.isAttacked(fm.to, opp)
                }
                if (forkedMajors >= 2) {
                    score = 1800
                    desc = "一子双捉大子"
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestMove = m2
                bestDesc = desc
            }
        }
        val m = bestMove ?: return null
        val cn = Notation.toChinese(nullPos, m)
        return OpeningIntent(
            kind = OpeningIntentKind.IMPLICIT_THREAT,
            priority = Motif.IMPLICIT_THREAT.priority,
            motif = Motif.IMPLICIT_THREAT,
            directTag = "暗伏攻势",
            calmTag = "暗藏后手",
            directDetail = "暗藏杀机，对手若不防，下步「$cn」即可$bestDesc",
            calmDetail = "此着暗伏后续手段，若对方疏于防范，下步「$cn」可$bestDesc",
            threatMoveCn = cn,
            targetPieceCn = bestDesc,
        )
    }

    // ------------------------------------------------------------ Tier 4A：经典开局阵型成型

    private fun detectFormation(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
        ply: Int?,
    ): OpeningIntent? {
        val type = Piece.type(before[move.from])
        val to = move.to
        val f = Square.file(to)
        val r = Square.rank(to)
        val cRank = if (mover == Side.RED) 2 else 7
        val pawnAdvRank = if (mover == Side.RED) 4 else 5

        // 1) 反宫马成型（士角炮 + 双正马三子齐备，本步恰好落最后一位）
        val hasLeftCenterHorse = after[Square.of(2, cRank)] == Piece.of(mover, PieceType.HORSE)
        val hasRightCenterHorse = after[Square.of(6, cRank)] == Piece.of(mover, PieceType.HORSE)
        val hasAdvisorCannon = after[Square.of(3, cRank)] == Piece.of(mover, PieceType.CANNON) ||
            after[Square.of(5, cRank)] == Piece.of(mover, PieceType.CANNON)
        val hadSandwichBefore = before[Square.of(2, cRank)] == Piece.of(mover, PieceType.HORSE) &&
            before[Square.of(6, cRank)] == Piece.of(mover, PieceType.HORSE) &&
            (before[Square.of(3, cRank)] == Piece.of(mover, PieceType.CANNON) ||
                before[Square.of(5, cRank)] == Piece.of(mover, PieceType.CANNON))
        if (hasLeftCenterHorse && hasRightCenterHorse && hasAdvisorCannon && !hadSandwichBefore) {
            return OpeningIntent(
                kind = OpeningIntentKind.FORMATION_SANDWICH_HORSE,
                priority = 52,
                motif = Motif.OPENING_FORMATION,
                directTag = "反宫马成型",
                calmTag = "反宫马阵",
                directDetail = "双正马配合士角炮正式摆成反宫马阵型，既稳中路又给侧翼留足反击空间",
                calmDetail = "双马与士角炮构筑成反宫马阵式，中路稳固且暗藏侧翼反攻弹性",
                formationName = "反宫马",
            )
        }

        // 2) 屏风马 / 双正马成型（本步跳起第二匹正马；若本方已架中炮则为中炮双正马，非屏风马）
        val hadScreenBefore = before[Square.of(2, cRank)] == Piece.of(mover, PieceType.HORSE) &&
            before[Square.of(6, cRank)] == Piece.of(mover, PieceType.HORSE)
        if (type == PieceType.HORSE && hasLeftCenterHorse && hasRightCenterHorse && !hadScreenBefore) {
            val hasOwnCenterCannon = (0..9).any { rk -> after[Square.of(4, rk)] == Piece.of(mover, PieceType.CANNON) }
            return if (hasOwnCenterCannon) {
                OpeningIntent(
                    kind = OpeningIntentKind.FORMATION_SCREEN_HORSE,
                    priority = 51,
                    motif = Motif.OPENING_FORMATION,
                    directTag = "双正马齐出",
                    calmTag = "双正马阵",
                    directDetail = "双正马分护两翼并与中炮遥相呼应，既固中路又随时准备亮出大车展开攻势",
                    calmDetail = "双正马出动与中炮形成立体配合，阵型舒展，为两翼大车出动铺平道路",
                    formationName = "中炮双正马",
                )
            } else {
                OpeningIntent(
                    kind = OpeningIntentKind.FORMATION_SCREEN_HORSE,
                    priority = 51,
                    motif = Motif.OPENING_FORMATION,
                    directTag = "屏风马成型",
                    calmTag = "屏风马阵",
                    directDetail = "双正马分居三、七路摆出屏风马阵型，稳守中路并掩护侧翼准备亮车反击",
                    calmDetail = "双正马落位成屏风马阵势，中路坚实、子力协调，进可攻退可守",
                    formationName = "屏风马",
                )
            }
        }

        // 3) 两头蛇成型（三兵与七兵双双挺起）
        val hasLeftPawn = after[Square.of(2, pawnAdvRank)] == Piece.of(mover, PieceType.PAWN)
        val hasRightPawn = after[Square.of(6, pawnAdvRank)] == Piece.of(mover, PieceType.PAWN)
        val hadSnakeBefore = before[Square.of(2, pawnAdvRank)] == Piece.of(mover, PieceType.PAWN) &&
            before[Square.of(6, pawnAdvRank)] == Piece.of(mover, PieceType.PAWN)
        if (type == PieceType.PAWN && hasLeftPawn && hasRightPawn && !hadSnakeBefore) {
            return OpeningIntent(
                kind = OpeningIntentKind.FORMATION_TWO_HEADED_SNAKE,
                priority = 51,
                motif = Motif.OPENING_FORMATION,
                directTag = "两头蛇成型",
                calmTag = "两头蛇阵",
                directDetail = "三、七路双双挺起摆成两头蛇阵势，活通己方双马并全面压制对手双正马",
                calmDetail = "双兵齐进构成两头蛇结构，既畅通己方马路，又处处制约对方马位",
                formationName = "两头蛇",
            )
        }

        // 4) 单提马成型（一边马配一正马）
        val hasEdgeHorse = after[Square.of(0, cRank)] == Piece.of(mover, PieceType.HORSE) ||
            after[Square.of(8, cRank)] == Piece.of(mover, PieceType.HORSE)
        val hasOneCenterHorse = hasLeftCenterHorse || hasRightCenterHorse
        val hadSingleBefore = (before[Square.of(0, cRank)] == Piece.of(mover, PieceType.HORSE) ||
            before[Square.of(8, cRank)] == Piece.of(mover, PieceType.HORSE)) &&
            (before[Square.of(2, cRank)] == Piece.of(mover, PieceType.HORSE) ||
                before[Square.of(6, cRank)] == Piece.of(mover, PieceType.HORSE))
        if (type == PieceType.HORSE && hasEdgeHorse && hasOneCenterHorse && !hadSingleBefore && (ply == null || ply <= 14)) {
            return OpeningIntent(
                kind = OpeningIntentKind.FORMATION_SINGLE_HORSE,
                priority = 50,
                motif = Motif.OPENING_FORMATION,
                directTag = "单提马成型",
                calmTag = "单提马阵",
                directDetail = "一边马配一正马摆成单提马阵型，稳扎稳打并快速释放直车通道",
                calmDetail = "边马与正马呼应成单提马格局，阵型工整且便于双车迅速展开",
                formationName = "单提马",
            )
        }

        // 5) 前 4 步开局定式起手（过宫炮 / 仕角炮 / 仙人指路 / 卒底炮）
        val early = (ply != null && ply <= 4) || homeMajorCount(before) >= 8
        if (!early) return null
        if (type == PieceType.CANNON && r == cRank && Square.rank(move.from) == cRank) {
            val fromF = Square.file(move.from)
            // 过宫炮：跨过中线（b2→f2 / h2→d2 或黑方镜像）
            if ((fromF == 7 && f == 3) || (fromF == 1 && f == 5)) {
                return OpeningIntent(
                    kind = OpeningIntentKind.OPENING_PALACE_CANNON,
                    priority = 51,
                    motif = Motif.OPENING_FORMATION,
                    directTag = "过宫炮开局",
                    calmTag = "过宫炮局",
                    directDetail = "炮跨中线落向异侧士角位，一边给直车让开大通道，一边向左翼集中子力",
                    calmDetail = "以过宫炮起手，既畅通同侧直车纵线，又在另一翼集结重兵谋求阵地战",
                    formationName = "过宫炮",
                )
            }
            // 仕角炮：平己侧士角位（h2→f2 / b2→d2 或黑方镜像）
            if ((fromF == 7 && f == 5) || (fromF == 1 && f == 3)) {
                return OpeningIntent(
                    kind = OpeningIntentKind.OPENING_ADVISOR_CANNON,
                    priority = 50,
                    motif = Motif.OPENING_FORMATION,
                    directTag = "仕角炮布阵",
                    calmTag = "仕角炮局",
                    directDetail = "平炮占住士角要位，暗控对方正马出路，为后续灵活转阵留足弹性",
                    calmDetail = "走仕角炮布局，隐蔽照应中路并延缓对方正马推进，攻守转换从容",
                    formationName = "仕角炮",
                )
            }
            // 卒底炮 / 金钩炮：炮平 3/7 路（b->c 或 h->g）
            if ((fromF == 1 && f == 2) || (fromF == 7 && f == 6)) {
                return OpeningIntent(
                    kind = OpeningIntentKind.OPENING_PAWN_CANNON,
                    priority = 50,
                    motif = Motif.OPENING_FORMATION,
                    directTag = "卒底炮瞄马",
                    calmTag = "卒底炮局",
                    directDetail = "平炮瞄准对方兵线与正马，既限制对手跳马节奏，又随时准备挺卒反攻",
                    calmDetail = "以卒底炮遥制对方翼侧马路，为己方挺卒出车预留反击通道",
                    formationName = "卒底炮",
                )
            }
        }
        // 仙人指路（第 1 步挺三兵或七兵）
        if (type == PieceType.PAWN && (ply == 1 || homeMajorCount(before) == 12) &&
            (f == 2 || f == 6) && r == pawnAdvRank
        ) {
            return OpeningIntent(
                kind = OpeningIntentKind.OPENING_ANGEL_GUIDE,
                priority = 51,
                motif = Motif.OPENING_FORMATION,
                directTag = "仙人指路",
                calmTag = "仙人指路",
                directDetail = "投石问路先挺兵活马，看清对手意图再灵活切换中炮、飞相或过宫炮",
                calmDetail = "以仙人指路开局，先活通己方马路并试探对手应法，布局弹性十足",
                formationName = "仙人指路",
            )
        }
        return null
    }

    // ------------------------------------------------------------ Tier 4B：经典开局出子意图

    private fun detectOpeningDevelopment(
        before: Position,
        move: Move,
        after: Position,
        mover: Side,
    ): OpeningIntent? {
        val type = Piece.type(before[move.from])
        val fromF = Square.file(move.from)
        val fromR = Square.rank(move.from)
        val toF = Square.file(move.to)
        val toR = Square.rank(move.to)
        val backRank = if (mover == Side.RED) 0 else 9
        val oppBackRank = if (mover == Side.RED) 9 else 0
        val cRank = if (mover == Side.RED) 2 else 7

        return when (type) {
            PieceType.ROOK -> when {
                fromR == backRank && toR == backRank && (toF == 1 || toF == 7) -> {
                    val oppHasStraight = after[Square.of(1, oppBackRank)] == Piece.of(mover.opponent, PieceType.ROOK) ||
                        after[Square.of(7, oppBackRank)] == Piece.of(mover.opponent, PieceType.ROOK)
                    OpeningIntent(
                        kind = OpeningIntentKind.DEV_STRAIGHT_ROOK,
                        priority = 44,
                        motif = Motif.OPENING_DEVELOPMENT,
                        directTag = if (oppHasStraight) "对出直车" else "亮出直车",
                        calmTag = if (oppHasStraight) "直车对峙" else "抢出直车",
                        directDetail = if (oppHasStraight) {
                            "针锋相对抢出直车占线，绝不让对手单车独霸纵线"
                        } else {
                            "抢先亮出直车占据要道，随时准备巡河或过河施压"
                        },
                        calmDetail = if (oppHasStraight) {
                            "从容亮出直车与对手抗衡，确保双翼纵线不落人后"
                        } else {
                            "顺势亮出直车控住纵线通道，为中局纵深出击打下基础"
                        },
                    )
                }
                fromR == backRank && abs(toR - fromR) == 1 && toF == fromF -> OpeningIntent(
                    kind = OpeningIntentKind.DEV_LATERAL_ROOK,
                    priority = 43,
                    motif = Motif.OPENING_DEVELOPMENT,
                    directTag = "起横车占肋",
                    calmTag = "起横车势",
                    directDetail = "先起横车灵活调动，准备下一步平占四、六路肋道抢先发力",
                    calmDetail = "起横车蓄势，谋求次步平移肋道以加快主力出动速度",
                )
                else -> null
            }
            PieceType.HORSE -> when {
                fromR == backRank && toR == cRank && (toF == 2 || toF == 6) -> {
                    val live = isOwnWingPawnPushed(after, move.to, mover)
                    OpeningIntent(
                        kind = OpeningIntentKind.DEV_CENTER_HORSE,
                        priority = 42,
                        motif = Motif.OPENING_DEVELOPMENT,
                        directTag = if (live) "活马出动" else "跳起正马",
                        calmTag = if (live) "活马占要" else "正马出动",
                        directDetail = if (live) {
                            "顺着已挺起的兵卒跃出活马，控住河口要道并准备随时过河"
                        } else {
                            "跳起正马照应中路与河口，同时给同侧直车让开通道"
                        },
                        calmDetail = if (live) {
                            "借兵卒畅通之势跳起活马，既固河口又便于后续盘河进击"
                        } else {
                            "跳正马守护中路要冲，兼为同侧直车畅通纵线"
                        },
                    )
                }
                fromR == backRank && toR == cRank && (toF == 0 || toF == 8) -> OpeningIntent(
                    kind = OpeningIntentKind.DEV_EDGE_HORSE,
                    priority = 41,
                    motif = Motif.OPENING_DEVELOPMENT,
                    directTag = "跳起边马",
                    calmTag = "边马腾道",
                    directDetail = "跳边马快让直车通道，顺便避开中路与河口的正面牵制",
                    calmDetail = "跳边马以速出直车，同时免受中路炮火与对方过河车牵制",
                )
                relRank(move.to, mover) > relRank(move.from, mover) -> OpeningIntent(
                    kind = OpeningIntentKind.DEV_HORSE_ADVANCE,
                    priority = 40,
                    motif = Motif.OPENING_DEVELOPMENT,
                    directTag = "跃马前压",
                    calmTag = "进马争先",
                    directDetail = "跃马向前争夺河口主动权，配合车炮向对方腹地施加压力",
                    calmDetail = "进马抢占前线要点，拓展子力空间并呼应主力展开",
                )
                else -> null
            }
            PieceType.PAWN -> if (toF == 2 || toF == 6) {
                val word = if (mover == Side.RED) "兵" else "卒"
                OpeningIntent(
                    kind = OpeningIntentKind.DEV_PAWN_LANE,
                    priority = 40,
                    motif = Motif.OPENING_DEVELOPMENT,
                    directTag = "挺${word}活马",
                    calmTag = "进${word}通马",
                    directDetail = "挺起${word}路先活通己方马路，同时制约对方对应路正马",
                    calmDetail = "先挺${word}畅通己方马路，兼制对手同侧马位上进空间",
                )
            } else null
            PieceType.ADVISOR -> OpeningIntent(
                kind = OpeningIntentKind.DEV_ADVISOR_SOLID,
                priority = 39,
                motif = Motif.OPENING_DEVELOPMENT,
                directTag = "补士固宫",
                calmTag = "支士固中",
                directDetail = "补士加固中路与九宫防线，防对手中炮轰中或偷袭底线",
                calmDetail = "支士稳固九宫中路，防患未然并腾出肋道供大车调度",
            )
            PieceType.ELEPHANT -> OpeningIntent(
                kind = OpeningIntentKind.DEV_ELEPHANT_LINK,
                priority = 39,
                motif = Motif.OPENING_DEVELOPMENT,
                directTag = if (mover == Side.RED) "飞相固中" else "飞象固中",
                calmTag = if (mover == Side.RED) "飞相连环" else "飞象连环",
                directDetail = "飞${if (mover == Side.RED) "相" else "象"}连环守住中路与河口，顺手防住对手沉底炮偷袭",
                calmDetail = "飞${if (mover == Side.RED) "相" else "象"}巩固中路与河口防线，兼顾底线安全、阵型扎实",
            )
            PieceType.CANNON -> if (toR == cRank && (toF == 0 || toF == 8)) {
                OpeningIntent(
                    kind = OpeningIntentKind.DEV_FLANK_CANNON,
                    priority = 42,
                    motif = Motif.OPENING_DEVELOPMENT,
                    directTag = "平炮让车",
                    calmTag = "让炮出车",
                    directDetail = "平边炮把直车通道彻底让开，准备亮出底车抢占纵线",
                    calmDetail = "平炮闪开纵线通道，便于己方底车顺势出动争抢要道",
                )
            } else null
            else -> null
        }
    }

    // ------------------------------------------------------------ 辅助工具

    private data class Quad(val a: String, val b: String, val c: String, val d: String)

    private fun legalPrefix(start: Position, moves: List<Move>): List<Move> {
        if (moves.isEmpty()) return emptyList()
        val p = start.copy()
        val out = ArrayList<Move>(moves.size)
        for (m in moves) {
            if (!p.isLegal(m)) break
            p.makeMove(m)
            out += m
        }
        return out
    }

    private fun homeMajorCount(pos: Position): Int {
        var n = 0
        val redHome = listOf(0 to Piece.R_ROOK, 8 to Piece.R_ROOK, 1 to Piece.R_HORSE, 7 to Piece.R_HORSE, 19 to Piece.R_CANNON, 25 to Piece.R_CANNON)
        val blkHome = listOf(81 to Piece.B_ROOK, 89 to Piece.B_ROOK, 82 to Piece.B_HORSE, 88 to Piece.B_HORSE, 64 to Piece.B_CANNON, 70 to Piece.B_CANNON)
        for ((sq, pc) in redHome) if (pos[sq] == pc) n++
        for ((sq, pc) in blkHome) if (pos[sq] == pc) n++
        return n
    }

    private fun firstPieceAlong(pos: Position, f0: Int, r0: Int, df: Int, dr: Int): Int {
        var f = f0 + df
        var r = r0 + dr
        while (Square.isValid(f, r)) {
            val sq = Square.of(f, r)
            if (pos[sq] != 0) return sq
            f += df
            r += dr
        }
        return -1
    }

    private fun isStrictlyBetweenOrthogonal(a: Int, b: Int, mid: Int): Boolean {
        if (mid == a || mid == b) return false
        val fa = Square.file(a); val ra = Square.rank(a)
        val fb = Square.file(b); val rb = Square.rank(b)
        val fm = Square.file(mid); val rm = Square.rank(mid)
        if (fa == fb && fa == fm) return rm in (minOf(ra, rb) + 1) until maxOf(ra, rb)
        if (ra == rb && ra == rm) return fm in (minOf(fa, fb) + 1) until maxOf(fa, fb)
        return false
    }

    private fun relRank(sq: Int, side: Side): Int = if (side == Side.RED) Square.rank(sq) else 9 - Square.rank(sq)

    private fun isAcrossRiver(sq: Int, owner: Side): Boolean = relRank(sq, owner) >= 5

    private fun isOwnWingPawnPushed(pos: Position, horseSq: Int, side: Side): Boolean {
        val f = Square.file(horseSq)
        if (f != 2 && f != 6) return false
        val homePawnRank = if (side == Side.RED) 3 else 6
        return pos[Square.of(f, homePawnRank)] != Piece.of(side, PieceType.PAWN)
    }

    private fun isWeak(pos: Position, sq: Int, owner: Side): Boolean {
        if (pos[sq] == 0) return false
        val opp = owner.opponent
        val targetType = Piece.type(pos[sq])
        for (m in pos.pseudoLegalMoves(opp, capturesOnly = true)) {
            if (m.to != sq) continue
            val atkType = Piece.type(pos[m.from])
            if (targetType == PieceType.KING || targetType.value > atkType.value + 50 || !pos.isAttacked(sq, owner)) {
                return true
            }
        }
        return false
    }

    private fun horseControls(pos: Position, horseSq: Int, targetSq: Int): Boolean {
        val df = Square.file(targetSq) - Square.file(horseSq)
        val dr = Square.rank(targetSq) - Square.rank(horseSq)
        if (!((abs(df) == 1 && abs(dr) == 2) || (abs(df) == 2 && abs(dr) == 1))) return false
        val leg = if (abs(dr) == 2) Square.of(Square.file(horseSq), Square.rank(horseSq) + dr / 2)
        else Square.of(Square.file(horseSq) + df / 2, Square.rank(horseSq))
        return pos[leg] == 0
    }

    private fun fileLabelFor(sq: Int, side: Side): String {
        val f = Square.file(sq)
        return if (side == Side.RED) {
            val digits = arrayOf("九", "八", "七", "六", "五", "四", "三", "二", "一")
            digits[f]
        } else {
            (f + 1).toString()
        }
    }
}
