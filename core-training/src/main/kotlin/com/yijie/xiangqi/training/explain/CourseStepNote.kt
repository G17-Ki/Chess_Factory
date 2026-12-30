package com.yijie.xiangqi.training.explain

/** 逐着精讲注释来源标记（零 DB Schema 改动，通过 `lines.comments` 文本前缀编解码）。 */
enum class StepNoteSource(val prefix: String, val badgeLabel: String) {
    /** 直接提炼自黄丹青老师在对应秒段的原话讲解。 */
    ORIGINAL_VOICE("[原声]", "黄丹青原声"),
    /** 公共开局铺垫或连贯承接步的客观棋理解读。 */
    OPENING_BASIS("[基础]", "开局承接"),
    /** 用户导入 PGN 或非课程棋谱的普通注释（100% 向后兼容）。 */
    PLAIN("", "棋谱注释"),
}

/**
 * 课程逐着双层精讲注释模型（供 `:tools:data_pipeline` 回灌编码与 `:app` 打谱/速背解码共用）。
 *
 * 编码协议（兼容 `schema_version = 1`）：
 * - `[原声] <精炼一句原因>\n\n<详细棋理与后续步骤拆解>`
 * - `[基础] <精炼一句原因>\n\n<详细棋理与后续步骤拆解>`
 * - 若 `detail` 为空或与 `summary` 等价，则仅保留前缀与 `summary`（不留尾空行）；
 * - 无前缀的普通注释自动降级为 `PLAIN(summary = raw, detail = null)`。
 */
data class CourseStepNote(
    val source: StepNoteSource,
    val summary: String,
    val detail: String? = null,
) {
    /** 是否为《布局一点通》回灌的结构化课程精讲（原声精讲或开局承接）。 */
    val isStructuredCourseNote: Boolean
        get() = source != StepNoteSource.PLAIN

    fun encode(): String {
        val cleanSummary = summary.trim()
        val cleanDetail = detail?.trim()?.takeIf { it.isNotEmpty() && it != cleanSummary }
        val head = if (source.prefix.isNotEmpty()) "${source.prefix} $cleanSummary" else cleanSummary
        return if (cleanDetail != null) "$head\n\n$cleanDetail" else head
    }

    companion object {
        private val BOLD_REGEX = Regex("""\*\*(.+?)\*\*""")
        private val CODE_REGEX = Regex("""`([^`]*)`""")
        private val ITALIC_REGEX = Regex("""(?<!\*)\*([^*]+)\*(?!\*)""")
        private val MULTI_SPACE_REGEX = Regex("""[ \t]{2,}""")

        /** 将数据库或 PGN 的单步注释解码为结构化双层注释；空串返回 null。 */
        fun parse(raw: String?): CourseStepNote? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val (source, body) = when {
                trimmed.startsWith(StepNoteSource.ORIGINAL_VOICE.prefix) ->
                    StepNoteSource.ORIGINAL_VOICE to trimmed.removePrefix(StepNoteSource.ORIGINAL_VOICE.prefix).trimStart()
                trimmed.startsWith(StepNoteSource.OPENING_BASIS.prefix) ->
                    StepNoteSource.OPENING_BASIS to trimmed.removePrefix(StepNoteSource.OPENING_BASIS.prefix).trimStart()
                else ->
                    StepNoteSource.PLAIN to trimmed
            }
            if (body.isEmpty()) return null
            if (source == StepNoteSource.PLAIN) {
                return CourseStepNote(source = StepNoteSource.PLAIN, summary = body, detail = null)
            }
            val normalized = body.replace("\r\n", "\n").replace('\r', '\n')
            val sep = normalized.indexOf("\n\n")
            if (sep < 0) {
                return CourseStepNote(source = source, summary = normalized.trim(), detail = null)
            }
            val summary = normalized.substring(0, sep).trim()
            val detail = normalized.substring(sep + 2).trim().takeIf { it.isNotEmpty() && it != summary }
            return if (summary.isNotEmpty()) {
                CourseStepNote(source = source, summary = summary, detail = detail)
            } else {
                detail?.let { CourseStepNote(source = source, summary = it, detail = null) }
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
