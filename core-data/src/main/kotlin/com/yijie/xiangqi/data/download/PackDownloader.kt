package com.yijie.xiangqi.data.download

import com.yijie.xiangqi.core.game.GameImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

enum class PackType { NNUE, GAMES }

/** 可下载的数据包描述（来自内置清单或用户输入）。sha256 为小写十六进制。 */
@Serializable
data class PackSpec(
    val id: String,
    val type: PackType,
    val url: String,
    val sha256: String,
    val name: String = id,
    val sizeBytes: Long? = null,
    /** 安装后的文件名（默认取 id + 扩展名）。 */
    val fileName: String? = null,
)

/** 已安装的数据包。 */
@Serializable
data class InstalledPack(
    val id: String,
    val type: PackType,
    val name: String,
    val path: String,
    val sha256: String,
    val sizeBytes: Long,
    val installedAt: Long,
    /** 试加载结果摘要（如引擎名、棋谱盘数）。 */
    val info: String,
)

sealed interface DownloadProgress {
    data class Downloading(val bytes: Long, val total: Long?) : DownloadProgress {
        val fraction: Float? get() = total?.takeIf { it > 0 }?.let { (bytes.toDouble() / it).toFloat().coerceIn(0f, 1f) }
    }
    data object Verifying : DownloadProgress
    data object TrialLoading : DownloadProgress
    data class Installed(val pack: InstalledPack) : DownloadProgress
    data class Failed(val reason: String) : DownloadProgress
}

/** 试加载器：成功返回信息摘要，失败返回异常。 */
fun interface PackValidator {
    suspend fun validate(file: File): Result<String>
}

/**
 * 数据包下载：流式下载到临时文件 → 校验 SHA-256 → 试加载（NNUE 用 PikafishManager.validateNnue，棋谱包用 core-xiangqi 解析器）
 * → 原子移动到位并登记到 packs.json。任一步失败都删除临时文件，已安装的旧版本不受影响。
 */
class PackDownloader(
    client: OkHttpClient,
    private val packsDir: File,
    private val nnueValidator: PackValidator,
    private val gamesValidator: PackValidator = GAME_PACK_VALIDATOR,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val http = client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val registryFile: File get() = File(packsDir, REGISTRY)
    private val lock = Any()

    fun download(spec: PackSpec): Flow<DownloadProgress> = flow {
        packsDir.mkdirs()
        val tmpDir = File(packsDir, ".tmp").apply { mkdirs() }
        val tmp = File(tmpDir, "${safe(spec.id)}.part")
        try {
            emit(DownloadProgress.Downloading(0, spec.sizeBytes))
            val md = MessageDigest.getInstance("SHA-256")
            val resp = try {
                http.newCall(Request.Builder().url(spec.url).get().build()).execute()
            } catch (e: IOException) {
                emit(DownloadProgress.Failed("下载失败：${e.message ?: "网络不可用"}")); return@flow
            } catch (e: IllegalArgumentException) {
                emit(DownloadProgress.Failed("下载地址无效")); return@flow
            }
            var total = 0L
            resp.use { r ->
                if (!r.isSuccessful) { emit(DownloadProgress.Failed("下载失败：HTTP ${r.code}")); return@flow }
                val body = r.body ?: run { emit(DownloadProgress.Failed("下载失败：空响应")); return@flow }
                val length = body.contentLength().takeIf { it > 0 } ?: spec.sizeBytes
                var lastEmit = 0L
                try {
                    body.byteStream().use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                md.update(buf, 0, n)
                                out.write(buf, 0, n)
                                total += n
                                if (total - lastEmit >= EMIT_STEP) { lastEmit = total; emit(DownloadProgress.Downloading(total, length)) }
                            }
                        }
                    }
                } catch (e: IOException) {
                    emit(DownloadProgress.Failed("下载中断：${e.message ?: "网络错误"}")); return@flow
                }
                emit(DownloadProgress.Downloading(total, length))
            }

            emit(DownloadProgress.Verifying)
            if (spec.sizeBytes != null && spec.sizeBytes != total) {
                emit(DownloadProgress.Failed("文件大小不符：$total / ${spec.sizeBytes}")); return@flow
            }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            if (!sha.equals(spec.sha256.trim(), ignoreCase = true)) {
                emit(DownloadProgress.Failed("SHA-256 校验失败")); return@flow
            }

            emit(DownloadProgress.TrialLoading)
            val validator = when (spec.type) { PackType.NNUE -> nnueValidator; PackType.GAMES -> gamesValidator }
            val info = validator.validate(tmp).getOrElse { e ->
                emit(DownloadProgress.Failed("试加载失败：${e.message ?: e.javaClass.simpleName}")); return@flow
            }

            val target = File(packsDir, spec.fileName?.let(::safe) ?: defaultName(spec))
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            val pack = InstalledPack(spec.id, spec.type, spec.name, target.absolutePath, sha, total, now(), info)
            register(pack)
            emit(DownloadProgress.Installed(pack))
        } finally {
            tmp.delete()
        }
    }.flowOn(Dispatchers.IO)

    /** 已登记的数据包（文件缺失的条目会被过滤）。 */
    fun installed(): List<InstalledPack> = synchronized(lock) { readRegistry().filter { File(it.path).exists() } }

    fun installed(type: PackType): List<InstalledPack> = installed().filter { it.type == type }

    /** 卸载数据包（删除文件并注销）。 */
    fun remove(id: String): Boolean = synchronized(lock) {
        val list = readRegistry()
        val p = list.firstOrNull { it.id == id } ?: return false
        File(p.path).delete()
        writeRegistry(list.filter { it.id != id })
        true
    }

    /**
     * 从本地文件（如 SAF 选取的 Uri 输入流）导入数据包：流式复制到临时文件并计算 SHA-256 →（可选）比对
     * [expectedSha256] → 试加载 → 原子移动到 packs 目录并登记。与 [download] 相同的进度事件与失败语义：
     * 任一步失败都删除临时文件，已安装的同 id 旧版本不受影响。
     *
     * @param sourceName 原始文件名（用于推断扩展名）
     * @param open 打开输入流（在 IO 线程调用，由本方法关闭）
     */
    fun importLocal(
        id: String,
        type: PackType,
        name: String,
        sourceName: String,
        expectedSha256: String? = null,
        open: () -> java.io.InputStream,
    ): Flow<DownloadProgress> = flow {
        packsDir.mkdirs()
        val tmpDir = File(packsDir, ".tmp").apply { mkdirs() }
        val tmp = File(tmpDir, "${safe(id)}.import.part")
        try {
            emit(DownloadProgress.Downloading(0, null))
            val md = MessageDigest.getInstance("SHA-256")
            var total = 0L
            try {
                open().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        var lastEmit = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            md.update(buf, 0, n)
                            out.write(buf, 0, n)
                            total += n
                            if (total - lastEmit >= EMIT_STEP) { lastEmit = total; emit(DownloadProgress.Downloading(total, null)) }
                        }
                    }
                }
            } catch (e: IOException) {
                emit(DownloadProgress.Failed("读取文件失败：${e.message ?: e.javaClass.simpleName}")); return@flow
            } catch (e: SecurityException) {
                emit(DownloadProgress.Failed("无权读取该文件")); return@flow
            }
            emit(DownloadProgress.Downloading(total, total))
            if (total == 0L) { emit(DownloadProgress.Failed("文件为空")); return@flow }

            emit(DownloadProgress.Verifying)
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            if (!expectedSha256.isNullOrBlank() && !sha.equals(expectedSha256.trim(), ignoreCase = true)) {
                emit(DownloadProgress.Failed("SHA-256 校验失败")); return@flow
            }

            emit(DownloadProgress.TrialLoading)
            val validator = when (type) { PackType.NNUE -> nnueValidator; PackType.GAMES -> gamesValidator }
            val info = validator.validate(tmp).getOrElse { e ->
                emit(DownloadProgress.Failed("试加载失败：${e.message ?: e.javaClass.simpleName}")); return@flow
            }

            val ext = sourceName.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) }
                ?: if (type == PackType.NNUE) "nnue" else "pgn"
            val target = File(packsDir, "${safe(id)}.${ext.lowercase()}")
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            val pack = InstalledPack(id, type, name, target.absolutePath, sha, total, now(), info)
            register(pack)
            emit(DownloadProgress.Installed(pack))
        } finally {
            tmp.delete()
        }
    }.flowOn(Dispatchers.IO)

    private fun register(p: InstalledPack) = synchronized(lock) {
        writeRegistry(readRegistry().filter { it.id != p.id } + p)
    }

    private fun readRegistry(): List<InstalledPack> {
        val f = registryFile
        if (!f.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<InstalledPack>>(f.readText()) }.getOrDefault(emptyList())
    }

    private fun writeRegistry(list: List<InstalledPack>) {
        packsDir.mkdirs()
        val tmp = File(packsDir, "$REGISTRY.tmp")
        tmp.writeText(json.encodeToString(list))
        Files.move(tmp.toPath(), registryFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        const val REGISTRY = "packs.json"
        private const val EMIT_STEP = 256L * 1024
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

        private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_")

        private fun defaultName(spec: PackSpec): String {
            val ext = spec.url.substringAfterLast('/').substringBefore('?').substringAfterLast('.', "")
                .takeIf { it.isNotEmpty() && it.length <= 5 }
                ?: if (spec.type == PackType.NNUE) "nnue" else "pgn"
            return "${safe(spec.id)}.$ext"
        }

        /** 棋谱包试加载：必须解析出至少一盘合法棋谱，且失败盘数不超过一半。 */
        val GAME_PACK_VALIDATOR = PackValidator { file ->
            runCatching {
                val r = GameImporter.import(file.readBytes(), file.name)
                if (r.games.isEmpty()) throw IllegalStateException("未解析出棋谱")
                if (r.failures > r.games.size) throw IllegalStateException("解析失败过多（${r.failures}/${r.games.size + r.failures}）")
                "${r.format} ${r.games.size} 局"
            }
        }
    }
}
