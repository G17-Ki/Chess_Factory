package com.yijie.xiangqi.data.importer

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.game.DhtmlXq
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.core.game.Pgn
import com.yijie.xiangqi.core.game.TextGame
import java.security.MessageDigest

/**
 * 前台剪贴板智能嗅探（纯函数，零 Android 依赖）：
 * 仅在满足严格防误触门槛时返回候选对象，避免普通聊天/网址频繁弹窗打扰。
 */
data class ClipboardCandidate(
    val kind: Kind,
    val payload: String,
    val hash: String,
    val summary: String,
    val primaryActionLabel: String,
    val game: GameTree? = null,
    val fen: String? = null,
) {
    enum class Kind {
        DHTMLXQ,
        PGN,
        FEN,
        CHINESE_TEXT,
        SHARE_URL,
    }
}

object ClipboardSniffer {
    private const val MAX_CLIPBOARD_CHARS = 200_000
    private const val MIN_CHINESE_TEXT_MOVES = 3
    private const val MIN_PGN_MOVES = 2

    fun sniff(raw: String?): ClipboardCandidate? {
        val text = raw?.trim().orEmpty()
        if (text.length < 4 || text.length > MAX_CLIPBOARD_CHARS) return null

        // 1. 东萍 / 天天象棋 DhtmlXQ UBB（最高优先级，全离线即时解析）
        if (DhtmlXq.isDhtmlXq(text)) {
            val tree = runCatching { DhtmlXq.parse(text) }.getOrNull()
            if (tree != null && Importers.verify(tree)) {
                val plies = tree.mainline().size
                val label = if (plies > 0) "识别到东萍棋谱（$plies 步）" else "识别到东萍残局局面"
                return ClipboardCandidate(
                    kind = ClipboardCandidate.Kind.DHTMLXQ,
                    payload = text,
                    hash = sha256(text),
                    summary = label,
                    primaryActionLabel = if (plies > 0) "一键抓漏复盘" else "摆盘拆招",
                    game = tree,
                    fen = tree.startFen,
                )
            }
        }

        // 2. 白名单外部棋谱分享链接（如天天象棋 H5 公开页，允许夹杂中文分享前缀）
        val url = ShareLinkFetcher.extractWhitelistedUrl(text)
        if (url != null) {
            return ClipboardCandidate(
                kind = ClipboardCandidate.Kind.SHARE_URL,
                payload = url,
                hash = sha256(url),
                summary = "识别到棋谱分享链接",
                primaryActionLabel = "尝试解析复盘",
            )
        }

        // 3. 单行 FEN 局面
        if (text.lines().size == 1 && text.count { it == '/' } == 9) {
            val parsed = Fen.parseOrNull(text) ?: runCatching { Fen.parse(text, strict = false) }.getOrNull()
            if (parsed != null) {
                val cleanFen = Fen.format(parsed)
                return ClipboardCandidate(
                    kind = ClipboardCandidate.Kind.FEN,
                    payload = cleanFen,
                    hash = sha256(cleanFen),
                    summary = "识别到 FEN 局面",
                    primaryActionLabel = "摆盘拆招",
                    fen = cleanFen,
                )
            }
        }

        // 4. PGN 棋谱（至少包含 2 半回合合法着法，或显式 [FEN "..."] 头）
        val looksPgn = text.contains(Regex("\\[\\w+\\s+\"")) || text.contains(Regex("(^|\\s)1\\s*\\."))
        if (looksPgn) {
            val tree = runCatching { Pgn.parseAll(text).firstOrNull() }.getOrNull()
            if (tree != null && Importers.verify(tree)) {
                val plies = tree.mainline().size
                val hasFenHeader = tree.headers.containsKey("FEN")
                if (plies >= MIN_PGN_MOVES || hasFenHeader) {
                    val label = if (plies > 0) "识别到 PGN 棋谱（$plies 步）" else "识别到 PGN 残局"
                    return ClipboardCandidate(
                        kind = ClipboardCandidate.Kind.PGN,
                        payload = text,
                        hash = sha256(text),
                        summary = label,
                        primaryActionLabel = if (plies > 0) "一键抓漏复盘" else "摆盘拆招",
                        game = tree,
                        fen = tree.startFen,
                    )
                }
            }
        }

        // 5. 纯中文文本棋谱（防误触门槛：必须连续解析出 ≥ 3 步合法着法）
        val textTree = runCatching { TextGame.parse(text) }.getOrNull()
        if (textTree != null && Importers.verify(textTree)) {
            val plies = textTree.mainline().size
            if (plies >= MIN_CHINESE_TEXT_MOVES) {
                return ClipboardCandidate(
                    kind = ClipboardCandidate.Kind.CHINESE_TEXT,
                    payload = text,
                    hash = sha256(text),
                    summary = "识别到文本棋谱（$plies 步）",
                    primaryActionLabel = "一键抓漏复盘",
                    game = textTree,
                    fen = textTree.startFen,
                )
            }
        }

        return null
    }

    fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX = "0123456789abcdef"
}

/** 剪贴板哈希去重器（保留最近 20 条已处理或已忽略的内容哈希，避免反复弹窗）。 */
class ClipboardDeduper(private val maxEntries: Int = 20) {
    private val seen = LinkedHashSet<String>()

    @Synchronized
    fun shouldPrompt(hash: String): Boolean = hash !in seen

    @Synchronized
    fun markHandled(hash: String) {
        seen.remove(hash)
        seen.add(hash)
        while (seen.size > maxEntries) {
            val first = seen.iterator().next()
            seen.remove(first)
        }
    }

    @Synchronized
    fun clear() {
        seen.clear()
    }
}
