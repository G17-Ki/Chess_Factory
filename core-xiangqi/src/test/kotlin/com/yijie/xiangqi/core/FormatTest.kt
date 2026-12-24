package com.yijie.xiangqi.core

import com.yijie.xiangqi.core.game.Cbr
import com.yijie.xiangqi.core.game.GameImporter
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.core.game.Pgn
import com.yijie.xiangqi.core.game.TextDecoding
import com.yijie.xiangqi.core.game.Xqf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class FormatTest {
    private fun res(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/formats/$name")) { "missing $name" }.readBytes()

    /** 统一全角数字，便于与 cchess 参考答案比较。 */
    private fun norm(s: String) = s.trim().map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")

    private fun lineText(line: List<com.yijie.xiangqi.core.game.GameNode>) = line.joinToString(",") { norm(it.chinese) }

    private fun moveTxt(name: String): Triple<String, List<String>, String> {
        val lines = TextDecoding.decode(res(name)).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val fen = lines.first()
        val moves = lines.drop(1).filter { !it.contains("-") && !it.contains("胜") && !it.contains("和") }
        return Triple(fen, moves.map(::norm), lines.last())
    }

    private fun verifyTree(t: GameTree) {
        for (line in t.allLines()) {
            val p = Fen.parse(t.startFen, strict = false)
            for (n in line) {
                assertTrue("illegal ${n.move!!.uci}", p.isLegal(n.move))
                p.makeMove(n.move)
            }
        }
    }

    @Test fun xqfFiveVariations() {
        val t = Xqf.parse(res("test_5_variations.xqf"))
        verifyTree(t)
        val expected = listOf(
            "炮二平五,炮8平5,马二进三,马8进7,兵三进一,车9平8",
            "炮二平五,炮8平5,马二进三,马8进7,车一平二,车9进1,车二进六,车9平4",
            "炮二平五,炮8平5,马二进三,马8进7,车一平二,卒7进1,兵七进一,车9进1",
            "炮二平五,炮8平5,马二进三,马8进7,车一进一,车9平8,车一平六,马2进3,马八进七,卒3进1",
            "炮二平六,马8进7,马二进三,车9平8,车一平二",
        )
        assertEquals(expected, t.allLines().map(::lineText))
    }

    @Test fun xqfVariationsTree() {
        val t = Xqf.parse(res("game_varations.xqf"))
        verifyTree(t)
        assertEquals(6, t.allLines().size)
        assertEquals("炮二平五,马8进7,马二进三,卒7进1,车一平二,炮2平5,车二进六,马2进3", lineText(t.allLines()[5]))
    }

    @Test fun xqfMainlineMatchesReference() {
        val (fen, moves, _) = moveTxt("test1_move.txt")
        val t = Xqf.parse(res("test1.xqf"))
        assertEquals(fen.substringBefore(' '), Fen.format(Fen.parse(t.startFen, false)).substringBefore(' '))
        val got = t.mainline().map { norm(it.chinese) }
        assertEquals(moves.take(got.size), got)
        assertTrue(got.size >= moves.size - 1)
    }

    @Test fun xqfEncryptedUcciEndgame() {
        val (fen, moves, _) = moveTxt("ucci_test1_move.txt")
        val t = Xqf.parse(res("ucci_test1.xqf"))
        assertEquals(fen.substringBefore(' '), Fen.format(Fen.parse(t.startFen, false)).substringBefore(' '))
        val got = t.mainline().map { norm(it.chinese) }
        assertEquals(moves.take(got.size), got)
    }

    @Test fun xqfBigFileAllLinesLegal() {
        val t = Xqf.parse(res("WildHouse.xqf"))
        verifyTree(t)
        // 原文件含损坏分支（cchess 亦跳过校验），非法分支被剔除并计数
        assertTrue(t.allLines().size > 100)
        assertTrue(t.skippedMoves > 0)
    }

    @Test fun cbrAndCbl() {
        val t = Cbr.parse(res("test2.cbr"))
        assertEquals("炮二平五,炮8平5", lineText(t.mainline()))
        val lib1 = Cbr.parseLibrary(res("1989年龙化杯象棋名师邀请赛35局.CBL"))
        // 38 条记录中有 2 条为空棋盘（无将帅），被识别为无效记录
        assertEquals(38, lib1.games.size + lib1.failures)
        assertEquals(36, lib1.games.size)
        lib1.games.forEach(::verifyTree)
        val lib2 = Cbr.parseLibrary(res("1956年全国象棋锦标赛93局.CBL"))
        assertEquals(93, lib2.games.size)
        assertTrue(lib2.name.contains("1956"))
        lib2.games.forEach(::verifyTree)
    }

    @Test fun pgnGbkChineseImport() {
        val r = GameImporter.import(res("test.pgn"), "test.pgn")
        val t = r.games.single()
        assertEquals("B10", t.headers["ECCO"])
        assertEquals(25, t.mainline().size)
        assertEquals("炮五进三", t.mainline().last().chinese)
        val r2 = GameImporter.import(res("中炮对列炮黑先平士角炮.pgn"), "x.pgn")
        assertTrue(r2.games.isNotEmpty())
        r2.games.forEach(::verifyTree)
    }

    @Test fun pgnRoundTripAllFormats() {
        val t = Xqf.parse(res("game_varations.xqf"))
        t.root.children[0].comment = "注释 {test}"
        for (f in Pgn.MoveFormat.values()) {
            val text = Pgn.write(t, f)
            val back = Pgn.parse(text)
            assertEquals(t.allLines().map(::lineText), back.allLines().map(::lineText))
        }
    }

    @Test fun gbkTextGame() {
        val text = "1. 炮二平五 马８进７\n2. 马二进三 车９平８\n3. 车一平二 马２进３"
        val bytes = text.toByteArray(Charset.forName("GB18030"))
        val r = GameImporter.import(bytes, "a.txt")
        assertEquals(6, r.games.single().mainline().size)
    }

    @Test fun fenTextImport() {
        val r = GameImporter.importText("4k4/9/9/9/9/9/9/9/9/3K1R3 w")
        assertEquals("4k4/9/9/9/9/9/9/9/9/3K1R3", Fen.format(Fen.parse(r.games.single().startFen, false)).substringBefore(' '))
    }
}
