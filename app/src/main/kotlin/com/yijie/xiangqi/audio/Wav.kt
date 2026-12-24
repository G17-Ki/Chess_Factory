package com.yijie.xiangqi.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 极简 RIFF/WAVE（PCM16 little-endian）编码与头解析。 */
object Wav {
    const val HEADER_SIZE = 44

    data class Header(
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val dataSize: Int,
        val riffSize: Int,
    ) {
        val frameCount: Int get() = dataSize / (channels * bitsPerSample / 8)
        val durationMs: Long get() = frameCount * 1000L / sampleRate
    }

    fun encode(pcm: ShortArray, sampleRate: Int = PcmSynth.SAMPLE_RATE, channels: Int = 1): ByteArray {
        val dataSize = pcm.size * 2
        val buf = ByteBuffer.allocate(HEADER_SIZE + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16) // fmt chunk size
        buf.putShort(1) // PCM
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * channels * 2) // byte rate
        buf.putShort((channels * 2).toShort()) // block align
        buf.putShort(16) // bits per sample
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        for (s in pcm) buf.putShort(s)
        return buf.array()
    }

    /** 解析标准 44 字节头；格式不符返回 null。 */
    fun parseHeader(bytes: ByteArray): Header? {
        if (bytes.size < HEADER_SIZE) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(at: Int) = String(bytes, at, 4, Charsets.US_ASCII)
        if (tag(0) != "RIFF" || tag(8) != "WAVE" || tag(12) != "fmt " || tag(36) != "data") return null
        if (b.getShort(20).toInt() != 1) return null
        return Header(
            sampleRate = b.getInt(24),
            channels = b.getShort(22).toInt(),
            bitsPerSample = b.getShort(34).toInt(),
            dataSize = b.getInt(40),
            riffSize = b.getInt(4),
        )
    }
}
