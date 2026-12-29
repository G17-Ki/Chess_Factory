package com.yijie.xiangqi.training.explain

import com.yijie.xiangqi.core.Side

/** 锚定到某一步的高置信课程讲义要点（零幻觉：强制局部窗口双招共现）。 */
data class AnchoredNote(
    /** 1-based 半回合步序（对应 chineseMoves[ply - 1]）。 */
    val ply: Int,
    /** 所属 Markdown 小节标题（可为空）。 */
    val heading: String,
    /** 清洗后的讲义要点正文（绝不篡改原意）。 */
    val text: String,
    /** 与该步局部窗口 [i-3..i+3] 共同命中的相邻招法数（>= 1）。 */
    val contextHits: Int,
)

/**
 * 课程讲义（`course_lessons.notes`）零幻觉按步锚定器：
 * 1. 自动跳过 Markdown 代码块与表格行；
 * 2. 严格区分红黑阵营，兼容空格/繁简/全角数字；
 * 3. 硬门禁：仅当讲义块既命中第 i 步着法，又命中局部窗口 [i-3..i+3] 内至少另一招（ctxHits >= 1）时才锚定；
 * 4. 全局最佳优先匹配：同一讲义块单条变例最多锚定 1 次，同一着法步最多挂载 1 条讲义。
 */
object CourseNotesAnchor {

    private data class NoteBlock(
        val index: Int,
        val heading: String,
        val text: String,
        val moves: Set<String>,
        val leadMoves: Set<String>,
        val headingMoves: Set<String>,
    )

    private data class Candidate(
        val blockIndex: Int,
        val plyIndex: Int,
        val score: Int,
        val ctxHits: Int,
    )

    private val MOVE_REGEX = Regex(
        "([红黑])?\\s*([前後前后])?\\s*([车車马馬炮砲相象仕士帅将兵卒])\\s*([一二三四五六七八九１２３４５６７８９1-9])\\s*([进進退平])\\s*([一二三四五六七八九１２３４５６７８９1-9])"
    )
    private val BOLD_HEAD_REGEX = Regex("^\\*\\*([^*]{2,28})\\*\\*")
    private val LEADING_BULLET_REGEX = Regex("^\\s*[-*•]+\\s*")

    /**
     * 为一条变例的每一步计算高置信讲义锚点。
     * @param notes `course_lessons.notes` 原文 Markdown
     * @param chineseMoves 变例中文着法列表（从第 1 步开始；支持起始走子方 [startSide]）
     * @param branchPly 变例分支起点（1-based，0 表示无特定分支点）
     * @return Map<1-based ply, AnchoredNote>
     */
    fun anchor(
        notes: String?,
        chineseMoves: List<String>,
        branchPly: Int = 0,
        startSide: Side = Side.RED,
    ): Map<Int, AnchoredNote> {
        if (notes.isNullOrBlank() || chineseMoves.isEmpty()) return emptyMap()
        val blocks = parseBlocks(notes)
        if (blocks.isEmpty()) return emptyMap()

        val varKeys = chineseMoves.mapIndexed { idx, cn ->
            val side = if (idx % 2 == 0) startSide else startSide.opponent
            normalizeMove(cn, side)
        }

        val candidates = ArrayList<Candidate>()
        for (b in blocks) {
            if (b.moves.size < 2) continue // 单招块不可能满足 >=2 招共现门禁
            for (i in varKeys.indices) {
                val key = varKeys[i] ?: continue
                if (key !in b.moves) continue
                val lo = (i - 3).coerceAtLeast(0)
                val hi = (i + 3).coerceAtMost(varKeys.lastIndex)
                val windowOthers = HashSet<String>(8)
                for (j in lo..hi) {
                    if (j == i) continue
                    val ok = varKeys[j] ?: continue
                    if (ok != key) windowOthers += ok
                }
                val ctxHits = windowOthers.count { it in b.moves }
                if (ctxHits < 1) continue // 零幻觉硬门禁：局部窗口必须至少双招共现

                var score = ctxHits * 2
                if (key in b.leadMoves) score += 4
                if (branchPly > 0 && i + 1 == branchPly) score += 2
                if (key in b.headingMoves) score += 1
                candidates += Candidate(b.index, i, score, ctxHits)
            }
        }
        if (candidates.isEmpty()) return emptyMap()

        // 全局最优贪心分配：高分优先；同分时偏向更靠近分支点/更早着法
        candidates.sortWith(
            compareByDescending<Candidate> { it.score }
                .thenByDescending { it.ctxHits }
                .thenBy { it.plyIndex }
                .thenBy { it.blockIndex }
        )

        val usedBlocks = HashSet<Int>()
        val usedPlies = HashSet<Int>()
        val result = LinkedHashMap<Int, AnchoredNote>()
        for (c in candidates) {
            if (c.blockIndex in usedBlocks || c.plyIndex in usedPlies) continue
            usedBlocks += c.blockIndex
            usedPlies += c.plyIndex
            val b = blocks[c.blockIndex]
            val ply1 = c.plyIndex + 1
            result[ply1] = AnchoredNote(
                ply = ply1,
                heading = b.heading,
                text = b.text,
                contextHits = c.ctxHits,
            )
        }
        return result
    }

    private fun parseBlocks(notes: String): List<NoteBlock> {
        val out = ArrayList<NoteBlock>()
        var inCode = false
        var heading = ""
        var headingMoves = emptySet<String>()

        for (raw in notes.lineSequence()) {
            val trimmed = raw.trim()
            if (trimmed.startsWith("```")) {
                inCode = !inCode
                continue
            }
            if (inCode || trimmed.isEmpty()) continue
            if (trimmed.startsWith("#")) {
                heading = trimmed.trimStart('#').trim().replace("**", "")
                headingMoves = extractMoves(heading).toSet()
                continue
            }
            // 跳过 Markdown 表格与全角管道表行
            if ('|' in trimmed || '｜' in trimmed) continue

            val noBullet = LEADING_BULLET_REGEX.replaceFirst(trimmed, "")
            val boldLead = BOLD_HEAD_REGEX.find(noBullet)?.groupValues?.getOrNull(1)
            val clean = noBullet.replace("**", "").replace("__", "").trim()
            if (clean.length < 12) continue

            val allMoves = extractMoves(clean)
            if (allMoves.isEmpty()) continue

            val leadSet = LinkedHashSet<String>()
            if (boldLead != null) {
                leadSet += extractMoves(boldLead)
            }
            if (leadSet.isEmpty()) {
                // 若无加粗段首招法，则把句首前 10 个字内出现的第一个招法视为引导着
                val first = MOVE_REGEX.find(clean)
                if (first != null && first.range.first <= 10) {
                    normalizeMatch(first)?.let { leadSet += it }
                }
            }

            out += NoteBlock(
                index = out.size,
                heading = heading,
                text = clean,
                moves = allMoves.toSet(),
                leadMoves = leadSet,
                headingMoves = headingMoves,
            )
        }
        return out
    }

    private fun extractMoves(text: String): List<String> {
        val out = ArrayList<String>()
        for (m in MOVE_REGEX.findAll(text)) {
            normalizeMatch(m)?.let { out += it }
        }
        return out
    }

    private fun normalizeMatch(m: MatchResult): String? {
        val sideHint = m.groupValues[1]
        val pieceRaw = m.groupValues[3]
        val d1Raw = m.groupValues[4]
        val dirRaw = m.groupValues[5]
        val d2Raw = m.groupValues[6]

        val side = when {
            sideHint == "红" -> Side.RED
            sideHint == "黑" -> Side.BLACK
            pieceRaw in setOf("相", "仕", "帅", "兵") -> Side.RED
            pieceRaw in setOf("象", "士", "将", "卒") -> Side.BLACK
            isChineseDigit(d1Raw) -> Side.RED
            isArabicDigit(d1Raw) -> Side.BLACK
            else -> return null
        }
        val piece = normPiece(pieceRaw) ?: return null
        val d1 = normDigit(d1Raw) ?: return null
        val dir = normDir(dirRaw) ?: return null
        val d2 = normDigit(d2Raw) ?: return null
        val sTag = if (side == Side.RED) 'R' else 'B'
        return "$sTag:$piece$d1$dir$d2"
    }

    internal fun normalizeMove(cn: String, side: Side): String? {
        val trimmed = cn.trim()
        if (trimmed.isEmpty()) return null
        val m = MOVE_REGEX.find(trimmed)
        if (m != null) {
            val piece = normPiece(m.groupValues[3]) ?: return null
            val d1 = normDigit(m.groupValues[4]) ?: return null
            val dir = normDir(m.groupValues[5]) ?: return null
            val d2 = normDigit(m.groupValues[6]) ?: return null
            val sTag = if (side == Side.RED) 'R' else 'B'
            return "$sTag:$piece$d1$dir$d2"
        }
        return null
    }

    private fun normPiece(p: String): Char? = when (p) {
        "车", "車" -> '车'
        "马", "馬" -> '马'
        "炮", "砲" -> '炮'
        "相", "象" -> '象'
        "仕", "士" -> '士'
        "帅", "将" -> '将'
        "兵", "卒" -> '兵'
        else -> null
    }

    private fun normDir(d: String): Char? = when (d) {
        "进", "進" -> '进'
        "退" -> '退'
        "平" -> '平'
        else -> null
    }

    private fun isChineseDigit(s: String): Boolean = s.length == 1 && s[0] in "一二三四五六七八九"

    private fun isArabicDigit(s: String): Boolean = s.length == 1 && (s[0] in '1'..'9' || s[0] in '１'..'９')

    private fun normDigit(s: String): Char? = when (s) {
        "一", "1", "１" -> '1'
        "二", "2", "２" -> '2'
        "三", "3", "３" -> '3'
        "四", "4", "４" -> '4'
        "五", "5", "５" -> '5'
        "六", "6", "６" -> '6'
        "七", "7", "７" -> '7'
        "八", "8", "８" -> '8'
        "九", "9", "９" -> '9'
        else -> null
    }
}
