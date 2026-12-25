package com.yijie.xiangqi.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 端侧截屏识盘对外统一结果：
 * - [Success]：定位 + 90 格推理成功，保留压缩后的本地临时图路径（供摆盘页「重框棋盘」1 秒微调）；
 * - [BoardNotDetected]：非棋盘图或极端透视/裁切导致自动定位未命中，仍保留图片供用户 2 秒手动 9×10 框选；
 * - [DecodeFailed]：图片损坏或无法读取。
 */
sealed interface BoardOcrResult {
    data class Success(
        val decoded: BoardOcrDecoded,
        val gridBox: GridBox,
        val imageWidth: Int,
        val imageHeight: Int,
        val cachedImagePath: String,
        val locateMs: Long,
        val inferMs: Long,
        val totalMs: Long,
        val usedManualCrop: Boolean = false,
    ) : BoardOcrResult

    data class BoardNotDetected(
        val cachedImagePath: String,
        val imageWidth: Int,
        val imageHeight: Int,
        val reason: String,
        val locateMs: Long,
    ) : BoardOcrResult

    data class DecodeFailed(val reason: String) : BoardOcrResult
}

/**
 * Cycle 2C 纯离线端侧截屏识盘引擎（DEC-007 方案 A）：
 * - 零外部存储权限（仅通过 Photo Picker / ACTION_SEND 提供的 Uri 读取）；
 * - 模型从 `assets/board_ocr.xqocr` 单例懒加载；
 * - 端到端四阶段（安全解码 → 颜色无关 Sobel+双指纹定位 → 单次 JNI 批量 90 格 INT8 推理 → 180° 翻转与诚实双阈值门控）。
 */
object BoardOcrEngine {
    private const val TAG = "YiJieBoardOcr"
    private const val MODEL_ASSET = "board_ocr.xqocr"
    private const val MAX_DECODE_DIM = 1440
    private const val CACHE_DIR_NAME = "ocr_cache"

    @Volatile
    private var session: NativeOcrSession? = null

    private fun getOrLoadSession(context: Context): NativeOcrSession {
        session?.takeIf { it.isOpen }?.let { return it }
        synchronized(this) {
            session?.takeIf { it.isOpen }?.let { return it }
            val bytes = context.assets.open(MODEL_ASSET).use { it.readBytes() }
            val s = NativeOcrSession.open(bytes)
            session = s
            return s
        }
    }

    /** 从系统相册 / 分享 Uri 自动定位并识盘（支持全自动 + 保留缓存图用于后续「重框棋盘」）。 */
    suspend fun recognizeUri(context: Context, uri: Uri): BoardOcrResult = withContext(Dispatchers.Default) {
        val tStart = SystemClock.elapsedRealtime()
        val loaded = decodeAndCacheUri(context, uri)
            ?: return@withContext BoardOcrResult.DecodeFailed("无法读取该图片，请确认文件完整后重试。")
        try {
            recognizeBitmap(context, loaded.bitmap, loaded.cachedPath, manualBox = null, startTimeMs = tStart)
        } finally {
            loaded.bitmap.recycle()
        }
    }

    /** 基于用户手动 9×10 框选区域（或「重框棋盘」调整后的框），直接执行 Stage 2–4 推理。 */
    suspend fun recognizeCachedWithManualBox(
        context: Context,
        cachedImagePath: String,
        manualBox: GridBox,
    ): BoardOcrResult = withContext(Dispatchers.Default) {
        val tStart = SystemClock.elapsedRealtime()
        val file = File(cachedImagePath)
        if (!file.exists()) {
            return@withContext BoardOcrResult.DecodeFailed("原截图缓存已清理，请重新选择图片。")
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath)
            ?: return@withContext BoardOcrResult.DecodeFailed("无法重新解码缓存截图。")
        try {
            recognizeBitmap(context, bmp, cachedImagePath, manualBox = manualBox, startTimeMs = tStart)
        } finally {
            bmp.recycle()
        }
    }

    private fun recognizeBitmap(
        context: Context,
        bitmap: Bitmap,
        cachedPath: String,
        manualBox: GridBox?,
        startTimeMs: Long,
    ): BoardOcrResult {
        val w = bitmap.width
        val h = bitmap.height
        val argb = IntArray(w * h)
        bitmap.getPixels(argb, 0, w, 0, 0, w, h)

        val tLoc0 = SystemClock.elapsedRealtime()
        val box = manualBox ?: BoardGridLocator.locate(argb, w, h)
        val locateMs = SystemClock.elapsedRealtime() - tLoc0

        if (box == null) {
            Log.i(TAG, "BoardNotDetected (${w}x${h}) locate=${locateMs}ms")
            return BoardOcrResult.BoardNotDetected(
                cachedImagePath = cachedPath,
                imageWidth = w,
                imageHeight = h,
                reason = "未检测到清晰的 9×10 中国象棋棋盘网格（可能是聊天/非棋盘界面，或角度偏斜过大）。",
                locateMs = locateMs,
            )
        }

        val tInf0 = SystemClock.elapsedRealtime()
        val logits = getOrLoadSession(context).extractAndInfer90(argb, w, h, box, padRatio = 1.08f)
        val decoded = BoardOcrPostProcessor.decode(logits)
        val inferMs = SystemClock.elapsedRealtime() - tInf0
        val totalMs = SystemClock.elapsedRealtime() - startTimeMs

        // Stage 3/4 语义防误检双保险：自动定位若整盘大面积低置信或几乎无子，诚实降级为未检测到棋盘（不拦截手动框选）
        if (manualBox == null && (decoded.pieceCount < 2 || decoded.uncertainSquares.size >= 38 || decoded.meanConfidence < 0.72f)) {
            Log.i(
                TAG,
                "Rejected non-board/low-conf (pieces=${decoded.pieceCount} uncertain=${decoded.uncertainSquares.size} " +
                    "meanConf=${"%.3f".format(decoded.meanConfidence)}) total=${totalMs}ms",
            )
            return BoardOcrResult.BoardNotDetected(
                cachedImagePath = cachedPath,
                imageWidth = w,
                imageHeight = h,
                reason = "画面疑似非象棋棋盘或过于模糊，建议手动框选棋盘边界或重选清晰截图。",
                locateMs = locateMs,
            )
        }

        Log.i(
            TAG,
            "OCR OK (${w}x${h}) manual=${manualBox != null} locate=${locateMs}ms infer=${inferMs}ms total=${totalMs}ms " +
                "pieces=${decoded.pieceCount} uncertain=${decoded.uncertainSquares.size} flipped=${decoded.autoFlipped} " +
                "meanConf=${"%.3f".format(decoded.meanConfidence)}",
        )
        return BoardOcrResult.Success(
            decoded = decoded,
            gridBox = box,
            imageWidth = w,
            imageHeight = h,
            cachedImagePath = cachedPath,
            locateMs = locateMs,
            inferMs = inferMs,
            totalMs = totalMs,
            usedManualCrop = manualBox != null,
        )
    }

    private data class DecodedCached(val bitmap: Bitmap, val cachedPath: String)

    private fun decodeAndCacheUri(context: Context, uri: Uri): DecodedCached? {
        return runCatching {
            val cr = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0) return null

            var sample = 1
            while (max(rawW / sample, rawH / sample) > MAX_DECODE_DIM * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            if (bmp.config != Bitmap.Config.ARGB_8888) {
                val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
                bmp.recycle()
                bmp = copy
            }
            // 进一步缩放至 maxDim <= 1440，兼顾清晰度与 < 100ms 速度
            val longest = max(bmp.width, bmp.height)
            if (longest > MAX_DECODE_DIM) {
                val ratio = MAX_DECODE_DIM.toFloat() / longest.toFloat()
                val nw = max(1, (bmp.width * ratio).roundToInt())
                val nh = max(1, (bmp.height * ratio).roundToInt())
                val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }

            // 读取轻量 JPEG EXIF 旋转角（零额外依赖）
            val rot = readJpegOrientationDegrees(context, uri)
            if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (rotated !== bmp) bmp.recycle()
                bmp = rotated
            }

            // 缓存最近 1 张工作截图至应用专属 cacheDir（不申请外部存储权限，最多保留 3 张自动清理）
            val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() }
            val outFile = File(dir, "ocr_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            DecodedCached(bmp, outFile.absolutePath)
        }.getOrNull()
    }

    /** 极简零依赖 JPEG EXIF Orientation 解析（仅读取前 64KB 寻找 0x0112 标签，安全无崩溃）。 */
    private fun readJpegOrientationDegrees(context: Context, uri: Uri): Int = runCatching {
        val buf = ByteArray(65536)
        val n = context.contentResolver.openInputStream(uri)?.use { it.read(buf) } ?: return 0
        if (n < 12 || (buf[0].toInt() and 0xFF) != 0xFF || (buf[1].toInt() and 0xFF) != 0xD8) return 0
        var pos = 2
        while (pos + 4 < n) {
            if ((buf[pos].toInt() and 0xFF) != 0xFF) break
            val marker = buf[pos + 1].toInt() and 0xFF
            if (marker == 0xD9 || marker == 0xDA) break
            val segLen = ((buf[pos + 2].toInt() and 0xFF) shl 8) or (buf[pos + 3].toInt() and 0xFF)
            if (segLen < 2 || pos + 2 + segLen > n) break
            if (marker == 0xE1 && segLen >= 16 &&
                buf[pos + 4] == 'E'.code.toByte() && buf[pos + 5] == 'x'.code.toByte() &&
                buf[pos + 6] == 'i'.code.toByte() && buf[pos + 7] == 'f'.code.toByte()
            ) {
                val tiff = pos + 10
                val le = buf[tiff] == 'I'.code.toByte() && buf[tiff + 1] == 'I'.code.toByte()
                fun u16(o: Int): Int = if (le) {
                    (buf[o].toInt() and 0xFF) or ((buf[o + 1].toInt() and 0xFF) shl 8)
                } else {
                    ((buf[o].toInt() and 0xFF) shl 8) or (buf[o + 1].toInt() and 0xFF)
                }
                fun u32(o: Int): Int = if (le) {
                    (buf[o].toInt() and 0xFF) or ((buf[o + 1].toInt() and 0xFF) shl 8) or
                        ((buf[o + 2].toInt() and 0xFF) shl 16) or ((buf[o + 3].toInt() and 0xFF) shl 24)
                } else {
                    ((buf[o].toInt() and 0xFF) shl 24) or ((buf[o + 1].toInt() and 0xFF) shl 16) or
                        ((buf[o + 2].toInt() and 0xFF) shl 8) or (buf[o + 3].toInt() and 0xFF)
                }
                val ifd0 = tiff + u32(tiff + 4)
                if (ifd0 + 2 <= n) {
                    val entries = min(u16(ifd0), 64)
                    for (i in 0 until entries) {
                        val e = ifd0 + 2 + i * 12
                        if (e + 12 > n) break
                        if (u16(e) == 0x0112) {
                            return when (u16(e + 8)) {
                                3 -> 180
                                6 -> 90
                                8 -> 270
                                else -> 0
                            }
                        }
                    }
                }
                break
            }
            pos += 2 + segLen
        }
        0
    }.getOrDefault(0)
}
