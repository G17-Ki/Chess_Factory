package com.yijie.xiangqi.ui.screens.study

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseLogicTest {
    @Test fun videoFileNamesMapToLessonKeys() {
        assertEquals("2", CourseVideoMatcher.keyOf("02、布局三大原则课程简介.mp4"))
        assertEquals("22", CourseVideoMatcher.keyOf("22、顺炮缓开车该如何布局？.mp4"))
        assertEquals("22.2", CourseVideoMatcher.keyOf("22.2推荐一招进攻反宫马.mp4"))
        assertEquals("22.3", CourseVideoMatcher.keyOf("22.3推荐一招进攻反宫马 .mp4"))
        assertEquals("47", CourseVideoMatcher.keyOf("47、进马局（完结篇）.MP4"))
        assertNull(CourseVideoMatcher.keyOf("02、讲义.pdf"))
        assertNull(CourseVideoMatcher.keyOf("课程介绍.mp4"))
        assertNull(CourseVideoMatcher.keyOf("1.布局一点通")) // 文件夹名不是视频
        assertEquals("5", CourseVideoMatcher.normalize("05"))
        assertEquals("22.2", CourseVideoMatcher.normalize("22.2"))
        assertEquals("0", CourseVideoMatcher.normalize("00"))
        assertNull(CourseVideoMatcher.normalize("C05"))
    }

    @Test fun matchKeepsDistinctSubLessonsAndFirstDuplicate() {
        val files = listOf(
            "22.3推荐一招进攻反宫马 .mp4" to "c",
            "22、顺炮缓开车该如何布局？.mp4" to "a",
            "22.2推荐一招进攻反宫马.mp4" to "b",
            "05、中炮对屏风马.mp4" to "e",
            "05、中炮对屏风马(1).mp4" to "dup",
            "readme.txt" to "x",
        )
        val m = CourseVideoMatcher.match(files)
        assertEquals(mapOf("5" to "e", "22" to "a", "22.2" to "b", "22.3" to "c"), m)
        assertEquals("e", CourseVideoMatcher.find(m, "05"))
        assertEquals("c", CourseVideoMatcher.find(m, "22.3"))
        assertNull(CourseVideoMatcher.find(m, "06"))
    }

    @Test fun containerSniffing() {
        fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertTrue(CourseVideoMatcher.isStandardContainer(hex("000000146674797069736f6d00000001"))) // MP4 ftyp
        val ts = ByteArray(200).also { it[0] = 0x47; it[188] = 0x47 }
        assertTrue(CourseVideoMatcher.isStandardContainer(ts))
        assertTrue(CourseVideoMatcher.isStandardContainer(hex("1a45dfa3a34286810142f7810142f281")))
        // 头部被改写的文件（课程平台专用格式）不算标准视频
        val scrambled = hex("7e242324332794143732f06434cc32ce") + ByteArray(184) + byteArrayOf(0x47)
        assertTrue(!CourseVideoMatcher.isStandardContainer(scrambled))
        assertTrue(!CourseVideoMatcher.isStandardContainer(ByteArray(4)))
    }

    @Test fun notesMarkdownBlocks() {
        val md = "## 三种布阵次序\r\n\r\n基本起点为炮二平五、\r\n马 8 进 7。\r\n\r\n- **曲头屏风马**：保留两套选择。\r\n- 第二条\r\n\r\n```text\r\n炮二平五 马8进7\r\n马二进三 车9平8\r\n```\r\n\r\n### 小结\r\n收尾段落"
        val b = CourseNotes.parse(md)
        assertEquals(
            listOf(
                NoteBlock.Heading("三种布阵次序", 2),
                NoteBlock.Paragraph("基本起点为炮二平五、 马 8 进 7。"),
                NoteBlock.Bullet("**曲头屏风马**：保留两套选择。"),
                NoteBlock.Bullet("第二条"),
                NoteBlock.Code("炮二平五 马8进7\n马二进三 车9平8"),
                NoteBlock.Heading("小结", 3),
                NoteBlock.Paragraph("收尾段落"),
            ),
            b,
        )
    }

    @Test fun boldSpansAndTime() {
        assertEquals(listOf("甲" to false, "乙" to true, "丙" to false), CourseNotes.boldSpans("甲**乙**丙"))
        assertEquals(listOf("**未闭合" to false), CourseNotes.boldSpans("**未闭合"))
        assertTrue(CourseNotes.boldSpans("").isEmpty())
        assertEquals("1:34", CourseNotes.time(94))
        assertEquals("1:00:05", CourseNotes.time(3605))
        assertEquals("—", CourseNotes.time(null))
    }
}
