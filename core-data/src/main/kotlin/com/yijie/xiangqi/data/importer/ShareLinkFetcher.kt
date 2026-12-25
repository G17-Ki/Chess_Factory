package com.yijie.xiangqi.data.importer

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.game.DhtmlXq
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.core.game.Pgn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * 外部象棋平台公开分享页合规抓取与静态提取器（严守 DEC-005）：
 * - 仅对白名单域名发起标准 HTTP GET（超时 ≤ 6s、重定向 ≤ 3 次、响应体上限 2 MB）；
 * - 零 WebView、零登录态模拟、零反爬/私有协议破解；
 * - 遇登录墙 / 401 / 403 / 超时 / 无公开棋谱载荷时，静默返回 [ShareLinkResult.NeedsFallback]，引导双路无痛兜底。
 */
sealed interface ShareLinkResult {
    data class ParsedGame(val tree: GameTree, val formatLabel: String, val sourceUrl: String) : ShareLinkResult
    data class ParsedPosition(val fen: String, val sourceUrl: String) : ShareLinkResult
    data class NeedsFallback(val reason: String, val sourceUrl: String) : ShareLinkResult
}

class ShareLinkFetcher(baseClient: OkHttpClient) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun fetch(rawUrl: String): ShareLinkResult = withContext(Dispatchers.IO) {
        val startUrl = extractWhitelistedUrl(rawUrl)
            ?: return@withContext ShareLinkResult.NeedsFallback("该链接不在公开棋谱支持域名范围内", rawUrl)
        try {
            var currentUrl = startUrl
            for (redirects in 0..MAX_REDIRECTS) {
                val req = Request.Builder()
                    .url(currentUrl)
                    .header("Accept", "text/html,application/json,text/plain;q=0.9,*/*;q=0.8")
                    .header("User-Agent", "YiJieXiangqi/1.0")
                    .get()
                    .build()
                var nextUrl: String? = null
                client.newCall(req).execute().use { resp ->
                    val code = resp.code
                    if (code in 300..399) {
                        val loc = resp.header("Location")?.trim()
                        if (loc.isNullOrEmpty() || redirects >= MAX_REDIRECTS) {
                            return@withContext ShareLinkResult.NeedsFallback("分享链接跳转次数过多，未能直达公开棋谱", startUrl)
                        }
                        val next = resolveRedirect(currentUrl, loc)
                            ?: return@withContext ShareLinkResult.NeedsFallback("分享链接跳转地址无效", startUrl)
                        if (!isHttpUrl(next)) {
                            return@withContext ShareLinkResult.NeedsFallback("分享页跳转至非网页协议，无法直接读取", startUrl)
                        }
                        if (isLoginRedirect(next)) {
                            return@withContext ShareLinkResult.NeedsFallback("该分享页需要登录后才能查看完整棋谱", startUrl)
                        }
                        nextUrl = next
                        return@use
                    }
                    if (code == 401 || code == 403 || code == 429) {
                        return@withContext ShareLinkResult.NeedsFallback("该分享页暂未对外部公开访问（状态码 $code）", startUrl)
                    }
                    if (code !in 200..299) {
                        return@withContext ShareLinkResult.NeedsFallback("未能获取分享页内容（状态码 $code）", startUrl)
                    }
                    val body = resp.body
                        ?: return@withContext ShareLinkResult.NeedsFallback("分享页返回为空", startUrl)
                    val bytes = readBounded(body.byteStream(), MAX_BODY_BYTES)
                    val html = com.yijie.xiangqi.core.game.TextDecoding.decode(bytes)
                    return@withContext extractFromHtml(html, currentUrl)
                }
                currentUrl = nextUrl ?: return@withContext ShareLinkResult.NeedsFallback("分享链接解析中断", startUrl)
            }
            ShareLinkResult.NeedsFallback("分享链接跳转次数过多，未能直达公开棋谱", startUrl)
        } catch (_: java.net.SocketTimeoutException) {
            ShareLinkResult.NeedsFallback("读取分享页超时，请改用粘贴棋谱或手动摆盘", startUrl)
        } catch (_: Exception) {
            ShareLinkResult.NeedsFallback("暂时无法联网读取该分享页，可随时离线粘贴棋谱或摆盘", startUrl)
        }
    }

    private fun readBounded(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private fun resolveRedirect(base: String, location: String): String? =
        runCatching { URI(base).resolve(location).toString() }.getOrNull()

    private fun isHttpUrl(url: String): Boolean {
        val scheme = runCatching { URI(url).scheme?.lowercase() }.getOrNull()
        return scheme == "http" || scheme == "https"
    }

    private fun isLoginRedirect(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("ptlogin") || lower.contains("open.weixin.qq.com") || lower.contains("/login")
    }

    companion object {
        private const val MAX_REDIRECTS = 3
        private const val MAX_BODY_BYTES = 2 * 1024 * 1024

        private val WHITELIST_HOSTS = setOf(
            "qqchess.qq.com",
            "h5.qq.com",
            "url.cn",
            "w.url.cn",
            "c.pc.qq.com",
            "dpxq.com",
            "xqipu.com",
            "zbtool.store",
        )

        private val URL_RE = Regex("https?://[^\\s\\u4e00-\\u9fa5\"'<>\\[\\]()（）]+", RegexOption.IGNORE_CASE)
        private val TRAILING_PUNCT = setOf('，', '。', '！', '？', '、', ',', '.', '!', '?', ';', '；', ')', '）', '】', '》')

        private val JSON_BINIT_RE = Regex("(?i)(?:DhtmlXQ_)?binit[\"']?\\s*[:=]\\s*[\"']?([0-9]{64})[\"']?")
        private val JSON_MOVELIST_RE = Regex("(?i)(?:DhtmlXQ_)?movelist[\"']?\\s*[:=]\\s*[\"']?([0-9]{4,})[\"']?")
        private val JSON_TITLE_RE = Regex("(?i)(?:DhtmlXQ_)?title[\"']?\\s*[:=]\\s*[\"']([^\"'<>\\r\\n]{1,60})[\"']")
        private val JSON_RED_RE = Regex("(?i)(?:DhtmlXQ_)?red[\"']?\\s*[:=]\\s*[\"']([^\"'<>\\r\\n]{1,32})[\"']")
        private val JSON_BLACK_RE = Regex("(?i)(?:DhtmlXQ_)?black[\"']?\\s*[:=]\\s*[\"']([^\"'<>\\r\\n]{1,32})[\"']")
        private val EMBEDDED_FEN_RE = Regex("([rnbakcpheRNBAKCPHE1-9]+/){9}[rnbakcpheRNBAKCPHE1-9]+(?:\\s+[wb])?")
        private val EMBEDDED_PGN_RE = Regex("\\[(?:Event|Game|Red|Black)\\s+\"[^\"]+\"][\\s\\S]{10,4000}")

        fun isWhitelistedUrl(url: String): Boolean {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
            return WHITELIST_HOSTS.any { allowed -> host == allowed || host.endsWith(".$allowed") }
        }

        fun extractWhitelistedUrl(text: String): String? {
            for (m in URL_RE.findAll(text)) {
                val cleaned = m.value.trimEnd { it in TRAILING_PUNCT }
                if (isWhitelistedUrl(cleaned)) return cleaned
            }
            return null
        }

        /**
         * 纯静态公开载荷提取（可离线单测）：
         * 依次尝试 DhtmlXQ UBB → 内嵌 binit/movelist 字段 → 内嵌 PGN → 静态 FEN。
         */
        fun extractFromHtml(rawHtml: String, sourceUrl: String): ShareLinkResult {
            val normalized = rawHtml
                .replace("\\/", "/")
                .replace("\\n", "\n")
                .replace("&quot;", "\"")
                .replace("&#34;", "\"")

            // 1. 直接包含 DhtmlXQ UBB 块
            if (DhtmlXq.isDhtmlXq(normalized)) {
                val tree = runCatching { DhtmlXq.parse(normalized) }.getOrNull()
                if (tree != null && Importers.verify(tree) && (tree.mainline().isNotEmpty() || normalized.contains("binit", ignoreCase = true))) {
                    return ShareLinkResult.ParsedGame(tree, "东萍 UBB", sourceUrl)
                }
            }

            // 2. H5 页面 JSON / JS 中内嵌的 binit + movelist
            val movelist = JSON_MOVELIST_RE.find(normalized)?.groupValues?.getOrNull(1)
            val binit = JSON_BINIT_RE.find(normalized)?.groupValues?.getOrNull(1)
            if (movelist != null && movelist.length >= 4) {
                val synthetic = buildString {
                    if (binit != null) append("[DhtmlXQ_binit]").append(binit).append("[/DhtmlXQ_binit]\n")
                    JSON_TITLE_RE.find(normalized)?.groupValues?.getOrNull(1)?.let {
                        append("[DhtmlXQ_title]").append(it).append("[/DhtmlXQ_title]\n")
                    }
                    JSON_RED_RE.find(normalized)?.groupValues?.getOrNull(1)?.let {
                        append("[DhtmlXQ_red]").append(it).append("[/DhtmlXQ_red]\n")
                    }
                    JSON_BLACK_RE.find(normalized)?.groupValues?.getOrNull(1)?.let {
                        append("[DhtmlXQ_black]").append(it).append("[/DhtmlXQ_black]\n")
                    }
                    append("[DhtmlXQ_movelist]").append(movelist).append("[/DhtmlXQ_movelist]")
                }
                val tree = runCatching { DhtmlXq.parse(synthetic) }.getOrNull()
                if (tree != null && Importers.verify(tree) && tree.mainline().isNotEmpty()) {
                    return ShareLinkResult.ParsedGame(tree, "H5 分享棋谱", sourceUrl)
                }
            }

            // 3. 页面内嵌 PGN
            EMBEDDED_PGN_RE.find(normalized)?.value?.let { pgnBlock ->
                val tree = runCatching { Pgn.parseAll(pgnBlock).firstOrNull() }.getOrNull()
                if (tree != null && Importers.verify(tree) && tree.mainline().size >= 2) {
                    return ShareLinkResult.ParsedGame(tree, "H5 内嵌 PGN", sourceUrl)
                }
            }

            // 4. 页面内嵌静态 FEN（仅残局分享页）
            EMBEDDED_FEN_RE.find(normalized)?.value?.let { rawFen ->
                val fenText = if (rawFen.contains(' ')) rawFen else "$rawFen w"
                val pos = runCatching { Fen.parse(fenText, strict = false) }.getOrNull()
                if (pos != null) {
                    return ShareLinkResult.ParsedPosition(Fen.format(pos), sourceUrl)
                }
            }

            val looksGated = normalized.contains("扫码登录") ||
                normalized.contains("请先登录") ||
                normalized.contains("微信登录") ||
                normalized.contains("QQ登录")
            val reason = if (looksGated) {
                "该分享页受登录保护，无法直接读取棋谱"
            } else {
                "该分享页未公开文本棋谱，可粘贴东萍 UBB 或直接 15 秒摆盘"
            }
            return ShareLinkResult.NeedsFallback(reason, sourceUrl)
        }
    }
}
