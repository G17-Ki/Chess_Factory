package com.yijie.xiangqi.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** 程序化音效种类。 */
enum class Sfx(val fileName: String) {
    /** 清脆木棋落子“啪”。 */
    MOVE("move"),
    /** 吃子重击（双击：落子 + 撞子）。 */
    CAPTURE("capture"),
    /** 将军警示：两声铜铃。 */
    CHECK("check"),
    /** 绝杀 / 飞刀命中：五声音阶琶音 + 和弦钟鸣。 */
    MATE("mate"),
    /** 错误：低沉双蜂鸣。 */
    ERROR("error"),
    /** 成功：上行双钟。 */
    SUCCESS("success"),
    /** 高光妙手 / 飞刀命中：清脆木棋击节 + 新中式铜磬金鸣。 */
    STRIKE("strike"),
    /** 疑着 / 陷阱 / 反例温和警示：柔和低音双顿木铎，区别于刺耳错误蜂鸣与胜利钟声。 */
    WARNING("warning"),
}

/**
 * 纯 Kotlin PCM 合成器（44.1kHz、单声道、16-bit），零外部素材。
 *
 * 音色模型：
 * - 木击：带通噪声激励 + 若干阻尼正弦模态（木板共振） + 低频“咚”；
 * - 铃/钟：非谐泛音（1, 2.0, 2.76, 4.07, 5.4）指数衰减；
 * - 拨弦：Karplus–Strong（古筝风格琶音）；
 * - 蜂鸣：奇次谐波方波近似 + 一阶低通。
 * 所有随机数来自固定种子，同一版本输出逐字节一致（便于缓存与测试）。
 */
object PcmSynth {
    const val SAMPLE_RATE = 44100
    /** 合成算法版本：修改音色时递增，缓存文件名随之变化。 */
    const val VERSION = 5

    fun render(sfx: Sfx): ShortArray = toPcm16(renderFloat(sfx))

    fun renderFloat(sfx: Sfx): FloatArray {
        val buf = when (sfx) {
            Sfx.MOVE -> move()
            Sfx.CAPTURE -> capture()
            Sfx.CHECK -> check()
            Sfx.MATE -> mate()
            Sfx.ERROR -> error()
            Sfx.SUCCESS -> success()
            Sfx.STRIKE -> strike()
            Sfx.WARNING -> warning()
        }
        fade(buf, inMs = 0.6f, outMs = 12f)
        normalize(buf, peak = 0.89f)
        return buf
    }

    // ------------------------------------------------------------------ voices

    private fun move(): FloatArray {
        val out = FloatArray(samples(0.13f))
        woodHit(out, 0, gain = 1f, pitch = 1f, seed = 11)
        return out
    }

    private fun capture(): FloatArray {
        val out = FloatArray(samples(0.30f))
        // 重落子：音高更低、更厚
        woodHit(out, 0, gain = 1f, pitch = 0.72f, seed = 21, body = 1.6f)
        // 低频冲击
        addDecaySine(out, 0, 92f, 0.75f, 0.065f)
        addDecaySine(out, 0, 184f, 0.25f, 0.04f)
        // 撞子：第二声较轻、较亮
        woodHit(out, samples(0.028f), gain = 0.55f, pitch = 1.25f, seed = 23)
        return out
    }

    private fun check(): FloatArray {
        val out = FloatArray(samples(0.75f))
        addDecaySine(out, 0, 150f, 0.35f, 0.09f) // 低沉鼓点
        bell(out, 0, 988f, 0.8f, 0.38f)
        bell(out, samples(0.17f), 1319f, 0.85f, 0.42f)
        return out
    }

    private fun mate(): FloatArray {
        val out = FloatArray(samples(1.9f))
        addDecaySine(out, 0, 110f, 0.45f, 0.18f)
        // D 宫五声：D5 E5 F#5 A5 B5 D6
        val notes = floatArrayOf(587.33f, 659.25f, 739.99f, 880f, 987.77f, 1174.66f)
        for ((i, f) in notes.withIndex()) pluck(out, samples(0.075f * i), f, 0.55f, 0.55f, seed = 31 + i)
        val chordAt = samples(0.5f)
        for ((i, f) in floatArrayOf(587.33f, 880f, 1174.66f).withIndex()) pluck(out, chordAt, f, 0.6f, 1.2f, seed = 41 + i)
        bell(out, chordAt, 1174.66f, 0.55f, 1.1f)
        addDecaySine(out, chordAt, 73.42f, 0.5f, 0.35f)
        return out
    }

    private fun error(): FloatArray {
        val out = FloatArray(samples(0.30f))
        buzz(out, 0, samples(0.095f), 155f)
        buzz(out, samples(0.14f), samples(0.11f), 138f)
        lowpass(out, 1800f)
        return out
    }

    private fun success(): FloatArray {
        val out = FloatArray(samples(0.85f))
        bell(out, 0, 783.99f, 0.7f, 0.45f, harmonic = true)
        bell(out, samples(0.11f), 1046.5f, 0.85f, 0.6f, harmonic = true)
        return out
    }

    /** 妙手 / 飞刀命中：清脆木棋拍案 + 宫商铜磬金鸣，克制凝练。 */
    private fun strike(): FloatArray {
        val out = FloatArray(samples(0.62f))
        woodHit(out, 0, gain = 0.85f, pitch = 1.08f, seed = 67, body = 1.2f)
        bell(out, samples(0.015f), 880f, 0.72f, 0.34f, harmonic = true)
        bell(out, samples(0.095f), 1318.51f, 0.88f, 0.44f, harmonic = true)
        return out
    }

    /** 疑着 / 陷阱 / 反例温和提示音：低音柔和下行双顿（D4 → B3 温润木磬），警示而不刺耳。 */
    private fun warning(): FloatArray {
        val out = FloatArray(samples(0.42f))
        woodHit(out, 0, gain = 0.45f, pitch = 0.78f, seed = 83, body = 1.15f)
        addDecaySine(out, 0, 293.66f, 0.55f, 0.11f)
        addDecaySine(out, 0, 587.33f, 0.18f, 0.06f)
        addDecaySine(out, samples(0.155f), 246.94f, 0.60f, 0.15f)
        addDecaySine(out, samples(0.155f), 493.88f, 0.16f, 0.08f)
        lowpass(out, 1400f)
        return out
    }

    // ------------------------------------------------------------------ building blocks

    private fun samples(seconds: Float) = (seconds * SAMPLE_RATE).toInt()

    /** 木击：带通噪声“啪”+ 阻尼模态 + 低频板体。 */
    private fun woodHit(out: FloatArray, at: Int, gain: Float, pitch: Float, seed: Int, body: Float = 1f) {
        val rnd = Xorshift(seed)
        // 噪声激励（约 4ms），经带通形成清脆的“啪”
        val n = samples(0.006f)
        val noise = FloatArray(n) { i -> (rnd.nextFloat() * 2f - 1f) * exp(-i / (SAMPLE_RATE * 0.0011f)) }
        val bp = Biquad.bandpass(3200f * pitch, 0.9f)
        for (i in 0 until n) {
            val idx = at + i
            if (idx >= out.size) break
            out[idx] += bp.process(noise[i]) * 1.4f * gain
        }
        // 木板模态：(频率, 幅度, 衰减秒)
        val modes = arrayOf(
            floatArrayOf(1720f, 1.0f, 0.018f),
            floatArrayOf(2560f, 0.55f, 0.011f),
            floatArrayOf(3980f, 0.3f, 0.006f),
            floatArrayOf(860f, 0.45f * body, 0.028f),
            floatArrayOf(232f, 0.35f * body, 0.024f),
        )
        for (m in modes) addDecaySine(out, at, m[0] * pitch, m[1] * gain, m[2] * (if (pitch < 1f) 1.25f else 1f))
    }

    private fun addDecaySine(out: FloatArray, at: Int, freq: Float, amp: Float, tau: Float, phase: Float = 0f) {
        val len = min(out.size - at, samples(tau * 7f))
        val w = 2.0 * PI * freq / SAMPLE_RATE
        for (i in 0 until max(0, len)) {
            out[at + i] += (amp * exp(-i / (tau * SAMPLE_RATE)) * sin(w * i + phase)).toFloat()
        }
    }

    /** 铃：非谐泛音（或 harmonic=true 时偏谐和的钟琴）。 */
    private fun bell(out: FloatArray, at: Int, f0: Float, amp: Float, decay: Float, harmonic: Boolean = false) {
        val ratios = if (harmonic) floatArrayOf(1f, 2f, 3f, 4.2f) else floatArrayOf(1f, 2.0f, 2.76f, 4.07f, 5.4f)
        val amps = if (harmonic) floatArrayOf(1f, 0.35f, 0.12f, 0.06f) else floatArrayOf(1f, 0.5f, 0.35f, 0.2f, 0.12f)
        for (i in ratios.indices) {
            val f = f0 * ratios[i]
            if (f > SAMPLE_RATE * 0.45f) continue
            addDecaySine(out, at, f, amp * amps[i] * 0.6f, decay / (1f + i * 0.7f))
        }
        // 敲击瞬态
        addDecaySine(out, at, f0 * 6.3f, amp * 0.08f, 0.004f)
    }

    /** Karplus–Strong 拨弦。 */
    private fun pluck(out: FloatArray, at: Int, freq: Float, amp: Float, seconds: Float, seed: Int) {
        val rnd = Xorshift(seed)
        val period = max(2, (SAMPLE_RATE / freq).toInt())
        val line = FloatArray(period) { rnd.nextFloat() * 2f - 1f }
        // 预低通：让起音柔和（丝弦质感）
        for (k in 0 until 2) for (i in line.indices) line[i] = 0.5f * (line[i] + line[(i + 1) % period])
        val len = min(out.size - at, samples(seconds))
        val damping = 0.996f
        var idx = 0
        for (i in 0 until max(0, len)) {
            val cur = line[idx]
            val nxt = line[(idx + 1) % period]
            line[idx] = damping * 0.5f * (cur + nxt)
            val env = if (i < 40) i / 40f else 1f
            out[at + i] += cur * amp * env
            idx = (idx + 1) % period
        }
    }

    private fun buzz(out: FloatArray, at: Int, length: Int, freq: Float) {
        val w = 2.0 * PI * freq / SAMPLE_RATE
        val attack = samples(0.004f)
        val release = samples(0.025f)
        for (i in 0 until length) {
            val idx = at + i
            if (idx >= out.size) break
            val env = when {
                i < attack -> i.toFloat() / attack
                i > length - release -> (length - i).toFloat() / release
                else -> 1f
            }
            val s = sin(w * i) + sin(3 * w * i) / 3.0 + sin(5 * w * i) / 5.0 + sin(7 * w * i) / 9.0
            out[idx] += (s * 0.6 * env).toFloat()
        }
    }

    private fun lowpass(buf: FloatArray, cutoff: Float) {
        val f = Biquad.lowpass(cutoff, 0.707f)
        for (i in buf.indices) buf[i] = f.process(buf[i])
    }

    private fun fade(buf: FloatArray, inMs: Float, outMs: Float) {
        val fi = min(buf.size, samples(inMs / 1000f))
        for (i in 0 until fi) buf[i] *= i.toFloat() / fi
        val fo = min(buf.size, samples(outMs / 1000f))
        for (i in 0 until fo) buf[buf.size - 1 - i] *= i.toFloat() / fo
    }

    fun normalize(buf: FloatArray, peak: Float) {
        var m = 0f
        for (v in buf) m = max(m, abs(v))
        if (m < 1e-6f) return
        val g = peak / m
        for (i in buf.indices) buf[i] *= g
    }

    fun toPcm16(buf: FloatArray): ShortArray = ShortArray(buf.size) { i ->
        (buf[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
    }

    /** 均方根电平（dBFS），用于测试。 */
    fun rmsDb(buf: FloatArray): Double {
        var s = 0.0
        for (v in buf) s += v * v
        val rms = kotlin.math.sqrt(s / buf.size.coerceAtLeast(1))
        return 20 * kotlin.math.log10(rms.coerceAtLeast(1e-9))
    }

    private class Xorshift(seed: Int) {
        private var x = (seed.toLong() * 0x9E3779B97F4A7C15uL.toLong()) or 1L
        fun nextFloat(): Float {
            x = x xor (x shl 13); x = x xor (x ushr 7); x = x xor (x shl 17)
            return ((x ushr 40).toInt() and 0xFFFFFF) / 16777216f
        }
    }

    /** RBJ 双二阶滤波器。 */
    private class Biquad(val b0: Float, val b1: Float, val b2: Float, val a1: Float, val a2: Float) {
        private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f
        fun process(x: Float): Float {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }

        companion object {
            fun bandpass(f: Float, q: Float): Biquad {
                val w = 2 * PI * f / SAMPLE_RATE
                val alpha = sin(w) / (2 * q)
                val a0 = 1 + alpha
                return Biquad((alpha / a0).toFloat(), 0f, (-alpha / a0).toFloat(), (-2 * kotlin.math.cos(w) / a0).toFloat(), ((1 - alpha) / a0).toFloat())
            }

            fun lowpass(f: Float, q: Float): Biquad {
                val w = 2 * PI * f / SAMPLE_RATE
                val alpha = sin(w) / (2 * q)
                val cw = kotlin.math.cos(w)
                val a0 = 1 + alpha
                return Biquad(((1 - cw) / 2 / a0).toFloat(), ((1 - cw) / a0).toFloat(), ((1 - cw) / 2 / a0).toFloat(), (-2 * cw / a0).toFloat(), ((1 - alpha) / a0).toFloat())
            }
        }
    }

    @Suppress("unused")
    private fun dbToGain(db: Float) = 10f.pow(db / 20f)

    @Suppress("unused")
    private fun prewarp(f: Float) = tan(PI * f / SAMPLE_RATE)
}
