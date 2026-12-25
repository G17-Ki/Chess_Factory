package com.yijie.xiangqi.ocr

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 9×10 中国象棋棋盘交点外接框（原图像素坐标系）：
 * - (x0, y0) 为视觉左上交点 (col=0, row=0) 中心；
 * - (x1, y1) 为视觉右下交点 (col=8, row=9) 中心。
 */
data class GridBox(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val confidence: Float = 1.0f,
    val hRatio: Float = 0f,
    val vRatio: Float = 0f,
    val riverRatio: Float = 0f,
    val palaceRatio: Float = 0f,
) {
    val dx: Float get() = (x1 - x0) / 8f
    val dy: Float get() = (y1 - y0) / 9f
}

/**
 * Stage 1：颜色无关细脊线 9×10 网格定位器 + 中国象棋双指纹校验（纯 Kotlin，零外部依赖）：
 * 1. 对称细脊线滤波器（d=2, 3）：天然消除 UI 卡片阶跃边、胜率条、微信气泡、状态栏与棋子外环，
 *    等权照亮「浅底深线」与「深底浅线（墨玉/暗金）」棋盘线；
 * 2. 前缀和积分图 O(1) 查询 + 多纵带 9 齿 X 提议 + 融合楚河内 7 列断档的 O(H) Y 提议；
 * 3. 双指纹物理校验 + 外框止步锁（杜绝 ±1 列/±1 行偏移）：
 *    - 指纹 1：楚河汉界内 7 列（cols 1..7）竖线断档，同时左右外边列（cols 0, 8）连续贯通；
 *    - 指纹 2：上下九宫 45°/135° 斜交叉细脊线能量显著高于非九宫翼侧区域；
 * 4. 任何非棋盘界面（首页/设置/战报/微信聊天/均匀 10×10 表格）均诚实返回 null，触发 2 秒手动框选兜底。
 */
object BoardGridLocator {

    private const val WORK_MIN_SIDE = 380f
    private const val WORK_MAX_SIDE = 900f

    private val ROW_WEIGHTS = floatArrayOf(0.7f, 1.1f, 1.1f, 1.1f, 1.2f, 1.2f, 1.1f, 1.1f, 1.1f, 0.7f)

    private val DIAG_SAMPLE_TS = floatArrayOf(
        0.24f, 0.28f, 0.32f, 0.36f, 0.40f, 0.44f,
        0.56f, 0.60f, 0.64f, 0.68f, 0.72f, 0.76f,
    )

    private data class XProp(val score: Float, val x0: Float, val dx: Float)
    private data class YProp(val score: Float, val y0: Float, val dy: Float)
    private data class FullCand(val x0: Float, val y0: Float, val dx: Float, val dy: Float)

    private data class EvalRes(
        val score: Float,
        val hRatio: Float,
        val vRatio: Float,
        val riverRatio: Float,
        val palaceRatio: Float,
        val hStrongRows: Int,
        val vStrongCols: Int,
        val outerRiverMin: Float,
        val vTopMed: Float,
        val vBotMed: Float,
        val palaceMin: Float,
        val palaceEnergy: Float,
        val hSegCoverage: Float,
        val vSegCoverage: Float,
    )

    private data class ScoredCand(val x0: Float, val y0: Float, val dx: Float, val dy: Float, val res: EvalRes)

    fun locate(argb: IntArray, origW: Int, origH: Int): GridBox? {
        if (origW < 120 || origH < 120 || argb.size < origW * origH) return null

        val minDim = min(origW, origH).toFloat()
        val maxDim = max(origW, origH).toFloat()
        val scale = min(1f, min(WORK_MIN_SIDE / minDim, WORK_MAX_SIDE / maxDim))
        val w = max(96, (origW * scale).roundToInt())
        val h = max(96, (origH * scale).roundToInt())
        val gray = downsampleGrayscale(argb, origW, origH, w, h)

        val hEdge = FloatArray(w * h)
        val vEdge = FloatArray(w * h)
        computeThinRidges(gray, w, h, hEdge, vEdge)

        // 前缀和积分表
        val w1 = w + 1
        val hPrefix = FloatArray(h * w1)
        for (y in 0 until h) {
            var acc = 0f
            val rowSrc = y * w
            val rowDst = y * w1
            for (x in 0 until w) {
                acc += hEdge[rowSrc + x]
                hPrefix[rowDst + x + 1] = acc
            }
        }
        val vPrefix = FloatArray((h + 1) * w)
        for (y in 0 until h) {
            val prev = y * w
            val cur = (y + 1) * w
            for (x in 0 until w) {
                vPrefix[cur + x] = vPrefix[prev + x] + vEdge[prev + x]
            }
        }

        // Step A：多纵带 9 齿周期 X 提议
        val bands = arrayOf(
            intArrayOf((h * 0.02f).toInt(), (h * 0.98f).toInt()),
            intArrayOf((h * 0.06f).toInt(), (h * 0.56f).toInt()),
            intArrayOf((h * 0.12f).toInt(), (h * 0.68f).toInt()),
            intArrayOf((h * 0.22f).toInt(), (h * 0.78f).toInt()),
            intArrayOf((h * 0.34f).toInt(), (h * 0.92f).toInt()),
        )
        val dxMin = max(14f, min(w * 0.055f, h * 0.036f))
        val dxMax = min((w - 4) / 8f, (h - 4) / 8.2f)
        if (dxMax <= dxMin + 1f) return null

        val dxCount = 64
        val xProps = ArrayList<XProp>(32)
        val pv = FloatArray(w)
        val pvDil = FloatArray(w)

        for (band in bands) {
            val ya = band[0].coerceIn(0, h - 1)
            val yb = band[1].coerceIn(ya + 1, h)
            if (yb - ya < 60) continue
            val invSpan = 1f / (yb - ya).toFloat()
            val rowA = ya * w
            val rowB = yb * w
            for (x in 0 until w) {
                pv[x] = (vPrefix[rowB + x] - vPrefix[rowA + x]) * invSpan
            }
            dilate3(pv, pvDil)

            val bandBest = ArrayList<XProp>(dxCount)
            for (di in 0 until dxCount) {
                val dx = dxMin + (dxMax - dxMin) * (di.toFloat() / (dxCount - 1).toFloat())
                val maxX0 = (w - 8f * dx).toInt() - 1
                if (maxX0 <= 1) continue
                val stepX = if (maxX0 < 140) 1 else 2
                var bestSc = -1e9f
                var bestX0 = 1
                var x0 = 1
                while (x0 < maxX0) {
                    var sumLine = 0f
                    for (c in 0..8) {
                        val idx = (x0 + c * dx).roundToInt().coerceIn(0, w - 1)
                        sumLine += pvDil[idx]
                    }
                    var sumMid = 0f
                    for (c in 0..7) {
                        val idx = (x0 + (c + 0.5f) * dx).roundToInt().coerceIn(0, w - 1)
                        sumMid += pv[idx]
                    }
                    val sc = sumLine - 0.85f * sumMid
                    if (sc > bestSc) {
                        bestSc = sc
                        bestX0 = x0
                    }
                    x0 += stepX
                }
                bandBest.add(XProp(bestSc, bestX0.toFloat(), dx))
            }
            bandBest.sortByDescending { it.score }
            var kept = 0
            for (p in bandBest) {
                if (p.score <= 1f) break
                if (xProps.none { abs(p.x0 - it.x0) <= 6f && abs(p.dx - it.dx) <= 2.2f }) {
                    xProps.add(p)
                    kept++
                    if (kept >= 5) break
                }
            }
        }

        if (xProps.isEmpty()) return null
        xProps.sortByDescending { it.score }
        val topX = xProps.take(16)

        // Step B：水平 10 齿梳 + 楚河内 7 列竖线断档 O(H) 联合定位 (y0, dy)
        val fullCands = ArrayList<FullCand>(56)
        val ph = FloatArray(h)
        val phDil = FloatArray(h)
        val intVPref = FloatArray(h + 1)

        for (xp in topX) {
            val xi0 = xp.x0.roundToInt().coerceIn(0, w - 1)
            val xi1 = (xp.x0 + 8f * xp.dx).roundToInt().coerceIn(xi0 + 1, w)
            if (xi1 - xi0 < 60) continue
            val invSpan = 1f / (xi1 - xi0).toFloat()
            for (y in 0 until h) {
                val base = y * w1
                ph[y] = (hPrefix[base + xi1] - hPrefix[base + xi0]) * invSpan
            }
            dilate3(ph, phDil)

            // 预计算内 7 列 (c=1..7) 竖脊线沿 Y 的均值前缀和（在楚河行内骤降为 ~0）
            val colXs = IntArray(7) { c -> (xp.x0 + (c + 1) * xp.dx).roundToInt().coerceIn(0, w - 1) }
            intVPref[0] = 0f
            var vAcc = 0f
            for (y in 0 until h) {
                val rowOff = y * w
                var sum7 = 0f
                for (k in 0 until 7) {
                    val xc = colXs[k]
                    var mv = vEdge[rowOff + xc]
                    if (xc > 0) mv = max(mv, vEdge[rowOff + xc - 1])
                    if (xc + 1 < w) mv = max(mv, vEdge[rowOff + xc + 1])
                    sum7 += mv
                }
                vAcc += sum7 / 7f
                intVPref[y + 1] = vAcc
            }

            val dyLo = max(12f, xp.dx * 0.88f)
            val dyHi = min(xp.dx * 1.15f, (h - 4) / 9f)
            if (dyHi < dyLo) continue

            val rawForX = ArrayList<YProp>(24)
            val dySteps = 10
            for (di in 0..dySteps) {
                val dy = dyLo + (dyHi - dyLo) * (di.toFloat() / dySteps.toFloat())
                val maxY0 = (h - 9f * dy).toInt() - 1
                if (maxY0 <= 1) continue
                val stepY = if (maxY0 < 200) 1 else 2

                // 先扫出所有 y0 的得分，取当前 dy 下互不重叠的 Top-2（不阻塞其他 dy）
                val nY = ((maxY0 - 1) + stepY - 1) / stepY
                val scArr = FloatArray(nY)
                var idx = 0
                var y0 = 1
                while (y0 < maxY0) {
                    var sumLine = 0f
                    for (r in 0..9) {
                        val ri = (y0 + r * dy).roundToInt().coerceIn(0, h - 1)
                        sumLine += phDil[ri] * ROW_WEIGHTS[r]
                    }
                    var sumMid = 0f
                    for (r in 0..8) {
                        val mi = (y0 + (r + 0.5f) * dy).roundToInt().coerceIn(0, h - 1)
                        sumMid += ph[mi]
                    }
                    val hSc = sumLine - 0.85f * sumMid

                    val yr0 = y0
                    val yr4 = (y0 + 4f * dy).roundToInt().coerceIn(0, h)
                    val yra = (y0 + 4.18f * dy).roundToInt().coerceIn(0, h)
                    val yrb = (y0 + 4.82f * dy).roundToInt().coerceIn(0, h)
                    val yr5 = (y0 + 5f * dy).roundToInt().coerceIn(0, h)
                    val yr9 = (y0 + 9f * dy).roundToInt().coerceIn(0, h)
                    val vTop = (intVPref[yr4] - intVPref[yr0]) / max(1, yr4 - yr0).toFloat()
                    val vBot = (intVPref[yr9] - intVPref[yr5]) / max(1, yr9 - yr5).toFloat()
                    val vRiv = (intVPref[yrb] - intVPref[yra]) / max(1, yrb - yra).toFloat()
                    val rivSc = 2.2f * (min(vTop, vBot) - 1.8f * vRiv)

                    scArr[idx++] = hSc + rivSc
                    y0 += stepY
                }

                // 精确提取当前 dy 的第 1 峰与距离 > 0.65*dy 的第 2 峰
                var best1 = -1e9f; var best1Y = -1
                for (k in 0 until idx) {
                    if (scArr[k] > best1) {
                        best1 = scArr[k]
                        best1Y = 1 + k * stepY
                    }
                }
                if (best1 > 1f) {
                    rawForX.add(YProp(best1, best1Y.toFloat(), dy))
                    var best2 = -1e9f; var best2Y = -1
                    for (k in 0 until idx) {
                        val cy = 1 + k * stepY
                        if (abs(cy - best1Y) > dy * 0.65f && scArr[k] > best2) {
                            best2 = scArr[k]
                            best2Y = cy
                        }
                    }
                    if (best2 > 1f) {
                        rawForX.add(YProp(best2, best2Y.toFloat(), dy))
                    }
                }
            }

            // 跨所有 dy 按得分降序排列后再去重，杜绝错误纵横比先入为主屏蔽真 dy
            rawForX.sortByDescending { it.score }
            val keptForX = ArrayList<YProp>(3)
            for (yp in rawForX) {
                if (keptForX.none { abs(yp.y0 - it.y0) <= yp.dy * 0.60f && abs(yp.dy - it.dy) <= 2.5f }) {
                    keptForX.add(yp)
                    fullCands.add(FullCand(xp.x0, yp.y0, xp.dx, yp.dy))
                    if (keptForX.size >= 3) break
                }
            }
        }
        if (fullCands.isEmpty()) return null

        // Step C：双指纹完整评分 + ±1 列/±1 行移位核查 + 亚像素坐标下降精修
        val scored = fullCands.map { c ->
            ScoredCand(c.x0, c.y0, c.dx, c.dy, evalCandidate(gray, w, h, hPrefix, w1, vPrefix, c.x0, c.y0, c.dx, c.dy))
        }.sortedByDescending { it.res.score }

        var best: ScoredCand? = null
        val steps = floatArrayOf(2.0f, 1.0f, 0.5f)
        for (cand in scored.take(8)) {
            var x0 = cand.x0
            var y0 = cand.y0
            var dx = cand.dx
            var dy = cand.dy
            var cur = cand.res

            // 检查 ±1 列 / ±1 行移位，彻底消除胜率条或双边框诱发的偏一格锁定
            val origX0 = x0
            val origY0 = y0
            for (cShift in -1..1) {
                for (rShift in -1..1) {
                    if (cShift == 0 && rShift == 0) continue
                    val nx0 = origX0 + cShift * dx
                    val ny0 = origY0 + rShift * dy
                    if (nx0 >= 0f && nx0 + 8f * dx < w - 1f && ny0 >= 0f && ny0 + 9f * dy < h - 1f) {
                        val r = evalCandidate(gray, w, h, hPrefix, w1, vPrefix, nx0, ny0, dx, dy)
                        if (r.score > cur.score + 0.2f) {
                            x0 = nx0; y0 = ny0; cur = r
                        }
                    }
                }
            }

            for (step in steps) {
                var improved = true
                var iters = 0
                val deltas = arrayOf(
                    floatArrayOf(step, 0f, 0f, 0f),
                    floatArrayOf(-step, 0f, 0f, 0f),
                    floatArrayOf(0f, step, 0f, 0f),
                    floatArrayOf(0f, -step, 0f, 0f),
                    floatArrayOf(0f, 0f, step * 0.25f, 0f),
                    floatArrayOf(0f, 0f, -step * 0.25f, 0f),
                    floatArrayOf(0f, 0f, 0f, step * 0.25f),
                    floatArrayOf(0f, 0f, 0f, -step * 0.25f),
                    floatArrayOf(-step * 0.5f, 0f, step * 0.125f, 0f),
                    floatArrayOf(step * 0.5f, 0f, -step * 0.125f, 0f),
                    floatArrayOf(0f, -step * 0.5f, 0f, step * 0.125f),
                    floatArrayOf(0f, step * 0.5f, 0f, -step * 0.125f),
                )
                while (improved && iters < 6) {
                    improved = false
                    iters++
                    for (d in deltas) {
                        val nx0 = x0 + d[0]
                        val ny0 = y0 + d[1]
                        val ndx = dx + d[2]
                        val ndy = dy + d[3]
                        if (ndx < 10f || ndy < 10f) continue
                        val ar = ndy / ndx
                        if (ar < 0.85f || ar > 1.18f) continue
                        val r = evalCandidate(gray, w, h, hPrefix, w1, vPrefix, nx0, ny0, ndx, ndy)
                        if (r.score > cur.score + 1e-4f) {
                            x0 = nx0; y0 = ny0; dx = ndx; dy = ndy; cur = r
                            improved = true
                        }
                    }
                }
            }

            if (best == null || cur.score > best.res.score) {
                best = ScoredCand(x0, y0, dx, dy, cur)
            }
        }

        val winner = best ?: return null
        val r = winner.res

        // 严格中国象棋物理门禁（非棋盘截图 0 误检；实测所有真实/合成棋盘 hRatio >= 3.8, vRatio >= 7.0, segCov >= 0.85）
        if (r.hRatio < 2.10f || r.vRatio < 2.50f) return null
        if (r.hStrongRows < 8 || r.vStrongCols < 8) return null
        if (r.hSegCoverage < 0.65f || r.vSegCoverage < 0.65f) return null
        if (r.vTopMed < 2.8f || r.vBotMed < 2.8f) return null
        if (r.outerRiverMin < 2.2f) return null
        if (r.riverRatio > 0.55f) return null
        if (r.palaceEnergy < 2.4f || r.palaceMin < 1.4f || r.palaceRatio < 1.45f) return null
        if (r.score < 32.0f) return null

        val invSx = origW.toFloat() / w.toFloat()
        val invSy = origH.toFloat() / h.toFloat()
        val conf = (
            0.40f +
                0.14f * min(2f, r.hRatio - 1.2f) +
                0.14f * min(2f, r.vRatio - 1.2f) +
                0.22f * max(0f, 0.70f - r.riverRatio) +
                0.12f * min(1.5f, r.palaceRatio - 1.2f)
            ).coerceIn(0.60f, 0.99f)

        return GridBox(
            x0 = winner.x0 * invSx,
            y0 = winner.y0 * invSy,
            x1 = (winner.x0 + 8f * winner.dx) * invSx,
            y1 = (winner.y0 + 9f * winner.dy) * invSy,
            confidence = conf,
            hRatio = r.hRatio,
            vRatio = r.vRatio,
            riverRatio = r.riverRatio,
            palaceRatio = r.palaceRatio,
        )
    }

    private fun evalCandidate(
        gray: FloatArray,
        w: Int,
        h: Int,
        hPrefix: FloatArray,
        w1: Int,
        vPrefix: FloatArray,
        x0: Float,
        y0: Float,
        dx: Float,
        dy: Float,
    ): EvalRes {
        val xi0 = x0.roundToInt()
        val xi1 = (x0 + 8f * dx).roundToInt()
        val yi0 = y0.roundToInt()
        val yi4 = (y0 + 4f * dy).roundToInt()
        val yi5 = (y0 + 5f * dy).roundToInt()
        val yi9 = (y0 + 9f * dy).roundToInt()
        if (xi0 < 0 || xi1 >= w || yi0 < 0 || yi9 >= h) {
            return EvalRes(-1e9f, 0f, 0f, 1f, 0f, 0, 0, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        }

        // 1. 水平网格线与格间连续覆盖率
        val hLines = FloatArray(10)
        var hSum = 0f
        for (r in 0..9) {
            val v = sampleHBand(hPrefix, w1, h, y0 + r * dy, xi0, xi1)
            hLines[r] = v
            hSum += v
        }
        val hInt = FloatArray(8) { hLines[it + 1] }
        hInt.sort()
        val hIntMed = 0.5f * (hInt[3] + hInt[4])

        var hMidSum = 0f
        for (r in 0..8) {
            hMidSum += sampleHLine(hPrefix, w1, h, (y0 + (r + 0.5f) * dy).roundToInt(), xi0, xi1)
        }
        val hMean = hSum / 10f
        val hMidMean = hMidSum / 9f + 0.8f
        val hRatio = hMean / hMidMean
        val hThr = max(2.2f, 0.30f * hIntMed)
        var hStrongRows = 0
        for (r in 0..9) if (hLines[r] >= hThr) hStrongRows++

        var segHits = 0
        for (r in 1..8) {
            val yr = y0 + r * dy
            for (c in 0..7) {
                val xa = (x0 + (c + 0.12f) * dx).roundToInt()
                val xb = (x0 + (c + 0.88f) * dx).roundToInt()
                if (sampleHBand(hPrefix, w1, h, yr, xa, xb) >= 2.0f) segHits++
            }
        }
        val hSegCoverage = segHits / 64f

        // 2. 竖直线与楚河汉界双边验证
        val vLines = FloatArray(9)
        val vTops = FloatArray(7)
        val vBots = FloatArray(7)
        val vRivs = FloatArray(7)
        val ryA = (y0 + 4.18f * dy).roundToInt()
        val ryB = (y0 + 4.82f * dy).roundToInt()
        var vSum = 0f
        for (c in 0..8) {
            val xc = x0 + c * dx
            val vt = sampleVBand(vPrefix, w, h, xc, yi0, yi4)
            val vb = sampleVBand(vPrefix, w, h, xc, yi5, yi9)
            val vVal = 0.5f * (vt + vb)
            vLines[c] = vVal
            vSum += vVal
            if (c in 1..7) {
                vTops[c - 1] = vt
                vBots[c - 1] = vb
                vRivs[c - 1] = sampleVBand(vPrefix, w, h, xc, ryA, ryB)
            }
        }
        val vRiv0 = sampleVBand(vPrefix, w, h, x0, ryA, ryB)
        val vRiv8 = sampleVBand(vPrefix, w, h, x0 + 8f * dx, ryA, ryB)
        val outerRiverMin = min(vRiv0, vRiv8)

        val col1RivRatio = vRivs[0] / (vLines[1] + 0.8f)
        val col7RivRatio = vRivs[6] / (vLines[7] + 0.8f)
        val outer0Cont = min(1.0f, vRiv0 / (vLines[0] + 0.8f))
        val outer8Cont = min(1.0f, vRiv8 / (vLines[8] + 0.8f))

        vTops.sort()
        vBots.sort()
        vRivs.sort()
        val vTopMed = vTops[3]
        val vBotMed = vBots[3]
        val vHalfMin = min(vTopMed, vBotMed)
        val riverRatio = vRivs[3] / (vHalfMin + 0.8f)

        val vSorted = vLines.copyOf()
        vSorted.sort()
        val vMed = vSorted[4]
        val vThr = max(2.2f, 0.30f * vMed)
        var vStrongCols = 0
        for (c in 0..8) if (vLines[c] >= vThr) vStrongCols++

        var vMidSum = 0f
        for (c in 0..7) {
            val xm = (x0 + (c + 0.5f) * dx).roundToInt()
            vMidSum += 0.5f * (
                sampleVLine(vPrefix, w, h, xm, yi0, yi4) +
                    sampleVLine(vPrefix, w, h, xm, yi5, yi9)
                )
        }
        var vSegHits = 0
        for (c in 0..8) {
            val xc = x0 + c * dx
            for (r in 0..8) {
                if (r == 4) continue
                val ya = (y0 + (r + 0.12f) * dy).roundToInt()
                val yb = (y0 + (r + 0.88f) * dy).roundToInt()
                if (sampleVBand(vPrefix, w, h, xc, ya, yb) >= 2.0f) vSegHits++
            }
        }
        val vSegCoverage = vSegHits / 72f

        val vMean = vSum / 9f
        val vMidMean = vMidSum / 8f + 0.8f
        val vRatio = vMean / vMidMean

        // 外边界水平止步锁（杜绝左右错 1 列）
        var hInLeft = 0f
        var hInRight = 0f
        var hOutLeft = 0f
        var hOutRight = 0f
        val hasOutLeft = x0 - 0.80f * dx >= 0f
        val hasOutRight = x0 + 8.80f * dx < w.toFloat()
        val inL0 = (x0 + 0.15f * dx).roundToInt()
        val inL1 = (x0 + 0.85f * dx).roundToInt()
        val inR0 = (x0 + 7.15f * dx).roundToInt()
        val inR1 = (x0 + 7.85f * dx).roundToInt()
        val outL0 = (x0 - 0.80f * dx).roundToInt()
        val outL1 = (x0 - 0.25f * dx).roundToInt()
        val outR0 = (x0 + 8.25f * dx).roundToInt()
        val outR1 = (x0 + 8.80f * dx).roundToInt()
        for (r in 1..8) {
            val yr = y0 + r * dy
            hInLeft += sampleHBand(hPrefix, w1, h, yr, inL0, inL1)
            hInRight += sampleHBand(hPrefix, w1, h, yr, inR0, inR1)
            if (hasOutLeft) hOutLeft += sampleHBand(hPrefix, w1, h, yr, outL0, outL1)
            if (hasOutRight) hOutRight += sampleHBand(hPrefix, w1, h, yr, outR0, outR1)
        }
        hInLeft /= 8f; hInRight /= 8f; hOutLeft /= 8f; hOutRight /= 8f
        val edgeLock = min(hInLeft, hInRight) - 0.85f * max(hOutLeft, hOutRight)

        // 3. 上下九宫 45°/135° 斜细脊线 vs 非九宫翼侧
        val topPal = floatArrayOf(
            diagRidgeEnergy(gray, w, h, x0 + 3f * dx, y0 + 0f * dy, x0 + 4f * dx, y0 + 1f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 4f * dx, y0 + 1f * dy, x0 + 5f * dx, y0 + 2f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 5f * dx, y0 + 0f * dy, x0 + 4f * dx, y0 + 1f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 4f * dx, y0 + 1f * dy, x0 + 3f * dx, y0 + 2f * dy),
        )
        val botPal = floatArrayOf(
            diagRidgeEnergy(gray, w, h, x0 + 3f * dx, y0 + 7f * dy, x0 + 4f * dx, y0 + 8f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 4f * dx, y0 + 8f * dy, x0 + 5f * dx, y0 + 9f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 5f * dx, y0 + 7f * dy, x0 + 4f * dx, y0 + 8f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 4f * dx, y0 + 8f * dy, x0 + 3f * dx, y0 + 9f * dy),
        )
        topPal.sort()
        botPal.sort()
        val topPalE = (topPal[1] + topPal[2] + topPal[3]) / 3f
        val botPalE = (botPal[1] + botPal[2] + botPal[3]) / 3f
        val palaceEnergy = 0.5f * (topPalE + botPalE)
        val palaceMin = min(topPalE, botPalE)

        val wingVals = floatArrayOf(
            diagRidgeEnergy(gray, w, h, x0 + 1f * dx, y0 + 0f * dy, x0 + 2f * dx, y0 + 1f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 2f * dx, y0 + 1f * dy, x0 + 1f * dx, y0 + 2f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 6f * dx, y0 + 0f * dy, x0 + 7f * dx, y0 + 1f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 7f * dx, y0 + 1f * dy, x0 + 6f * dx, y0 + 2f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 1f * dx, y0 + 7f * dy, x0 + 2f * dx, y0 + 8f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 2f * dx, y0 + 8f * dy, x0 + 1f * dx, y0 + 9f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 6f * dx, y0 + 7f * dy, x0 + 7f * dx, y0 + 8f * dy),
            diagRidgeEnergy(gray, w, h, x0 + 7f * dx, y0 + 8f * dy, x0 + 6f * dx, y0 + 9f * dy),
        )
        wingVals.sort()
        val wingEnergy = 0.5f * (wingVals[3] + wingVals[4]) + 0.8f
        val palaceRatio = palaceEnergy / wingEnergy

        val gridTerm = (hMean - 0.80f * hMidMean) + (vMean - 0.80f * vMidMean)
        val riverTerm = max(-0.5f, 0.65f - riverRatio) * 14f +
            (outer0Cont + outer8Cont) * 7.5f -
            max(0f, col1RivRatio - 0.55f) * 12f -
            max(0f, col7RivRatio - 0.55f) * 12f
        val palaceTerm = min(18f, max(0f, palaceEnergy - wingEnergy) * 1.6f) + min(8f, palaceMin * 0.8f)
        val edgeTerm = edgeLock.times(1.1f).coerceIn(-10f, 12f)
        val covTerm = (hSegCoverage + vSegCoverage) * 6f + (hStrongRows + vStrongCols) * 0.8f
        val scaleTerm = (8f * dx / w.toFloat()) * 4f

        val total = gridTerm + riverTerm + palaceTerm + edgeTerm + covTerm + scaleTerm
        return EvalRes(
            score = total,
            hRatio = hRatio,
            vRatio = vRatio,
            riverRatio = riverRatio,
            palaceRatio = palaceRatio,
            hStrongRows = hStrongRows,
            vStrongCols = vStrongCols,
            outerRiverMin = outerRiverMin,
            vTopMed = vTopMed,
            vBotMed = vBotMed,
            palaceMin = palaceMin,
            palaceEnergy = palaceEnergy,
            hSegCoverage = hSegCoverage,
            vSegCoverage = vSegCoverage,
        )
    }

    /** 精确分数权重面积盒滤波降采样（消除 1.5x~2.5x 非整数缩放倍率下的 1-2-1-2 锯齿混叠伪影）。 */
    private fun downsampleGrayscale(argb: IntArray, origW: Int, origH: Int, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        val sx = origW.toFloat() / w.toFloat()
        val sy = origH.toFloat() / h.toFloat()
        if (sx >= 1.25f || sy >= 1.25f) {
            val invArea = 1f / (sx * sy)
            for (y in 0 until h) {
                val fy0 = y * sy
                val fy1 = min(origH.toFloat(), (y + 1) * sy)
                val iy0 = floor(fy0).toInt().coerceIn(0, origH - 1)
                val iy1 = floor(fy1 - 1e-4f).toInt().coerceIn(iy0, origH - 1)
                val outRow = y * w
                for (x in 0 until w) {
                    val fx0 = x * sx
                    val fx1 = min(origW.toFloat(), (x + 1) * sx)
                    val ix0 = floor(fx0).toInt().coerceIn(0, origW - 1)
                    val ix1 = floor(fx1 - 1e-4f).toInt().coerceIn(ix0, origW - 1)
                    var sum = 0f
                    for (syi in iy0..iy1) {
                        val wy = min(syi + 1f, fy1) - max(syi.toFloat(), fy0)
                        val rowOff = syi * origW
                        var rowSum = 0f
                        for (sxi in ix0..ix1) {
                            val wx = min(sxi + 1f, fx1) - max(sxi.toFloat(), fx0)
                            rowSum += luma(argb[rowOff + sxi]) * wx
                        }
                        sum += rowSum * wy
                    }
                    out[outRow + x] = sum * invArea
                }
            }
            return out
        }
        val maxX = origW - 1
        val maxY = origH - 1
        for (y in 0 until h) {
            val fy = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, maxY.toFloat())
            val y0 = floor(fy).toInt()
            val y1 = min(y0 + 1, maxY)
            val wy = fy - y0
            val wy0 = 1f - wy
            val row0 = y0 * origW
            val row1 = y1 * origW
            val outRow = y * w
            for (x in 0 until w) {
                val fx = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, maxX.toFloat())
                val x0 = floor(fx).toInt()
                val x1 = min(x0 + 1, maxX)
                val wx = fx - x0
                val wx0 = 1f - wx
                val g00 = luma(argb[row0 + x0])
                val g01 = luma(argb[row0 + x1])
                val g10 = luma(argb[row1 + x0])
                val g11 = luma(argb[row1 + x1])
                out[outRow + x] = (g00 * wx0 + g01 * wx) * wy0 + (g10 * wx0 + g11 * wx) * wy
            }
        }
        return out
    }

    private fun luma(p: Int): Float {
        val r = (p ushr 16) and 0xFF
        val g = (p ushr 8) and 0xFF
        val b = p and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    private fun computeThinRidges(gray: FloatArray, w: Int, h: Int, hEdge: FloatArray, vEdge: FloatArray) {
        val hRaw = FloatArray(w * h)
        val vRaw = FloatArray(w * h)
        val ds = intArrayOf(2, 3)
        for (d in ds) {
            val dRow = d * w
            for (y in d until h - d) {
                val rMid = y * w
                val rUp = rMid - dRow
                val rDn = rMid + dRow
                for (x in 0 until w) {
                    val up = gray[rUp + x]
                    val dn = gray[rDn + x]
                    val resp = abs(gray[rMid + x] - 0.5f * (up + dn)) - 0.65f * abs(up - dn)
                    if (resp > hRaw[rMid + x]) hRaw[rMid + x] = resp
                }
            }
            for (y in 0 until h) {
                val rMid = y * w
                for (x in d until w - d) {
                    val lt = gray[rMid + x - d]
                    val rt = gray[rMid + x + d]
                    val resp = abs(gray[rMid + x] - 0.5f * (lt + rt)) - 0.65f * abs(lt - rt)
                    if (resp > vRaw[rMid + x]) vRaw[rMid + x] = resp
                }
            }
        }
        for (i in 0 until w * h) {
            val hr = hRaw[i]
            val vr = vRaw[i]
            val hc = max(0f, hr - 0.55f * vr)
            val vc = max(0f, vr - 0.55f * hr)
            hEdge[i] = min(55f, hc)
            vEdge[i] = min(55f, vc)
        }
    }

    private fun dilate3(src: FloatArray, dst: FloatArray) {
        if (src.isEmpty()) return
        dst[0] = src[0]
        dst[src.lastIndex] = src[src.lastIndex]
        for (i in 1 until src.lastIndex) {
            dst[i] = max(src[i], max(src[i - 1], src[i + 1]))
        }
    }

    private fun sampleHLine(hPrefix: FloatArray, w1: Int, h: Int, y: Int, x0: Int, x1: Int): Float {
        if (y < 0 || y >= h || x1 <= x0) return 0f
        val xa = x0.coerceIn(0, w1 - 1)
        val xb = x1.coerceIn(xa + 1, w1 - 1)
        return (hPrefix[y * w1 + xb] - hPrefix[y * w1 + xa]) / (xb - xa).toFloat()
    }

    private fun sampleHBand(hPrefix: FloatArray, w1: Int, h: Int, yf: Float, x0: Int, x1: Int): Float {
        val yi = yf.roundToInt()
        return max(
            sampleHLine(hPrefix, w1, h, yi, x0, x1),
            max(sampleHLine(hPrefix, w1, h, yi - 1, x0, x1), sampleHLine(hPrefix, w1, h, yi + 1, x0, x1)),
        )
    }

    private fun sampleVLine(vPrefix: FloatArray, w: Int, h: Int, x: Int, y0: Int, y1: Int): Float {
        if (x < 0 || x >= w || y1 <= y0) return 0f
        val ya = y0.coerceIn(0, h)
        val yb = y1.coerceIn(ya + 1, h)
        return (vPrefix[yb * w + x] - vPrefix[ya * w + x]) / (yb - ya).toFloat()
    }

    private fun sampleVBand(vPrefix: FloatArray, w: Int, h: Int, xf: Float, y0: Int, y1: Int): Float {
        val xi = xf.roundToInt()
        return max(
            sampleVLine(vPrefix, w, h, xi, y0, y1),
            max(sampleVLine(vPrefix, w, h, xi - 1, y0, y1), sampleVLine(vPrefix, w, h, xi + 1, y0, y1)),
        )
    }

    private fun diagRidgeEnergy(gray: FloatArray, w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = hypot(dx, dy)
        if (len < 10f) return 0f
        val nx = -dy / len
        val ny = dx / len
        var best = 0f
        for (shift in -1..1) {
            val sf = shift.toFloat()
            var acc = 0f
            var cnt = 0
            for (t in DIAG_SAMPLE_TS) {
                val px = x0 + dx * t + nx * sf
                val py = y0 + dy * t + ny * sf
                val ix = px.roundToInt()
                val iy = py.roundToInt()
                val ixp = (px + nx * 2.5f).roundToInt()
                val iyp = (py + ny * 2.5f).roundToInt()
                val ixm = (px - nx * 2.5f).roundToInt()
                val iym = (py - ny * 2.5f).roundToInt()
                if (ix in 0 until w && iy in 0 until h && ixp in 0 until w && iyp in 0 until h && ixm in 0 until w && iym in 0 until h) {
                    val c = gray[iy * w + ix]
                    val p = gray[iyp * w + ixp]
                    val m = gray[iym * w + ixm]
                    val v = abs(c - 0.5f * (p + m)) - 0.65f * abs(p - m)
                    if (v > 0f) acc += min(v, 55f)
                    cnt++
                }
            }
            if (cnt > 0) best = max(best, acc / cnt)
        }
        return best
    }
}
