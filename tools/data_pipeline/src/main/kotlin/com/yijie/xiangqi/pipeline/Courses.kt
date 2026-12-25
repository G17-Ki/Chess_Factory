package com.yijie.xiangqi.pipeline

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File

/** 视频课程的一讲（目录 + 讲义）。视频文件本身不入库，App 端按 [videoKey]（文件名前缀编号）匹配本地文件。 */
data class CourseLessonRow(
    val id: String,
    val course: String,
    val seq: Int,
    val chapter: String,
    val title: String,
    val subtitle: String?,
    val videoKey: String,
    val notes: String,
)

/** 课程中的一条逐着变化：指向 lines 表中已校验的线路，并带视频时间段与分支深度。 */
data class CourseVarRow(
    val id: String,
    val lessonId: String,
    /** 在种子线路列表中的下标（= lines.id - 1）。 */
    val seedIndex: Int,
    val parentId: String?,
    val title: String,
    val startSec: Int?,
    val endSec: Int?,
    val quote: String?,
    val explanation: String?,
    val sort: Int,
    /** 从初始局面起算，本条变化相较父线的新增分支起点（半回合数）。 */
    val branchPly: Int = 0,
    /** 核验级别："video"（视频画面核验）| "transcript"（转录原谱）| "inferred"（含规则补全）| "review"（含待核着法）。 */
    val verification: String = "video",
)

/** 课程变化经过的局面索引（规范 Zobrist 键 → 所属变化与该步后续规范着法），供变例星图联动。 */
data class CoursePosRow(
    val posKey: Long,
    val varId: String,
    val ply: Int,
    val nextMove: String?,
)

/**
 * 黄丹青《布局一点通》课程目录与讲义：
 * - 目录：content/huangdanqing-lessons.json（48 讲，按本地视频文件整理）；
 * - 讲义：content/huangdanqing-opening-analysis.md 中带〔Cxx〕标注的章节，按讲归集；
 * - 逐着变化：由 [SeedContent] 校验入 lines 后，在此登记时间段与原话。
 */
object Courses {
    const val COURSE = "布局一点通"

    private val json = Json { ignoreUnknownKeys = true }

    fun lessons(contentDir: File): List<CourseLessonRow> {
        val catalog = File(contentDir, "huangdanqing-lessons.json")
        if (!catalog.exists()) return emptyList()
        val md = File(contentDir, "huangdanqing-opening-analysis.md").takeIf { it.exists() }?.readText().orEmpty()
        val notes = extractNotes(md)
        val root = json.parseToJsonElement(catalog.readText()).jsonObject
        return root["lessons"]!!.jsonArray.map { e ->
            val o = e.jsonObject
            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
            val id = s("lesson_id")!!
            CourseLessonRow(
                id = id,
                course = COURSE,
                seq = (o["seq"] as JsonPrimitive).intOrNull!!,
                chapter = s("chapter").orEmpty(),
                title = s("title")!!,
                subtitle = s("subtitle"),
                videoKey = s("video_key")!!,
                notes = notes[id].orEmpty(),
            )
        }
    }

    /** "mm:ss" 或 "h:mm:ss" → 秒。 */
    fun parseTime(s: String?): Int? {
        if (s.isNullOrBlank()) return null
        val parts = s.trim().split(':').map { it.toIntOrNull() ?: return null }
        return parts.fold(0) { acc, v -> acc * 60 + v }
    }

    private val HEADER = Regex("^(#{2,4})\\s+(.*)$")
    private val TAG = Regex("〔([^〕]+)〕")

    /** 〔C05、C07〕〔C08–C12〕〔C22.2〕 → 课程编号集合。 */
    fun parseTags(header: String): Set<String> {
        val out = LinkedHashSet<String>()
        for (m in TAG.findAll(header)) {
            for (tok in m.groupValues[1].split('、', ',', '，').map { it.trim() }) {
                val range = Regex("^C(\\d+)\\s*[–—~\\-]\\s*C(\\d+)$").find(tok)
                if (range != null) {
                    val a = range.groupValues[1].toInt(); val b = range.groupValues[2].toInt()
                    for (i in a..b) out += "C" + i.toString().padStart(2, '0')
                } else if (Regex("^C\\d+(\\.\\d+)?$").matches(tok)) {
                    val (n, frac) = tok.drop(1).split('.').let { it[0] to it.getOrNull(1) }
                    out += "C" + n.toInt().toString().padStart(2, '0') + (frac?.let { ".$it" } ?: "")
                }
            }
        }
        return out
    }

    /** 去掉章节号、节点 ID 与标注：「4.2 ZP-PFM-JQB：进七兵过河车的结构逻辑〔C05、C06〕」→「进七兵过河车的结构逻辑」。 */
    fun cleanHeader(h: String): String {
        var t = TAG.replace(h, "").trim()
        t = t.replace(Regex("^\\d+(\\.\\d+)*\\.?\\s+"), "")
        t = t.replace(Regex("^[A-Z][A-Z0-9]*(-[A-Z0-9]+)*[：:]\\s*"), "")
        return t.trim()
    }

    /** 讲义按讲归集：每个带标注的章节（含其下属小节）归入标注中的每一讲；同一讲不重复收录嵌套章节。 */
    fun extractNotes(md: String): Map<String, String> {
        val lines = md.lines()
        data class H(val idx: Int, val level: Int, val text: String, val tags: Set<String>)
        val headers = lines.mapIndexedNotNull { i, l -> HEADER.find(l)?.let { H(i, it.groupValues[1].length, it.groupValues[2], parseTags(it.groupValues[2])) } }
        val result = LinkedHashMap<String, StringBuilder>()
        val coveredUntil = HashMap<String, Int>()
        for ((hi, h) in headers.withIndex()) {
            if (h.tags.isEmpty()) continue
            val end = headers.drop(hi + 1).firstOrNull { it.level <= h.level }?.idx ?: lines.size
            for (tag in h.tags) {
                if ((coveredUntil[tag] ?: -1) > h.idx) continue
                coveredUntil[tag] = end
                val sb = result.getOrPut(tag) { StringBuilder() }
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append("## ").append(cleanHeader(h.text)).append('\n')
                for (l in lines.subList(h.idx + 1, end)) {
                    val sub = HEADER.find(l)
                    when {
                        sub != null -> sb.append("### ").append(cleanHeader(sub.groupValues[2])).append('\n')
                        l.trimStart().startsWith("|") -> {
                            val cells = l.trim().trim('|').split('|').map { it.trim() }
                            if (cells.all { it.matches(Regex("^:?-{2,}:?$")) }) continue
                            sb.append("- ").append(cells.joinToString("｜")).append('\n')
                        }
                        l.trim() == "---" -> {}
                        else -> sb.append(l.trimEnd()).append('\n')
                    }
                }
            }
        }
        return result.mapValues { (_, sb) -> sb.toString().replace(Regex("\n{3,}"), "\n\n").trim() }
    }
}
