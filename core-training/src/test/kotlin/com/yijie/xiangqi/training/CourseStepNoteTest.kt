package com.yijie.xiangqi.training

import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.training.explain.StepNoteSource
import com.yijie.xiangqi.training.explain.StepQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseStepNoteTest {

    @Test
    fun roundTripOriginalVoiceWithDetail() {
        val raw = CourseStepNote(
            source = StepNoteSource.ORIGINAL_VOICE,
            summary = "中炮抢攻中路，直指黑中卒。",
            detail = "先手架当头炮确立中路攻势，后续准备跳正马亮直车压制黑方屏风马。",
        ).encode()
        assertEquals(
            "[原声] 中炮抢攻中路，直指黑中卒。\n\n先手架当头炮确立中路攻势，后续准备跳正马亮直车压制黑方屏风马。",
            raw,
        )
        val parsed = CourseStepNote.parse(raw)!!
        assertEquals(StepNoteSource.ORIGINAL_VOICE, parsed.source)
        assertEquals("中炮抢攻中路，直指黑中卒。", parsed.summary)
        assertEquals("先手架当头炮确立中路攻势，后续准备跳正马亮直车压制黑方屏风马。", parsed.detail)
    }

    @Test
    fun roundTripOpeningBasisAndDegradeWithoutDetail() {
        val raw = CourseStepNote(
            source = StepNoteSource.OPENING_BASIS,
            summary = "正马护中卒，稳固阵型。",
            detail = null,
        ).encode()
        assertEquals("[基础] 正马护中卒，稳固阵型。", raw)
        val parsed = CourseStepNote.parse(raw)!!
        assertEquals(StepNoteSource.OPENING_BASIS, parsed.source)
        assertEquals("正马护中卒，稳固阵型。", parsed.summary)
        assertNull(parsed.detail)

        // detail 与 summary 相同自动去重退化
        val dup = CourseStepNote(
            source = StepNoteSource.ORIGINAL_VOICE,
            summary = "平炮打车抢先手",
            detail = "平炮打车抢先手",
        ).encode()
        assertEquals("[原声] 平炮打车抢先手", dup)
        assertNull(CourseStepNote.parse(dup)!!.detail)
    }

    @Test
    fun plainPgnCommentAndBlankCompatibility() {
        assertNull(CourseStepNote.parse(null))
        assertNull(CourseStepNote.parse("   "))

        val pgn = CourseStepNote.parse("红方此时妙手弃车，直接撕裂黑方中路防线。")!!
        assertEquals(StepNoteSource.PLAIN, pgn.source)
        assertEquals("红方此时妙手弃车，直接撕裂黑方中路防线。", pgn.summary)
        assertNull(pgn.detail)
    }

    @Test
    fun cleanMarkdownStripsBareSymbolsWithoutBreakingQuotes() {
        val dirty = "**关键正着**：走 `马三进五` 跃马抢中，*切忌* 贪吃 `卒7进1`「40%-50%胜率」。"
        val clean = CourseStepNote.cleanMarkdown(dirty)
        assertEquals("关键正着：走 马三进五 跃马抢中，切忌 贪吃 卒7进1「40%-50%胜率」。", clean)
    }

    @Test
    fun sixTierStepQualityRoundTripAndLegacyCompatibility() {
        for (q in StepQuality.entries) {
            for (src in listOf(StepNoteSource.ORIGINAL_VOICE, StepNoteSource.OPENING_BASIS)) {
                val encoded = CourseStepNote(
                    source = src,
                    summary = "测试着法点评。",
                    detail = "完整棋理展开。",
                    quality = q,
                ).encode()
                val tag = if (src == StepNoteSource.ORIGINAL_VOICE) "原声" else "基础"
                assertTrue("Expected [$tag|${q.icon}] prefix in: $encoded", encoded.startsWith("[$tag|${q.icon}] "))
                val decoded = CourseStepNote.parse(encoded)!!
                assertEquals(src, decoded.source)
                assertEquals(q, decoded.quality)
                assertEquals("测试着法点评。", decoded.summary)
                assertEquals("完整棋理展开。", decoded.detail)
            }
        }

        // 无 FE0F 变体选择符容错
        assertEquals(StepQuality.SHARP, CourseStepNote.parse("[原声|⚔] 弃子抢攻。")!!.quality)
        assertEquals(StepQuality.BALANCED, CourseStepNote.parse("[原声|⚖] 兑子均势。")!!.quality)
        assertEquals(StepQuality.CAUTION, CourseStepNote.parse("[基础|⚠] 偏缓失先。")!!.quality)

        // 旧格式零质量标记完全向后兼容
        val legacy = CourseStepNote.parse("[原声] 老版本逐着解说。")!!
        assertEquals(StepNoteSource.ORIGINAL_VOICE, legacy.source)
        assertNull(legacy.quality)
        assertFalse(StepQuality.GOOD.isWarning)
        assertFalse(StepQuality.SHARP.isWarning)
        assertFalse(StepQuality.BALANCED.isWarning)
        assertFalse(StepQuality.PRINCIPLE.isWarning)
        assertTrue(StepQuality.CAUTION.isWarning)
        assertTrue(StepQuality.MISTAKE.isWarning)
    }
}
