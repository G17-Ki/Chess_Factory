package com.yijie.xiangqi.pipeline

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** 一个公开语料源：git 仓库 + zip 备用下载地址。 */
data class SourceSpec(
    val id: String,
    val title: String,
    val gitUrl: String,
    val zipUrl: String,
    val license: String,
    val homepage: String,
)

data class FetchResult(val spec: SourceSpec, val dir: File?, val via: String, val attempts: List<String>)

/**
 * 多源回退抓取：缓存 → 本地镜像 → git clone → zip 下载。任一步成功即返回；
 * 全部失败返回 dir = null，管线会仅用仓库内种子语料继续，并在报告里注明。
 */
object Sources {
    val QP_CORPUS = SourceSpec(
        id = "qp-corpus",
        title = "象棋棋谱库（WXF 41,743 局 + 东萍 99,771 局 ICCS PGN；XQF 象棋谱大全 8,557 局；ChessQ 残局杀势 249 局）",
        gitUrl = "https://github.com/jxsword/qp-corpus",
        zipUrl = "https://codeload.github.com/jxsword/qp-corpus/zip/refs/heads/main",
        license = "开源/免费流通棋谱，见各上游仓库声明（CGLemon/chinese-chess-PGN, weiyinfu/xqp, walker8088/ChessQ）",
        homepage = "https://github.com/jxsword/qp-corpus",
    )

    val ALL = listOf(QP_CORPUS)

    fun fetch(spec: SourceSpec, cfg: PipelineConfig): FetchResult {
        val attempts = ArrayList<String>()
        val target = File(cfg.cacheDir, "sources/${spec.id}")
        if (looksComplete(target)) return FetchResult(spec, target, "cache", attempts + "cache: hit")
        attempts += "cache: miss"
        for (m in cfg.mirrors) {
            val d = File(m, spec.id)
            if (looksComplete(d)) return FetchResult(spec, d, "mirror ${m.path}", attempts + "mirror ${d.path}: hit")
            attempts += "mirror ${d.path}: miss"
        }
        if (cfg.offline) return FetchResult(spec, null, "offline", attempts + "network: skipped (--offline)")
        target.parentFile.mkdirs()
        target.deleteRecursively()
        try {
            val p = ProcessBuilder("git", "clone", "--depth", "1", spec.gitUrl, target.path)
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            val ok = p.waitFor(15, TimeUnit.MINUTES) && p.exitValue() == 0
            if (ok && looksComplete(target)) return FetchResult(spec, target, "git", attempts + "git clone: ok")
            attempts += "git clone: failed ${out.lines().lastOrNull { it.isNotBlank() } ?: ""}"
        } catch (e: Exception) {
            attempts += "git clone: ${e.javaClass.simpleName} ${e.message}"
        }
        target.deleteRecursively()
        try {
            val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build()
            val req = HttpRequest.newBuilder(URI(spec.zipUrl)).timeout(Duration.ofMinutes(20)).GET().build()
            val zip = File(cfg.cacheDir, "sources/${spec.id}.zip")
            val resp = client.send(req, HttpResponse.BodyHandlers.ofFile(zip.toPath()))
            if (resp.statusCode() == 200) {
                unzipStrippingRoot(zip, target)
                zip.delete()
                if (looksComplete(target)) return FetchResult(spec, target, "zip", attempts + "zip: ok")
            }
            attempts += "zip: HTTP ${resp.statusCode()}"
        } catch (e: Exception) {
            attempts += "zip: ${e.javaClass.simpleName} ${e.message}"
        }
        return FetchResult(spec, null, "unavailable", attempts)
    }

    private fun looksComplete(d: File): Boolean = d.isDirectory && (d.listFiles()?.any { it.name != ".git" } == true)

    private fun unzipStrippingRoot(zip: File, target: File) {
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                val rel = e.name.substringAfter('/', "")
                if (rel.isEmpty()) continue
                val f = File(target, rel)
                if (!f.canonicalPath.startsWith(target.canonicalPath)) continue
                if (e.isDirectory) f.mkdirs() else { f.parentFile.mkdirs(); f.outputStream().use { zin.copyTo(it) } }
            }
        }
    }
}
