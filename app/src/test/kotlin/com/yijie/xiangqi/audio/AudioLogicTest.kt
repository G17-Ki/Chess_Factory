package com.yijie.xiangqi.audio

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.ui.screens.common.passTurnFen
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PcmSynthTest {
    @Test
    fun everySfxProducesValidWav() {
        for (sfx in Sfx.entries) {
            val pcm = PcmSynth.render(sfx)
            val wav = Wav.encode(pcm)
            assertEquals(Wav.HEADER_SIZE + pcm.size * 2, wav.size)
            val h = Wav.parseHeader(wav)!!
            assertEquals(PcmSynth.SAMPLE_RATE, h.sampleRate)
            assertEquals(1, h.channels)
            assertEquals(16, h.bitsPerSample)
            assertEquals(pcm.size * 2, h.dataSize)
            assertEquals(wav.size - 8, h.riffSize)
            assertEquals(pcm.size, h.frameCount)
            // 首个样本按小端写入
            val first = (wav[44].toInt() and 0xFF) or (wav[45].toInt() shl 8)
            assertEquals(pcm[0].toInt(), first.toShort().toInt())
        }
    }

    @Test
    fun synthesisIsDeterministic() {
        for (sfx in Sfx.entries) assertArrayEquals(PcmSynth.render(sfx), PcmSynth.render(sfx))
    }

    @Test
    fun durationsAndLevelsAreSensible() {
        val dur = Sfx.entries.associateWith { PcmSynth.render(it).size * 1000L / PcmSynth.SAMPLE_RATE }
        assertTrue("落子应短促 ${dur[Sfx.MOVE]}", dur.getValue(Sfx.MOVE) in 60..400)
        assertTrue(dur.getValue(Sfx.CAPTURE) >= dur.getValue(Sfx.MOVE))
        assertTrue(dur.getValue(Sfx.MATE) > dur.getValue(Sfx.CAPTURE))
        assertTrue(dur.values.all { it < 3000 })
        for (sfx in Sfx.entries) {
            val f = PcmSynth.renderFloat(sfx)
            val peak = f.maxOf { abs(it) }
            assertTrue("$sfx peak $peak", peak in 0.2f..0.95f)
            assertTrue("$sfx silent", PcmSynth.rmsDb(f) > -40.0)
            // 首尾淡入淡出，无爆音
            assertTrue("$sfx tail click", abs(f.last()) < 0.02f)
        }
    }

    @Test
    fun parseHeaderRejectsGarbage() {
        assertNull(Wav.parseHeader(ByteArray(10)))
        assertNull(Wav.parseHeader(ByteArray(44)))
        val ok = Wav.encode(ShortArray(4))
        ok[0] = 'X'.code.toByte()
        assertNull(Wav.parseHeader(ok))
    }

    @Test
    fun feedbackSettingsGain() {
        val s = MutableFeedbackSettings(volume = 0.6f)
        assertEquals(0.6f, s.gain(), 1e-6f)
        s.muted = true
        assertEquals(0f, s.gain(), 1e-6f)
        s.muted = false
        s.updateVolume(3f)
        assertEquals(1f, s.volume, 1e-6f)
    }
}

class MoveEventTest {
    private fun pos(vararg uci: String) = Position.startpos().also { p -> uci.forEach { p.makeMove(Move.parse(it)) } }

    @Test
    fun quietMoveCaptureCheckAndMate() {
        assertEquals(MoveEvent.MOVE, MoveEvent.classify(Position.startpos(), Move.parse("h2e2")))
        // 炮五进四打中卒：吃子后炮与黑将之间无炮架，不构成将军
        val p = pos("h2e2", "h9g7")
        assertEquals(MoveEvent.CAPTURE, MoveEvent.classify(p, Move.parse("e2e6")))
        // 分级强度递增
        assertTrue(MoveEvent.MOVE.haptic.ordinal < MoveEvent.CAPTURE.haptic.ordinal)
        assertTrue(MoveEvent.CAPTURE.haptic.ordinal < MoveEvent.CHECK.haptic.ordinal)
        assertEquals(MoveEvent.CHECK.haptic, MoveEvent.MATE.haptic)
    }

    @Test
    fun checkAndMateDetection() {
        // 红车沉底将军（黑将 d9，红帅 e0，不对脸）
        val check = Position.fromFen("3k5/9/9/9/9/9/9/9/9/R3K4 w - - 0 1")
        assertEquals(MoveEvent.CHECK, MoveEvent.classify(check, Move.parse("a0a9")))
        // 双车错杀：黑将 d9，红车 a8 控制第 8 线，另一车 b0 沉底将死（e9 因帅对脸不可去）
        val mate = Position.fromFen("3k5/R8/9/9/9/9/9/9/9/1R2K4 w - - 0 1")
        assertEquals(MoveEvent.MATE, MoveEvent.classify(mate, Move.parse("b0b9")))
        // classify 不修改原局面
        assertEquals(mate.key, Position.fromFen("3k5/R8/9/9/9/9/9/9/9/1R2K4 w - - 0 1").key)
    }

    @Test
    fun passTurnFenSwapsSide() {
        val p = Position.startpos()
        val f = passTurnFen(p)!!
        assertEquals(" b ", f.substring(f.indexOf(' '), f.indexOf(' ') + 3))
        // 黑方未被将军，可以换手
        val quiet = Position.fromFen("3k5/9/9/9/9/9/9/9/9/4K3R b - - 0 1")
        assertNotNull(passTurnFen(quiet))
        // 黑方被红车将军时不能换手
        val checked = Position.fromFen("4k4/9/9/9/9/9/9/9/4R4/3K5 b - - 0 1")
        assertNull(passTurnFen(checked))
    }
}
