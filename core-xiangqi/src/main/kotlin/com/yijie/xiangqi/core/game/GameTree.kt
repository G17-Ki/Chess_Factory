package com.yijie.xiangqi.core.game

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position

/** 棋谱树节点：首个子节点为主变，其余为变着。 */
class GameNode internal constructor(
    val move: Move?,
    val parent: GameNode?,
    /** 中文记谱（在父局面下生成）。 */
    val chinese: String,
    /** 该节点（着法后）局面的 FEN。 */
    val fen: String,
) {
    val children: MutableList<GameNode> = ArrayList(1)
    var comment: String? = null
    val nags: MutableList<Int> = ArrayList(0)

    val ply: Int get() = if (parent == null) 0 else parent.ply + 1
    val isRoot: Boolean get() = parent == null
    val mainChild: GameNode? get() = children.firstOrNull()

    fun position(): Position = Fen.parse(fen, strict = false)

    /** 从根到本节点的着法路径。 */
    fun path(): List<GameNode> {
        val out = ArrayList<GameNode>()
        var n: GameNode? = this
        while (n != null && n.parent != null) {
            out += n
            n = n.parent
        }
        return out.asReversed()
    }

    fun movesFromRoot(): List<Move> = path().map { it.move!! }
}

/** 完整棋谱（含变着树、注释与头信息）。 */
class GameTree(val startFen: String = Position.START_FEN) {
    val headers: LinkedHashMap<String, String> = LinkedHashMap()
    /** 导入时因非法/损坏而被丢弃的着法数（其后续分支一并丢弃）。 */
    var skippedMoves: Int = 0
    val root: GameNode = GameNode(null, null, "", Fen.format(Fen.parse(startFen, strict = false)))

    var title: String?
        get() = headers["Title"] ?: headers["Event"]
        set(v) { if (v != null) headers["Title"] = v }

    /** 在 parent 之后追加着法（自动校验合法性，若已存在则返回已有节点）。 */
    fun addMove(parent: GameNode, move: Move): GameNode {
        parent.children.firstOrNull { it.move == move }?.let { return it }
        val pos = parent.position()
        require(pos.isLegal(move)) { "非法着法 ${move.uci} @ ${parent.fen}" }
        val cn = Notation.toChinese(pos, move)
        pos.makeMove(move)
        val node = GameNode(move, parent, cn, Fen.format(pos))
        parent.children += node
        return node
    }

    fun addMoveText(parent: GameNode, text: String): GameNode {
        val pos = parent.position()
        val m = Notation.parseAnyOrThrow(pos, text)
        return addMove(parent, m)
    }

    fun mainline(): List<GameNode> {
        val out = ArrayList<GameNode>()
        var n = root.mainChild
        while (n != null) {
            out += n
            n = n.mainChild
        }
        return out
    }

    fun mainlineMoves(): List<Move> = mainline().map { it.move!! }

    fun nodeCount(): Int {
        var c = 0
        fun walk(n: GameNode) {
            c++
            n.children.forEach { walk(it) }
        }
        walk(root)
        return c - 1
    }

    /** 所有从根到叶的完整变化。 */
    fun allLines(): List<List<GameNode>> {
        val out = ArrayList<List<GameNode>>()
        fun walk(n: GameNode, acc: MutableList<GameNode>) {
            if (n.children.isEmpty()) {
                if (acc.isNotEmpty()) out += acc.toList()
                return
            }
            for (c in n.children) {
                acc += c
                walk(c, acc)
                acc.removeAt(acc.size - 1)
            }
        }
        walk(root, ArrayList())
        return out
    }

    val result: String get() = headers["Result"] ?: "*"

    companion object {
        fun fromMoves(startFen: String, moves: List<Move>): GameTree {
            val t = GameTree(startFen)
            var n = t.root
            for (m in moves) n = t.addMove(n, m)
            return t
        }
    }
}
