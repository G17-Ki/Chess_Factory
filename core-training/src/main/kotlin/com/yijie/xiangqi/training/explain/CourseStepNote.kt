package com.yijie.xiangqi.training.explain

/** 逐着精讲注释来源标记（零 DB Schema 改动，通过 `lines.comments` 文本前缀编解码）。 */
enum class StepNoteSource(val prefix: String, val tagName: String, val badgeLabel: String) {
    /** 直接提炼自黄丹青老师在对应秒段的原话讲解。 */
    ORIGINAL_VOICE("[原声]", "原声", "黄丹青原声"),
    /** 公共开局铺垫或连贯承接步的客观棋理解读。 */
    OPENING_BASIS("[基础]", "基础", "开局承接"),
    /** 用户导入 PGN 或非课程棋谱的普通注释（100% 向后兼容）。 */
    PLAIN("", "", "棋谱注释"),
}

/**
 * 六档单步棋着定性（Cycle 4C · `SPEC-CYCLE4C` · Pikafish NNUE + 黄丹青原声双源定性）。
 * 与 `VariationNature` 严格对齐，支持在 `lines.comments` 中以 `[原声|✅]` / `[基础|⚠️]` 零迁移编码。
 */
enum class StepQuality(
    val icon: String,
    val label: String,
    val shortLabel: String,
    val isWarning: Boolean,
    val severity: Int,
) {
    GOOD("✅", "正着", "正着", false, 0),
    SHARP("⚔️", "激斗变招", "激斗", false, 1),
    BALANCED("⚖️", "稳健定式", "均势", false, 2),
    PRINCIPLE("🧭", "棋理导览", "棋理", false, 3),
    CAUTION("⚠️", "误区·陷阱", "疑着", true, 4),
    MISTAKE("❌", "反例·败着", "败着", true, 5);

    companion object {
        /** 容错解析单步质量图标（兼容省略变体选择符 `⚔`/`⚖`/`⚠`）。 */
        fun parseOrNull(token: String?): StepQuality? {
            val t = token?.trim().orEmpty()
            return when {
                t == "✅" -> GOOD
                t == "⚔️" || t == "⚔" -> SHARP
                t == "⚖️" || t == "⚖" -> BALANCED
                t == "🧭" -> PRINCIPLE
                t == "⚠️" || t == "⚠" -> CAUTION
                t == "❌" -> MISTAKE
                else -> null
            }
        }
    }
}

/**
 * 课程逐着双层精讲注释模型（供 `:tools:data_pipeline` 回灌编码与 `:app` 打谱/速背/全局默写解码共用）。
 *
 * 编码协议（兼容 `schema_version = 1`）：
 * - 新协议（Cycle 4C）：`[原声|✅] <精炼一句原因>\n\n<详细棋理与后续步骤拆解>` / `[基础|🧭] ...`
 * - 旧协议（100% 兼容）：`[原声] <精炼一句原因>\n\n<详细棋理>`（解码 `quality = null`）
 * - 若 `detail` 为空或与 `summary` 等价，则仅保留前缀与 `summary`（不留尾空行）；
 * - 无前缀的普通注释自动降级为 `PLAIN(summary = raw, detail = null, quality = null)`。
 */
data class CourseStepNote(
    val source: StepNoteSource,
    val summary: String,
    val detail: String? = null,
    val quality: StepQuality? = null,
) {
    /** 是否为《布局一点通》回灌的结构化课程精讲（原声精讲或开局承接）。 */
    val isStructuredCourseNote: Boolean
        get() = source != StepNoteSource.PLAIN

    fun encode(): String {
        val cleanSummary = summary.trim()
        val cleanDetail = detail?.trim()?.takeIf { it.isNotEmpty() && it != cleanSummary }
        val head = when {
            source == StepNoteSource.PLAIN -> cleanSummary
            quality != null -> "[${source.tagName}|${quality.icon}] $cleanSummary"
            else -> "${source.prefix} $cleanSummary"
        }
        return if (cleanDetail != null) "$head\n\n$cleanDetail" else head
    }

    companion object {
        private val TAG_HEADER_REGEX = Regex("""^\[(原声|基础)(?:\|([^\]]+))?\]\s*""")
        private val BOLD_REGEX = Regex("""\*\*(.+?)\*\*""")
        private val CODE_REGEX = Regex("""`([^`]*)`""")
        private val ITALIC_REGEX = Regex("""(?<!\*)\*([^*]+)\*(?!\*)""")
        private val MULTI_SPACE_REGEX = Regex("""[ \t]{2,}""")

        /** 将数据库或 PGN 的单步注释解码为结构化双层注释；空串返回 null。 */
        fun parse(raw: String?): CourseStepNote? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val match = TAG_HEADER_REGEX.find(trimmed)
            if (match == null) {
                return CourseStepNote(source = StepNoteSource.PLAIN, summary = trimmed, detail = null, quality = null)
            }
            val source = when (match.groupValues[1]) {
                StepNoteSource.ORIGINAL_VOICE.tagName -> StepNoteSource.ORIGINAL_VOICE
                StepNoteSource.OPENING_BASIS.tagName -> StepNoteSource.OPENING_BASIS
                else -> StepNoteSource.PLAIN
            }
            val qualityToken = match.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }
            val quality = StepQuality.parseOrNull(qualityToken)
            val body = trimmed.substring(match.range.last + 1).trimStart()
            if (body.isEmpty()) return null
            val normalized = body.replace("\r\n", "\n").replace('\r', '\n')
            val sep = normalized.indexOf("\n\n")
            if (sep < 0) {
                return CourseStepNote(source = source, summary = normalized.trim(), detail = null, quality = quality)
            }
            val summary = normalized.substring(0, sep).trim()
            val detail = normalized.substring(sep + 2).trim().takeIf { it.isNotEmpty() && it != summary }
            return if (summary.isNotEmpty()) {
                CourseStepNote(source = source, summary = summary, detail = detail, quality = quality)
            } else {
                detail?.let { CourseStepNote(source = source, summary = it, detail = null, quality = quality) }
            }
        }

        /**
         * 清洗验收稿 Markdown 符号：剥离 `**加粗**`、`` `着法` ``、`*斜体*` 与多余空白，
         * 确保 JSON、知识库和 UI 绝不泄露任何裸 `**` 或 `` ` ``。
         */
        fun cleanMarkdown(raw: String, stripOuterQuotes: Boolean = false): String {
            var s = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
            // 反复剥离嵌套或相邻的 Markdown 行内标记
            repeat(3) {
                s = BOLD_REGEX.replace(s, "$1")
                s = CODE_REGEX.replace(s, "$1")
                s = ITALIC_REGEX.replace(s, "$1")
            }
            s = s.replace("**", "").replace("`", "")
            s = MULTI_SPACE_REGEX.replace(s, " ").trim()
            if (stripOuterQuotes) {
                s = stripWrappingQuotes(s)
            }
            return s.trim()
        }

        private fun stripWrappingQuotes(input: String): String {
            var s = input.trim()
            while (s.length >= 2) {
                val matched = (s.startsWith("“") && s.endsWith("”")) ||
                    (s.startsWith("\"") && s.endsWith("\"")) ||
                    (s.startsWith("「") && s.endsWith("」"))
                if (!matched) break
                // 仅当首尾引号构成单一包裹对（中间未提前闭合）时剥离
                val open = s.first()
                val close = s.last()
                val inner = s.substring(1, s.length - 1)
                if (open != close && inner.indexOf(close) in 0 until inner.length &&
                    (inner.indexOf(open) < 0 || inner.indexOf(close) < inner.indexOf(open))
                ) {
                    break
                }
                s = inner.trim()
            }
            return s
        }
    }
}
