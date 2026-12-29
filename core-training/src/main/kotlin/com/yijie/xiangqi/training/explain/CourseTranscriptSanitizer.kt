package com.yijie.xiangqi.training.explain

/**
 * 《布局一点通》`course_vars.quote` 轻量象棋语音转写（ASR）纠错清洗器。
 * 仅做确定性高频象棋术语同音纠错，绝不改写或杜撰讲师原意。
 */
object CourseTranscriptSanitizer {

    private val REPLACEMENTS: List<Pair<String, String>> = listOf(
        "视角炮" to "仕角炮",
        "士角泡" to "仕角炮",
        "反攻马" to "反宫马",
        "单体马" to "单提马",
        "平风马" to "屏风马",
        "对平马" to "对屏风马",
        "盘和马" to "盘河马",
        "足邻居" to "卒林车",
        "村邻居" to "卒林车",
        "卒邻居" to "卒林车",
        "巡和车" to "巡河车",
        "旬河车" to "巡河车",
        "骑和车" to "骑河车",
        "两桶水" to "两头蛇",
        "两头舌" to "两头蛇",
        "跳编码" to "跳边马",
        "武器炮" to "五七炮",
        "五八泡" to "五八炮",
        "五九泡" to "五九炮",
        "五六泡" to "五六炮",
        "过宫泡" to "过宫炮",
        "中泡" to "中炮",
        "窝心帽" to "窝心马",
        "窝心泡" to "窝心炮",
        "空心泡" to "空心炮",
        "空头泡" to "空头炮",
        "泡二平九" to "炮2平9",
        "泡八平九" to "炮8平9",
        "红旗" to "红棋",
        "黑旗" to "黑棋",
        "铁门酸" to "铁门栓",
        "卧槽吗" to "卧槽马",
        "仙人之路" to "仙人指路",
        "卒底泡" to "卒底炮",
        "金钩泡" to "金钩炮",
        "可以评" to "可以平",
    )

    fun sanitize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var out = raw.trim()
        for ((bad, good) in REPLACEMENTS) {
            if (bad in out) out = out.replace(bad, good)
        }
        return out
    }
}
