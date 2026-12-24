package com.yijie.xiangqi.ui.board

import androidx.compose.ui.graphics.toArgb
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.ui.screens.common.DemoLines
import com.yijie.xiangqi.ui.theme.AppTheme
import com.yijie.xiangqi.ui.theme.BoardTexture
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EvalMathTest {
    @Test
    fun winProbabilityIsMonotonicAndSymmetric() {
        assertEquals(0.5f, EvalMath.winProbability(0), 1e-6f)
        var prev = 0f
        for (cp in -3000..3000 step 50) {
            val w = EvalMath.winProbability(cp)
            assertTrue(w >= prev)
            prev = w
            assertEquals(1f, w + EvalMath.winProbability(-cp), 1e-5f)
        }
        assertTrue(EvalMath.winProbability(30000) > 0.999f)
        assertEquals(0f, EvalMath.graphValue(0), 1e-6f)
    }

    @Test
    fun turningPointsFindBigSwingsSkippingNulls() {
        val evals = listOf(0, 20, null, 30, 600, 580, -500, -480)
        val tps = EvalMath.turningPoints(evals)
        assertEquals(listOf(4, 6), tps)
        assertEquals(6, EvalMath.decisivePly(evals))
        assertTrue(EvalMath.turningPoints(listOf(0, 10, 20, 30)).isEmpty())
    }

    @Test
    fun plyAtClamps() {
        assertEquals(0, EvalMath.plyAt(-10f, 100f, 20))
        assertEquals(20, EvalMath.plyAt(1000f, 100f, 20))
        assertEquals(10, EvalMath.plyAt(50f, 100f, 20))
        assertEquals(0, EvalMath.plyAt(50f, 100f, 0))
    }
}

class GameRecordTest {
    @Test
    fun demoLinesAreFullyLegal() {
        for (line in DemoLines.all) {
            val r = line.record()
            assertEquals("${line.name} 应全部合法", line.uci.size, r.size)
            assertTrue(r.notation.all { it.length == 4 })
        }
    }

    @Test
    fun centralCannonNotation() {
        val r = DemoLines.CentralCannonRook.record()
        assertEquals("炮二平五", r.notation[0])
        assertEquals("马8进7", r.notation[1])
        assertEquals("1. 炮二平五", r.label(1))
        assertEquals("马8进7", r.label(2))
        assertEquals("2. 马二进三", r.label(3))
        assertEquals("车二进六", r.notation[6])
    }

    @Test
    fun playSameMoveKeepsRecordAndDifferentMoveBranches() {
        val r = DemoLines.PawnOpening.record()
        assertSame(r, r.play(0, Move.parse("c3c4")))
        val b = r.play(2, Move.parse("b0c2"))
        assertEquals(3, b.size)
        assertEquals(r.moves.take(2), b.moves.take(2))
        assertEquals("马八进七", b.notation[2])
        assertEquals(Side.BLACK, b.positionAt(3).sideToMove)
    }

    @Test(expected = IllegalArgumentException::class)
    fun playIllegalMoveThrows() {
        GameRecord.of().play(0, Move.parse("a0a5"))
    }

    @Test
    fun truncateAndFromUciStopsAtIllegal() {
        val r = DemoLines.CentralCannonRook.record()
        val t = r.truncate(4)
        assertEquals(4, t.size)
        assertEquals(r.positionAt(4).key, t.positionAt(4).key)
        val partial = GameRecord.fromUci(Position.startpos(), listOf("h2e2", "h9g7", "zz", "h0g2"))
        assertEquals(2, partial.size)
        assertEquals(null, partial.lastMoveAt(0))
        assertEquals(Move.parse("h9g7"), partial.lastMoveAt(2))
    }
}

class ProceduralTextureTest {
    @Test
    fun texturesAreDeterministicAndWithinPalette() {
        for (theme in AppTheme.entries) {
            val p = theme.boardPalette
            val light = p.baseLight.toArgb()
            val dark = p.baseDark.toArgb()
            val grain = p.grain.toArgb()
            val a = ProceduralTexture.generate(p.texture, 120, 90, light, dark, grain)
            val b = ProceduralTexture.generate(p.texture, 120, 90, light, dark, grain)
            assertArrayEquals(a, b)
            assertEquals(120 * 90, a.size)
            assertTrue(a.all { (it ushr 24) == 0xFF })
            val lum = a.map(ProceduralTexture::luminance)
            val lo = minOf(ProceduralTexture.luminance(light), ProceduralTexture.luminance(dark), ProceduralTexture.luminance(grain))
            val hi = maxOf(ProceduralTexture.luminance(light), ProceduralTexture.luminance(dark), ProceduralTexture.luminance(grain))
            assertTrue("${theme.name} too dark", lum.min() >= lo - 0.08f)
            assertTrue("${theme.name} too bright", lum.max() <= hi + 0.08f)
            // 纹理不是纯色
            assertTrue(lum.max() - lum.min() > 0.02f)
        }
    }

    @Test
    fun differentSeedsDiffer() {
        val a = ProceduralTexture.generate(BoardTexture.WOOD, 64, 64, 0xFFC89A62.toInt(), 0xFF8A5A30.toInt(), 0xFF5A3518.toInt(), seed = 1)
        val b = ProceduralTexture.generate(BoardTexture.WOOD, 64, 64, 0xFFC89A62.toInt(), 0xFF8A5A30.toInt(), 0xFF5A3518.toInt(), seed = 2)
        assertNotEquals(a.toList(), b.toList())
    }

    @Test
    fun noiseAndLerpRanges() {
        for (i in 0 until 200) {
            val v = ProceduralTexture.valueNoise(i * 0.37f, i * 0.91f, 7)
            assertTrue(v in 0f..1f)
        }
        assertEquals(0xFF000000.toInt(), ProceduralTexture.lerpColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), ProceduralTexture.lerpColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        assertEquals(0xFF808080.toInt(), ProceduralTexture.lerpColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
    }
}

class BoardModelsTest {
    @Test
    fun glyphStyles() {
        assertEquals('帥', PieceGlyphStyle.TRADITIONAL.glyph(1))
        assertEquals('將', PieceGlyphStyle.TRADITIONAL.glyph(-1))
        assertEquals('帅', PieceGlyphStyle.SIMPLIFIED.glyph(1))
        assertEquals('将', PieceGlyphStyle.SIMPLIFIED.glyph(-1))
        val p = Position.startpos()
        val glyphs = (0 until 90).filter { p[it] != 0 }.map { PieceGlyphStyle.TRADITIONAL.glyph(p[it]) }.toSet()
        assertEquals("帥仕相傌俥炮兵將士象馬車砲卒".toSet(), glyphs)
    }

    @Test
    fun playbackSpeeds() {
        assertEquals(2400L, PlaybackSpeed.HALF.intervalMs)
        assertEquals(300L, PlaybackSpeed.QUAD.intervalMs)
        assertEquals(PlaybackSpeed.HALF, PlaybackSpeed.QUAD.next())
        assertEquals(listOf(0.5f, 1f, 2f, 4f), PlaybackSpeed.entries.map { it.factor })
    }

    @Test
    fun volumeKeyDispatcherStackSemantics() {
        assertEquals(1, VolumeKeyDispatcher.deltaForKey(android.view.KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(-1, VolumeKeyDispatcher.deltaForKey(android.view.KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(0, VolumeKeyDispatcher.deltaForKey(android.view.KeyEvent.KEYCODE_BACK))
        val d = VolumeKeyDispatcher()
        assertTrue(!d.dispatch(1))
        val got = ArrayList<String>()
        val a = VolumeKeyDispatcher.Handler { got += "a$it"; true }
        val b = VolumeKeyDispatcher.Handler { got += "b$it"; true }
        d.register(a)
        d.register(b)
        assertTrue(d.dispatch(1))
        d.unregister(b)
        d.dispatch(-1)
        assertEquals(listOf("b1", "a-1"), got)
        d.unregister(a)
        assertTrue(!d.hasHandler)
    }
}
