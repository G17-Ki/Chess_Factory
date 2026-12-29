package com.yijie.xiangqi.ui.screens.openings

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.data.importer.ObkBook
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.data.user.CardEntity
import com.yijie.xiangqi.data.user.CardSources
import com.yijie.xiangqi.data.user.RepertoireEntity
import com.yijie.xiangqi.training.opening.OpeningGraph
import kotlin.math.abs
import kotlin.math.min

/**
 * 个人掌握热力：由 FSRS 卡片的稳定度（天）推出。一组卡取最弱的一张。
 * - NEW：已建卡未学；SHAKY：稳定度 < 2 天（新近答错 / 迟疑）；LEARNING：2~15 天；SOLID：≥ 15 天。
 */
enum class MasteryHeat(val label: String) {
    UNSEEN("未收录"),
    NEW("待学"),
    SHAKY("生疏"),
    LEARNING("熟悉"),
    SOLID("牢固"),
}

/** 一条开局线的学习进度（按其 FSRS 卡片）。 */
data class LineProgress(val total: Int, val learned: Int, val mastered: Int) {
    val isMastered: Boolean get() = total > 0 && mastered == total
    val started: Boolean get() = learned > 0
    val fraction: Float get() = if (total == 0) 0f else mastered.toFloat() / total

    companion object {
        val EMPTY = LineProgress(0, 0, 0)
    }
}

/** 开局卡片索引：按规范局面键 / 来源线归档，供热力色与进度计算。 */
class CardIndex(cards: List<CardEntity>) {
    val all: List<CardEntity> = cards
    val byPosition: Map<Long, List<CardEntity>> = cards.groupBy { it.positionKey }
    private val byLine: Map<Long, List<CardEntity>> = cards.filter { it.source == CardSources.LINE }.groupBy { it.sourceId }
    private val byRepertoire: Map<Long, List<CardEntity>> = cards.filter { it.source == CardSources.REPERTOIRE }.groupBy { it.sourceId }

    fun lineCards(lineId: Long): List<CardEntity> = byLine[lineId].orEmpty()
    fun repertoireCards(entityId: Long): List<CardEntity> = byRepertoire[entityId].orEmpty()

    /** 开局库条目对应的卡片（知识库线按 line id 建卡，其余按条目 id）。 */
    fun cardsFor(entity: RepertoireEntity): List<CardEntity> {
        if (entity.source == "knowledge") {
            val lineId = OpeningLogic.knowledgeLineId(entity) ?: return emptyList()
            val side = entity.side
            return lineCards(lineId).filter { it.userSide == side }
        }
        return repertoireCards(entity.id)
    }

    fun lineProgress(lineId: Long): LineProgress = OpeningLogic.progressOf(lineCards(lineId))

    /** 局面 [pos] 上走 [move] 这一步的掌握热力（无卡则 UNSEEN）。 */
    fun heatOfMove(pos: Position, move: Move): MasteryHeat {
        val canon = OpeningLogic.canonicalMove(pos, move).uci
        val cards = byPosition[pos.canonicalKey].orEmpty().filter { OpeningLogic.canonicalMoveOf(it)?.uci == canon }
        return OpeningLogic.heatOf(cards)
    }

    /** 局面上所有卡（用户在此需要应着）的热力。 */
    fun heatAt(key: Long): MasteryHeat = OpeningLogic.heatOf(byPosition[key].orEmpty())

    companion object {
        val EMPTY = CardIndex(emptyList())
    }
}

object OpeningLogic {
    /** 稳定度达到此值（天）视为“已掌握”（FSRS 首次答对 GOOD 的初始稳定度约 3.2 天）。 */
    const val MASTER_STABILITY_DAYS = 2.0
    const val SOLID_STABILITY_DAYS = 15.0

    /** 每掌握一条骨架解锁的枝叶变例数。 */
    const val UNLOCK_PER_SKELETON = 4

    fun heatOf(card: CardEntity): MasteryHeat = when {
        card.reps == 0 -> MasteryHeat.NEW
        card.stability < MASTER_STABILITY_DAYS -> MasteryHeat.SHAKY
        card.stability < SOLID_STABILITY_DAYS -> MasteryHeat.LEARNING
        else -> MasteryHeat.SOLID
    }

    /** 一组卡的热力取最弱者；空组为 UNSEEN。 */
    fun heatOf(cards: List<CardEntity>): MasteryHeat =
        if (cards.isEmpty()) MasteryHeat.UNSEEN else cards.minOf { heatOf(it).ordinal }.let { MasteryHeat.entries[it] }

    fun progressOf(cards: List<CardEntity>): LineProgress =
        LineProgress(
            total = cards.size,
            learned = cards.count { it.reps > 0 },
            mastered = cards.count { it.reps > 0 && it.stability >= MASTER_STABILITY_DAYS },
        )

    /** 与开局 DAG 一致的规范着法：非规范朝向先镜像；自身对称局面左右等价着法取 packed 较小者。 */
    fun canonicalMove(pos: Position, move: Move): Move {
        var m = if (pos.isCanonical) move else move.mirror()
        if (pos.key == pos.mirrorKey) m = Move(minOf(m.packed, m.mirror().packed))
        return m
    }

    fun canonicalMoveOf(card: CardEntity): Move? {
        val pos = runCatching { Fen.parse(card.fen, strict = false) }.getOrNull() ?: return null
        val m = Move.parseOrNull(card.expectedMove) ?: return null
        return canonicalMove(pos, m)
    }

    /**
     * 把 DAG 中的规范着法转为实际局面朝向。自身对称局面（如初始局面）两种朝向等价，
     * [preferMirror] 为 true 时取镜像（初始局面即显示“炮二平五”而非“炮八平五”）。非法返回 null。
     */
    fun displayMove(pos: Position, canonicalUci: String, preferMirror: Boolean): Move? {
        val m = Move.parseOrNull(canonicalUci) ?: return null
        val actual = when {
            pos.key == pos.mirrorKey -> if (preferMirror) m.mirror() else m
            !pos.isCanonical -> m.mirror()
            else -> m
        }
        return actual.takeIf { pos.isLegal(it) }
    }

    /**
     * 推断一条着法路径在对称局面处采用的朝向（用于定位跨页请求时设置镜像开关）：
     * 在第一个自身对称且后续着法非规范的局面返回 true；无对称局面时返回 [default]。
     */
    fun inferPreferMirror(startFen: String, moves: List<Move>, default: Boolean = true): Boolean {
        val p = runCatching { Fen.parse(startFen, strict = false) }.getOrNull() ?: return default
        for (m in moves) {
            if (p.key == p.mirrorKey && m != m.mirror()) {
                val canon = Move(minOf(m.packed, m.mirror().packed))
                return m != canon
            }
            if (!p.isLegal(m)) return default
            p.makeMove(m)
        }
        return default
    }

    /** 整条路径左右镜像（起始局面与每步着法）。 */
    fun mirrorPath(startFen: String, moves: List<Move>): Pair<String, List<Move>> {
        val p = Fen.parse(startFen, strict = false)
        return Fen.format(p.mirrored()) to moves.map { it.mirror() }
    }

    /** 逐步回放并截断到第一步非法着法（跨页请求 / 导入数据防御）。 */
    fun legalPrefix(startFen: String, moves: List<Move>): List<Move> {
        val p = runCatching { Fen.parse(startFen, strict = false) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Move>(moves.size)
        for (m in moves) {
            if (!p.isLegal(m)) break
            p.makeMove(m)
            out += m
        }
        return out
    }

    fun parseUci(s: String): List<Move> = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.mapNotNull { Move.parseOrNull(it) }

    /** 骨架掌握数 → 可解锁的枝叶变例数（按实战频次从高到低）。 */
    fun unlockedCount(masteredSkeletons: Int, totalSkeletons: Int, deeper: Int, perSkeleton: Int = UNLOCK_PER_SKELETON): Int = when {
        deeper <= 0 -> 0
        totalSkeletons <= 0 || masteredSkeletons >= totalSkeletons -> deeper
        else -> min(deeper, masteredSkeletons.coerceAtLeast(0) * perSkeleton)
    }

    /** 体系内“枝叶”：分段、课程、套餐线，按着法去重（排除与骨架重复者），按实战频次降序。 */
    fun deeperLines(all: List<BookLine>, skeletons: List<BookLine>): List<BookLine> {
        val seen = HashSet<String>()
        skeletons.forEach { seen += movesKey(it.startFen, it.moves) }
        val kinds = setOf(LineKinds.SECTION, LineKinds.COURSE, LineKinds.PRESET, LineKinds.MAINLINE)
        return all.asSequence()
            .filter { it.kind in kinds && it.moves.isNotEmpty() }
            .sortedWith(compareByDescending<BookLine> { it.games }.thenBy { kindOrder(it.kind) }.thenBy { it.id })
            .filter { seen.add(movesKey(it.startFen, it.moves)) }
            .toList()
    }

    /** 按（起始局面 + 着法）去重，保留先出现者。 */
    fun distinctLines(lines: List<BookLine>): List<BookLine> {
        val seen = HashSet<String>()
        return lines.filter { seen.add(movesKey(it.startFen, it.moves)) }
    }

    /** 骨架共同主干：所有同起点骨架的最长公共前缀；无公共着法时取最高频骨架的第一步。 */
    fun trunk(skeletons: List<BookLine>): List<Move> {
        val top = skeletons.maxByOrNull { it.games } ?: return emptyList()
        val same = skeletons.filter { it.startFen == top.startFen }
        var n = top.moves.size
        for (l in same) {
            var i = 0
            while (i < n && i < l.moves.size && l.moves[i] == top.moves[i]) i++
            n = i
        }
        return if (n > 0) top.moves.take(n) else top.moves.take(1)
    }

    private fun kindOrder(kind: String) = when (kind) {
        LineKinds.MAINLINE -> 0
        LineKinds.SECTION -> 1
        LineKinds.PRESET -> 2
        else -> 3
    }

    private fun movesKey(startFen: String, moves: List<Move>) = startFen + "|" + moves.joinToString(" ") { it.uci }

    /** 知识库线的开局库条目 sourceRef 形如 "line:123:red"。 */
    fun knowledgeLineId(entity: RepertoireEntity): Long? =
        if (entity.source == "knowledge") entity.sourceRef.split(':').getOrNull(1)?.toLongOrNull() else null

    fun sideValue(side: Side): String = if (side == Side.RED) "red" else "black"
    fun sideOf(value: String?): Side = if (value == "black") Side.BLACK else Side.RED

    /** 沿实战最高频着贪心延伸的书内主线（陪练“脱谱点”比对的参考线）。 */
    fun bookContinuation(graph: OpeningGraph, start: Position, maxPlies: Int = 24): List<Move> {
        val p = start.copy()
        val out = ArrayList<Move>()
        while (out.size < maxPlies) {
            val look = graph.lookup(p) ?: break
            val best = look.moves.firstOrNull { it.games > 0 } ?: break
            p.makeMove(best.move)
            out += best.move
        }
        return out
    }

    // ------------------------------------------------------------ 导入

    /** 导入棋谱中可加入开局库的一条变化。 */
    data class ImportCandidate(
        val title: String,
        val startFen: String,
        val moves: List<Move>,
        val chinese: List<String>,
    ) {
        val key: String get() = startFen + "|" + moves.joinToString("") { it.uci }
    }

    /**
     * 从导入棋谱（已经 Importers.verify 校验）中提取候选开局线：每盘的主线与所有变着，
     * 截取前 [maxPlies] 个半回合，按着法去重。
     */
    fun candidatesFromTrees(trees: List<GameTree>, maxPlies: Int, limit: Int = 300): List<ImportCandidate> {
        val out = ArrayList<ImportCandidate>()
        val seen = HashSet<String>()
        for (t in trees) {
            val start = runCatching { Fen.parse(t.root.fen, strict = false) }.getOrNull() ?: continue
            val title = gameTitle(t)
            val lines = t.allLines().map { nodes -> nodes.mapNotNull { it.move } }.filter { it.isNotEmpty() }
            for ((i, full) in lines.withIndex()) {
                val moves = legalPrefix(t.root.fen, if (maxPlies > 0) full.take(maxPlies) else full)
                if (moves.isEmpty()) continue
                val c = ImportCandidate(
                    title = if (lines.size > 1) "$title · 变${i + 1}" else title,
                    startFen = Fen.format(start),
                    moves = moves,
                    chinese = Notation.lineToChinese(start, moves),
                )
                if (seen.add(c.key)) out += c
                if (out.size >= limit) return out
            }
        }
        return out
    }

    fun gameTitle(t: GameTree): String {
        val h = t.headers
        val red = h["Red"].orEmpty()
        val black = h["Black"].orEmpty()
        return h["Event"]?.takeIf { it.isNotBlank() }
            ?: h["Title"]?.takeIf { it.isNotBlank() }
            ?: if (red.isNotBlank() || black.isNotBlank()) "$red 对 $black" else "导入棋谱"
    }

    /** 导入候选 → 开局库条目（source = import，按文件名 + 着法去重）。 */
    fun importEntity(fileName: String, c: ImportCandidate, side: Side): RepertoireEntity =
        RepertoireEntity(
            name = c.title,
            side = sideValue(side),
            startFen = c.startFen,
            moves = c.moves.joinToString(" ") { it.uci },
            chinese = c.chinese.joinToString(" "),
            source = "import",
            sourceRef = "$fileName:${sideValue(side)}:${c.moves.joinToString("") { it.uci }}",
        )

    /**
     * 与 LibraryRepository.saveBook 写入的条目一致（同名、同 sourceRef），
     * 以便 TrainingRepository.addRepertoireLine 复用已写入的行并建卡。
     */
    fun obkEntities(book: ObkBook, name: String, side: Side, top: Int): List<RepertoireEntity> =
        book.lines.sortedByDescending { it.weight }.take(top).mapIndexed { i, l ->
            RepertoireEntity(
                name = "$name #${i + 1}：${l.chinese.take(4).joinToString(" ")}",
                side = sideValue(side), startFen = book.startFen, moves = l.moves.joinToString(" ") { it.uci },
                chinese = l.chinese.joinToString(" "), source = "obk", sourceRef = "$name:${l.moves.joinToString("") { it.uci }}",
            )
        }

    /** 星图中自建的一条变例（source = user）。 */
    fun userEntity(name: String, startFen: String, moves: List<Move>, side: Side): RepertoireEntity {
        val start = Fen.parse(startFen, strict = false)
        return RepertoireEntity(
            name = name,
            side = sideValue(side),
            startFen = Fen.format(start),
            moves = moves.joinToString(" ") { it.uci },
            chinese = Notation.lineToChinese(start, moves).joinToString(" "),
            source = "user",
            sourceRef = "tree:${sideValue(side)}:${Fen.format(start).hashCode()}:${moves.joinToString("") { it.uci }}",
        )
    }

    // ------------------------------------------------------------ 显示

    /** 红方视角 cp → "+0.35" / "-1.20"（杀棋显示“杀”）。 */
    fun evalText(redCp: Int?): String = when {
        redCp == null -> "—"
        abs(redCp) >= 20000 -> if (redCp > 0) "红胜势" else "黑胜势"
        else -> (if (redCp >= 0) "+" else "") + String.format("%.2f", redCp / 100.0)
    }

    fun pctText(pct: Double): String = when {
        pct >= 10 -> String.format("%.0f%%", pct)
        pct >= 0.1 -> String.format("%.1f%%", pct)
        pct > 0 -> "<0.1%"
        else -> "0%"
    }

    fun gamesText(games: Int): String = when {
        games >= 10_000 -> String.format("%.1f万局", games / 10_000.0)
        else -> "${games}局"
    }

    fun durationText(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return String.format("%d:%02d", s / 60, s % 60)
    }

    fun sourceLabel(entity: RepertoireEntity, courseLineIds: Set<Long> = emptySet()): String = when {
        entity.preset != null -> "套餐"
        entity.source == "knowledge" && knowledgeLineId(entity) in courseLineIds -> "课程"
        entity.source == "knowledge" -> "谱库"
        entity.source == "gap_fix" -> "补漏"
        entity.source == "study" -> "打谱"
        entity.source == "obk" -> "OBK"
        entity.source == "import" -> "导入"
        else -> "自建"
    }
}
