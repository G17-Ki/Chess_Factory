package com.yijie.xiangqi.pipeline

import java.io.File
import java.time.Duration
import java.time.Instant

/** 管线配置（命令行参数解析见 [PipelineConfig.parse]）。 */
data class PipelineConfig(
    val repoRoot: File,
    /** 公开语料缓存目录（git clone / zip 解压结果）。 */
    val cacheDir: File,
    /** 本地镜像目录（已下载的语料，按 sourceId 子目录查找），优先于网络。 */
    val mirrors: List<File>,
    val workDir: File,
    val outDb: File,
    val reportFile: File,
    val workers: Int,
    val offline: Boolean,
    /** 快速模式：缩小规模（单元测试与冒烟用）。 */
    val quick: Boolean,
    val bookMaxPly: Int,
    val bookMinGames: Int,
    val evalDepth: Int,
    val verifyDepth: Int,
    val maxGames: Int,
    val maxPuzzles: Int,
    val maxEndgames: Int,
) {
    companion object {
        fun parse(args: Array<String>, repoRoot: File): PipelineConfig {
            val m = HashMap<String, String>()
            val flags = HashSet<String>()
            var i = 0
            while (i < args.size) {
                val a = args[i]
                if (a.startsWith("--")) {
                    val k = a.removePrefix("--")
                    if (i + 1 < args.size && !args[i + 1].startsWith("--")) { m[k] = args[i + 1]; i += 2 } else { flags += k; i++ }
                } else i++
            }
            val quick = "quick" in flags
            val home = File(System.getProperty("user.home"))
            val mirrors = (m["mirror"]?.split(',')?.map(::File) ?: listOf(File(home, "xq_build/sources"))).filter { it.isDirectory }
            return PipelineConfig(
                repoRoot = repoRoot,
                cacheDir = File(m["cache"] ?: File(repoRoot, "tools/data_pipeline/cache").path),
                mirrors = mirrors,
                workDir = File(m["work"] ?: File(repoRoot, "tools/data_pipeline/work").path),
                outDb = File(m["out"] ?: File(repoRoot, "core-data/src/main/assets/xiangqi_knowledge.db").path),
                reportFile = File(m["report"] ?: File(repoRoot, "docs/DATA_REPORT.md").path),
                workers = m["workers"]?.toInt() ?: (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 18),
                offline = "offline" in flags,
                quick = quick,
                bookMaxPly = m["book-ply"]?.toInt() ?: if (quick) 12 else 30,
                bookMinGames = m["book-min"]?.toInt() ?: if (quick) 3 else 8,
                evalDepth = m["eval-depth"]?.toInt() ?: if (quick) 8 else 12,
                verifyDepth = m["verify-depth"]?.toInt() ?: if (quick) 10 else 16,
                maxGames = m["games"]?.toInt() ?: if (quick) 30 else 2400,
                maxPuzzles = m["puzzles"]?.toInt() ?: if (quick) 20 else 1600,
                maxEndgames = m["endgames"]?.toInt() ?: if (quick) 10 else 400,
            )
        }
    }
}

object Log {
    private val t0 = Instant.now()
    fun i(msg: String) {
        val s = Duration.between(t0, Instant.now()).seconds
        println(String.format("[%02d:%02d:%02d] %s", s / 3600, s / 60 % 60, s % 60, msg))
    }
}

/** 管线统计（写入报告）。 */
class Stats {
    val sections = LinkedHashMap<String, LinkedHashMap<String, Any>>()
    fun put(section: String, key: String, value: Any) { sections.getOrPut(section) { LinkedHashMap() }[key] = value }
    fun inc(section: String, key: String, by: Int = 1) {
        val s = sections.getOrPut(section) { LinkedHashMap() }
        s[key] = ((s[key] as? Int) ?: 0) + by
    }
    fun get(section: String, key: String): Any? = sections[section]?.get(key)
}
