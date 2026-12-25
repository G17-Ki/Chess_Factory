package com.yijie.xiangqi.ocr

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Square
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.util.Base64
import java.util.zip.InflaterInputStream
import kotlin.math.abs

class BoardOcrTest {

    private fun repoRoot(): File {
        val prop = System.getProperty("yijie.repoRoot")
        if (!prop.isNullOrBlank()) return File(prop)
        return File(System.getProperty("user.dir")).parentFile ?: File(".")
    }

    private fun hostLibFile(): File {
        val prop = System.getProperty("yijie.boardOcrHostLib")
        require(!prop.isNullOrBlank()) { "Missing yijie.boardOcrHostLib system property" }
        val f = File(prop)
        require(f.exists()) { "Host boardocr shared library missing: ${f.absolutePath}" }
        return f
    }

    /**
     * 核心防线 1：Python 导出的 .xqocr INT8 权重与真实 C++17 微核逐类 logits 数值一致性校准（< 1e-2）。
     */
    @Test
    fun goldenSampleLogitsAlignBetweenPythonAndCppKernel() {
        val root = repoRoot()
        val xqocrFile = File(root, "app/src/main/assets/board_ocr.xqocr")
        val goldenFile = File(root, "app/src/test/resources/board_ocr_golden.json")
        assertTrue("Missing model asset ${xqocrFile.absolutePath}", xqocrFile.exists())
        assertTrue("Missing golden fixture ${goldenFile.absolutePath}", goldenFile.exists())

        val json = goldenFile.readText(Charsets.UTF_8)
        val b64Regex = Regex(""""rgbBase64"\s*:\s*"([^"]+)"""")
        val logitsRegex = Regex(""""logits"\s*:\s*\[([^\]]+)]""")
        val predRegex = Regex(""""pred"\s*:\s*(\d+)""")

        val b64s = b64Regex.findAll(json).map { it.groupValues[1] }.toList()
        val expectedLogits = logitsRegex.findAll(json).map { m ->
            m.groupValues[1].split(",").map { it.trim().toFloat() }
        }.toList()
        val expectedPreds = predRegex.findAll(json).map { it.groupValues[1].toInt() }.toList()

        assertEquals(15, b64s.size)
        assertEquals(15, expectedLogits.size)
        assertEquals(15, expectedPreds.size)

        val patchSize = 36 * 36 * 3
        val allRgb = ByteArray(15 * patchSize)
        for (i in 0 until 15) {
            val decoded = Base64.getDecoder().decode(b64s[i])
            assertEquals(patchSize, decoded.size)
            System.arraycopy(decoded, 0, allRgb, i * patchSize, patchSize)
        }

        val actualLogits = NativeOcrSession.open(xqocrFile.readBytes(), hostLibFile()).use { session ->
            session.inferPatches(allRgb, 15)
        }
        assertEquals(15 * 15, actualLogits.size)

        var maxAbsDiff = 0f
        for (i in 0 until 15) {
            var bestC = 0
            var bestV = Float.NEGATIVE_INFINITY
            for (c in 0 until 15) {
                val act = actualLogits[i * 15 + c]
                val exp = expectedLogits[i][c]
                val diff = abs(act - exp)
                if (diff > maxAbsDiff) maxAbsDiff = diff
                if (act > bestV) {
                    bestV = act
                    bestC = c
                }
            }
            assertEquals("Class argmax mismatch at golden sample $i", expectedPreds[i], bestC)
        }
        assertTrue("Max abs logits diff $maxAbsDiff exceeded 1e-2 gate!", maxAbsDiff < 1e-2f)
    }

    private data class PngImage(val width: Int, val height: Int, val argb: IntArray)

    /** 纯 JDK（仅 java.util.zip.Inflater）8-bit RGB/RGBA PNG 解码器，免除 Android 单元测试对 javax.imageio 的依赖。 */
    private fun decodePng(file: File): PngImage {
        val bytes = file.readBytes()
        val dis = DataInputStream(ByteArrayInputStream(bytes))
        dis.skipBytes(8) // PNG signature
        var w = 0
        var h = 0
        var colorType = 2
        val idat = ByteArrayOutputStream()
        while (dis.available() >= 12) {
            val len = dis.readInt()
            val type = ByteArray(4)
            dis.readFully(type)
            val chunkType = String(type, Charsets.US_ASCII)
            val data = ByteArray(len)
            dis.readFully(data)
            dis.readInt() // CRC
            when (chunkType) {
                "IHDR" -> {
                    val hdr = DataInputStream(ByteArrayInputStream(data))
                    w = hdr.readInt()
                    h = hdr.readInt()
                    hdr.readUnsignedByte() // bitDepth = 8
                    colorType = hdr.readUnsignedByte()
                }
                "IDAT" -> idat.write(data)
                "IEND" -> break
            }
        }
        val bpp = when (colorType) {
            2 -> 3
            6 -> 4
            else -> error("Unsupported PNG colorType=$colorType in ${file.name}")
        }
        val raw = InflaterInputStream(ByteArrayInputStream(idat.toByteArray())).use { it.readBytes() }
        val stride = w * bpp
        val prev = ByteArray(stride)
        val cur = ByteArray(stride)
        val argb = IntArray(w * h)
        var off = 0
        for (y in 0 until h) {
            val filter = raw[off++].toInt() and 0xFF
            for (i in 0 until stride) {
                val x = raw[off++].toInt() and 0xFF
                val a = if (i >= bpp) cur[i - bpp].toInt() and 0xFF else 0
                val b = prev[i].toInt() and 0xFF
                val c = if (i >= bpp) prev[i - bpp].toInt() and 0xFF else 0
                val recon = when (filter) {
                    0 -> x
                    1 -> x + a
                    2 -> x + b
                    3 -> x + ((a + b) ushr 1)
                    4 -> {
                        val p = a + b - c
                        val pa = abs(p - a)
                        val pb = abs(p - b)
                        val pc = abs(p - c)
                        x + when {
                            pa <= pb && pa <= pc -> a
                            pb <= pc -> b
                            else -> c
                        }
                    }
                    else -> error("Unsupported PNG filter=$filter")
                }
                cur[i] = (recon and 0xFF).toByte()
            }
            val rowOff = y * w
            for (x in 0 until w) {
                val p = x * bpp
                val r = cur[p].toInt() and 0xFF
                val g = cur[p + 1].toInt() and 0xFF
                val bl = cur[p + 2].toInt() and 0xFF
                argb[rowOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
            System.arraycopy(cur, 0, prev, 0, stride)
        }
        return PngImage(w, h, argb)
    }

    /**
     * 核心防线 2：Stage 1 颜色无关细脊线 + 楚河/九宫双指纹定位器，
     * 验证真实三主题/带箭头/残局截屏精确复原 FEN，并验证全部 15 张真实非棋盘 App 界面与均匀 10×10 表格 0 误检。
     */
    @Test
    fun locatorDetectsRealBoardsAndRejectsNonBoardScreens() {
        val root = repoRoot()
        val xqocrBytes = File(root, "app/src/main/assets/board_ocr.xqocr").readBytes()
        val realBoards = listOf(
            "docs/manual_images/04_fsrs_drill.png" to "rnbakabr1/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C1N2/9/RNBAKAB1R",
            "docs/manual_images/05_opening_tree.png" to "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR",
            "docs/manual_images/08_trap_detail.png" to null,
            "docs/manual_images/14_spar_clock_play.png" to "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR",
            "docs/manual_images/15_spar_blunder_guard.png" to "rnbakab1r/9/1c4nc1/p1p1C1p1p/9/9/P1P1P1P1P/1C7/9/RNBAKABNR",
            "docs/manual_images/16_spar_puzzle.png" to "3k5/2P1P4/9/9/5c3/4P1P2/9/4BK3/2R1n4/3AnABc1",
            "docs/manual_images/24_themes_paper.png" to "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR",
            "docs/manual_images/25_themes_jade.png" to "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR",
        )
        NativeOcrSession.open(xqocrBytes, hostLibFile()).use { session ->
            for ((rel, expectedBoardFen) in realBoards) {
                val f = File(root, rel)
                if (!f.exists()) continue
                val img = decodePng(f)
                val box = BoardGridLocator.locate(img.argb, img.width, img.height)
                assertNotNull("Expected to locate board in $rel", box)
                val logits = session.extractAndInfer90(img.argb, img.width, img.height, box!!, 1.08f)
                val decoded = BoardOcrPostProcessor.decode(logits)
                assertTrue("Expected valid kings & >= 15 pieces in $rel, got ${decoded.pieceCount}", decoded.pieceCount >= 15)
                if (expectedBoardFen != null) {
                    assertEquals("Exact board FEN mismatch on real screenshot $rel", expectedBoardFen, decoded.fen.substringBefore(' '))
                }
            }
        }

        // 全部 15 张真实非棋盘 App 截屏必须严格 0 误检
        val negatives = listOf(
            "docs/manual_images/01_openings_home.png",
            "docs/manual_images/02_learn_course.png",
            "docs/manual_images/03_learn_skeleton.png",
            "docs/manual_images/06_repertoire.png",
            "docs/manual_images/07_trap_lab.png",
            "docs/manual_images/10_study_course_sheet.png",
            "docs/manual_images/11_study_report_summary.png",
            "docs/manual_images/12_study_report_offbook.png",
            "docs/manual_images/13_spar_setup.png",
            "docs/manual_images/18_spar_endgame.png",
            "docs/manual_images/19_mastery_overview.png",
            "docs/manual_images/20_mastery_mistakes.png",
            "docs/manual_images/21_mastery_exams.png",
            "docs/manual_images/22_settings_training.png",
            "docs/manual_images/23_settings_backup.png",
        )
        for (rel in negatives) {
            val f = File(root, rel)
            if (!f.exists()) continue
            val img = decodePng(f)
            val box = BoardGridLocator.locate(img.argb, img.width, img.height)
            assertNull("Non-board screenshot $rel must be rejected by dual-fingerprint locator", box)
            // 同时校验 Android 端 1440px 预缩放后的拒识稳定性
            if (rel == "docs/manual_images/01_openings_home.png" && img.height > 1440) {
                val nw = (img.width * (1440f / img.height)).toInt()
                val nh = 1440
                val scaled = IntArray(nw * nh)
                for (y in 0 until nh) {
                    val sy = (y * img.height) / nh
                    for (x in 0 until nw) {
                        val sx = (x * img.width) / nw
                        scaled[y * nw + x] = img.argb[sy * img.width + sx]
                    }
                }
                assertNull("Pre-scaled 1440px $rel must also be rejected", BoardGridLocator.locate(scaled, nw, nh))
            }
        }

        // 合成均匀 10×10 表格（无楚河断档、无九宫斜线）必须被双指纹拒识
        val tw = 800
        val th = 900
        val table = IntArray(tw * th) { 0xFFF2F2F2.toInt() }
        for (r in 0..9) {
            val y = 80 + r * 75
            for (x in 60..740) {
                table[y * tw + x] = 0xFF222222.toInt()
                table[(y + 1) * tw + x] = 0xFF222222.toInt()
            }
        }
        for (c in 0..9) {
            val x = 60 + c * 75
            for (y in 80..755) {
                table[y * tw + x] = 0xFF222222.toInt()
                table[y * tw + x + 1] = 0xFF222222.toInt()
            }
        }
        assertNull("Uniform 10x10 table without river/palace must be rejected", BoardGridLocator.locate(table, tw, th))
    }

    /**
     * 核心防线 3：黑下红上 180° 自动旋转还原至标准红下黑上 FEN。
     */
    @Test
    fun postProcessorAutoFlipsBlackAtBottomOrientation() {
        val start = Position.startpos()
        val pieceToClass = BoardOcrPostProcessor.CLASS_TO_PIECE.withIndex().associate { (cls, p) -> p to cls }
        // 构造 180° 倒置（黑在底、红在顶）的高置信 logits
        val logits = FloatArray(90 * 15) { -6f }
        for (row in 0..9) {
            for (col in 0..8) {
                // 标准红下坐标对应的格
                val canonicalSq = Square.of(col, 9 - row)
                val cls = pieceToClass.getValue(start[canonicalSq])
                // 旋转 180° 后的视觉索引
                val rotatedVisIdx = 89 - (row * 9 + col)
                logits[rotatedVisIdx * 15 + cls] = 8f
            }
        }
        val decoded = BoardOcrPostProcessor.decode(logits)
        assertTrue("Should detect Black-at-bottom orientation", decoded.autoFlipped)
        assertEquals(Position.START_FEN, decoded.fen)
        assertTrue("High-confidence standard startpos should have zero uncertain squares", decoded.uncertainSquares.isEmpty())
        assertTrue(decoded.issues.isEmpty())
    }

    /**
     * 核心防线 4：诚实双阈值门控 + 子力上限 / 越宫规则软校验合并入琥珀警戒环。
     */
    @Test
    fun postProcessorFlagsLowConfidenceAndExcessPiecesHonestly() {
        val pieceToClass = BoardOcrPostProcessor.CLASS_TO_PIECE.withIndex().associate { (cls, p) -> p to cls }
        val start = Position.startpos()
        val logits = FloatArray(90 * 15) { -6f }
        for (row in 0..9) {
            for (col in 0..8) {
                val sq = Square.of(col, 9 - row)
                val cls = pieceToClass.getValue(start[sq])
                logits[(row * 9 + col) * 15 + cls] = 8f
            }
        }
        // 在空位 (row=4, col=4 -> Square.of(4, 5)) 注入一个低置信的黑车（形成第 3 个黑车 + top1 < 0.85）
        val extraVis = 4 * 9 + 4
        for (c in 0 until 15) logits[extraVis * 15 + c] = -4f
        logits[extraVis * 15 + 12] = 1.6f // B_ROOK
        logits[extraVis * 15 + 14] = 1.0f // B_PAWN (close runner-up)

        val decoded = BoardOcrPostProcessor.decode(logits)
        assertFalse(decoded.autoFlipped)
        val extraSq = Square.of(4, 5)
        assertTrue("Low-confidence extra B_ROOK must be flagged", extraSq in decoded.uncertainSquares)
        // 因为全盘有 3 个黑车超出上限 2，另 2 个黑车格也应被软校验标出供棋友 1 秒核对
        assertTrue("Original B_ROOK a9 should also be flagged when count > 2", Square.of(0, 9) in decoded.uncertainSquares)
        assertTrue("Original B_ROOK i9 should also be flagged when count > 2", Square.of(8, 9) in decoded.uncertainSquares)
    }
}
