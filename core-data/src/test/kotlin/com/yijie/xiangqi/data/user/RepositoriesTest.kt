package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.data.testutil.FakeCardDao
import com.yijie.xiangqi.data.testutil.FakeDailyStatDao
import com.yijie.xiangqi.data.testutil.FakeExamDao
import com.yijie.xiangqi.data.testutil.FakeMistakeDao
import com.yijie.xiangqi.data.testutil.FakeRepertoireDao
import com.yijie.xiangqi.data.testutil.FakeReviewLogDao
import com.yijie.xiangqi.data.testutil.FakeSearcher
import com.yijie.xiangqi.data.testutil.FakeUserGameDao
import com.yijie.xiangqi.data.testutil.FakeWeaponDao
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.data.importer.ObkImporter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.time.ZoneOffset

class RepositoriesTest {
    companion object {
        lateinit var kb: KnowledgeBase
        @BeforeClass @JvmStatic fun open() { kb = KnowledgeBase(JdbcSqlDb.openResourceCopy("knowledge_fixture.db")) }
        @AfterClass @JvmStatic fun close() { kb.close() }
    }

    private val day = 86_400_000L
    private var nowMs = 1_700_000_000_000L
    private val clock = DayClock(ZoneOffset.UTC) { nowMs }

    private val cards = FakeCardDao()
    private val logs = FakeReviewLogDao()
    private val repertoire = FakeRepertoireDao()
    private val games = FakeUserGameDao()
    private val mistakes = FakeMistakeDao()
    private val daily = FakeDailyStatDao()
    private val exams = FakeExamDao()
    private val weapons = FakeWeaponDao()

    private val training = TrainingRepository(cards, logs, repertoire, games, mistakes, daily, Transactor.DIRECT, { kb }, ReviewScheduler(), clock)
    private val mastery = MasteryRepository(cards, logs, games, exams, { kb }, clock)
    private val library = LibraryRepository(games, repertoire, weapons, Transactor.DIRECT, clock)

    @Test fun presetBuildsRepertoireAndCardsIdempotently() = runTest {
        val n = training.enablePreset(Rank.L6, Side.RED)
        assertTrue(n > 0)
        assertEquals(3, repertoire.all().size)
        assertTrue(cards.all().all { it.userSide == "red" && it.cardKind == CardKind.OPENING })
        assertEquals(0, training.enablePreset(Rank.L6, Side.RED))
        assertEquals(3, repertoire.all().size)
        // 加镜像版本只新增镜像卡
        val m = training.enablePreset(Rank.L6, Side.RED, withMirror = true)
        assertEquals(n, m)
        assertEquals(n, cards.all().count { it.mirrored })

        // 剪枝暂停该线卡片
        val line = repertoire.all().first()
        training.setPruned(line.id, true)
        val ref = line.sourceRef.split(':')[1].toLong()
        assertTrue(cards.all().filter { it.source == CardSources.LINE && it.sourceId == ref }.all { it.suspended })
        assertTrue(repertoire.get(line.id)!!.pruned)
        training.setPruned(line.id, false)
        assertTrue(cards.all().none { it.suspended })
    }

    @Test fun reviewFlowUpdatesStatsAndMistakes() = runTest {
        training.addPuzzles(kb.puzzles(PuzzleKinds.TACTIC), Rank.L5)
        val trap = kb.traps().first { it.safeMove != null }
        assertEquals(2, training.addTrap(trap, Rank.L5))
        assertEquals(8, training.observeNewCount().first())
        assertEquals(0, training.addTrap(trap, Rank.L5))
        val q = training.dueQueue(limit = 20, newLimit = 20)
        assertEquals(8, q.size)

        val first = q[0]
        val ok = training.submit(first, first.expectedMove.uci, latencyMs = 1_500)
        assertTrue(ok.correct)
        val second = q[1]
        val pos = Fen.parse(second.fen, strict = false)
        val wrong = pos.legalMoves().first { it.uci !in second.accepted }
        val bad = training.submit(second, wrong.uci, latencyMs = 4_000, cpLoss = 200)
        assertFalse(bad.correct)
        // 同一错误再犯：计数 +1，不新增行
        training.submit(second, wrong.uci, latencyMs = 4_000, cpLoss = 100)

        assertEquals(3, logs.all().size)
        val today = training.observeToday().first()!!
        assertEquals(3, today.reviews)
        assertEquals(1, today.correct)
        assertEquals(2, today.mistakes)
        assertEquals(1, mistakes.all().size)
        assertEquals(2, mistakes.all().single().count)
        assertEquals(200, mistakes.all().single().cpLoss)
        assertEquals(1, training.observeOpenMistakes().first().size)
        assertEquals(1, training.streak())

        // 已复习的卡不会马上再进入到期队列
        val ids = training.dueQueue(limit = 20, newLimit = 0).map { it.card.id }
        assertFalse(first.card.id in ids)

        // 专项：只取飞刀类
        val drill = training.drill(setOf(CardKind.TRAP, CardKind.COUNTER_TRAP))
        assertTrue(drill.all { it.kind == CardKind.TRAP || it.kind == CardKind.COUNTER_TRAP })
        assertTrue(drill.isNotEmpty())

        // 非法着不写错题
        training.submit(q[2], "a0a9", latencyMs = 1_000)
        assertEquals(1, mistakes.all().size)
    }

    @Test fun streakCountsConsecutiveDays() = runTest {
        val today = clock.epochDay()
        for (d in listOf(today, today - 1, today - 2, today - 4)) daily.upsert(DailyStatEntity(d, reviews = 1))
        assertEquals(3, training.streak())
        nowMs += day
        assertEquals(3, training.streak()) // 今天还没练：从昨天算起
        nowMs += day
        assertEquals(0, training.streak())
    }

    @Test fun gameWithBlunderCreatesMistakeCards() = runTest {
        // 1. 炮二平五 马8进7 2. 炮五进四?? （白送炮）马7进5
        val moves = listOf("h2e2", "h9g7", "e2e6", "g7e6").map(Move::parse)
        val report = GameAnalyzer(FakeSearcher.searcher).analyze(Position.START_FEN, moves, SearchLimit(depth = 1), explain = true)
        val blunder = report.plies[2]
        assertTrue(blunder.badge == MoveBadge.BLUNDER || blunder.badge == MoveBadge.MISTAKE)

        val g = UserGameEntity(
            title = "陪练", red = "我", black = "业6", result = "0-1", startFen = Position.START_FEN,
            moves = moves.joinToString(" ") { it.uci }, source = "sparring", userSide = "red", playedAt = nowMs,
        )
        val id = training.recordGame(g, report)
        val saved = games.get(id)!!
        assertNotNull(saved.analysisJson)
        // 每方仅 2 手：样本不足，不计准确率（不进入雷达“复盘精准”）
        assertNull(saved.accuracy)
        val decoded = GameAnalysisJson.decode(saved.analysisJson!!)!!
        assertEquals(report.plies.size, decoded.plies.size)
        assertEquals(report.turningPoints, decoded.turningPoints)

        val ms = mistakes.all()
        assertTrue(ms.isNotEmpty())
        assertTrue(ms.all { it.origin == "game" && it.gameId == id })
        assertTrue(ms.any { it.played == "e2e6" })
        val mc = cards.all().filter { it.cardKind == CardKind.MISTAKE }
        assertEquals(ms.count { it.best != null }, mc.size)
        assertTrue(mc.all { Fen.parse(it.fen, strict = false).isLegal(Move.parse(it.expectedMove)) })
        val stat = daily.get(clock.epochDay())!!
        assertEquals(1, stat.games)
        assertTrue(stat.mistakes >= 1)

        // 错题卡答对 → 错题标记解决
        val item = ReviewScheduler().item(mc.first(), 1.0, false)
        training.submit(item, item.expectedMove.uci, 2_000)
        assertTrue(mistakes.all().first { it.id == mc.first().sourceId }.resolved)

        // 不带复盘的对局，之后补充复盘
        val id2 = training.recordGame(g.copy(userSide = "black"))
        assertNull(games.get(id2)!!.analysisJson)
        training.attachAnalysis(id2, report)
        assertNotNull(games.get(id2)!!.analysisJson)
        assertNull(games.get(id2)!!.accuracy)

        // 样本充足的对局才记录准确率
        val reliable = report.copy(red = report.red.copy(performance = report.red.performance.copy(reliable = true)))
        val idLong = training.recordGame(g.copy(title = "长局"), reliable)
        assertEquals(report.red.accuracy, games.get(idLong)!!.accuracy!!, 1e-9)
    }

    @Test fun masterySnapshotAndExam() = runTest {
        val empty = mastery.snapshot()
        assertEquals(Rank.L5, empty.currentRank)
        assertEquals(0.0, empty.radar[Dimension.OPENING], 1e-9)
        assertFalse(empty.eligibleForExam)
        assertNull(mastery.startExam())

        training.enablePreset(Rank.L6, Side.RED)
        training.enablePreset(Rank.L6, Side.BLACK)
        // 全部答对并推进到“已掌握”
        repeat(3) {
            for (item in training.drill(setOf(CardKind.OPENING), limit = 200)) training.submit(item, item.expectedMove.uci, 1_000)
            nowMs += 2 * day
        }
        val s = mastery.snapshot()
        assertTrue(s.inputs.openingCoverage > 0.0)
        assertTrue(s.radar[Dimension.OPENING] > 0.0)
        assertEquals(10, s.inputs.endgameTotal)

        // 直接构造一场考试验证判定
        val examId = exams.insert(ExamEntity(targetRank = Rank.L6.name, startedAt = nowMs))
        var e: ExamEntity? = null
        repeat(10) { i -> e = mastery.recordExamGame(examId, 100L + i, 1.0) ?: e }
        assertNotNull(e!!.finishedAt)
        assertEquals(true, e!!.passed)
        assertEquals(listOf(Rank.L6), mastery.passedRanks())
        assertEquals(Rank.L6, mastery.snapshot().currentRank)
        assertEquals(mapOf(Dimension.OPENING to 0.5), MasteryRepository.parseRadar("{\"OPENING\":0.5}"))
        assertTrue(MasteryRepository.parseRadar("garbage").isEmpty())
        assertNotNull(mastery.observe().first())
    }

    @Test fun libraryGamesBooksWeapons() = runTest {
        val tree = com.yijie.xiangqi.core.game.GameTree.fromMoves(Position.START_FEN, listOf("h2e2", "h9g7").map(Move::parse))
        val ids = library.saveImportedGames(listOf(tree))
        assertEquals(1, ids.size)
        val g = library.game(ids[0])!!
        assertEquals("h2e2 h9g7", g.moves)
        assertNotNull(g.pgn)

        val book = ObkImporter(maxPlies = 5).import(JdbcSqlDb.openResourceCopy("fixture.obk"))
        val lines = library.saveBook(book, "fixture.obk", Side.RED, topLines = 20)
        assertTrue(lines in 1..20)
        assertTrue(repertoire.moves().isNotEmpty())
        val start = Position.startpos()
        val atStart = library.movesAt(start)
        assertEquals(3, atStart.size)
        assertTrue(atStart.all { Fen.parse(it.fen, strict = false).isLegal(Move.parse(it.move)) })
        assertEquals(listOf("fixture.obk"), library.observeBooks().first())
        // 再次保存同一书不重复
        assertEquals(0, library.saveBook(book, "fixture.obk", Side.RED, topLines = 20))

        val wid = library.saveWeapon(Position.START_FEN, Move.parse("h2e2"), note = "中炮")
        assertTrue(wid > 0)
        assertEquals("炮二平五", library.weaponsAt(start).single().chinese)
        assertThrows(IllegalArgumentException::class.java) { kotlinx.coroutines.runBlocking { library.saveWeapon(Position.START_FEN, Move.parse("a0a5")) } }
    }
}
