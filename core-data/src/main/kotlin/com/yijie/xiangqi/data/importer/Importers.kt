package com.yijie.xiangqi.data.importer

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.game.Cbr
import com.yijie.xiangqi.core.game.DhtmlXq
import com.yijie.xiangqi.core.game.FormatException
import com.yijie.xiangqi.core.game.GameImporter
import com.yijie.xiangqi.core.game.GameNode
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.core.game.Pgn
import com.yijie.xiangqi.core.game.TextDecoding
import com.yijie.xiangqi.data.db.SqlDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 可识别的导入格式。 */
enum class ImportFormat(val label: String) {
    XQF("XQF 棋谱"),
    CBR("象棋桥 CBR 棋谱"),
    CBL("象棋桥 CBL 棋库"),
    OBK("OBK 开局库"),
    DHTMLXQ("东萍/天天象棋 UBB"),
    PGN("PGN 棋谱"),
    FEN("FEN 局面"),
    TEXT("中文文本棋谱"),
}

sealed interface ImportResult {
    /** 识别出的格式；无法识别时为 null。 */
    val format: ImportFormat?

    /** 棋谱（一盘或多盘）。每个着法都已由规则内核校验。 */
    data class Games(override val format: ImportFormat, val games: List<GameTree>, val failures: Int) : ImportResult

    /** 单个局面。 */
    data class SinglePosition(val fen: String) : ImportResult {
        override val format: ImportFormat get() = ImportFormat.FEN
    }

    /** 开局库。 */
    data class Book(val book: ObkBook, val name: String) : ImportResult {
        override val format: ImportFormat get() = ImportFormat.OBK
    }

    data class Failed(override val format: ImportFormat?, val reason: String) : ImportResult
}

/**
 * 统一导入入口：按魔数 / 内容识别 XQF、CBR、CBL、OBK、PGN（ICCS / 中文着法）、FEN、纯中文文本（UTF-8 / GBK 自动识别）。
 * OBK 为 SQLite 文件，需要 [openSqlite]（Android 用 AndroidSqlDb，测试用 JDBC）。
 */
class Importers(
    private val openSqlite: (File) -> SqlDb,
    private val tempDir: File,
    private val obk: ObkImporter = ObkImporter(),
) {

    /** 仅根据内容与文件名判断格式（不解析）。 */
    fun detect(bytes: ByteArray, fileName: String = ""): ImportFormat {
        val lower = fileName.lowercase()
        if (bytes.size >= 16 && String(bytes, 0, 15, Charsets.US_ASCII) == "SQLite format 3") return ImportFormat.OBK
        if (bytes.size >= 2 && bytes[0] == 'X'.code.toByte() && bytes[1] == 'Q'.code.toByte()) return ImportFormat.XQF
        if (Cbr.isCbl(bytes)) return ImportFormat.CBL
        if (Cbr.isCbr(bytes)) return ImportFormat.CBR
        val text = TextDecoding.decode(bytes).trim()
        if (DhtmlXq.isDhtmlXq(text)) return ImportFormat.DHTMLXQ
        if (text.lines().size == 1 && runCatching { Fen.parse(text, strict = false) }.isSuccess) return ImportFormat.FEN
        if (lower.endsWith(".pgn") || text.contains(Regex("\\[\\w+\\s+\"")) || text.contains(Regex("(^|\\s)1\\s*\\."))) return ImportFormat.PGN
        return ImportFormat.TEXT
    }

    /** 解析导入文件。失败返回 [ImportResult.Failed]（不抛异常）。在 IO 线程执行。 */
    suspend fun import(bytes: ByteArray, fileName: String = ""): ImportResult = withContext(Dispatchers.IO) {
        val fmt = detect(bytes, fileName)
        try {
            when (fmt) {
                ImportFormat.OBK -> importObk(bytes, fileName)
                ImportFormat.FEN -> {
                    val pos = Fen.parse(TextDecoding.decode(bytes).trim(), strict = false)
                    ImportResult.SinglePosition(Fen.format(pos))
                }
                else -> {
                    val r = GameImporter.import(bytes, fileName)
                    val games = r.games.filter { verify(it) }
                    if (games.isEmpty()) ImportResult.Failed(fmt, "未解析出有效棋谱")
                    else ImportResult.Games(formatOf(r.format, fmt), games, r.failures + (r.games.size - games.size))
                }
            }
        } catch (e: FormatException) {
            ImportResult.Failed(fmt, e.message ?: "格式错误")
        } catch (e: ObkException) {
            ImportResult.Failed(fmt, e.message ?: "开局库错误")
        } catch (e: IllegalArgumentException) {
            ImportResult.Failed(fmt, e.message ?: "棋谱含非法着法或局面")
        } catch (e: java.io.IOException) {
            ImportResult.Failed(fmt, e.message ?: "读取失败")
        } catch (e: RuntimeException) {
            ImportResult.Failed(fmt, e.message ?: e.javaClass.simpleName)
        }
    }

    /** 直接打开磁盘上的 OBK 文件。 */
    fun importObkFile(file: File, name: String = file.name): ImportResult.Book =
        openSqlite(file).use { db -> ImportResult.Book(obk.import(db), name) }

    private fun importObk(bytes: ByteArray, fileName: String): ImportResult {
        tempDir.mkdirs()
        val tmp = File.createTempFile("import_", ".obk", tempDir)
        try {
            tmp.writeBytes(bytes)
            return importObkFile(tmp, fileName.ifBlank { "导入开局库" })
        } finally {
            tmp.delete()
            File(tmp.path + "-journal").delete()
        }
    }

    private fun formatOf(s: String, fallback: ImportFormat): ImportFormat =
        ImportFormat.entries.firstOrNull { it.name == s } ?: fallback

    companion object {
        /**
         * 二次校验：从根重放整棵树，每个着法都必须在父局面合法，且 FEN 与重放结果一致。
         * （GameTree.addMove 已校验，这里防御第三方构造的树。）
         */
        fun verify(tree: GameTree): Boolean {
            fun walk(n: GameNode): Boolean {
                val pos = n.position()
                for (c in n.children) {
                    val m = c.move ?: return false
                    if (!pos.isLegal(m)) return false
                    val after = pos.copy().also { it.makeMove(m) }
                    if (Fen.boardKey(after) != Fen.boardKey(c.position())) return false
                    if (!walk(c)) return false
                }
                return true
            }
            return runCatching { walk(tree.root) }.getOrDefault(false)
        }

        /** 导出为 PGN（中文着法，便于分享）。 */
        fun toPgn(tree: GameTree): String = Pgn.write(tree, Pgn.MoveFormat.CHINESE)
    }
}
