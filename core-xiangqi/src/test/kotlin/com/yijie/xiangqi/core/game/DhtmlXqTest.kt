package com.yijie.xiangqi.core.game

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DhtmlXqTest {

    // 标准初始 64 位 binit（红 16 子 RNBAKABNRCCPPPPP + 黑 16 子 rnbakabnrccppppp）
    // x = file (0..8), y = 9 - rank (0..9)
    private val stdBinit =
        "09192939495969798917770626466686" +
            "00102030405060708012720323436383"

    // 倒置 180°（红在上方 y=0..3，黑在下方 y=6..9）
    private val upsideDownBinit =
        "80706050403020100072128363432303" +
            "89796959493929190977178666462606"

    @Test
    fun parseStandardWithHeadersAndComments() {
        // 炮二平五(77->47), 马8进7(70->62), 马二进三(79->67), 车9平8(80->70)
        val ubb = """
            [DhtmlXQ]
            [DhtmlXQ_title]中炮对屏风马示例[/DhtmlXQ_title]
            [DhtmlXQ_red]张三[/DhtmlXQ_red]
            [DhtmlXQ_black]李四[/DhtmlXQ_black]
            [DhtmlXQ_result]红胜[/DhtmlXQ_result]
            [DhtmlXQ_binit]$stdBinit[/DhtmlXQ_binit]
            [DhtmlXQ_movelist]7747706279678070[/DhtmlXQ_movelist]
            [DhtmlXQ_comment0]开局总评||第二行[/DhtmlXQ_comment0]
            [DhtmlXQ_comment1]当头炮[/DhtmlXQ_comment1]
            [/DhtmlXQ]
        """.trimIndent()

        assertTrue(DhtmlXq.isDhtmlXq(ubb))
        val tree = DhtmlXq.parse(ubb)
        assertEquals(Position.START_FEN, tree.startFen)
        assertEquals("中炮对屏风马示例", tree.title)
        assertEquals("张三", tree.headers["Red"])
        assertEquals("李四", tree.headers["Black"])
        assertEquals("1-0", tree.headers["Result"])
        assertEquals("开局总评\n第二行", tree.root.comment)

        val main = tree.mainlineMoves()
        assertEquals(listOf("h2e2", "h9g7", "h0g2", "i9h9"), main.map { it.uci })
        assertEquals("当头炮", tree.root.children.first().comment)
        assertEquals(0, tree.skippedMoves)
    }

    @Test
    fun missingBinitFallsBackToStartPos() {
        val ubb = "[DhtmlXQ_movelist]77477062[/DhtmlXQ_movelist]"
        val tree = DhtmlXq.parse(ubb)
        assertEquals(Position.START_FEN, tree.startFen)
        assertEquals(listOf("h2e2", "h9g7"), tree.mainlineMoves().map { it.uci })
    }

    @Test
    fun infersBlackToMoveFromFirstMove() {
        // 黑方先手：马8进7 (70->62), 炮二平五 (77->47)
        val ubb = "[DhtmlXQ_movelist]70627747[/DhtmlXQ_movelist]"
        val tree = DhtmlXq.parse(ubb)
        val start = Fen.parse(tree.startFen)
        assertEquals(Side.BLACK, start.sideToMove)
        assertEquals(listOf("h9g7", "h2e2"), tree.mainlineMoves().map { it.uci })
    }

    @Test
    fun autoRotatesUpsideDownBoard180Degrees() {
        // 倒置盘下红炮二平五的原始坐标为 (1,2)->(4,2)，旋转 180° 后等价于标准 (7,7)->(4,7) 即 h2e2
        val ubb = """
            [DhtmlXQ_binit]$upsideDownBinit[/DhtmlXQ_binit]
            [DhtmlXQ_movelist]12421927[/DhtmlXQ_movelist]
        """.trimIndent()
        val tree = DhtmlXq.parse(ubb)
        val pos = Fen.parse(tree.startFen)
        assertEquals(Square.of(4, 0), pos.kingSquare(Side.RED))
        assertEquals(Square.of(4, 9), pos.kingSquare(Side.BLACK))
        assertEquals(listOf("h2e2", "h9g7"), tree.mainlineMoves().map { it.uci })
    }

    @Test
    fun parsesVariationTreeAndVarComments() {
        // 主线：1. 炮二平五(7747) 马8进7(7062)
        // 变着1（替换主线第2步）：炮8平5(7242) 马二进三(7967)
        val ubb = """
            [DhtmlXQ_movelist]77477062[/DhtmlXQ_movelist]
            [DhtmlXQ_move_0_2_1]72427967[/DhtmlXQ_move_0_2_1]
            [DhtmlXQ_comment1_2]顺手炮变招||激烈对攻[/DhtmlXQ_comment1_2]
        """.trimIndent()
        val tree = DhtmlXq.parse(ubb)
        val afterFirst = tree.root.children.first()
        assertEquals(2, afterFirst.children.size)
        assertEquals(Move.parse("h9g7"), afterFirst.children[0].move)
        assertEquals(Move.parse("h7e7"), afterFirst.children[1].move)
        assertEquals("顺手炮变招\n激烈对攻", afterFirst.children[1].comment)
        assertEquals(Move.parse("h0g2"), afterFirst.children[1].children.first().move)
    }

    @Test
    fun parsesEndgameWith99MissingPiecesAndSkipsIllegalTailMove() {
        // 红帅(4,9)、红车(0,9)、黑将(4,0)，其余全部 99
        val binit = buildString {
            // 红 16 子: R N B A K A B N R C C P P P P P
            append("09") // R0 at (0,9) -> a0
            append("999999") // N B A
            append("49") // K at (4,9) -> e0
            append("99".repeat(11))
            // 黑 16 子: r n b a k a b n r c c p p p p p
            append("99999999") // r n b a
            append("30") // k at (3,0) -> d9（避开照面）
            append("99".repeat(11))
        }
        assertEquals(64, binit.length)
        // 第1步红车平二(09->19)合法，第2步(00->88)空格子非法应安全截断
        val ubb = """
            [DhtmlXQ_binit]$binit[/DhtmlXQ_binit]
            [DhtmlXQ_movelist]09190088[/DhtmlXQ_movelist]
        """.trimIndent()
        val tree = DhtmlXq.parse(ubb)
        val pos = Fen.parse(tree.startFen, strict = false)
        assertEquals(Piece.of(Side.RED, PieceType.ROOK), pos.pieceAt(0, 0))
        assertEquals(listOf("a0b0"), tree.mainlineMoves().map { it.uci })
        assertTrue(tree.skippedMoves >= 1)
    }

    @Test
    fun gameImporterDetectsDhtmlXq() {
        val ubb = "[DhtmlXQ_movelist]774770627967[/DhtmlXQ_movelist]"
        val imported = GameImporter.importText(ubb)
        assertEquals("DHTMLXQ", imported.format)
        assertEquals(1, imported.games.size)
        assertEquals(3, imported.games.first().mainlineMoves().size)
        assertFalse(DhtmlXq.isDhtmlXq("普通聊天消息，不是棋谱"))
    }
}
