package com.yijie.xiangqi.ui.screens.study

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.training.explain.StepQuality
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow

/** 课程变例性质分类（解析自回灌后的 `CourseVariation.explanation` 前缀图标）。 */
enum class VariationNature(
    val badge: String,
    val shortLabel: String,
    val priority: Int,
) {
    MAIN("✅", "正着", 0),
    SHARP("⚔️", "激斗", 1),
    BALANCED("⚖️", "均势", 2),
    PRINCIPLE("🧭", "棋理", 3),
    CAUTION("⚠️", "陷阱", 4),
    MISTAKE("❌", "反例", 5),
    UNKNOWN("•", "变例", 6);

    companion object {
        fun parse(explanation: String?): VariationNature {
            val t = explanation?.trim().orEmpty()
            return when {
                t.startsWith("✅") -> MAIN
                t.startsWith("⚔") -> SHARP
                t.startsWith("⚖") -> BALANCED
                t.startsWith("🧭") -> PRINCIPLE
                t.startsWith("⚠") -> CAUTION
                t.startsWith("❌") -> MISTAKE
                else -> UNKNOWN
            }
        }

        fun fromStepQuality(quality: StepQuality): VariationNature = when (quality) {
            StepQuality.GOOD -> MAIN
            StepQuality.SHARP -> SHARP
            StepQuality.BALANCED -> BALANCED
            StepQuality.PRINCIPLE -> PRINCIPLE
            StepQuality.CAUTION -> CAUTION
            StepQuality.MISTAKE -> MISTAKE
        }

        /**
         * 执方感知解析（Cycle 4C · `FB-006`）：
         * 针对双面变招头（如 `"⚠️ 红贪打中卒陷阱 / ✅ 黑现代好棋｜..."`），提取与 [side] 匹配的子句定性；
         * 若同一执方在头中同时出现正面与警示子句（如 `"✅ 红护中 / ⚠️ 红炮不可轻平中"`），从严取警示级；
         * 非双面变招回退至 [parse]。
         */
        fun parseForSide(explanation: String?, side: Side): VariationNature {
            val t = explanation?.trim().orEmpty()
            if (t.isEmpty()) return UNKNOWN
            val head = t.substringBefore('｜').substringBefore('|').trim()
            if ('/' !in head) return parse(head)

            val sideToken = if (side == Side.RED) "红" else "黑"
            val oppToken = if (side == Side.RED) "黑" else "红"
            val segments = head.split('/').map { it.trim() }.filter { it.isNotEmpty() }

            fun parseSegment(seg: String): VariationNature {
                // 处理类似 "✅ 五九炮定型 → 🧭 红攻法一" 的箭头子段：优先取含目标执方的末段
                val parts = seg.split('→').map { it.trim() }.filter { it.isNotEmpty() }
                val targetPart = parts.lastOrNull { sideToken in it } ?: parts.lastOrNull() ?: seg
                val direct = parse(targetPart)
                if (direct != UNKNOWN) return direct
                return parseFirstIcon(targetPart).takeIf { it != UNKNOWN } ?: parseFirstIcon(seg)
            }

            val exactSideMatches = segments.filter { sideToken in it && oppToken !in it }
            if (exactSideMatches.isNotEmpty()) {
                val parsed = exactSideMatches.map(::parseSegment).filter { it != UNKNOWN }
                if (parsed.isNotEmpty()) return parsed.maxBy { it.priority }
            }
            val anySideMatches = segments.filter { sideToken in it }
            if (anySideMatches.isNotEmpty()) {
                val parsed = anySideMatches.map(::parseSegment).filter { it != UNKNOWN }
                if (parsed.isNotEmpty()) return parsed.maxBy { it.priority }
            }
            val neutralMatches = segments.filter { oppToken !in it }
            if (neutralMatches.isNotEmpty()) {
                val parsed = neutralMatches.map(::parseSegment).filter { it != UNKNOWN }
                if (parsed.isNotEmpty()) return parsed.maxBy { it.priority }
            }
            return parse(head)
        }

        private fun parseFirstIcon(text: String): VariationNature {
            val idxMap = listOf(
                text.indexOf("❌") to MISTAKE,
                text.indexOf("⚠") to CAUTION,
                text.indexOf("⚔") to SHARP,
                text.indexOf("⚖") to BALANCED,
                text.indexOf("🧭") to PRINCIPLE,
                text.indexOf("✅") to MAIN,
            ).filter { it.first >= 0 }
            return idxMap.minByOrNull { it.first }?.second ?: UNKNOWN
        }

        /** 提取性质中文标签（如 `"✅ 主线正着｜..."` → `"主线正着"`）。 */
        fun natureText(explanation: String?): String {
            val t = explanation?.trim().orEmpty()
            if (t.isEmpty()) return ""
            val head = t.substringBefore('｜').substringBefore('|').trim()
            return stripLeadingEmoji(head)
        }

        /** 提取不含前缀性质图标的干净变例要旨（如 `"✅ 核心原理演示｜为何必须补士"` → `"为何必须补士"`）。 */
        fun gistText(explanation: String?): String {
            val t = explanation?.trim().orEmpty()
            if (t.isEmpty()) return ""
            val sep = t.indexOf('｜').takeIf { it >= 0 } ?: t.indexOf('|')
            return if (sep >= 0) t.substring(sep + 1).trim() else stripLeadingEmoji(t)
        }

        private fun stripLeadingEmoji(s: String): String =
            s.replace(Regex("""^(?:✅|⚔️?|⚖️?|🧭|⚠️?|❌|🔥)\s*"""), "").trim()
    }
}

/** 某一分叉点上的单个可选变招。 */
data class CourseBranchOption(
    val move: Move,
    val chinese: String,
    /** 点选此变招后切入的代表变例（本变优先，否则正着优先、同级取最浅/最前）。 */
    val representative: CourseVariation,
    /** 此变招向下涵盖的同讲变例总数（如 `卒7进1` 下有 7 条深水变化）。 */
    val totalLines: Int,
    /** 代表变例的性质标签。 */
    val nature: VariationNature,
    val isCurrent: Boolean,
)

/** 当前步在整讲前缀树中的分支全貌（纯逻辑，零 UI 依赖）。 */
data class PlyBranchSnapshot(
    val ply: Int,
    /** 当前第 ply 步（ply >= 1）在同父局面下的所有兄弟变招（含自己）；size >= 2 说明本步本身就是分叉着。 */
    val siblingsAtPly: List<CourseBranchOption>,
    /** 站在当前第 ply 步盘面上，下一步（ply + 1）将面对的所有课程续着；size >= 2 说明前方立刻分叉。 */
    val nextBranches: List<CourseBranchOption>,
    /** 沿当前变例向前搜索的最近一个分叉步（1-based 目标步）；若无则为 null。 */
    val nextForkTargetPly: Int?,
    val nextForkCount: Int,
    /** 沿当前变例向后回溯的最近一个分叉步（供末步一键退回分叉口探索另一路）。 */
    val prevForkPly: Int?,
)

/** 分支树抽屉中的单个缩进节点。 */
data class CourseTreeNode(
    val variation: CourseVariation,
    val index: Int,
    val depth: Int,
    val isLastSibling: Boolean,
    val ancestorHasNext: List<Boolean>,
    /** 相对逻辑父线的共享前缀长度（0 = 根节点）。 */
    val trueBranchPly: Int,
    /** 点击节点后直接定位到的 1-based 目标步数（若为单根主线则落 0 看总览）。 */
    val targetPly: Int,
    /** 分叉着法短标签（如 `"第9回合黑 卒5进1"`）。 */
    val branchMoveLabel: String?,
    val nature: VariationNature,
    val gist: String,
)

/**
 * 同讲多条变例（`lessonVars`）的前缀分支树：
 * - 精准区分 `siblingsAtPly`（本步共 N 变，支持原地切变）与 `nextBranches`（下步有 K 变，步入 ply + 1）；
 * - 扫描整条变例的 `branchCountByPly` 供 `MoveListStrip` 渲染分叉角标与前方分叉雷达；
 * - 按真实最长公共前缀构建清晰无斜梯坍塌的层次分支树，供 `CourseBranchTreeSheet` 展示。
 */
class CourseBranchTree(lessonVars: List<CourseVariation>) {
    private val orderedVars: List<CourseVariation> = lessonVars.sortedBy { it.sort }
    private val indexById: Map<String, Int> = orderedVars.withIndex().associate { it.value.id to it.index }

    val totalVariations: Int get() = orderedVars.size

    fun indexOf(variationId: String?): Int = variationId?.let { indexById[it] } ?: -1

    /** 计算某条变例每一步（1..moves.size）上的分叉数（仅返回 count >= 2 的步数）。 */
    fun branchCountByPly(currentVar: CourseVariation?): Map<Int, Int> {
        if (currentVar == null || orderedVars.size < 2) return emptyMap()
        val moves = currentVar.line.moves
        val fen = currentVar.line.startFen
        val out = LinkedHashMap<Int, Int>()
        for (p in 1..moves.size) {
            val distinctMoves = HashSet<Move>()
            for (v in orderedVars) {
                if (v.line.startFen != fen || v.line.moves.size < p) continue
                if (prefixMatches(v.line.moves, moves, p - 1)) {
                    distinctMoves += v.line.moves[p - 1]
                }
            }
            if (distinctMoves.size >= 2) out[p] = distinctMoves.size
        }
        return out
    }

    /** 计算站在 [currentVar] 第 [ply] 步时的完整分叉快照。 */
    fun snapshot(currentVar: CourseVariation?, ply: Int): PlyBranchSnapshot {
        if (currentVar == null || orderedVars.isEmpty()) {
            return PlyBranchSnapshot(ply, emptyList(), emptyList(), null, 0, null)
        }
        val moves = currentVar.line.moves
        val clampedPly = ply.coerceIn(0, moves.size)
        val siblings = if (clampedPly >= 1) {
            buildOptions(currentVar, prefixLen = clampedPly - 1)
        } else {
            emptyList()
        }
        val next = buildOptions(currentVar, prefixLen = clampedPly)
        val counts = branchCountByPly(currentVar)

        var nextForkTarget: Int? = null
        var nextForkCnt = 0
        for (p in (clampedPly + 1)..moves.size) {
            val c = counts[p]
            if (c != null && c >= 2) {
                nextForkTarget = p
                nextForkCnt = c
                break
            }
        }
        // 若当前变例已停在 clampedPly 但同前缀下有其他变例继续分叉
        if (nextForkTarget == null && next.size >= 2) {
            nextForkTarget = clampedPly + 1
            nextForkCnt = next.size
        }

        var prevFork: Int? = null
        for (p in (clampedPly - 1) downTo 1) {
            if ((counts[p] ?: 0) >= 2) {
                prevFork = p
                break
            }
        }
        return PlyBranchSnapshot(
            ply = clampedPly,
            siblingsAtPly = siblings,
            nextBranches = next,
            nextForkTargetPly = nextForkTarget,
            nextForkCount = nextForkCnt,
            prevForkPly = prevFork,
        )
    }

    /**
     * 课程分叉箭头（最多 [maxArrows] 条，当前变例续着优先）：
     * - 当前变例续着 → [ArrowKind.PRIMARY]（翡翠金）
     * - 明确标记为 `❌` 反例/错着 → [ArrowKind.THREAT]（朱砂红）
     * - 其余课程变招 → [ArrowKind.SECONDARY]（青蓝）
     */
    fun courseArrows(snapshot: PlyBranchSnapshot, maxArrows: Int = 4): List<BoardArrow> {
        if (snapshot.nextBranches.size < 2) return emptyList()
        val prioritized = snapshot.nextBranches
            .sortedWith(compareByDescending<CourseBranchOption> { it.isCurrent })
            .take(maxArrows)
        return prioritized.map { opt ->
            val kind = when {
                opt.isCurrent -> ArrowKind.PRIMARY
                opt.nature == VariationNature.MISTAKE -> ArrowKind.THREAT
                else -> ArrowKind.SECONDARY
            }
            BoardArrow(opt.move, kind)
        }
    }

    /**
     * 按真实最长公共前缀（LCP）生成层次分支树节点，避免原始 JSON 顺序 `parent_id` 造成的斜梯坍塌。
     */
    fun treeNodes(): List<CourseTreeNode> {
        if (orderedVars.isEmpty()) return emptyList()
        val n = orderedVars.size
        val parentIdx = IntArray(n) { -1 }
        val divPly = IntArray(n) { 0 }

        for (i in 0 until n) {
            val cur = orderedVars[i]
            var bestParent = -1
            var bestLcp = 0
            for (j in 0 until i) {
                val cand = orderedVars[j]
                if (cand.line.startFen != cur.line.startFen) continue
                val lcp = commonPrefixLen(cand.line.moves, cur.line.moves)
                if (lcp <= 0) continue
                // 仅允许祖先在更浅处分叉（若 cand 本身就在 lcp 处分叉，则 cur 与 cand 是同级兄弟）
                if (divPly[j] >= lcp) continue
                if (lcp > bestLcp) {
                    bestLcp = lcp
                    bestParent = j
                }
            }
            parentIdx[i] = bestParent
            divPly[i] = if (bestParent >= 0) bestLcp else 0
        }

        val children = HashMap<Int, MutableList<Int>>()
        val roots = ArrayList<Int>()
        for (i in 0 until n) {
            val p = parentIdx[i]
            if (p < 0) roots += i
            else children.getOrPut(p) { ArrayList() } += i
        }

        val multipleRoots = roots.size >= 2
        val out = ArrayList<CourseTreeNode>(n)
        fun dfs(idx: Int, depth: Int, isLast: Boolean, ancestorHasNext: List<Boolean>) {
            val v = orderedVars[idx]
            val bp = divPly[idx]
            val movesSize = v.line.moves.size
            val targetPly = when {
                movesSize == 0 -> 0
                bp > 0 -> (bp + 1).coerceAtMost(movesSize)
                multipleRoots -> 1
                else -> 0
            }
            out += CourseTreeNode(
                variation = v,
                index = idx,
                depth = depth,
                isLastSibling = isLast,
                ancestorHasNext = ancestorHasNext,
                trueBranchPly = bp,
                targetPly = targetPly,
                branchMoveLabel = formatBranchMoveLabel(v, bp),
                nature = VariationNature.parse(v.explanation),
                gist = VariationNature.gistText(v.explanation),
            )
            val kids = children[idx].orEmpty()
            val nextAnc = if (depth == 0) ancestorHasNext else ancestorHasNext + (!isLast)
            kids.forEachIndexed { ki, childIdx ->
                dfs(childIdx, depth + 1, ki == kids.lastIndex, nextAnc)
            }
        }
        roots.forEachIndexed { ri, rIdx ->
            dfs(rIdx, 0, ri == roots.lastIndex, emptyList())
        }
        return out
    }

    private fun buildOptions(currentVar: CourseVariation, prefixLen: Int): List<CourseBranchOption> {
        val curMoves = currentVar.line.moves
        val fen = currentVar.line.startFen
        if (prefixLen > curMoves.size) return emptyList()

        val groups = LinkedHashMap<Move, MutableList<CourseVariation>>()
        for (v in orderedVars) {
            if (v.line.startFen != fen || v.line.moves.size <= prefixLen) continue
            if (!prefixMatches(v.line.moves, curMoves, prefixLen)) continue
            groups.getOrPut(v.line.moves[prefixLen]) { ArrayList() } += v
        }
        if (groups.isEmpty()) return emptyList()

        val startSide = runCatching { Fen.parse(fen, strict = false).sideToMove }.getOrDefault(Side.RED)
        val moverSide = if (prefixLen % 2 == 0) startSide else startSide.opponent

        return groups.entries.map { (mv, list) ->
            val isCurrent = list.any { it.id == currentVar.id }
            val rep = if (isCurrent) currentVar else pickRepresentative(list, moverSide)
            val cn = rep.line.chinese.getOrNull(prefixLen) ?: mv.uci
            val optNature = resolveBranchNature(list, rep, prefixLen, moverSide)
            CourseBranchOption(
                move = mv,
                chinese = cn,
                representative = rep,
                totalLines = list.size,
                nature = optNature,
                isCurrent = isCurrent,
            )
        }
    }

    private fun resolveBranchNature(
        group: List<CourseVariation>,
        rep: CourseVariation,
        plyIdx: Int,
        moverSide: Side,
    ): VariationNature {
        val qualities = group.mapNotNull { v ->
            CourseStepNote.parse(v.line.comments.getOrNull(plyIdx))?.quality
        }
        if (qualities.isNotEmpty()) {
            val nonWarn = qualities.filter { !it.isWarning }
            val chosen = if (nonWarn.isNotEmpty()) {
                nonWarn.minBy { it.severity }
            } else {
                qualities.maxBy { it.severity }
            }
            return VariationNature.fromStepQuality(chosen)
        }
        return VariationNature.parseForSide(rep.explanation, moverSide)
    }

    private fun pickRepresentative(group: List<CourseVariation>, moverSide: Side): CourseVariation =
        group.minWith(
            compareBy<CourseVariation> { VariationNature.parseForSide(it.explanation, moverSide).priority }
                .thenBy { it.branchPly }
                .thenBy { it.sort },
        )

    private fun prefixMatches(a: List<Move>, b: List<Move>, len: Int): Boolean {
        for (i in 0 until len) {
            if (a[i] != b[i]) return false
        }
        return true
    }

    private fun commonPrefixLen(a: List<Move>, b: List<Move>): Int {
        val lim = minOf(a.size, b.size)
        var i = 0
        while (i < lim && a[i] == b[i]) i++
        return i
    }

    private fun formatBranchMoveLabel(v: CourseVariation, trueBranchPly: Int): String? {
        val chinese = v.line.chinese
        if (chinese.isEmpty()) return null
        val moveIdx = trueBranchPly.coerceIn(0, chinese.lastIndex)
        val stepNo = moveIdx + 1
        val startSide = runCatching { Fen.parse(v.line.startFen, strict = false).sideToMove }.getOrDefault(Side.RED)
        val isRed = if (startSide == Side.RED) (stepNo % 2 == 1) else (stepNo % 2 == 0)
        val round = (stepNo + 1) / 2
        val sideStr = if (isRed) "红" else "黑"
        return "第${round}回合${sideStr} ${chinese[moveIdx]}"
    }
}
