package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.TerminalStatus
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.training.opening.BookEdgeRow
import com.yijie.xiangqi.training.opening.BookPositionRow
import com.yijie.xiangqi.training.opening.OpeningGraph
import com.yijie.xiangqi.training.opening.OpeningSource
import com.yijie.xiangqi.training.traps.HumanMove
import com.yijie.xiangqi.training.traps.MinedTrap
import com.yijie.xiangqi.training.traps.TrapMiner

data class TrapRow(
    val systemId: String,
    val name: String,
    val setup: List<Move>,
    val setupFen: String,
    val trap: MinedTrap,
    val freq: DoubleArray,
    val explanation: String,
    val source: String,
)

data class PuzzleRow(
    val fen: String,
    val solution: List<Move>,
    val kind: String,
    val themes: List<String>,
    val rating: Int,
    val gapCp: Int,
    val source: String,
    val title: String,
    val explanation: String,
    val mate: Int?,
)

data class EndgameRow(
    val fen: String,
    val title: String,
    val category: String,
    val goal: String,
    val difficulty: Int,
    val evalCp: Int,
    val mate: Int?,
    val pv: List<Move>,
    val source: String,
)

data class GameRow(val game: CorpusGame, val systemId: String, val evalsRed: List<Int>, val turningPly: Int)

data class LineRow(
    val systemId: String,
    val name: String,
    val startFen: String,
    val moves: List<Move>,
    val kind: String,
    val source: String,
    val games: Int,
    val parentIndex: Int?,
    val comments: List<String?>,
    val preset: String?,
    val explanation: String?,
)

/** 内存 DAG 作为 [OpeningSource]（供 OpeningGraph / 陷阱挖掘使用）。 */
class DagSource(nodes: Map<Long, BookNode>, edges: List<BookEdge>) : OpeningSource {
    private val pos = nodes.mapValues { (_, n) -> BookPositionRow(n.key, n.fen, n.evalRed, n.wdlRed, n.depth, n.best, n.games) }
    private val out = edges.groupBy { it.fromKey }.mapValues { (_, l) ->
        l.map { BookEdgeRow(it.fromKey, it.toKey, it.move.uci, it.acc.name, it.acc.eco, it.acc.total, it.pct, it.cpLoss, it.systemId) }
    }
    override fun position(key: Long) = pos[key]
    override fun edges(fromKey: Long) = out[fromKey] ?: emptyList()
}

class Miners(private val pool: EnginePool, private val cfg: PipelineConfig, private val stats: Stats) {
    private val evalLimit = SearchLimit(depth = cfg.evalDepth)
    private val verifyLimit = SearchLimit(depth = cfg.verifyDepth)

    // ------------------------------------------------------------------ 开局评估
    suspend fun evaluateBook(nodes: Map<Long, BookNode>, edges: List<BookEdge>) {
        pool.map(nodes.values.toList(), "评估开局结点 depth ${cfg.evalDepth}") { n ->
            val r = pool.search(n.fen, evalLimit, 1)
            val p = Fen.parse(n.fen, strict = false)
            n.evalRed = GameAnalyzer.clampCp(r.redCp())
            n.wdlRed = r.redWdl()?.let { intArrayOf(it.win, it.draw, it.loss) }
            n.depth = r.best?.depth ?: 0
            n.best = r.bestMove?.takeIf { b -> Move.parseOrNull(b)?.let(p::isLegal) == true }
        }
        for (e in edges) {
            val f = nodes[e.fromKey] ?: continue
            val t = nodes[e.toKey] ?: continue
            val a = f.evalRed ?: continue
            val b = t.evalRed ?: continue
            val redToMove = f.fen.split(' ').getOrNull(1) != "b"
            e.cpLoss = (if (redToMove) a - b else b - a).coerceAtLeast(0)
        }
    }

    // ------------------------------------------------------------------ 陷阱
    /**
     * 开局库陷阱挖掘。诱着候选有两类：
     * (1) 实战频次诱着：人类占比 ≥ 4%（≥ 3 局）且深度 evalDepth 评估损失 ≥ 180cp；
     * (2) 贪吃诱着：人类实战中“没人走”的吃子着（高手识破，但业余棋手常上当），粗筛损失 ≥ 180cp。
     * 两类都必须通过 TrapMiner 在复核深度下的完整判定（骤降 ≥ 250cp + 唯一惩罚着领先 ≥ 150cp）。
     */
    suspend fun mineBookTraps(nodes: Map<Long, BookNode>, edges: List<BookEdge>, seedKeys: Set<Long> = emptySet()): List<TrapRow> {
        val graph = OpeningGraph(DagSource(nodes, edges))
        val byFrom = edges.groupBy { it.fromKey }
        val minNodeGames = if (cfg.quick) 5 else 20
        val cands = byFrom.filter { (k, _) -> (nodes[k]?.games ?: 0) >= minNodeGames && (nodes[k]?.ply ?: 99) <= 28 }.keys.toList()
        stats.put("traps", "开局候选结点（≥ $minNodeGames 局）", cands.size)
        val names = edgeNameIndex(nodes, edges)
        val scanLimit = SearchLimit(depth = maxOf(8, cfg.evalDepth - 2))
        val rows = pool.map(cands, "陷阱挖掘 depth ${cfg.verifyDepth}") { key ->
            val path = conventionalOrientation(BookBuilder.actualPath(nodes, key), seedKeys)
            val p = Position.startpos().also { q -> path.forEach { q.makeMove(it) } }
            val lk = graph.lookup(p) ?: return@map emptyList<TrapRow>()
            val evalV = nodes[key]?.evalRed?.let { if (p.sideToMove == Side.RED) it else -it } ?: return@map emptyList<TrapRow>()
            if (evalV < -150) return@map emptyList<TrapRow>()
            val book = lk.moves.map { HumanMove(it.move, it.games, it.pct) }
            val baitBook = lk.moves.filter { it.pct >= 4.0 && it.games >= 3 && (it.cpLoss ?: 0) >= 180 }.map { it.move }.toSet()
            val bookMoves = lk.moves.map { it.move }.toSet()
            val greedy = ArrayList<HumanMove>()
            for (m in p.legalMoves()) {
                if (m in bookMoves || p[m.to] == 0) continue
                val q = p.copy().also { it.makeMove(m) }
                if (q.terminalStatus() != null) continue
                val r = pool.search(Fen.format(q), scanLimit, 1)
                val after = -(r.best?.score?.toCp()?.let(GameAnalyzer::clampCp) ?: continue)
                if (evalV - after >= 180) greedy += HumanMove(m, 0, 0.0)
            }
            if (baitBook.isEmpty() && greedy.isEmpty()) return@map emptyList<TrapRow>()
            val miner = TrapMiner(pool.searcher, verifyLimit, minBaitPct = 0.0)
            val considered = book.filter { it.move in baitBook || it.pct >= 8.0 } + greedy
            miner.examine(p, considered).filter { t ->
                if (t.bait in baitBook) return@filter true
                if (greedy.none { g -> g.move == t.bait }) return@filter false
                // “看似白吃”：吃子后对方不能立即在该格反吃，惩罚来自更深的战术而非简单兑换
                val afterBait = p.copy().also { it.makeMove(t.bait) }
                afterBait.legalMoves().none { it.to == t.bait.to }
            }.map { t ->
                val isGreedy = t.bait !in bookMoves
                val freq = DoubleArray(5) { i ->
                    val r = Rank.entries[i]
                    if (!isGreedy) graph.rankFrequencies(lk, r)[t.bait] ?: 0.0
                    else greedFrequency(p, t.bait, r)
                }
                val opening = names(path)
                val baitCn = Notation.toChinese(p, t.bait)
                TrapRow(
                    systemId = nodes[key]?.systemId ?: "qita",
                    name = "$opening · ${if (isGreedy) "贪吃" else "诱着"}$baitCn",
                    setup = path, setupFen = Fen.format(p), trap = t, freq = freq,
                    explanation = explainTrap(p, t),
                    source = if (isGreedy) "开局库贪吃诱着挖掘（${lk.games} 局）" else "开局库频次挖掘（${lk.games} 局）",
                )
            }
        }.flatten()
        // 每个体系保留最具实战价值的若干条：遭遇率 × 损失 × 唯一性
        val perSystem = if (cfg.quick) 20 else 140
        return dedupeTraps(rows)
            .groupBy { it.systemId }
            .flatMap { (_, l) -> l.sortedByDescending { it.freq[1] * it.trap.cpDrop * minOf(it.trap.uniquenessGap, 600) }.take(perSystem) }
            .sortedByDescending { it.freq[1] * it.trap.cpDrop }
    }

    /**
     * 贪吃诱着在各段位的上当率估计：与陪练模型一致——失误基率 b_r × 吃子“自然度”（吃大子更诱人），
     * 业5 约 15~22%，业9 约 2~3%。
     */
    private fun greedFrequency(p: Position, m: Move, r: Rank): Double {
        val victim = Piece.type(p[m.to])
        val lure = when (victim) {
            PieceType.ROOK -> 1.0
            PieceType.HORSE, PieceType.CANNON -> 0.85
            PieceType.PAWN -> 0.55
            else -> 0.45
        }
        val check = if (p.givesCheck(m)) 0.1 else 0.0
        return (r.blunderBase * (lure + check)).coerceAtMost(1.0)
    }

    /** 名家整理的布局陷阱谱（XQF）：沿主线找到第一步大损失着，并用陷阱判定复核。 */
    suspend fun mineCuratedTraps(games: List<CorpusGame>, graph: OpeningGraph?): List<TrapRow> {
        val rows = pool.map(games, "布局陷阱谱复核") { g -> curatedTrap(g, graph) }.filterNotNull()
        return dedupeTraps(rows)
    }

    private suspend fun curatedTrap(g: CorpusGame, graph: OpeningGraph?): TrapRow? {
        if (g.moves.size < 6 || !g.isStandardStart) return null
        val p = Fen.parse(g.startFen, strict = false)
        val positions = ArrayList<Position>()
        positions += p.copy()
        for (m in g.moves.take(48)) { p.makeMove(m); positions += p.copy() }
        val evals = positions.map { q -> if (q.terminalStatus() != null) null else pool.search(Fen.format(q), evalLimit, 1).best?.score?.toCp()?.let(GameAnalyzer::clampCp) }
        for (i in 3 until positions.size - 1) {
            val before = evals[i] ?: continue
            val after = evals[i + 1]?.let { -it } ?: continue
            if (before < -150 || before - after < 250) continue
            val v = positions[i]
            val bait = g.moves[i]
            val lk = graph?.lookup(v)
            val bm = lk?.moves?.firstOrNull { it.move == bait }
            val miner = TrapMiner(pool.searcher, verifyLimit, minBaitPct = 0.0)
            val t = miner.examine(v, listOf(HumanMove(bait, bm?.games ?: 0, bm?.pct ?: 0.0))).firstOrNull() ?: return null
            // 不中招预案：引擎首选
            val rv = pool.search(Fen.format(v), verifyLimit, 1)
            val safe = rv.bestMove?.let(Move::parseOrNull)?.takeIf { it != bait && v.isLegal(it) }
            val fixed = if (t.safeMove == null && safe != null) {
                val after2 = v.copy().also { it.makeMove(safe) }
                val plan = pool.search(Fen.format(after2), verifyLimit, 1).best?.pv.orEmpty().mapNotNull(Move::parseOrNull)
                t.copy(safeMove = safe, safePlan = TrapMiner.legalPrefix(after2, plan).take(8))
            } else t
            val freq = DoubleArray(5) { k -> lk?.let { graph.rankFrequencies(it, Rank.entries[k])[bait] } ?: 0.0 }
            val sys = if (g.isStandardStart) BookBuilder.systemOf(g.moves) else "qita"
            return TrapRow(sys, cleanTitle(g.title), g.moves.take(i), Fen.format(v), fixed, freq, explainTrap(v, fixed), "${g.category.substringAfterLast('/')}（名家陷阱谱）")
        }
        return null
    }

    private fun dedupeTraps(rows: List<TrapRow>): List<TrapRow> {
        val seen = HashSet<String>()
        return rows.filter { r ->
            val p = Fen.parse(r.setupFen, strict = false)
            seen.add("${p.canonicalKey}:${canonicalMove(p, r.trap.bait).uci}")
        }
    }

    private fun explainTrap(v: Position, t: MinedTrap): String {
        val baitCn = Notation.toChinese(v, t.bait)
        val afterBait = v.copy().also { it.makeMove(t.bait) }
        val refCn = Notation.toChinese(afterBait, t.refutation)
        val ex = MotifExplainer.explain(afterBait, t.refutation, EngineContext(
            evalBeforeCp = -t.evalSetupCp, evalAfterCp = -t.evalAfterRefutationCp,
            pvAfter = t.followup,
        ))
        val follow = Notation.lineToChinese(afterBait.copy().also { it.makeMove(t.refutation) }, t.followup.take(4)).joinToString(" ")
        val trapper = if (t.trapper == Side.RED) "红方" else "黑方"
        val safe = t.safeMove?.let { "；稳妥应法是${Notation.toChinese(v, it)}" } ?: ""
        val lure = when {
            t.baitPct > 0 -> "实战占比 ${"%.0f".format(t.baitPct)}%"
            v[t.bait.to] != 0 -> "看似白吃一子"
            else -> "看似自然的一步"
        }
        val head = "${trapper}设伏：对方若走$baitCn（$lure），即遭$refCn 痛击，局面约损失 ${t.cpDrop} 分（惩罚着领先次选 ${t.uniquenessGap} 分）。"
        val body = ex.text.trim().let { if (it.isEmpty() || it.endsWith("。")) it else "$it。" }
        val tail = if (follow.isNotEmpty() && "后续" !in body) "后续：$follow。" else ""
        return (head + body + tail + safe.removePrefix("；").let { if (it.isEmpty()) "" else "稳妥应法：${it.removePrefix("稳妥应法是")}。" }).replace("。。", "。")
    }

    private fun edgeNameIndex(nodes: Map<Long, BookNode>, edges: List<BookEdge>): (List<Move>) -> String {
        val nameOf = HashMap<Pair<Long, Int>, String>()
        for (e in edges) e.acc.name?.let { nameOf[e.fromKey to e.move.packed] = it }
        return { path ->
            val p = Position.startpos()
            var last = "开局"
            for (m in path) {
                nameOf[p.canonicalKey to canonicalMove(p, m).packed]?.let { last = it }
                p.makeMove(m)
            }
            last
        }
    }

    // ------------------------------------------------------------------ 习题
    /** 战术题：逐步要求唯一最佳（领先次佳 ≥ minGap），解法为引擎确认的序列。 */
    suspend fun verifyTactic(start: Position, minGap: Int = 100, maxSolver: Int = 4, minEval: Int = 150): Triple<List<Move>, Int, Int>? {
        if (start.terminalStatus() != null) return null
        val p = start.copy()
        val sol = ArrayList<Move>()
        var firstGap = 0
        var finalEval = 0
        var solver = 0
        while (solver < maxSolver) {
            val n = p.legalMoves().size
            if (n == 0) break
            val r = pool.search(Fen.format(p), verifyLimit, minOf(2, n))
            val b = r.best ?: break
            val s1 = GameAnalyzer.clampCp(b.score.toCp())
            val s2 = if (r.lines.size >= 2) GameAnalyzer.clampCp(r.lines[1].score.toCp()) else -2000
            val gap = s1 - s2
            if (solver == 0) {
                if (s1 < minEval || gap < minGap) return null
                firstGap = gap
            } else if (gap < minGap && b.score.mate == null) break
            val m = b.move?.let(Move::parseOrNull)?.takeIf(p::isLegal) ?: break
            p.makeMove(m); sol += m; solver++
            finalEval = s1
            if (p.terminalStatus() != null) break
            val rr = pool.search(Fen.format(p), verifyLimit, 1)
            val reply = rr.bestMove?.let(Move::parseOrNull)?.takeIf(p::isLegal) ?: break
            p.makeMove(reply); sol += reply
            if (p.terminalStatus() != null) break
        }
        while (sol.size % 2 == 0 && sol.isNotEmpty()) sol.removeAt(sol.size - 1)
        if (sol.isEmpty()) return null
        return Triple(sol, firstGap, finalEval)
    }

    /** 杀法题：走子方 maxMate 步内强制将死，按引擎最佳攻防走到将死为止。 */
    suspend fun verifyMate(start: Position, maxMate: Int): Pair<List<Move>, Int>? {
        if (start.terminalStatus() != null) return null
        val r0 = pool.search(Fen.format(start), verifyLimit, minOf(2, start.legalMoves().size))
        val mate = r0.best?.score?.mate ?: return null
        if (mate <= 0 || mate > maxMate) return null
        val p = start.copy()
        val sol = ArrayList<Move>()
        var guard = 0
        while (guard++ < 2 * mate + 2) {
            val r = if (sol.isEmpty()) r0 else pool.search(Fen.format(p), verifyLimit, 1)
            val b = r.best ?: return null
            if (sol.size % 2 == 0 && (b.score.mate ?: 0) <= 0) return null
            val m = b.move?.let(Move::parseOrNull)?.takeIf(p::isLegal) ?: return null
            p.makeMove(m); sol += m
            if (p.terminalStatus() == TerminalStatus.CHECKMATE || p.terminalStatus() == TerminalStatus.STALEMATE) {
                return if (sol.size % 2 == 1) sol to mate else null
            }
        }
        return null
    }

    suspend fun puzzlesFromCollection(games: List<CorpusGame>, kind: String, maxMate: Int, limit: Int): List<PuzzleRow> {
        val picked = games.filter { !it.isStandardStart || it.moves.size >= 16 }.take(limit * 2)
        val rows = pool.map(picked, "习题复核 $kind") { g ->
            if (g.isStandardStart) return@map tacticFromGame(g, maxOf(10, g.moves.size - 18), g.moves.size)
            val start = Fen.parse(g.startFen, strict = false)
            if (start.terminalStatus() != null) return@map null
            val mate = verifyMate(start, maxMate)
            if (mate != null) {
                val (sol, m) = mate
                return@map puzzleRow(start, sol, "mate", m, 9999, g, m)
            }
            if (kind == "mate") return@map null
            val t = verifyTactic(start)
            if (t != null) return@map puzzleRow(start, t.first, "tactic", null, t.second, g, null)
            // 题集主线中的后续妙手（题目常从稍早的局面给出）
            tacticFromGame(g, 1, minOf(g.moves.size, 24))
        }.filterNotNull()
        return rows.take(limit)
    }

    private val scanLimit = SearchLimit(depth = maxOf(8, cfg.evalDepth - 2))

    /**
     * 实战中局题集多以全盘对局形式给出（从开局开始）。在主线后段寻找“妙手”时刻：
     * 实战着 = 引擎唯一最佳（与次佳差 ≥ 100cp）且走后取得 ≥ 150cp 优势，再以复核深度完整验证。
     */
    private suspend fun tacticFromGame(g: CorpusGame, from: Int, until: Int): PuzzleRow? {
        if (from >= until || until > g.moves.size) return null
        val pos = Fen.parse(g.startFen, strict = false)
        for (i in 0 until from) pos.makeMove(g.moves[i])
        for (i in from until until) {
            val m = g.moves[i]
            val legal = pos.legalMoves().size
            if (legal >= 2 && pos.terminalStatus() == null) {
                val r = pool.search(Fen.format(pos), scanLimit, 2)
                val b = r.best
                if (b != null && b.move == m.uci && r.lines.size >= 2) {
                    val s1 = GameAnalyzer.clampCp(b.score.toCp())
                    val s2 = GameAnalyzer.clampCp(r.lines[1].score.toCp())
                    if (s1 >= 150 && s1 - s2 >= 100 && s1 < 1500) {
                        val t = verifyTactic(pos.copy())
                        if (t != null && t.first.first() == m) return puzzleRow(pos.copy(), t.first, "tactic", null, t.second, g, null)
                    }
                }
            }
            pos.makeMove(m)
        }
        return null
    }

    /** 从大师对局中“对手失误后的唯一惩罚”生成抓漏题。 */
    suspend fun puzzlesFromGames(rows: List<GameRow>, limit: Int): List<PuzzleRow> {
        val cands = ArrayList<Pair<CorpusGame, Int>>()
        for (r in rows) {
            val ev = r.evalsRed
            for (i in 10 until ev.size - 1) {
                val redMoved = (i % 2 == 0) == (Fen.parse(r.game.startFen, strict = false).sideToMove == Side.RED)
                val before = if (redMoved) ev[i] else -ev[i]
                val after = if (redMoved) ev[i + 1] else -ev[i + 1]
                if (before > -150 && before < 300 && before - after >= 250) { cands += r.game to (i + 1); break }
            }
        }
        val out = pool.map(cands.take(limit * 2), "抓漏题复核") { (g, ply) ->
            val p = Fen.parse(g.startFen, strict = false)
            for (m in g.moves.take(ply)) p.makeMove(m)
            val t = verifyTactic(p, minGap = 120, maxSolver = 3, minEval = 200) ?: return@map null
            puzzleRow(p, t.first, "punish", null, t.second, g, null)
        }.filterNotNull()
        return out.take(limit)
    }

    private fun puzzleRow(start: Position, sol: List<Move>, kind: String, mate: Int?, gap: Int, g: CorpusGame, mateIn: Int?): PuzzleRow {
        val ex = MotifExplainer.explain(start, sol.first())
        val lastSolver = sol.size - 1
        val p = start.copy()
        for (i in 0 until lastSolver) p.makeMove(sol[i])
        val finalEx = MotifExplainer.explain(p, sol[lastSolver])
        val themes = (ex.motifs + finalEx.motifs).map { it.motif.label }.distinct().take(4)
        val solverMoves = (sol.size + 1) / 2
        val rating = when (kind) {
            "mate" -> 1000 + 140 * (mateIn ?: 1) + (if (start.givesCheck(sol.first())) 0 else 180) + pieceCount(start) * 4
            else -> 1150 + 160 * solverMoves + (if (start[sol.first().to] == 0 && !start.givesCheck(sol.first())) 220 else 0) - (gap.coerceAtMost(600) / 6)
        }.coerceIn(800, 2600)
        val cn = Notation.lineToChinese(start, sol).joinToString(" ")
        val side = if (start.sideToMove == Side.RED) "红先" else "黑先"
        val goal = when (kind) { "mate" -> "${mateIn}步杀"; "punish" -> "抓住对手失误"; else -> "取得优势" }
        val title = cleanTitle(g.title).ifBlank { goal }
        return PuzzleRow(Fen.format(start), sol, kind, themes, rating, gap, sourceLabel(g), title,
            "$side$goal。答案：$cn。${ex.headline}".trim(), mate)
    }

    // ------------------------------------------------------------------ 残局关卡
    suspend fun endgames(games: List<CorpusGame>, limit: Int): List<EndgameRow> {
        val picked = games.filter { !it.isStandardStart && pieceCount(Fen.parse(it.startFen, strict = false)) <= 16 }
        val deep = SearchLimit(depth = cfg.verifyDepth + 4)
        val rows = pool.map(picked.take(limit * 3), "残局关卡复核 depth ${deep.depth}") { g ->
            val p = Fen.parse(g.startFen, strict = false)
            if (p.terminalStatus() != null || p.legalMoves().size < 2) return@map null
            val r = pool.search(Fen.format(p), deep, 1)
            val b = r.best ?: return@map null
            val cp = b.score.toCp()
            val mate = b.score.mate
            val mover = p.sideToMove
            val myMat = p.material(mover)
            val oppMat = p.material(mover.opponent)
            val goal = when {
                mate != null && mate > 0 -> "win"
                mate == null && cp >= 300 -> "win"
                mate == null && kotlin.math.abs(cp) <= 40 && myMat <= oppMat -> "draw"
                else -> return@map null
            }
            // 太容易的（3 步内杀）归入杀法题，不作残局关卡
            if (mate != null && mate <= 2) return@map null
            val pv = com.yijie.xiangqi.training.traps.TrapMiner.legalPrefix(p, b.pv.mapNotNull(Move::parseOrNull))
            val difficulty = when {
                goal == "draw" -> if (pieceCount(p) >= 9) 4 else 3
                mate != null -> when { mate <= 5 -> 1; mate <= 10 -> 2; mate <= 16 -> 3; mate <= 25 -> 4; else -> 5 }
                cp >= 1200 -> 3
                cp >= 600 -> 4
                else -> 5
            }
            EndgameRow(Fen.format(p), cleanTitle(g.title).ifBlank { category(p) }, category(p), goal, difficulty,
                GameAnalyzer.clampCp(cp), mate, pv, sourceLabel(g))
        }.filterNotNull()
        // 去重（规范键）
        val seen = HashSet<Long>()
        return rows.filter { seen.add(Fen.parse(it.fen, strict = false).canonicalKey) }.take(limit)
    }

    // ------------------------------------------------------------------ 打谱对局
    suspend fun analyzeGames(games: List<CorpusGame>): List<GameRow> {
        val lim = SearchLimit(depth = (cfg.evalDepth - 2).coerceAtLeast(6))
        return pool.map(games, "对局评估曲线 depth ${lim.depth}") { g ->
            val p = Fen.parse(g.startFen, strict = false)
            val evals = ArrayList<Int>(g.moves.size + 1)
            fun ev(q: Position): Int {
                return when (q.terminalStatus()) {
                    null -> 0
                    else -> if (q.sideToMove == Side.RED) -2000 else 2000
                }
            }
            var q = p.copy()
            val fens = ArrayList<Pair<String, Position>>()
            fens += Fen.format(q) to q.copy()
            for (m in g.moves) { q.makeMove(m); fens += Fen.format(q) to q.copy() }
            for ((fen, pos) in fens) {
                if (pos.terminalStatus() != null) { evals += ev(pos); continue }
                val r = pool.search(fen, lim, 1)
                evals += GameAnalyzer.clampCp(r.redCp())
            }
            // 转折点：红方胜率变化最大的一步
            var turning = 0
            var maxSwing = 0.0
            for (i in 1 until evals.size) {
                val s = kotlin.math.abs(GameAnalyzer.cpToWin(evals[i]) - GameAnalyzer.cpToWin(evals[i - 1]))
                if (s > maxSwing) { maxSwing = s; turning = i }
            }
            GameRow(g, if (g.isStandardStart) BookBuilder.systemOf(g.moves) else "qita", evals, turning)
        }
    }

    companion object {
        fun pieceCount(p: Position): Int = p.board.count { it != 0 }

        /** 去掉文件序号前缀（“12_”“3局”“第04局”）与行首分隔符（“- ”），保留“6步杀”“第1轮”“1985年”这类正文。 */
        fun cleanTitle(t: String): String = TITLE_PREFIXES.fold(t) { acc, r -> acc.replace(r, "") }
            .replace('_', ' ').replace(Regex("""[ \t]{2,}"""), " ").trim()

        private val TITLE_PREFIXES = listOf(
            Regex("""^\s*第[0-9０-９]+\s*[局盘][\s.、_\-:：]*"""),
            Regex("""^\s*[0-9０-９]+\s*[局盘][\s.、_\-:：]*"""),
            Regex("""^\s*[0-9０-９]+\s*[.、_\-]\s*[局盘][\s.、_\-:：]*"""),
            Regex("""^\s*[0-9０-９]+(?=[\s.、_\-])[\s.、_\-]*"""),
            Regex("""^\s*[0-9０-９]{1,3}(?=[\u4e00-\u9fff])(?![0-9０-９]*[步回轮年路星招局盘次秒分])"""),
            Regex("""^[\s\-—_·:：]+"""),
        )

        fun sourceLabel(g: CorpusGame): String = buildString {
            append(g.category.split('/').filter { it.isNotBlank() }.takeLast(2).joinToString("/").ifBlank { g.source })
        }

        private val PIECE_ORDER = listOf(PieceType.ROOK, PieceType.HORSE, PieceType.CANNON, PieceType.PAWN)

        fun materialName(p: Position, side: Side): String {
            val cnt = PieceType.entries.associateWith { t -> p.count(side, t) }
            val sb = StringBuilder()
            for (t in PIECE_ORDER) {
                val c = cnt[t] ?: 0
                if (c == 0) continue
                val name = Piece.chineseName(Piece.of(side, t)).toString()
                sb.append(when (c) { 1 -> name; 2 -> "双$name"; 3 -> "三$name"; else -> "${c}$name" })
            }
            val a = cnt[PieceType.ADVISOR] ?: 0
            val e = cnt[PieceType.ELEPHANT] ?: 0
            val adv = Piece.chineseName(Piece.of(side, PieceType.ADVISOR)).toString()
            val ele = Piece.chineseName(Piece.of(side, PieceType.ELEPHANT)).toString()
            val def = when {
                a == 2 && e == 2 -> "${adv}${ele}全"
                a == 0 && e == 0 -> ""
                else -> (if (a > 0) (if (a == 2) "双$adv" else "单$adv") else "") + (if (e > 0) (if (e == 2) "双$ele" else "单$ele") else "")
            }
            val core = sb.toString()
            return when {
                core.isEmpty() && def.isEmpty() -> "单${Piece.chineseName(Piece.of(side, PieceType.KING))}"
                core.isEmpty() -> def
                else -> core + def
            }
        }

        fun category(p: Position): String {
            val strong = if (p.material(Side.RED) >= p.material(Side.BLACK)) Side.RED else Side.BLACK
            return "${materialName(p, strong)}对${materialName(p, strong.opponent)}"
        }
    }
}
