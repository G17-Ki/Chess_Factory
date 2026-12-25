package com.yijie.xiangqi.ui.screens.study

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.game.GameNode
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.core.game.Pgn
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.MasterGame
import com.yijie.xiangqi.data.user.PersonalGameSources
import com.yijie.xiangqi.data.user.UserGameEntity

/**
 * 变着：挂在主线第 [ply] 步之后（即替代主线第 ply+1 步），[moves] 自该局面起。
 */
data class StudyVariation(val ply: Int, val moves: List<Move>, val label: String)

/** 打谱台里打开的一盘棋（主线 + 变着 + 注释 + 来源信息）。所有着法均已经过规则内核校验。 */
data class StudyGame(
    /** 唯一键："master:12" / "user:3" / "line:…"。 */
    val key: String,
    val title: String,
    val subtitle: String,
    val startFen: String,
    val moves: List<Move>,
    val result: String = "*",
    val masterId: Long? = null,
    val userGameId: Long? = null,
    val userSide: Side? = null,
    /** 知识库预计算的红方评估（长度 = moves + 1），无需引擎即可画胜率曲线。 */
    val presetEvals: List<Int>? = null,
    /** 知识库标注的胜负手 ply（0 = 无）。 */
    val presetTurningPly: Int = 0,
    /** ply → 注释（0 = 开局前的总评）。 */
    val comments: Map<Int, String> = emptyMap(),
    /** ply → 该处的变着。 */
    val variations: Map<Int, List<StudyVariation>> = emptyMap(),
    /** 已保存的复盘 JSON（用户对局）。 */
    val storedAnalysis: String? = null,
    /** 开局体系 id（名局）。 */
    val systemId: String? = null,
    /** 双方棋手名（供新中式战报分享图展示，可一键隐藏）。 */
    val redName: String? = null,
    val blackName: String? = null,
    /** 对局来源标记（用于防污染隔离：仅个人实战与外部导入对局允许“记为我的对局”）。 */
    val source: String? = null,
) {
    val startPosition: Position get() = Fen.parse(startFen, strict = false)
    val uciMoves: List<String> get() = moves.map { it.uci }

    /** 是否为可显性认领为「我的对局」的个人/导入棋谱（严禁名局库、课程与打谱研究混入）。 */
    val canClaimAsMine: Boolean
        get() = userGameId != null && masterId == null && source != null && PersonalGameSources.isPersonal(source)

    companion object {
        fun fromMaster(g: MasterGame): StudyGame {
            val s = g.summary
            val evals = g.evals.takeIf { it.size == g.moves.size + 1 }
            return StudyGame(
                key = "master:${s.id}",
                title = s.title,
                subtitle = listOf("${s.red} 对 ${s.black}", resultLabel(s.result), s.event.ifBlank { s.source }, s.date)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                startFen = g.startFen,
                moves = g.moves,
                result = s.result,
                masterId = s.id,
                presetEvals = evals,
                presetTurningPly = s.turningPly.takeIf { it in 1..g.moves.size } ?: 0,
                systemId = s.systemId,
                redName = s.red.ifBlank { null },
                blackName = s.black.ifBlank { null },
                source = "master",
            )
        }

        fun fromUser(e: UserGameEntity): StudyGame {
            val mainline = e.moves.split(' ').filter { it.isNotEmpty() }.map { Move.parse(it) }
            // 有 PGN 时取其变着与注释（主线须与存档一致，否则忽略 PGN）
            val tree = e.pgn?.let { p -> runCatching { Pgn.parseAll(p).firstOrNull() }.getOrNull() }
                ?.takeIf { it.mainlineMoves() == mainline && sameStart(it.root.fen, e.startFen) }
            val (comments, variations) = tree?.let { annotations(it) } ?: (emptyMap<Int, String>() to emptyMap())
            return StudyGame(
                key = "user:${e.id}",
                title = e.title,
                subtitle = listOf(
                    listOf(e.red, e.black).filter { it.isNotBlank() }.joinToString(" 对 "),
                    resultLabel(e.result),
                    sourceLabel(e.source),
                    e.performance?.let { "表现 $it" }.orEmpty(),
                ).filter { it.isNotBlank() }.joinToString(" · "),
                startFen = e.startFen,
                moves = mainline,
                result = e.result,
                userGameId = e.id,
                userSide = when (e.userSide) { "red" -> Side.RED; "black" -> Side.BLACK; else -> null },
                comments = comments,
                variations = variations,
                storedAnalysis = e.analysisJson,
                redName = e.red.ifBlank { null },
                blackName = e.black.ifBlank { null },
                source = e.source,
            )
        }

        /** 由导入的棋谱树构造（含变着与注释）；[userGameId] 为已存入“我的棋谱”的 id。 */
        fun fromTree(t: GameTree, userGameId: Long?, fallbackTitle: String): StudyGame {
            val h = t.headers
            val red = h["Red"].orEmpty()
            val black = h["Black"].orEmpty()
            val title = h["Event"]?.takeIf { it.isNotBlank() }
                ?: if (red.isNotBlank() || black.isNotBlank()) "$red 对 $black" else fallbackTitle
            val (comments, variations) = annotations(t)
            return StudyGame(
                key = userGameId?.let { "user:$it" } ?: "tree:${t.root.fen}:${t.mainlineMoves().joinToString("") { it.uci }}",
                title = title,
                subtitle = listOf(
                    listOf(red, black).filter { it.isNotBlank() }.joinToString(" 对 "),
                    resultLabel(t.result),
                    h["Date"].orEmpty(),
                    "导入",
                ).filter { it.isNotBlank() }.joinToString(" · "),
                startFen = t.root.fen,
                moves = t.mainlineMoves(),
                result = t.result,
                userGameId = userGameId,
                comments = comments,
                variations = variations,
                redName = red.ifBlank { null },
                blackName = black.ifBlank { null },
                source = if (userGameId != null) "import" else null,
            )
        }

        /** 任意着法序列（跨页跳转、单局面导入）。非法着法之后的部分被截断。 */
        fun fromLine(
            startFen: String,
            uci: List<String>,
            title: String,
            userSide: Side? = null,
            redName: String? = null,
            blackName: String? = null,
        ): StudyGame {
            val pos = Fen.parse(startFen, strict = false)
            val legal = ArrayList<Move>(uci.size)
            for (s in uci) {
                val m = Move.parseOrNull(s) ?: break
                if (!pos.isLegal(m)) break
                pos.makeMove(m)
                legal += m
            }
            val fen = Fen.format(Fen.parse(startFen, strict = false))
            val players = listOfNotNull(redName?.takeIf { it.isNotBlank() }, blackName?.takeIf { it.isNotBlank() })
                .takeIf { it.size == 2 }
                ?.let { "${it[0]} vs ${it[1]} · " }
                .orEmpty()
            return StudyGame(
                key = "line:$fen:${legal.joinToString("") { it.uci }}",
                title = title.ifBlank { if (legal.isEmpty()) "自由摆谱" else "着法序列" },
                subtitle = if (legal.isEmpty()) "从该局面自由走子研究" else "${players}共 ${legal.size} 步",
                startFen = fen,
                moves = legal,
                userSide = userSide,
                redName = redName,
                blackName = blackName,
            )
        }

        /** 视频课程的一条逐着变化（[v] 为 null 时为该讲的空白棋盘，便于边看视频边摆）。 */
        fun fromCourse(lesson: CourseLesson, v: CourseVariation?): StudyGame {
            if (v == null) {
                val start = Fen.format(Position.startpos())
                return StudyGame(
                    key = "course:${lesson.id}",
                    title = "第${lesson.number}讲 ${lesson.title}",
                    subtitle = "${lesson.course} · ${lesson.chapter}",
                    startFen = start,
                    moves = emptyList(),
                    source = "course",
                )
            }
            val line = v.line
            val pos = Fen.parse(line.startFen, strict = false)
            val legal = ArrayList<Move>(line.moves.size)
            for (m in line.moves) { if (!pos.isLegal(m)) break; pos.makeMove(m); legal += m }
            val comments = HashMap<Int, String>()
            line.comments.forEachIndexed { i, c -> if (!c.isNullOrBlank() && i < legal.size) comments[i + 1] = c.trim() }
            return StudyGame(
                key = "course:${lesson.id}:${v.id}",
                title = "第${lesson.number}讲 ${v.title}",
                subtitle = "${lesson.course} · ${lesson.title}",
                startFen = Fen.format(Fen.parse(line.startFen, strict = false)),
                moves = legal,
                comments = comments,
                systemId = line.systemId,
                source = "course",
            )
        }

        /** 取出主线上的注释与变着。 */
        fun annotations(t: GameTree): Pair<Map<Int, String>, Map<Int, List<StudyVariation>>> {
            val comments = HashMap<Int, String>()
            val variations = HashMap<Int, List<StudyVariation>>()
            var node: GameNode = t.root
            var ply = 0
            while (true) {
                node.comment?.trim()?.takeIf { it.isNotEmpty() }?.let { comments[ply] = it }
                if (node.children.size > 1) {
                    val pos = node.position()
                    variations[ply] = node.children.drop(1).map { child ->
                        val line = ArrayList<Move>()
                        var c: GameNode? = child
                        while (c != null) { line += c.move!!; c = c.mainChild }
                        StudyVariation(ply, line, Notation.lineToChinese(pos, line.take(3)).joinToString(" "))
                    }
                }
                node = node.mainChild ?: break
                ply++
            }
            return comments to variations
        }

        fun resultLabel(r: String): String = when (r) {
            "1-0" -> "红胜"
            "0-1" -> "黑胜"
            "1/2-1/2" -> "和棋"
            else -> ""
        }

        fun sourceLabel(s: String): String = when (s) {
            "sparring" -> "陪练"
            "exam" -> "考核"
            "import" -> "导入"
            "paste" -> "粘贴导入"
            "clipboard" -> "剪贴板导入"
            "share_link" -> "分享链接"
            "file" -> "文件导入"
            "master" -> "名局"
            "study" -> "打谱"
            else -> if (s.startsWith("pack:")) "主题包" else s
        }

        private fun sameStart(a: String, b: String): Boolean =
            runCatching { Fen.format(Fen.parse(a, strict = false)) == Fen.format(Fen.parse(b, strict = false)) }.getOrDefault(false)
    }
}
