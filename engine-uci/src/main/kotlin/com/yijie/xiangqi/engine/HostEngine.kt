package com.yijie.xiangqi.engine

import java.io.File

/** 宿主机（JVM 测试 / 数据管线）定位仓库内构建的 Pikafish 与配套 NNUE。 */
object HostEngine {
    fun repoRoot(): File {
        System.getProperty("yijie.repoRoot")?.let { return File(it) }
        var d: File? = File("").absoluteFile
        while (d != null) {
            if (File(d, "settings.gradle.kts").exists()) return d
            d = d.parentFile
        }
        return File("").absoluteFile
    }

    fun binary(root: File = repoRoot()): File =
        System.getenv("PIKAFISH_BIN")?.let(::File) ?: File(root, "tools/engine/bin/pikafish")

    fun nnue(root: File = repoRoot()): File = File(root, "engine-pikafish/src/main/assets/engine/pikafish.nnue")

    fun create(threads: Int = 1, hashMb: Int = 64): UciEngine = UciEngine({ ProcessTransport(listOf(binary().absolutePath)) })

    fun defaultOptions(threads: Int = 1, hashMb: Int = 64): Map<String, String> = linkedMapOf(
        "EvalFile" to nnue().absolutePath,
        "Threads" to threads.toString(),
        "Hash" to hashMb.toString(),
        "UCI_ShowWDL" to "true",
    )
}
