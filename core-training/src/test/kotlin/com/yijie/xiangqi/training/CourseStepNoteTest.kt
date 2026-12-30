package com.yijie.xiangqi.training

import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.training.explain.StepNoteSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
