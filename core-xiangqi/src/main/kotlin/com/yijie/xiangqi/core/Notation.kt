package com.yijie.xiangqi.core

class NotationException(msg: String) : IllegalArgumentException(msg)

/**
 * 中文纵线记谱法（含 前/中/后、一~五 多兵消歧）与 WXF/ICCS 的生成与解析。
 *
 * 规则要点：
 * - 红方纵线由右至左记为 一~九（file 8 → 一，file 0 → 九），黑方由其右至左记为 1~9（file 0 → 1）。
 * - 进/退：车、炮、兵、帅记步数；马、相、仕记目标纵线；平：记目标纵线。
 * - 同一纵线上有两个相同棋子（车马炮兵）时用 前/后；三个兵用 前/中/后；四五个兵用 一二三四五（由前至后）。
 * - 两条及以上纵线均有多个兵时，以位置词 + 纵线号表示，省略“兵”字（如“前七进一”）。
 * - 仕（士）相（象）同一纵线时依靠进退即可区分，不加前后。
 */
object Notation {
    private val CN_NUM = charArrayOf('〇', '一', '二', '三', '四', '五', '六', '七', '八', '九')

    fun fileNumber(side: Side, file: Int): Int = if (side == Side.RED) 9 - file else file + 1
    fun fileFromNumber(side: Side, n: Int): Int = if (side == Side.RED) 9 - n else n - 1

    fun numeral(side: Side, n: Int): String = if (side == Side.RED) CN_NUM[n].toString() else n.toString()

    /** 某棋子在同纵线同类棋子中的序号（1 = 最前）及该纵线同类数量。 */
    private fun tandemInfo(pos: Position, from: Int): Pair<Int, Int> {
        val p = pos.board[from]
        val side = Piece.side(p)
        val f = Square.file(from)
        val ranks = (0..9).filter { pos.board[Square.of(f, it)] == p }
        // 前 = 更靠近对方：红方 rank 大者在前，黑方 rank 小者在前
        val ordered = if (side == Side.RED) ranks.sortedDescending() else ranks.sorted()
        return (ordered.indexOf(Square.rank(from)) + 1) to ordered.size
    }

    private fun positionalWord(index: Int, count: Int): String = when {
        count == 2 -> if (index == 1) "前" else "后"
        count == 3 -> when (index) { 1 -> "前"; 2 -> "中"; else -> "后" }
        else -> CN_NUM[index].toString()
    }

    /** 生成中文纵线记谱（着法须在当前局面合法或至少伪合法）。 */
    fun toChinese(pos: Position, m: Move): String {
        val p = pos.board[m.from]
        require(p != 0) { "起点无子: ${m.uci}" }
        val side = Piece.side(p)
        val type = Piece.type(p)
        val name = type.nameFor(side)
        val fromFile = Square.file(m.from)
        val (index, count) = tandemInfo(pos, m.from)
        val prefix = if (count <= 1 || type == PieceType.ADVISOR || type == PieceType.ELEPHANT) {
            "$name${numeral(side, fileNumber(side, fromFile))}"
        } else if (type == PieceType.PAWN) {
            val pawn = Piece.of(side, PieceType.PAWN)
            val multiFiles = (0..8).count { f -> (0..9).count { r -> pos.board[Square.of(f, r)] == pawn } >= 2 }
            if (multiFiles >= 2) {
                positionalWord(index, count) + numeral(side, fileNumber(side, fromFile))
            } else {
                positionalWord(index, count) + name
            }
        } else {
            positionalWord(index, count) + name
        }
        val dr = Square.rank(m.to) - Square.rank(m.from)
        val forward = if (side == Side.RED) dr > 0 else dr < 0
        val action: Char
        val target: Int
        if (dr == 0) {
            action = '平'
            target = fileNumber(side, Square.file(m.to))
        } else {
            action = if (forward) '进' else '退'
            target = if (type == PieceType.HORSE || type == PieceType.ADVISOR || type == PieceType.ELEPHANT) {
                fileNumber(side, Square.file(m.to))
            } else {
                kotlin.math.abs(dr)
            }
        }
        return prefix + action + numeral(side, target)
    }

    /** 着法序列转中文记谱（从给定局面依次走子）。 */
    fun lineToChinese(start: Position, moves: List<Move>): List<String> {
        val pos = start.copy()
        return moves.map { m ->
            val s = toChinese(pos, m)
            pos.makeMove(m)
            s
        }
    }

    // ------------------------------------------------------------------ parsing

    private val TRAD = mapOf(
        '帥' to '帅', '將' to '将', '俥' to '车', '車' to '车', '伡' to '车', '傌' to '马', '馬' to '马', '码' to '马',
        '砲' to '炮', '包' to '炮', '進' to '进', '後' to '后', '仕' to '仕', '士' to '士', '相' to '相', '象' to '象',
        '兵' to '兵', '卒' to '卒', '平' to '平', '退' to '退',
    )

    private fun normalize(raw: String): String {
        val sb = StringBuilder()
        for (c0 in raw) {
            var c = TRAD[c0] ?: c0
            if (c in '０'..'９') c = '0' + (c - '０')
            if (c.isWhitespace() || c in "!?！？#、，。" || c == '　') continue
            sb.append(c)
        }
        return sb.toString()
    }

    private fun digitOf(c: Char): Int? = when {
        c in '1'..'9' -> c - '0'
        else -> CN_NUM.indexOf(c).takeIf { it in 1..9 }
    }

    private fun pieceTypeOf(c: Char): PieceType? = when (c) {
        '帅', '将' -> PieceType.KING
        '仕', '士' -> PieceType.ADVISOR
        '相', '象' -> PieceType.ELEPHANT
        '马' -> PieceType.HORSE
        '车' -> PieceType.ROOK
        '炮' -> PieceType.CANNON
        '兵', '卒' -> PieceType.PAWN
        else -> null
    }

    private data class Spec(
        val type: PieceType?,
        val fileNum: Int?,
        val positional: Char?, // '前' '中' '后'
        val index: Int?,       // 一~五 序号
        val action: Char,      // '进' '退' '平'
        val target: Int,
    )

    private fun parseSpecChinese(s: String): Spec? {
        if (s.length < 4) return null
        val action = s[s.length - 2]
        if (action !in "进退平") return null
        val target = digitOf(s[s.length - 1]) ?: return null
        val prefix = s.substring(0, s.length - 2)
        if (prefix.length != 2) return null
        val c0 = prefix[0]
        val c1 = prefix[1]
        // 车二 / 马8
        pieceTypeOf(c0)?.let { t ->
            digitOf(c1)?.let { return Spec(t, it, null, null, action, target) }
            if (c1 in "前中后") return Spec(t, null, c1, null, action, target)
            return null
        }
        // 前车 / 前七
        if (c0 in "前中后") {
            pieceTypeOf(c1)?.let { return Spec(it, null, c0, null, action, target) }
            digitOf(c1)?.let { return Spec(null, it, c0, null, action, target) }
            return null
        }
        // 一兵 / 二七（序号 + 纵线）
        val idx = digitOf(c0)
        if (idx != null && idx in 1..5) {
            pieceTypeOf(c1)?.let { return Spec(it, null, null, idx, action, target) }
            digitOf(c1)?.let { return Spec(PieceType.PAWN, it, null, idx, action, target) }
        }
        return null
    }

    private val WXF_RE = Regex("^([+\\-]?)([KAEBHNRCP])([+\\-]?)(\\d?)([+\\-.=])(\\d)$", RegexOption.IGNORE_CASE)

    private fun parseSpecWxf(s: String): Spec? {
        val m = WXF_RE.matchEntire(s) ?: return null
        val (pre, letter, post, file, act, tgt) = m.destructured
        val type = PieceType.fromFenChar(
            when (letter.uppercase()) { "E" -> 'b'; "H" -> 'n'; else -> letter.lowercase()[0] }
        ) ?: return null
        val posMark = (pre + post).firstOrNull()
        val positional = when (posMark) { '+' -> '前'; '-' -> '后'; else -> null }
        val action = when (act) { "+" -> '进'; "-" -> '退'; else -> '平' }
        return Spec(type, file.toIntOrNull(), positional, null, action, tgt.toInt())
    }

    private fun matches(pos: Position, m: Move, spec: Spec): Boolean {
        val p = pos.board[m.from]
        val side = Piece.side(p)
        val type = Piece.type(p)
        if (spec.type != null && spec.type != type) return false
        if (spec.fileNum != null && fileNumber(side, Square.file(m.from)) != spec.fileNum) return false
        if (spec.positional != null || spec.index != null) {
            val (index, count) = tandemInfo(pos, m.from)
            if (count < 2) return false
            if (spec.positional != null) {
                val ok = when (spec.positional) {
                    '前' -> index == 1
                    '后' -> index == count
                    '中' -> count >= 3 && index == 2
                    else -> false
                }
                if (!ok) return false
            }
            if (spec.index != null && spec.index != index) return false
        }
        val dr = Square.rank(m.to) - Square.rank(m.from)
        val forward = if (side == Side.RED) dr > 0 else dr < 0
        val act = if (dr == 0) '平' else if (forward) '进' else '退'
        if (act != spec.action) return false
        val target = if (dr == 0) {
            fileNumber(side, Square.file(m.to))
        } else if (type == PieceType.HORSE || type == PieceType.ADVISOR || type == PieceType.ELEPHANT) {
            fileNumber(side, Square.file(m.to))
        } else {
            kotlin.math.abs(dr)
        }
        return target == spec.target
    }

    /** 解析中文或 WXF 记谱。返回 null 表示无法解析或不合法/有歧义。 */
    fun parseChinese(pos: Position, text: String): Move? {
        val s = normalize(text)
        val spec = parseSpecChinese(s) ?: parseSpecWxf(s) ?: return null
        val cands = pos.legalMoves().filter { matches(pos, it, spec) }
        return cands.singleOrNull()
    }

    /** 自动识别 UCI/ICCS/中文/WXF。 */
    fun parseAny(pos: Position, text: String): Move? {
        val t = text.trim().trimEnd('!', '?', '+', '#')
        Move.parseOrNull(t)?.let { m -> return if (pos.isLegal(m)) m else null }
        return parseChinese(pos, text)
    }

    fun parseAnyOrThrow(pos: Position, text: String): Move =
        parseAny(pos, text) ?: throw NotationException("无法解析着法 \"$text\" @ ${pos.toFen()}")
}
