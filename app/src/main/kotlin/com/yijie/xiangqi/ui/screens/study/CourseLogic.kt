package com.yijie.xiangqi.ui.screens.study

/**
 * 视频课程的纯逻辑（无 Android 依赖，便于单元测试）：
 * 视频文件名 ↔ 讲次编号匹配、讲义轻量 Markdown 解析、时间显示。
 */
object CourseVideoMatcher {
    private val VIDEO_EXT = setOf("mp4", "m4v", "mkv", "mov", "avi", "flv", "wmv", "webm", "3gp", "ts")
    private val PREFIX = Regex("""^\s*(\d+)(?:\.(\d+))?""")

    fun isVideo(name: String): Boolean = name.substringAfterLast('.', "").trim().lowercase() in VIDEO_EXT

    /** 编号归一："02" → "2"，"22.2" → "22.2"，"07.10" → "7.10"；非编号返回 null。 */
    fun normalize(key: String): String? {
        val m = PREFIX.find(key) ?: return null
        val major = m.groupValues[1].trimStart('0').ifEmpty { "0" }
        val minor = m.groupValues[2]
        return if (minor.isEmpty()) major else "$major.$minor"
    }

    /** 视频文件名的讲次编号：`02、布局三大原则课程简介.mp4` → "2"，`22.3推荐一招进攻反宫马 .mp4` → "22.3"。非视频文件返回 null。 */
    fun keyOf(fileName: String): String? = if (isVideo(fileName)) normalize(fileName) else null

    /**
     * 文件列表 → 归一编号 → 文件。同号多个文件时取文件名最短的（“x(1).mp4”之类副本靠后），再按字典序（稳定）。
     * [files] 为（文件名, 句柄）。
     */
    fun <T> match(files: List<Pair<String, T>>): Map<String, T> {
        val out = LinkedHashMap<String, T>()
        for ((name, h) in files.sortedWith(compareBy({ it.first.trim().length }, { it.first }))) {
            val k = keyOf(name) ?: continue
            if (k !in out) out[k] = h
        }
        return out
    }

    /**
     * 文件头是否为系统播放器能识别的标准容器（MP4/MOV ftyp、MPEG-TS 0x47、Matroska/WebM、AVI、FLV、3GP）。
     * 头部被改写（例如课程平台的加密/专用格式）的文件返回 false，界面据此提示，而不是显示“已就绪”。
     */
    fun isStandardContainer(head: ByteArray): Boolean {
        if (head.size < 12) return false
        fun at(i: Int, s: String) = s.indices.all { head[i + it] == s[it].code.toByte() }
        return at(4, "ftyp") || at(4, "moov") || at(4, "mdat") || at(4, "free") || at(4, "wide") ||
            (head[0] == 0x47.toByte() && (head.size < 189 || head[188] == 0x47.toByte())) ||
            (head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()) ||
            (at(0, "RIFF") && at(8, "AVI ")) || at(0, "FLV")
    }

    /** 某讲（[videoKey] 如 "05"）对应的文件。 */
    fun <T> find(videos: Map<String, T>, videoKey: String): T? = normalize(videoKey)?.let { videos[it] }
}

/** 讲义块。 */
sealed interface NoteBlock {
    data class Heading(val text: String, val level: Int) : NoteBlock
    data class Paragraph(val text: String) : NoteBlock
    data class Bullet(val text: String) : NoteBlock
    data class Code(val text: String) : NoteBlock
}

object CourseNotes {
    /** 轻量 Markdown：`##`/`###` 标题、`-`/`*` 列表、``` 代码块、空行分段；行内 `**加粗**` 由 [boldSpans] 处理。 */
    fun parse(md: String): List<NoteBlock> {
        val out = ArrayList<NoteBlock>()
        val para = StringBuilder()
        val code = StringBuilder()
        var inCode = false
        fun flush() {
            if (para.isNotEmpty()) { out += NoteBlock.Paragraph(para.toString()); para.clear() }
        }
        for (raw in md.replace("\r", "").split('\n')) {
            val line = raw.trimEnd()
            if (line.trimStart().startsWith("```")) {
                if (inCode) { out += NoteBlock.Code(code.toString().trimEnd('\n')); code.clear(); inCode = false }
                else { flush(); inCode = true }
                continue
            }
            if (inCode) { code.append(line).append('\n'); continue }
            val t = line.trim()
            when {
                t.isEmpty() -> flush()
                t.startsWith("#") -> {
                    flush()
                    val level = t.takeWhile { it == '#' }.length
                    t.drop(level).trim().takeIf { it.isNotEmpty() }?.let { out += NoteBlock.Heading(it, level) }
                }
                t.startsWith("- ") || t.startsWith("* ") -> { flush(); out += NoteBlock.Bullet(t.drop(2).trim()) }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(t) }
            }
        }
        if (inCode && code.isNotEmpty()) out += NoteBlock.Code(code.toString().trimEnd('\n'))
        flush()
        return out
    }

    /** 拆出 `**加粗**`：返回（文本片段, 是否加粗）。未闭合的 ** 按原文保留。 */
    fun boldSpans(text: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        var i = 0
        while (i < text.length) {
            val s = text.indexOf("**", i)
            val e = if (s >= 0) text.indexOf("**", s + 2) else -1
            if (s < 0 || e < 0) { out += text.substring(i) to false; break }
            if (s > i) out += text.substring(i, s) to false
            if (e > s + 2) out += text.substring(s + 2, e) to true
            i = e + 2
        }
        return out
    }

    /** 秒 → "m:ss" / "h:mm:ss"。 */
    fun time(sec: Int?): String {
        if (sec == null || sec < 0) return "—"
        val h = sec / 3600
        val m = sec % 3600 / 60
        val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
