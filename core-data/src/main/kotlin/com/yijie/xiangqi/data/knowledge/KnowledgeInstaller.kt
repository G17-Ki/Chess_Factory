package com.yijie.xiangqi.data.knowledge

import android.content.Context
import com.yijie.xiangqi.data.db.AndroidSqlDb
import com.yijie.xiangqi.data.db.SqlDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 知识库文件安装逻辑（纯 JVM，可单元测试）：
 * - 目标文件不存在 → 复制；
 * - 资产大小或打包时间戳（APK 更新时间）与标记不一致 → 复制到临时文件，读取其 meta.built_at，
 *   若 built_at 或大小与已安装版本不同则原子替换，否则保留现有文件；
 * - 复制始终先写 `.tmp` 再原子改名，中途崩溃不会留下半个数据库。
 *
 * 标记文件内容：`size|built_at|stamp`。
 */
class KnowledgeFileInstaller(
    private val dir: File,
    private val fileName: String = ASSET_NAME,
    private val assetSize: () -> Long,
    private val openAsset: () -> InputStream,
    /** 资产版本戳（App 安装/更新时间）；变化时才需要重新比对资产。 */
    private val stamp: Long,
    /** 读取数据库文件 meta.built_at（无法读取时返回 null）。 */
    private val readBuiltAt: (File) -> String?,
) {
    val target: File get() = File(dir, fileName)
    private val marker: File get() = File(dir, "$fileName.marker")

    data class Marker(val size: Long, val builtAt: String, val stamp: Long) {
        fun encode() = "$size|$builtAt|$stamp"

        companion object {
            fun decode(s: String): Marker? {
                val p = s.trim().split('|')
                if (p.size != 3) return null
                return Marker(p[0].toLongOrNull() ?: return null, p[1], p[2].toLongOrNull() ?: return null)
            }
        }
    }

    enum class Outcome { COPIED, REPLACED, UP_TO_DATE, VERIFIED_SAME }

    /** 确保目标文件为当前资产版本，返回执行结果。 */
    @Throws(IOException::class)
    fun ensureInstalled(): Outcome {
        dir.mkdirs()
        val size = assetSize()
        val current = if (marker.exists()) Marker.decode(marker.readText()) else null
        val existing = target
        if (existing.exists() && current != null && current.size == size && current.stamp == stamp && existing.length() == size) {
            return Outcome.UP_TO_DATE
        }
        val tmp = File(dir, "$fileName.tmp")
        copyTo(tmp)
        if (size >= 0 && tmp.length() != size) {
            tmp.delete()
            throw IOException("知识库复制不完整：${tmp.length()} / $size")
        }
        val newBuiltAt = readBuiltAt(tmp) ?: run {
            tmp.delete()
            throw IOException("知识库资产无法读取 meta.built_at")
        }
        if (existing.exists()) {
            val oldBuiltAt = current?.builtAt ?: readBuiltAt(existing)
            val newSize = tmp.length()
            if (oldBuiltAt == newBuiltAt && existing.length() == newSize) {
                tmp.delete()
                writeMarker(Marker(newSize, newBuiltAt, stamp))
                return Outcome.VERIFIED_SAME
            }
        }
        val replaced = existing.exists()
        Files.move(tmp.toPath(), existing.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        // SQLite 旁路文件属于旧库，必须一并清理
        File(dir, "$fileName-journal").delete()
        File(dir, "$fileName-wal").delete()
        File(dir, "$fileName-shm").delete()
        writeMarker(Marker(existing.length(), newBuiltAt, stamp))
        return if (replaced) Outcome.REPLACED else Outcome.COPIED
    }

    private fun copyTo(out: File) {
        openAsset().use { input -> out.outputStream().use { o -> input.copyTo(o, 1 shl 16) } }
    }

    private fun writeMarker(m: Marker) {
        val tmp = File(dir, "$fileName.marker.tmp")
        tmp.writeText(m.encode())
        Files.move(tmp.toPath(), marker.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        const val ASSET_NAME = "xiangqi_knowledge.db"

        /** 用任意 [SqlDb] 打开方式读取 built_at。 */
        fun builtAtReader(open: (File) -> SqlDb): (File) -> String? = { f ->
            runCatching { open(f).use { db -> db.queryOne("SELECT value FROM meta WHERE key = 'built_at'") { it.string(0) } } }.getOrNull()
        }
    }
}

/**
 * Android 端知识库入口：把 assets/xiangqi_knowledge.db 安装到 noBackupFilesDir（不参与云备份，可随时由资产重建），
 * 只读打开并返回 [KnowledgeBase]。首次调用会复制约数十 MB，务必在后台协程中调用（内部已切到 IO）。
 */
class KnowledgeInstaller(context: Context) {
    private val app = context.applicationContext
    private val lock = Mutex()
    @Volatile private var opened: KnowledgeBase? = null

    private fun installer(): KnowledgeFileInstaller {
        val stamp = runCatching {
            @Suppress("DEPRECATION")
            app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
        }.getOrDefault(0L)
        return KnowledgeFileInstaller(
            dir = File(app.noBackupFilesDir, "knowledge"),
            assetSize = { assetLength() },
            openAsset = { app.assets.open(KnowledgeFileInstaller.ASSET_NAME) },
            stamp = stamp,
            readBuiltAt = KnowledgeFileInstaller.builtAtReader { AndroidSqlDb.openReadOnly(it) },
        )
    }

    /** 资产不压缩时 openFd 可直接取长度；否则流式计数。 */
    private fun assetLength(): Long = runCatching {
        app.assets.openFd(KnowledgeFileInstaller.ASSET_NAME).use { it.length }
    }.getOrElse {
        app.assets.open(KnowledgeFileInstaller.ASSET_NAME).use { input ->
            val buf = ByteArray(1 shl 16)
            var n = 0L
            while (true) { val r = input.read(buf); if (r < 0) break; n += r }
            n
        }
    }

    /** 安装（若需要）并打开知识库；结果被缓存，重复调用返回同一实例。 */
    suspend fun open(): KnowledgeBase = opened ?: lock.withLock {
        opened ?: withContext(Dispatchers.IO) {
            val inst = installer()
            inst.ensureInstalled()
            KnowledgeBase(AndroidSqlDb.openReadOnly(inst.target)).also { opened = it }
        }
    }

    /** 资产中是否存在知识库（开发期未运行数据管线时为 false）。 */
    fun assetAvailable(): Boolean = runCatching { app.assets.open(KnowledgeFileInstaller.ASSET_NAME).close(); true }.getOrDefault(false)
}
