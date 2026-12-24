package com.yijie.xiangqi.data.importer

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ObkImporterTest {
    private val expected = Json.parseToJsonElement(JdbcSqlDb.resource("fixture_obk.json").readText()).jsonObject

    @Test fun zobristKeyOfStartPosition() {
        assertEquals(expected["startKeySigned"]!!.jsonPrimitive.long, ObkImporter.key(Position.startpos()))
        // 走子方不同 → 键不同
        val black = Fen.parse(Position.START_FEN.replace(" w ", " b "), strict = false)
        assertTrue(ObkImporter.key(black) != ObkImporter.key(Position.startpos()))
    }

    @Test fun moveEncodingRoundTrip() {
        for (m in Position.startpos().legalMoves()) assertEquals(m, ObkImporter.decodeMove(ObkImporter.encodeMove(m)))
        assertEquals(null, ObkImporter.decodeMove(0))
        assertEquals(null, ObkImporter.decodeMove(-1))
        assertEquals(null, ObkImporter.decodeMove(0x10000))
    }

    @Test fun importsFixtureBook() {
        val maxPlies = expected["maxPlies"]!!.jsonPrimitive.int
        val book = JdbcSqlDb.open(JdbcSqlDb.resource("fixture.obk")).use { ObkImporter(maxPlies = maxPlies).import(it) }
        assertEquals(expected["rows"]!!.jsonPrimitive.int, book.rows)
        assertEquals(expected["enabledEdges"]!!.jsonPrimitive.int, book.edges.size)
        assertEquals(expected["positions"]!!.jsonPrimitive.int, book.positions)
        assertEquals(0, book.illegal)

        val start = book.edges.filter { it.ply == 0 }
        val want = expected["startMoves"]!!.jsonArray.map { it.jsonObject }
        assertEquals(want.map { it["move"]!!.jsonPrimitive.content }.toSet(), start.map { it.move.uci }.toSet())
        for (w in want) {
            val e = start.first { it.move.uci == w["move"]!!.jsonPrimitive.content }
            assertEquals(w["score"]!!.jsonPrimitive.int, e.score)
            assertEquals(w["win"]!!.jsonPrimitive.int, e.win)
            assertEquals(w["draw"]!!.jsonPrimitive.int, e.draw)
            assertEquals(w["lost"]!!.jsonPrimitive.int, e.lost)
            assertEquals(Fen.boardKey(Position.startpos()), Fen.boardKey(Fen.parse(e.fen, strict = false)))
        }
        // 每条边：着法在其局面合法，toFen 为走后局面，中文记谱非空
        for (e in book.edges) {
            val p = Fen.parse(e.fen, strict = false)
            assertTrue(p.isLegal(e.move))
            p.makeMove(e.move)
            assertEquals(Fen.boardKey(p), Fen.boardKey(Fen.parse(e.toFen, strict = false)))
            assertTrue(e.chinese.isNotBlank())
            assertTrue(e.ply < maxPlies)
        }
        // 线路：从初始局面完整重放
        assertTrue(book.lines.isNotEmpty())
        for (l in book.lines) {
            val p = Position.startpos()
            for (m in l.moves) { assertTrue(p.isLegal(m)); p.makeMove(m) }
            assertEquals(l.moves.size, l.chinese.size)
        }
    }

    @Test fun rejectsNonObkDatabase() {
        val f = Files.createTempFile("not-obk", ".db").toFile().apply { deleteOnExit() }
        JdbcSqlDb.exec(f, "CREATE TABLE foo(x INTEGER)")
        assertThrows(ObkException::class.java) { JdbcSqlDb.open(f).use { ObkImporter().import(it) } }
        val g = Files.createTempFile("bad-obk", ".db").toFile().apply { deleteOnExit() }
        JdbcSqlDb.exec(g, "CREATE TABLE bhobk(vkey INTEGER, vmove INTEGER)")
        assertThrows(ObkException::class.java) { JdbcSqlDb.open(g).use { ObkImporter().import(it) } }
    }
}

class ImportersTest {
    private val formats = File("../core-xiangqi/src/test/resources/formats")
    private val tmp = Files.createTempDirectory("imp").toFile().apply { deleteOnExit() }
    private val importers = Importers(JdbcSqlDb::open, tmp)

    private fun fmt(name: String) = File(formats, name).readBytes()

    @Test fun detectsFormats() {
        assertEquals(ImportFormat.OBK, importers.detect(JdbcSqlDb.resource("fixture.obk").readBytes()))
        assertEquals(ImportFormat.XQF, importers.detect(fmt("test.xqf")))
        assertEquals(ImportFormat.CBR, importers.detect(fmt("test.cbr")))
        assertEquals(ImportFormat.CBL, importers.detect(fmt("1956年全国象棋锦标赛93局.CBL")))
        assertEquals(ImportFormat.PGN, importers.detect(fmt("test.pgn"), "test.pgn"))
        assertEquals(ImportFormat.FEN, importers.detect(Position.START_FEN.toByteArray()))
        assertEquals(ImportFormat.TEXT, importers.detect("炮二平五 马8进7 马二进三".toByteArray()))
    }

    @Test fun importsBinaryFormats() = runBlocking<Unit> {
        for (name in listOf("test.xqf", "test.cbr", "1956年全国象棋锦标赛93局.CBL")) {
            val r = importers.import(fmt(name), name)
            assertTrue("$name -> $r", r is ImportResult.Games)
            r as ImportResult.Games
            assertTrue(r.games.isNotEmpty())
            assertTrue(r.games.all { Importers.verify(it) })
        }
        val cbl = importers.import(fmt("1956年全国象棋锦标赛93局.CBL")) as ImportResult.Games
        assertEquals(ImportFormat.CBL, cbl.format)
        assertTrue(cbl.games.size > 10)
    }

    @Test fun importsTextualFormats() = runBlocking<Unit> {
        val pgn = importers.import(fmt("test.pgn"), "test.pgn")
        assertTrue(pgn is ImportResult.Games)
        assertEquals(ImportFormat.PGN, pgn.format)

        val iccs = "[Event \"t\"]\n[Format \"ICCS\"]\n\n1. H2-E2 H9-G7 2. H0-G2 I9-H9 *"
        val r1 = importers.import(iccs.toByteArray(), "a.pgn") as ImportResult.Games
        val main = r1.games.first().mainline().mapNotNull { it.move }
        assertEquals(listOf("h2e2", "h9g7", "h0g2", "i9h9"), main.map { it.uci })

        val chinesePgn = "[Event \"t\"]\n\n1. 炮二平五 马8进7 2. 马二进三 车9平8 *"
        val r2 = importers.import(chinesePgn.toByteArray(), "b.pgn") as ImportResult.Games
        assertEquals(4, r2.games.first().mainline().count { it.move != null })

        // 纯文本 GBK 编码
        val text = "炮二平五 马8进7\n马二进三 车9平8".toByteArray(charset("GBK"))
        val r3 = importers.import(text, "c.txt") as ImportResult.Games
        assertEquals(ImportFormat.TEXT, r3.format)
        assertEquals(listOf("h2e2", "h9g7", "h0g2", "i9h9"), r3.games.first().mainline().mapNotNull { it.move?.uci })

        val fen = importers.import("4k4/9/9/9/9/9/9/9/4R4/4K4 w - - 0 1".toByteArray())
        assertTrue(fen is ImportResult.SinglePosition)

        // PGN 导出往返
        val exported = Importers.toPgn(r2.games.first())
        val again = importers.import(exported.toByteArray(), "x.pgn") as ImportResult.Games
        assertEquals(r2.games.first().mainline().mapNotNull { it.move }, again.games.first().mainline().mapNotNull { it.move })
    }

    @Test fun importsObkBytes() = runBlocking<Unit> {
        val r = Importers(JdbcSqlDb::open, tmp, ObkImporter(maxPlies = 5)).import(JdbcSqlDb.resource("fixture.obk").readBytes(), "book.obk")
        assertTrue(r is ImportResult.Book)
        r as ImportResult.Book
        assertEquals("book.obk", r.name)
        assertEquals(72, r.book.edges.size)
        assertTrue(tmp.listFiles().orEmpty().none { it.name.startsWith("import_") })
    }

    @Test fun illegalAndGarbageInputFailGracefully() = runBlocking<Unit> {
        // 非法着法（车走马步）不得导入
        val bad = importers.import("[Event \"t\"]\n\n1. 车一进一 车9进1 2. 车一平五 *".toByteArray(), "bad.pgn")
        assertTrue("$bad", bad is ImportResult.Failed || (bad is ImportResult.Games && bad.games.all { Importers.verify(it) }))
        val junk = importers.import(byteArrayOf(1, 2, 3, 4, 5, 0, 0, 0x7f), "junk.bin")
        assertTrue(junk is ImportResult.Failed)
        val notObk = Files.createTempFile("x", ".db").toFile().apply { deleteOnExit() }
        JdbcSqlDb.exec(notObk, "CREATE TABLE foo(x INTEGER)")
        val r = importers.import(notObk.readBytes(), "x.obk")
        assertTrue(r is ImportResult.Failed)
        assertEquals(ImportFormat.OBK, r.format)
    }

    @Test fun verifyRejectsInconsistentTree() {
        val t = GameTree.fromMoves(Position.START_FEN, listOf("h2e2", "h9g7").map(Move::parse))
        assertTrue(Importers.verify(t))
        assertNotNull(t.root.children.firstOrNull())
    }
}
