package com.yijie.xiangqi.ocr

import java.io.File

/**
 * 零依赖自研 C++17 INT8 深度可分离 CNN 微核 JNI 桥接（DEC-007 方案 A）。
 * - Android 端加载随 APK 打包的 `libboardocr.so`（~25 KB/ABI）；
 * - 宿主机 JVM 单测支持通过 `loadHostLibrary()` 加载同一份 C++ 源码编译出的宿主动态库，实现 Python/C++ 数值全链路校准。
 */
object BoardOcrNative {
    @Volatile
    private var loaded = false

    fun ensureLoaded(hostLibFile: File? = null) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            if (hostLibFile != null && hostLibFile.exists()) {
                System.load(hostLibFile.absolutePath)
            } else {
                System.loadLibrary("boardocr")
            }
            loaded = true
        }
    }

    external fun nativeLoadModel(modelBytes: ByteArray): Long
    external fun nativeReleaseModel(handle: Long)
    external fun nativeInferPatches(handle: Long, rgbBytes: ByteArray, count: Int): FloatArray?
    external fun nativeExtractAndInfer90(
        handle: Long,
        argbPixels: IntArray,
        width: Int,
        height: Int,
        gx0: Float,
        gy0: Float,
        gx1: Float,
        gy1: Float,
        padRatio: Float,
    ): FloatArray?
}

/** 托管原生模型句柄的安全封装，支持复用单实例避免重复加载。 */
class NativeOcrSession private constructor(private var handle: Long) : AutoCloseable {

    val isOpen: Boolean get() = handle != 0L

    fun inferPatches(rgbBytes: ByteArray, count: Int): FloatArray {
        val h = handle
        check(h != 0L) { "NativeOcrSession already closed" }
        return BoardOcrNative.nativeInferPatches(h, rgbBytes, count)
            ?: error("nativeInferPatches failed for count=$count")
    }

    fun extractAndInfer90(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        box: GridBox,
        padRatio: Float = 1.08f,
    ): FloatArray {
        val h = handle
        check(h != 0L) { "NativeOcrSession already closed" }
        return BoardOcrNative.nativeExtractAndInfer90(
            h, argbPixels, width, height, box.x0, box.y0, box.x1, box.y1, padRatio,
        ) ?: error("nativeExtractAndInfer90 failed")
    }

    override fun close() {
        val h = handle
        if (h != 0L) {
            handle = 0L
            BoardOcrNative.nativeReleaseModel(h)
        }
    }

    companion object {
        fun open(modelBytes: ByteArray, hostLibFile: File? = null): NativeOcrSession {
            BoardOcrNative.ensureLoaded(hostLibFile)
            val h = BoardOcrNative.nativeLoadModel(modelBytes)
            require(h != 0L) { "Invalid .xqocr model binary (${modelBytes.size} bytes)" }
            return NativeOcrSession(h)
        }
    }
}
