package com.yijie.xiangqi.ui.board

import com.yijie.xiangqi.ui.theme.BoardTexture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 程序化材质（纯 Kotlin，输出 ARGB 像素数组，可单测）。
 *
 * - 木纹：沿横向拉伸的分形噪声扭曲年轮 + 细纤维 + 毛孔；
 * - 宣纸：低频晕染 + 高频纸浆颗粒 + 随机纤维丝；
 * - 墨玉：域扭曲分形噪声生成絮状玉脉，低对比护眼。
 *
 * 所有随机性来自固定种子哈希，同一尺寸与主题输出完全一致。
 */
object ProceduralTexture {

    /** 生成 [width]×[height] 的 ARGB 像素。颜色均为 0xAARRGGBB。 */
    fun generate(
        kind: BoardTexture,
        width: Int,
        height: Int,
        light: Int,
        dark: Int,
        grain: Int,
        seed: Int = 20260906,
    ): IntArray {
        require(width > 0 && height > 0)
        val out = IntArray(width * height)
        // 噪声频率按尺寸归一（以板宽 1000px 为基准），保证不同分辨率下纹理观感一致
        val unit = 1000f / width
        when (kind) {
            BoardTexture.WOOD -> wood(out, width, height, unit, light, dark, grain, seed)
            BoardTexture.PAPER -> paper(out, width, height, unit, light, dark, grain, seed)
            BoardTexture.JADE -> jade(out, width, height, unit, light, dark, grain, seed)
        }
        if (kind == BoardTexture.PAPER) paperFibers(out, width, height, grain, seed)
        return out
    }

    private fun wood(out: IntArray, w: Int, h: Int, unit: Float, light: Int, dark: Int, grain: Int, seed: Int) {
        for (y in 0 until h) {
            val py = y * unit
            for (x in 0 until w) {
                val px = x * unit
                // 低频扭曲：让年轮在横向缓慢起伏
                val warp = fbm(px * 0.0016f, py * 0.006f, 3, seed) * 2.2f
                val ring = py * 0.021f + warp * 6f + fbm(px * 0.004f, py * 0.02f, 2, seed + 7) * 1.4f
                val r = ring - floor(ring)
                // 年轮：晚材窄而深、早材宽而浅
                val band = smooth(0.0f, 0.18f, r) * (1f - smooth(0.55f, 1.0f, r))
                val lateWood = (1f - band).pow(2.2f)
                // 细纤维：极度横向拉伸的高频噪声
                val fiber = valueNoise(px * 0.012f, py * 0.55f, seed + 13)
                // 毛孔：稀疏暗点
                val pore = valueNoise(px * 0.09f, py * 0.6f, seed + 29)
                val poreDark = if (pore > 0.83f) (pore - 0.83f) * 2.2f else 0f
                val broad = fbm(px * 0.0011f, py * 0.0014f, 2, seed + 41)
                var t = 0.30f + broad * 0.32f + (fiber - 0.5f) * 0.16f
                t = t.coerceIn(0f, 1f)
                var c = lerpColor(light, dark, t)
                c = lerpColor(c, grain, (lateWood * 0.42f + poreDark).coerceIn(0f, 0.85f))
                out[y * w + x] = c
            }
        }
    }

    private fun paper(out: IntArray, w: Int, h: Int, unit: Float, light: Int, dark: Int, grain: Int, seed: Int) {
        for (y in 0 until h) {
            val py = y * unit
            for (x in 0 until w) {
                val px = x * unit
                val cloud = fbm(px * 0.0035f, py * 0.0035f, 4, seed)
                val pulp = valueNoise(px * 0.35f, py * 0.35f, seed + 3)
                val speck = valueNoise(px * 0.08f, py * 0.08f, seed + 5)
                var t = 0.15f + cloud * 0.55f + (pulp - 0.5f) * 0.12f
                t = t.coerceIn(0f, 1f)
                var c = lerpColor(light, dark, t)
                if (speck > 0.9f) c = lerpColor(c, grain, (speck - 0.9f) * 3.5f)
                out[y * w + x] = c
            }
        }
    }

    private fun jade(out: IntArray, w: Int, h: Int, unit: Float, light: Int, dark: Int, grain: Int, seed: Int) {
        for (y in 0 until h) {
            val py = y * unit
            for (x in 0 until w) {
                val px = x * unit
                val qx = fbm(px * 0.0022f, py * 0.0022f, 3, seed)
                val qy = fbm(px * 0.0022f + 5.2f, py * 0.0022f + 1.3f, 3, seed + 1)
                val n = fbm(px * 0.0026f + qx * 2.4f, py * 0.0026f + qy * 2.4f, 4, seed + 2)
                // 玉脉：噪声等值线附近的细亮丝
                val vein = 1f - smooth(0f, 0.045f, abs(n - 0.52f))
                val depth = fbm(px * 0.001f, py * 0.0012f, 2, seed + 9)
                val fine = valueNoise(px * 0.25f, py * 0.25f, seed + 11)
                var t = (0.25f + depth * 0.6f + (fine - 0.5f) * 0.06f).coerceIn(0f, 1f)
                var c = lerpColor(light, dark, t)
                c = lerpColor(c, grain, (vein * 0.35f + (n - 0.5f).coerceAtLeast(0f) * 0.35f).coerceIn(0f, 0.6f))
                out[y * w + x] = c
            }
        }
    }

    /** 宣纸纤维：随机短弧丝，低透明度叠加。 */
    private fun paperFibers(out: IntArray, w: Int, h: Int, grain: Int, seed: Int) {
        var s = seed.toLong() * 6364136223846793005L + 1442695040888963407L
        fun rnd(): Float {
            s = s * 6364136223846793005L + 1442695040888963407L
            return ((s ushr 33).toInt() and 0xFFFFFF) / 16777216f
        }
        val count = (w * h) / 900
        val scale = w / 1000f
        repeat(count) {
            var x = rnd() * w
            var y = rnd() * h
            var angle = rnd() * 2f * PI.toFloat()
            val len = (8f + rnd() * 30f) * scale
            val alpha = 0.05f + rnd() * 0.12f
            val steps = (len / 0.8f).toInt().coerceAtLeast(2)
            val bend = (rnd() - 0.5f) * 0.12f
            for (i in 0 until steps) {
                val ix = x.toInt()
                val iy = y.toInt()
                if (ix in 0 until w && iy in 0 until h) {
                    val idx = iy * w + ix
                    out[idx] = lerpColor(out[idx], grain, alpha)
                }
                angle += bend
                x += kotlin.math.cos(angle) * 0.8f
                y += sin(angle) * 0.8f
            }
        }
    }

    // ------------------------------------------------------------------ noise

    private fun hash(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    /** 平滑值噪声，输出 [0,1]。 */
    fun valueNoise(x: Float, y: Float, seed: Int): Float {
        val x0 = floor(x)
        val y0 = floor(y)
        val ix = x0.toInt()
        val iy = y0.toInt()
        val fx = x - x0
        val fy = y - y0
        val sx = fx * fx * (3 - 2 * fx)
        val sy = fy * fy * (3 - 2 * fy)
        val a = hash(ix, iy, seed)
        val b = hash(ix + 1, iy, seed)
        val c = hash(ix, iy + 1, seed)
        val d = hash(ix + 1, iy + 1, seed)
        val top = a + (b - a) * sx
        val bottom = c + (d - c) * sx
        return top + (bottom - top) * sy
    }

    /** 分形布朗运动，输出约 [0,1]。 */
    fun fbm(x: Float, y: Float, octaves: Int, seed: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        for (o in 0 until octaves) {
            sum += valueNoise(x * freq, y * freq, seed + o * 101) * amp
            norm += amp
            amp *= 0.5f
            freq *= 2.03f
        }
        return sum / norm
    }

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    fun lerpColor(a: Int, b: Int, t: Float): Int {
        val tt = t.coerceIn(0f, 1f)
        val ar = (a shr 16) and 0xFF
        val ag = (a shr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b shr 16) and 0xFF
        val bg = (b shr 8) and 0xFF
        val bb = b and 0xFF
        val r = (ar + (br - ar) * tt + 0.5f).toInt()
        val g = (ag + (bg - ag) * tt + 0.5f).toInt()
        val bl = (ab + (bb - ab) * tt + 0.5f).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    /** 亮度（0..1），用于测试纹理是否保持在主题色域内。 */
    fun luminance(c: Int): Float {
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        return sqrt(0.299f * r * r + 0.587f * g * g + 0.114f * b * b)
    }
}
