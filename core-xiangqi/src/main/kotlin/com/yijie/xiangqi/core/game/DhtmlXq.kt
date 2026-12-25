package com.yijie.xiangqi.core.game

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square

/**
 * 东萍 / 天天象棋 UBB（DhtmlXQ）棋谱解析器：
 * - 坐标：`x ∈ [0..8]` 自左向右，`y ∈ [0..9]` 自上而下（`file = x, rank = 9 - y`）。
 * - `[DhtmlXQ_binit]`：64 位 32 子固定序（红 16 子 `RNBAKABNRCCPPPPP` + 黑 16 子 `rnbakabnrccppppp`，`99` 表示缺子）；
 *   缺省或空白时自动回退至标准开局盘面。
 * - 自动防御 4 类真实野数据坑：
 *   1. 缺省 `binit` 回退标准开局；
 *   2. 按首步棋子阵营自动推断先手（红先/黑先）；
 *   3. 红上黑下倒置盘自动 180° 旋转纠正 `(x, y) -> (8 - x, 9 - y)`；
 *   4. 非标残局宽松加载盘面，但每步着法均经内核严格合法性校验（非法着法计入 `skippedMoves` 并安全截断该分支）。
 * - 支持 `[DhtmlXQ_movelist]` 主线、`[DhtmlXQ_move_A_B_C]` 变着树、以及 `[DhtmlXQ_comment0/N/A_B]`（`||` 自动转换行）。
 */
object DhtmlXq {
    private const val KINDS = "RNBAKABNRCCPPPPP"

    private val DETECT_RE = Regex("\\[DhtmlXQ(?:_[A-Za-z0-9_]+)?]", RegexOption.IGNORE_CASE)
    private val TAG_RE = Regex(
        "\\[DhtmlXQ_([A-Za-z0-9_]+)](.*?)\\[/DhtmlXQ_\\1]",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val MOVE_VAR_RE = Regex("^move_(\\d+)_(\\d+)_(\\d+)$", RegexOption.IGNORE_CASE)
    private val COMMENT_MAIN_RE = Regex("^comment(\\d+)$", RegexOption.IGNORE_CASE)
    private val COMMENT_VAR_RE = Regex("^comment(\\d+)_(\\d+)$", RegexOption.IGNORE_CASE)

    fun isDhtmlXq(text: String): Boolean = DETECT_RE.containsMatchIn(text)

    private data class RawMove(val x1: Int, val y1: Int, val x2: Int, val y2: Int)
    private data class VarSpec(val parentLine: Int, val replacePly: Int, val lineId: Int, val rawMoves: List<RawMove>)

    fun parse(text: String): GameTree {
        if (!isDhtmlXq(text)) throw FormatException("不是 DhtmlXQ / 东萍 UBB 棋谱")
        val tags = LinkedHashMap<String, String>()
        for (m in TAG_RE.findAll(text)) {
            val key = m.groupValues[1].lowercase()
            val value = m.groupValues[2].trim()
            if (key !in tags || value.isNotEmpty()) tags[key] = value
        }
        val rawBinit = tags["binit"]?.filter { it.isDigit() }.orEmpty()
        val rawMainMoves = parseMoveDigits(tags["movelist"].orEmpty())
        val variations = ArrayList<VarSpec>()
        for ((k, v) in tags) {
            val vm = MOVE_VAR_RE.matchEntire(k) ?: continue
            val parentLine = vm.groupValues[1].toIntOrNull() ?: continue
            val replacePly = vm.groupValues[2].toIntOrNull() ?: continue
            val lineId = vm.groupValues[3].toIntOrNull() ?: continue
            variations += VarSpec(parentLine, replacePly, lineId, parseMoveDigits(v))
        }

        if (rawBinit.isEmpty() && rawMainMoves.isEmpty() && variations.isEmpty()) {
            throw FormatException("DhtmlXQ 棋谱缺少着法与盘面信息")
        }

        // 1. 解析初始盘面（并探测是否红上黑下倒置）
        val (board, rotated) = parseInitialBoard(rawBinit)

        // 2. 推断先手：按主线首着棋子阵营推断，若无则默认红先
        val firstRaw = rawMainMoves.firstOrNull()
        val firstSide = inferFirstSide(board, firstRaw, rotated, tags)

        val startFen = boardToFen(board, firstSide)
        val tree = GameTree(startFen)
        applyHeaders(tree, tags)

        // 3. 构建主线并建立 lineId -> (ply -> GameNode) 映射
        val lineNodes = HashMap<Int, MutableMap<Int, GameNode>>()
        val mainMap = HashMap<Int, GameNode>()
        mainMap[0] = tree.root
        lineNodes[0] = mainMap

        var cur: GameNode? = tree.root
        for ((idx, rm) in rawMainMoves.withIndex()) {
            val parent = cur ?: break
            val mv = toMove(rm, rotated)
            if (mv != null && parent.position().isLegal(mv)) {
                val node = tree.addMove(parent, mv)
                mainMap[idx + 1] = node
                cur = node
            } else {
                tree.skippedMoves++
                cur = null
            }
        }

        // 4. 拓扑展开变着树 [DhtmlXQ_move_A_B_C]
        val pending = variations.toMutableList()
        var progressed = true
        while (pending.isNotEmpty() && progressed) {
            progressed = false
            val iter = pending.iterator()
            while (iter.hasNext()) {
                val spec = iter.next()
                val parentMap = lineNodes[spec.parentLine] ?: continue
                iter.remove()
                progressed = true
                val anchorPly = (spec.replacePly - 1).coerceAtLeast(0)
                val anchor = parentMap[anchorPly] ?: continue
                val varMap = HashMap<Int, GameNode>()
                for ((p, n) in parentMap) {
                    if (p <= anchorPly) varMap[p] = n
                }
                var vCur: GameNode? = anchor
                var stepPly = anchorPly + 1
                for (rm in spec.rawMoves) {
                    val parent = vCur ?: break
                    val mv = toMove(rm, rotated)
                    if (mv != null && parent.position().isLegal(mv)) {
                        val node = tree.addMove(parent, mv)
                        varMap[stepPly] = node
                        stepPly++
                        vCur = node
                    } else {
                        tree.skippedMoves++
                        vCur = null
                    }
                }
                lineNodes[spec.lineId] = varMap
            }
        }

        // 5. 挂载注解（支持 || 换行）
        for ((k, rawVal) in tags) {
            val clean = cleanComment(rawVal) ?: continue
            COMMENT_MAIN_RE.matchEntire(k)?.let { m ->
                val ply = m.groupValues[1].toIntOrNull() ?: return@let
                val node = if (ply == 0) tree.root else mainMap[ply]
                if (node != null) appendComment(node, clean)
                return@let
            }
            COMMENT_VAR_RE.matchEntire(k)?.let { m ->
                val a = m.groupValues[1].toIntOrNull() ?: return@let
                val b = m.groupValues[2].toIntOrNull() ?: return@let
                val node = lineNodes[a]?.get(b) ?: lineNodes[b]?.get(a)
                if (node != null) appendComment(node, clean)
            }
        }

        return tree
    }

    private fun parseInitialBoard(binitDigits: String): Pair<IntArray, Boolean> {
        if (binitDigits.length != 64) {
            return Position.startpos().board.copyOf() to false
        }
        val coords = Array(32) { i ->
            val x = binitDigits[i * 2] - '0'
            val y = binitDigits[i * 2 + 1] - '0'
            if (x in 0..8 && y in 0..9) x to y else null
        }
        val redKing = coords[4]
        val blackKing = coords[16 + 4]
        val upsideDown = when {
            redKing != null && blackKing != null -> redKing.second in 0..2 && blackKing.second in 7..9
            redKing != null -> redKing.second in 0..2
            blackKing != null -> blackKing.second in 7..9
            else -> false
        }
        val board = IntArray(90)
        for (sideIdx in 0..1) {
            val side = if (sideIdx == 0) Side.RED else Side.BLACK
            for (k in 0 until 16) {
                val xy = coords[sideIdx * 16 + k] ?: continue
                val x = if (upsideDown) 8 - xy.first else xy.first
                val y = if (upsideDown) 9 - xy.second else xy.second
                val sq = Square.of(x, 9 - y)
                val type = PieceType.fromFenChar(KINDS[k]) ?: continue
                board[sq] = Piece.of(side, type)
            }
        }
        return board to upsideDown
    }

    private fun inferFirstSide(
        board: IntArray,
        firstRaw: RawMove?,
        rotated: Boolean,
        tags: Map<String, String>,
    ): Side {
        if (firstRaw != null) {
            val mv = toMove(firstRaw, rotated)
            if (mv != null) {
                val p = board[mv.from]
                if (p != 0) return Piece.side(p)
            }
        }
        val firstNum = tags["firstnum"]?.trim()
        if (firstNum == "1") return Side.BLACK
        return Side.RED
    }

    private fun toMove(rm: RawMove, rotated: Boolean): Move? {
        val x1 = if (rotated) 8 - rm.x1 else rm.x1
        val y1 = if (rotated) 9 - rm.y1 else rm.y1
        val x2 = if (rotated) 8 - rm.x2 else rm.x2
        val y2 = if (rotated) 9 - rm.y2 else rm.y2
        if (x1 !in 0..8 || y1 !in 0..9 || x2 !in 0..8 || y2 !in 0..9) return null
        val from = Square.of(x1, 9 - y1)
        val to = Square.of(x2, 9 - y2)
        return if (from == to) null else Move(from, to)
    }

    private fun parseMoveDigits(raw: String): List<RawMove> {
        val digits = raw.filter { it.isDigit() }
        val count = digits.length / 4
        if (count == 0) return emptyList()
        val out = ArrayList<RawMove>(count)
        for (i in 0 until count) {
            val off = i * 4
            out += RawMove(
                x1 = digits[off] - '0',
                y1 = digits[off + 1] - '0',
                x2 = digits[off + 2] - '0',
                y2 = digits[off + 3] - '0',
            )
        }
        return out
    }

    private fun boardToFen(board: IntArray, side: Side): String {
        val sb = StringBuilder()
        for (rank in 9 downTo 0) {
            var empty = 0
            for (file in 0..8) {
                val p = board[Square.of(file, rank)]
                if (p == 0) empty++ else {
                    if (empty > 0) sb.append(empty)
                    empty = 0
                    sb.append(Piece.fenChar(p))
                }
            }
            if (empty > 0) sb.append(empty)
            if (rank > 0) sb.append('/')
        }
        sb.append(if (side == Side.RED) " w - - 0 1" else " b - - 0 1")
        return Fen.format(Fen.parse(sb.toString(), strict = false))
    }

    private fun applyHeaders(tree: GameTree, tags: Map<String, String>) {
        tags["title"]?.takeIf { it.isNotEmpty() }?.let { tree.headers["Title"] = it }
        tags["event"]?.takeIf { it.isNotEmpty() }?.let { tree.headers["Event"] = it }
        tags["red"]?.takeIf { it.isNotEmpty() }?.let { tree.headers["Red"] = it }
        tags["black"]?.takeIf { it.isNotEmpty() }?.let { tree.headers["Black"] = it }
        tags["date"]?.takeIf { it.isNotEmpty() }?.let { tree.headers["Date"] = it }
        tags["place"]?.takeIf { it.isNotEmpty() }?.let { tree.headers["Site"] = it }
        tags["open"]?.takeIf { it.isNotEmpty() }?.let { tree.headers["Opening"] = it }
        val res = tags["result"]?.trim().orEmpty()
        if (res.isNotEmpty()) {
            tree.headers["Result"] = when {
                res == "1-0" || res == "1" || res.contains("红胜") || res.contains("先胜") -> "1-0"
                res == "0-1" || res == "2" || res.contains("黑胜") || res.contains("后胜") -> "0-1"
                res == "1/2-1/2" || res == "3" || res.contains("和") -> "1/2-1/2"
                else -> res
            }
        }
    }

    private fun cleanComment(raw: String): String? {
        val cleaned = raw
            .replace("\r\n", "\n")
            .replace("||", "\n")
            .replace("<br>", "\n", ignoreCase = true)
            .replace("<br/>", "\n", ignoreCase = true)
            .trim()
        return cleaned.ifEmpty { null }
    }

    private fun appendComment(node: GameNode, text: String) {
        val cur = node.comment
        node.comment = if (cur.isNullOrBlank()) text else "$cur\n$text"
    }
}
