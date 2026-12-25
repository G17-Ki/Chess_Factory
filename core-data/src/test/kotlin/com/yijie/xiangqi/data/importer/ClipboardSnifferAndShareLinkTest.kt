package com.yijie.xiangqi.data.importer

import com.yijie.xiangqi.core.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardSnifferAndShareLinkTest {

    @Test
    fun sniffsDhtmlXqPgnFenShareUrlAndChineseMoves() {
        val dhtml = ClipboardSniffer.sniff("[DhtmlXQ_movelist]774770627967[/DhtmlXQ_movelist]")
        assertNotNull(dhtml)
        assertEquals(ClipboardCandidate.Kind.DHTMLXQ, dhtml!!.kind)
        assertEquals(3, dhtml.game!!.mainline().size)

        val url = ClipboardSniffer.sniff("刚刚在天天象棋下了一盘好棋 https://qqchess.qq.com/share/game?id=12345，快来看看！")
        assertNotNull(url)
        assertEquals(ClipboardCandidate.Kind.SHARE_URL, url!!.kind)
        assertEquals("https://qqchess.qq.com/share/game?id=12345", url.payload)

        val fen = ClipboardSniffer.sniff(Position.START_FEN)
        assertNotNull(fen)
        assertEquals(ClipboardCandidate.Kind.FEN, fen!!.kind)

        val pgn = ClipboardSniffer.sniff("""[Event "测试"] 1. 炮二平五 马８进７ 2. 马二进三 车９平８""")
        assertNotNull(pgn)
        assertEquals(ClipboardCandidate.Kind.PGN, pgn!!.kind)

        val cn3 = ClipboardSniffer.sniff("炮二平五 马8进7 马二进三")
        assertNotNull(cn3)
        assertEquals(ClipboardCandidate.Kind.CHINESE_TEXT, cn3!!.kind)
    }

    @Test
    fun rejectsOrdinaryChatAndShortSnippets() {
        assertNull(ClipboardSniffer.sniff(""))
        assertNull(ClipboardSniffer.sniff("明天晚上8点来杀一盘"))
        assertNull(ClipboardSniffer.sniff("今天下了一盘炮二平五")) // 仅1步
        assertNull(ClipboardSniffer.sniff("炮二平五 马8进7")) // 仅2步，未达到3步门槛
        assertNull(ClipboardSniffer.sniff("https://example.com/game/123")) // 非白名单链接
    }

    @Test
    fun deduperRemembersHandledAndEvictsBeyondCap() {
        val deduper = ClipboardDeduper(maxEntries = 3)
        assertTrue(deduper.shouldPrompt("h1"))
        deduper.markHandled("h1")
        assertFalse(deduper.shouldPrompt("h1"))

        deduper.markHandled("h2")
        deduper.markHandled("h3")
        deduper.markHandled("h4") // 超出上限3，应淘汰最旧的 h1
        assertTrue(deduper.shouldPrompt("h1"))
        assertFalse(deduper.shouldPrompt("h4"))
    }

    @Test
    fun shareLinkWhitelistAndStaticExtraction() {
        assertTrue(ShareLinkFetcher.isWhitelistedUrl("https://qqchess.qq.com/replay/1"))
        assertTrue(ShareLinkFetcher.isWhitelistedUrl("https://sub.dpxq.com/hldcg/search/view_u_1.html"))
        assertFalse(ShareLinkFetcher.isWhitelistedUrl("https://evil.com/qqchess.qq.com"))
        assertFalse(ShareLinkFetcher.isWhitelistedUrl("javascript:alert(1)"))

        // 1. HTML 内嵌 JSON movelist
        val jsonHtml = """<script>window.__DATA__={"title":"飞刀实战","red":"甲","black":"乙","movelist":"7747706279678070"};</script>"""
        val r1 = ShareLinkFetcher.extractFromHtml(jsonHtml, "https://qqchess.qq.com/r/1")
        assertTrue(r1 is ShareLinkResult.ParsedGame)
        assertEquals(4, (r1 as ShareLinkResult.ParsedGame).tree.mainline().size)

        // 2. HTML 内嵌 DhtmlXQ UBB
        val ubbHtml = """<div>[DhtmlXQ_movelist]77477062[/DhtmlXQ_movelist]</div>"""
        val r2 = ShareLinkFetcher.extractFromHtml(ubbHtml, "https://dpxq.com/1")
        assertTrue(r2 is ShareLinkResult.ParsedGame)

        // 3. HTML 内嵌静态 FEN
        val fenHtml = """<meta content="4ka3/4a4/9/9/9/9/9/9/4R4/4K4 w">"""
        val r3 = ShareLinkFetcher.extractFromHtml(fenHtml, "https://qqchess.qq.com/e/1")
        assertTrue(r3 is ShareLinkResult.ParsedPosition)

        // 4. 登录墙页面静默兜底
        val gated = ShareLinkFetcher.extractFromHtml("<html>请先登录后查看完整棋谱</html>", "https://qqchess.qq.com/g/1")
        assertTrue(gated is ShareLinkResult.NeedsFallback)
        assertTrue((gated as ShareLinkResult.NeedsFallback).reason.contains("登录"))
    }
}
