package com.yijie.xiangqi.engine

/** UCI 协议文本解析（纯函数，便于单元测试）。 */
object UciParser {
    fun parseInfo(line: String): PvInfo? {
        if (!line.startsWith("info ")) return null
        val t = line.split(' ').filter { it.isNotEmpty() }
        if ("pv" !in t && "score" !in t) return null
        var i = 1
        var info = PvInfo()
        var cp: Int? = null
        var mate: Int? = null
        var bound = Score.Bound.EXACT
        while (i < t.size) {
            when (t[i]) {
                "depth" -> { info = info.copy(depth = t.getOrNull(i + 1)?.toIntOrNull() ?: 0); i += 2 }
                "seldepth" -> { info = info.copy(seldepth = t.getOrNull(i + 1)?.toIntOrNull() ?: 0); i += 2 }
                "multipv" -> { info = info.copy(multipv = t.getOrNull(i + 1)?.toIntOrNull() ?: 1); i += 2 }
                "nodes" -> { info = info.copy(nodes = t.getOrNull(i + 1)?.toLongOrNull() ?: 0); i += 2 }
                "nps" -> { info = info.copy(nps = t.getOrNull(i + 1)?.toLongOrNull() ?: 0); i += 2 }
                "time" -> { info = info.copy(timeMs = t.getOrNull(i + 1)?.toLongOrNull() ?: 0); i += 2 }
                "hashfull" -> { info = info.copy(hashfull = t.getOrNull(i + 1)?.toIntOrNull() ?: 0); i += 2 }
                "score" -> {
                    i++
                    while (i < t.size) {
                        when (t[i]) {
                            "cp" -> { cp = t.getOrNull(i + 1)?.toIntOrNull(); i += 2 }
                            "mate" -> { mate = t.getOrNull(i + 1)?.toIntOrNull(); i += 2 }
                            "lowerbound" -> { bound = Score.Bound.LOWER; i++ }
                            "upperbound" -> { bound = Score.Bound.UPPER; i++ }
                            else -> break
                        }
                    }
                }
                "wdl" -> {
                    val w = t.getOrNull(i + 1)?.toIntOrNull()
                    val d = t.getOrNull(i + 2)?.toIntOrNull()
                    val l = t.getOrNull(i + 3)?.toIntOrNull()
                    if (w != null && d != null && l != null) info = info.copy(wdl = Wdl(w, d, l))
                    i += 4
                }
                "pv" -> { info = info.copy(pv = t.subList(i + 1, t.size).toList()); i = t.size }
                else -> i++
            }
        }
        if (cp == null && mate == null) return null
        return info.copy(score = Score(cp, mate, bound))
    }

    /** 返回 (bestmove, ponder)；"(none)" 表示无合法着法。 */
    fun parseBestMove(line: String): Pair<String?, String?>? {
        if (!line.startsWith("bestmove")) return null
        val t = line.split(' ').filter { it.isNotEmpty() }
        val best = t.getOrNull(1)?.takeIf { it != "(none)" && it != "0000" }
        val ponderIdx = t.indexOf("ponder")
        val ponder = if (ponderIdx > 0) t.getOrNull(ponderIdx + 1) else null
        return best to ponder
    }

    /** 解析 "option name X type spin default 16 min 1 max 33554432" → (X, default)。 */
    fun parseOption(line: String): Pair<String, String>? {
        if (!line.startsWith("option name ")) return null
        val rest = line.removePrefix("option name ")
        val typeIdx = rest.indexOf(" type ")
        if (typeIdx < 0) return null
        val name = rest.substring(0, typeIdx)
        val def = Regex(" default (\\S*)").find(rest)?.groupValues?.get(1) ?: ""
        return name to def
    }
}
