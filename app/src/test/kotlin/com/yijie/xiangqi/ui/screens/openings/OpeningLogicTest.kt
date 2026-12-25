package com.yijie.xiangqi.ui.screens.openings

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.data.user.CardEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningLogicTest {

    private fun moves(s: String) = OpeningLogic.parseUci(s)

    private fun line(id: Long, kind: String, uci: String, games: Int, fen: String = Position.START_FEN) = BookLine(
        id = id, systemId = "s", name = "L$id", startFen = fen, moves = moves(uci), chinese = emptyList(),
        kind = kind, source = "test", games = games, parentId = null, comments = emptyList(), preset = null, explanation = null,
    )

    private fun card(reps: Int, stability: Double, side: String = "red", mirrored: Boolean = false) = CardEntity(
        kind = "OPENING", source = "line", sourceId = 1, title = "t", fen = Position.START_FEN, positionKey = 0,
        expectedMove = "h2e2", userSide = side, mirrored = mirrored, reps = reps, stability = stability,
    )

    @Test fun legalPrefixStopsAtFirstIllegalMove() {
        // 炮二平五 马8进7 之后插入一步非法着（红车 a0 飞到 a5 跨子）
        val ms = moves("h2e2 h9g7 a0a5 b0c2")
        val legal = OpeningLogic.legalPrefix(Position.START_FEN, ms)
        assertEquals(2, legal.size)
        assertEquals(moves("h2e2 h9g7"), legal)
    }

    @Test fun parseUciSkipsGarbage() {
        assertEquals(2, moves("  h2e2   xx h9g7 ").size)
    }

    @Test fun displayMovePrefersRightHandCannonOnSymmetricStart() {
        val pos = Position.startpos()
        assertEquals("h2e2", OpeningLogic.displayMove(pos, "b2e2", preferMirror = true)?.uci)
        assertEquals("b2e2", OpeningLogic.displayMove(pos, "b2e2", preferMirror = false)?.uci)
    }

    @Test fun canonicalMoveIsMirrorInvariantOnSymmetricPosition() {
        val pos = Position.startpos()
        assertEquals(OpeningLogic.canonicalMove(pos, Move.parse("h2e2")), OpeningLogic.canonicalMove(pos, Move.parse("b2e2")))
    }

    @Test fun trunkIsLongestCommonPrefixOfSkeletons() {
        val a = line(1, LineKinds.SKELETON, "h2e2 h9g7 h0g2 i9h9", 100)
        val b = line(2, LineKinds.SKELETON, "h2e2 h9g7 h0g2 b9c7", 50)
        val c = line(3, LineKinds.SKELETON, "h2e2 h9g7 b0c2", 10)
        assertEquals(moves("h2e2 h9g7"), OpeningLogic.trunk(listOf(a, b, c)))
        assertEquals(moves("h2e2 h9g7 h0g2 i9h9"), OpeningLogic.trunk(listOf(a)))
        assertTrue(OpeningLogic.trunk(emptyList()).isEmpty())
    }

    @Test fun distinctLinesDropsDuplicateMoveSequences() {
        val a = line(1, LineKinds.SKELETON, "h2e2 h9g7", 100)
        val dup = line(2, LineKinds.SKELETON, "h2e2 h9g7", 30)
        val other = line(3, LineKinds.SKELETON, "h2e2 b9c7", 20)
        assertEquals(listOf(1L, 3L), OpeningLogic.distinctLines(listOf(a, dup, other)).map { it.id })
    }

    @Test fun deeperLinesExcludeSkeletonsAndSortByFrequency() {
        val sk = line(1, LineKinds.SKELETON, "h2e2 h9g7", 100)
        val same = line(2, LineKinds.SECTION, "h2e2 h9g7", 90)
        val low = line(3, LineKinds.COURSE, "h2e2 h9g7 h0g2", 5)
        val high = line(4, LineKinds.SECTION, "h2e2 b9c7 h0g2", 60)
        val deeper = OpeningLogic.deeperLines(listOf(sk, same, low, high), listOf(sk))
        assertEquals(listOf(4L, 3L), deeper.map { it.id })
    }

    @Test fun unlockGrowsWithMasteredSkeletons() {
        assertEquals(0, OpeningLogic.unlockedCount(0, 5, 40))
        assertEquals(OpeningLogic.UNLOCK_PER_SKELETON * 2, OpeningLogic.unlockedCount(2, 5, 40))
        assertEquals(40, OpeningLogic.unlockedCount(5, 5, 40))
        assertEquals(3, OpeningLogic.unlockedCount(4, 5, 3))
        assertEquals(0, OpeningLogic.unlockedCount(5, 5, 0))
    }

    @Test fun heatTakesWeakestCard() {
        assertEquals(MasteryHeat.UNSEEN, OpeningLogic.heatOf(emptyList()))
        assertEquals(MasteryHeat.NEW, OpeningLogic.heatOf(listOf(card(0, 0.0), card(5, 30.0))))
        assertEquals(MasteryHeat.SHAKY, OpeningLogic.heatOf(listOf(card(2, 1.0))))
        assertEquals(MasteryHeat.LEARNING, OpeningLogic.heatOf(listOf(card(3, 5.0))))
        assertEquals(MasteryHeat.SOLID, OpeningLogic.heatOf(listOf(card(6, 40.0))))
    }

    @Test fun progressCountsLearnedAndMastered() {
        val p = OpeningLogic.progressOf(listOf(card(0, 0.0), card(2, 1.0), card(4, 3.0)))
        assertEquals(3, p.total)
        assertEquals(2, p.learned)
        assertEquals(1, p.mastered)
        assertFalse(p.isMastered)
        assertTrue(OpeningLogic.progressOf(listOf(card(4, 3.0))).isMastered)
    }

    @Test fun branchMoveSnippetHighlightsDivergenceBetweenSiblings() {
        val common = listOf("炮二平五", "马8进7", "马二进三", "卒7进1", "车一平二", "车9平8", "兵七进一", "马2进3")
        val a = line(1, LineKinds.SKELETON, "", 100).copy(chinese = common + listOf("炮八平九", "炮2进4", "车九平八"))
        val b = line(2, LineKinds.SKELETON, "", 90).copy(chinese = common + listOf("炮八进四", "象3进5", "车二进六"))
        val sa = branchMoveSnippet(a, listOf(a, b))
        val sb = branchMoveSnippet(b, listOf(a, b))
        assertTrue("应展示 A 的分叉着法 炮八平九: $sa", sa.contains("炮八平九"))
        assertTrue("应展示 B 的分叉着法 炮八进四: $sb", sb.contains("炮八进四"))
        assertTrue("两条兄弟卡摘要应清晰区分: $sa vs $sb", sa != sb)
    }
}
