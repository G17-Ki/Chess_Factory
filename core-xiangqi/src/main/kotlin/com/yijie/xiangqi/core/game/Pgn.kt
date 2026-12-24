package com.yijie.xiangqi.core.game

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side

class PgnException(msg: String) : IllegalArgumentException(msg)

/**
 * 中国象棋 PGN 读写：支持 ICCS（H2-E2）、UCI（h2e2）、中文纵线、WXF 着法，
 * 支持 {注释}、; 行注释、(变着) 嵌套、$NAG、!? 标注、多局文件。
 */
object Pgn {
    private sealed class Tok {
        data class Tag(val key: String, val value: String) : Tok()
        data class Text(val s: String) : Tok()
        data class Comment(val s: String) : Tok()
        data object Open : Tok()
        data object Close : Tok()
    }

    private val TAG_RE = Regex("^\\[\\s*(\\w+)\\s+\"(.*)\"\\s*]$")
    private val MOVE_NO_RE = Regex("^\\d+\\s*[.．、]+")
    private val RESULT_TOKENS = setOf("1-0", "0-1", "1/2-1/2", "½-½", "*", "红胜", "黑胜", "和棋", "红方胜", "黑方胜")

    private fun tokenize(text: String): List<Tok> {
        val out = ArrayList<Tok>()
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            when {
                c.isWhitespace() || c == '\uFEFF' -> i++
                c == '[' -> {
                    val end = text.indexOf(']', i)
                    if (end < 0) throw PgnException("标签未闭合")
                    val raw = text.substring(i, end + 1)
                    val m = TAG_RE.matchEntire(raw.trim())
                    if (m != null) out += Tok.Tag(m.groupValues[1], m.groupValues[2].replace("\\\"", "\""))
                    i = end + 1
                }
                c == '{' -> {
                    val end = text.indexOf('}', i)
                    if (end < 0) throw PgnException("注释未闭合")
                    out += Tok.Comment(text.substring(i + 1, end).trim())
                    i = end + 1
                }
                c == ';' -> {
                    val end = text.indexOf('\n', i).let { if (it < 0) n else it }
                    out += Tok.Comment(text.substring(i + 1, end).trim())
                    i = end
                }
                c == '(' || c == '（' -> { out += Tok.Open; i++ }
                c == ')' || c == '）' -> { out += Tok.Close; i++ }
                else -> {
                    val sb = StringBuilder()
                    while (i < n) {
                        val d = text[i]
                        if (d.isWhitespace() || d == '{' || d == '(' || d == ')' || d == '（' || d == '）' || d == '[' || d == ';') break
                        sb.append(d)
                        i++
                    }
                    out += Tok.Text(sb.toString())
                }
            }
        }
        return out
    }

    /** 解析单个或多个对局。 */
    fun parseAll(text: String): List<GameTree> {
        val toks = tokenize(text)
        val games = ArrayList<GameTree>()
        var idx = 0
        while (idx < toks.size) {
            if (games.isNotEmpty() && toks[idx] !is Tok.Tag) {
                // 对局结束后的尾随文字（网址、分隔线等）忽略至下一个标签
                while (idx < toks.size && toks[idx] !is Tok.Tag) idx++
                if (idx >= toks.size) break
            }
            val (game, next) = parseGame(toks, idx)
            if (game != null) games += game
            if (next <= idx) break
            idx = next
        }
        return games
    }

    fun parse(text: String): GameTree = parseAll(text).firstOrNull() ?: throw PgnException("未找到对局")

    private fun parseGame(toks: List<Tok>, start: Int): Pair<GameTree?, Int> {
        var i = start
        val headers = LinkedHashMap<String, String>()
        while (i < toks.size && toks[i] is Tok.Tag) {
            val t = toks[i] as Tok.Tag
            headers[t.key] = t.value
            i++
        }
        val fen = headers["FEN"]?.takeIf { it.isNotBlank() } ?: Position.START_FEN
        val tree = GameTree(Fen.format(Fen.parse(fen, strict = false)))
        tree.headers.putAll(headers)
        var current = tree.root
        val stack = ArrayDeque<GameNode>() // 进入变着前的“当前节点”
        var sawAnything = headers.isNotEmpty()
        loop@ while (i < toks.size) {
            when (val t = toks[i]) {
                is Tok.Tag -> {
                    if (sawAnything && stack.isEmpty()) break@loop // 下一局开始
                    i++
                }
                is Tok.Comment -> {
                    if (current.isRoot && current.comment == null) current.comment = t.s
                    else current.comment = listOfNotNull(current.comment, t.s).joinToString("\n")
                    i++
                }
                Tok.Open -> {
                    stack.addLast(current)
                    current = current.parent ?: throw PgnException("变着位置非法")
                    i++
                }
                Tok.Close -> {
                    current = stack.removeLastOrNull() ?: throw PgnException("变着括号不匹配")
                    i++
                }
                is Tok.Text -> {
                    var s = t.s
                    i++
                    if (s in RESULT_TOKENS) {
                        if (stack.isEmpty()) {
                            tree.headers.putIfAbsent("Result", normalizeResult(s))
                            break@loop
                        }
                        continue@loop
                    }
                    s = s.replace(MOVE_NO_RE, "")
                    if (s.isEmpty() || s.all { it == '.' || it == '…' }) continue@loop
                    if (s.startsWith("$")) {
                        s.drop(1).toIntOrNull()?.let { current.nags += it }
                        continue@loop
                    }
                    if (s.all { it in "!?" }) {
                        nagOf(s)?.let { current.nags += it }
                        continue@loop
                    }
                    val suffix = s.takeLastWhile { it in "!?+#" }
                    val core = s.dropLast(suffix.length)
                    val pos = current.position()
                    val mv = Notation.parseAny(pos, core)
                        ?: throw PgnException("第 ${current.ply + 1} 手无法解析的着法 \"$core\" @ ${current.fen}")
                    current = tree.addMove(current, mv)
                    sawAnything = true
                    nagOf(suffix.filter { it in "!?" })?.let { current.nags += it }
                }
            }
        }
        if (!sawAnything && tree.root.children.isEmpty()) return null to i
        return tree to i
    }

    private fun nagOf(s: String): Int? = when (s) {
        "!" -> 1
        "?" -> 2
        "!!" -> 3
        "??" -> 4
        "!?" -> 5
        "?!" -> 6
        else -> null
    }

    private fun normalizeResult(s: String): String = when (s) {
        "红胜", "红方胜" -> "1-0"
        "黑胜", "黑方胜" -> "0-1"
        "和棋", "½-½" -> "1/2-1/2"
        else -> s
    }

    enum class MoveFormat { ICCS, CHINESE, UCI }

    /** 导出 PGN（含变着与注释）。 */
    fun write(tree: GameTree, format: MoveFormat = MoveFormat.ICCS): String = buildString {
        val headers = LinkedHashMap(tree.headers)
        headers.putIfAbsent("Game", "Chinese Chess")
        headers["Format"] = when (format) { MoveFormat.ICCS -> "ICCS"; MoveFormat.CHINESE -> "Chinese"; MoveFormat.UCI -> "UCI" }
        if (tree.startFen != Fen.format(Position.startpos())) headers["FEN"] = tree.startFen
        headers.putIfAbsent("Result", "*")
        for ((k, v) in headers) append('[').append(k).append(" \"").append(v.replace("\"", "\\\"")).append("\"]\n")
        append('\n')
        tree.root.comment?.let { append('{').append(escapeComment(it)).append("} ") }
        writeLine(this, tree.root, format, true)
        append(headers["Result"])
        append('\n')
    }

    private fun moveText(n: GameNode, format: MoveFormat): String = when (format) {
        MoveFormat.ICCS -> n.move!!.iccs
        MoveFormat.UCI -> n.move!!.uci
        MoveFormat.CHINESE -> n.chinese
    }

    private fun writeLine(sb: StringBuilder, from: GameNode, format: MoveFormat, forceNumber: Boolean) {
        var node = from
        var needNumber = forceNumber
        while (node.children.isNotEmpty()) {
            val main = node.children[0]
            writeMove(sb, main, format, needNumber)
            needNumber = false
            for (alt in node.children.drop(1)) {
                sb.append("( ")
                writeMove(sb, alt, format, true)
                writeLine(sb, alt, format, true)
                sb.append(") ")
                needNumber = true
            }
            node = main
        }
    }

    private fun writeMove(sb: StringBuilder, n: GameNode, format: MoveFormat, forceNumber: Boolean) {
        val parentPos = n.parent!!.position()
        val moveNo = parentPos.fullmoveNumber
        if (parentPos.sideToMove == Side.RED) sb.append(moveNo).append(". ")
        else if (forceNumber) sb.append(moveNo).append("... ")
        sb.append(moveText(n, format))
        for (nag in n.nags) sb.append(" $").append(nag)
        sb.append(' ')
        n.comment?.let { sb.append('{').append(escapeComment(it)).append("} ") }
    }

    private fun escapeComment(c: String) = c.replace('{', '｛').replace('}', '｝')
}
