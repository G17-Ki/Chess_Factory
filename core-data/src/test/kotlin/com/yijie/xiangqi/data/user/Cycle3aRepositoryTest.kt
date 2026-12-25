package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.testutil.FakeCardDao
import com.yijie.xiangqi.data.testutil.FakeDailyStatDao
import com.yijie.xiangqi.data.testutil.FakeExamDao
import com.yijie.xiangqi.data.testutil.FakeMistakeDao
import com.yijie.xiangqi.data.testutil.FakeRepertoireDao
import com.yijie.xiangqi.data.testutil.FakeReviewLogDao
import com.yijie.xiangqi.data.testutil.FakeSearcher
import com.yijie.xiangqi.data.testutil.FakeUserGameDao
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.fsrs.CardKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.time.ZoneOffset

class Cycle3aRepositoryTest {
    companion object {
        lateinit var kb: KnowledgeBase
        @BeforeClass @JvmStatic fun open() { kb = KnowledgeBase(JdbcSqlDb.openResourceCopy("knowledge_fixture.db")) }
        @AfterClass @JvmStatic fun close() { kb.close() }
    }

    private var nowMs = 1_700_000_000_000L
    private val clock = DayClock(ZoneOffset.UTC) { nowMs }

    private val cards = FakeCardDao()
    private val logs = FakeReviewLogDao()
    private val repertoire = FakeRepertoireDao()
    private val games = FakeUserGameDao()
    private val mistakes = FakeMistakeDao()
    private val daily = FakeDailyStatDao()
    private val exams = FakeExamDao()

    private val training = TrainingRepository(cards, logs, repertoire, games, mistakes, daily, Transactor.DIRECT, { kb }, ReviewScheduler(), clock)
    private val mastery = MasteryRepository(cards, logs, games, exams, { kb }, clock)

    @Test
    fun claimGameSidePersistsImportGameAndBlocksNonPersonalSources() = runTest {
        val moves = listOf("h2e2", "h9g7", "e2e6", "g7e6").map(Move::parse)
        val rawReport = GameAnalyzer(FakeSearcher.searcher).analyze(Position.START_FEN, moves, SearchLimit(depth = 1), explain = true)
        val reliableReport = rawReport.copy(
            red = rawReport.red.copy(performance = rawReport.red.performance.copy(reliable = true)),
        )

        // 1. 外部导入局初始无归属方 -> 附加复盘后不写入准确率与个人错题
        val importId = training.recordGame(
            UserGameEntity(
                title = "微信导局", red = "我", black = "对手", result = "0-1",
                startFen = Position.START_FEN, moves = moves.joinToString(" ") { it.uci },
                source = "clipboard", userSide = null, playedAt = nowMs,
            ),
            reliableReport,
        )
        assertNull(games.get(importId)!!.userSide)
        assertNull(games.get(importId)!!.accuracy)
        assertTrue(mistakes.all().isEmpty())
        assertTrue(mastery.personalAnalyzedGames(20).isEmpty())

        // 2. 显性认领「执红」-> 持久化 user_side，写入准确率、错题与 FSRS 错题卡，进入体检流
        val claimed = training.claimGameSide(importId, Side.RED, reliableReport)
        assertTrue(claimed)
        val updated = games.get(importId)!!
        assertEquals("red", updated.userSide)
        assertEquals(reliableReport.red.accuracy, updated.accuracy!!, 1e-9)
        assertTrue(mistakes.all().any { it.gameId == importId && it.origin == MistakeOrigins.GAME })
        assertTrue(cards.all().any { it.cardKind == CardKind.MISTAKE })
        assertEquals(listOf(importId), mastery.observePersonalAnalyzedGames(20).first().map { it.id })

        // 3. 严禁认领名局 / 自由打谱 / 扩展包 -> 返回 false，零写入、零错题、零体检污染
        val prevMistakes = mistakes.all().size
        for (blockedSource in listOf("study", "master", "pack:hu-ronghua")) {
            val badId = games.insert(
                UserGameEntity(
                    title = "禁认领-$blockedSource", red = "大师甲", black = "大师乙", result = "1-0",
                    startFen = Position.START_FEN, moves = moves.joinToString(" ") { it.uci },
                    source = blockedSource, userSide = null, playedAt = nowMs + 100,
                    analysisJson = GameAnalysisJson.encode(reliableReport),
                ),
            )
            assertFalse("不应允许认领 $blockedSource", training.claimGameSide(badId, Side.RED, reliableReport))
            assertNull(games.get(badId)!!.userSide)
            assertNull(games.get(badId)!!.accuracy)
        }
        assertEquals(prevMistakes, mistakes.all().size)
        assertEquals(listOf(importId), mastery.personalAnalyzedGames(20).map { it.id })
    }

    @Test
    fun claimGameSideWorksFromStoredAnalysisJsonWithoutReportArg() = runTest {
        val moves = listOf("h2e2", "h9g7", "e2e6", "g7e6").map(Move::parse)
        val report = GameAnalyzer(FakeSearcher.searcher).analyze(Position.START_FEN, moves, SearchLimit(depth = 1), explain = false)
        val importId = games.insert(
            UserGameEntity(
                title = "仅存JSON的导入局", red = "甲", black = "乙", result = "0-1",
                startFen = Position.START_FEN, moves = moves.joinToString(" ") { it.uci },
                source = "import", userSide = null, playedAt = nowMs,
                analysisJson = GameAnalysisJson.encode(report),
            ),
        )
        assertTrue(training.claimGameSide(importId, Side.RED, report = null))
        assertEquals("red", games.get(importId)!!.userSide)
        assertTrue(mistakes.all().any { it.gameId == importId && it.played == "e2e6" })
    }

    @Test
    fun recordRevengeMistakeCreatesFsrsCardAndRejectsIllegalMove() = runTest {
        val id = training.recordRevengeMistake(
            fen = Position.START_FEN,
            bestMove = Move.parse("h2e2"),
            playedMove = null,
            cpLoss = 520,
            winDrop = 0.28,
            origin = MistakeOrigins.OCR,
            explanation = "截屏识盘反击：炮二平五",
        )
        assertNotNull(id)
        val m = mistakes.all().single()
        assertEquals(MistakeOrigins.OCR, m.origin)
        assertEquals("", m.played)
        assertEquals("h2e2", m.best)
        assertEquals(520, m.cpLoss)
        assertNotNull(m.cardId)
        val linkedCard = cards.get(m.cardId!!)!!
        assertEquals(CardKind.MISTAKE, linkedCard.cardKind)
        assertEquals("h2e2", linkedCard.expectedMove)

        // 同一局面重复收入不新建冗余行，且保留 best 与解释
        val id2 = training.recordRevengeMistake(
            fen = Position.START_FEN,
            bestMove = Move.parse("h2e2"),
            cpLoss = 600,
            origin = MistakeOrigins.OCR,
            explanation = "更深解说",
        )
        assertEquals(id, id2)
        assertEquals(1, mistakes.all().size)
        assertEquals(2, mistakes.all().single().count)
        assertEquals(600, mistakes.all().single().cpLoss)

        // 非法着法安全返回 null
        assertNull(training.recordRevengeMistake(Position.START_FEN, Move.parse("a0a9")))
    }

    @Test
    fun masterySnapshotIsolatesStudyAndMasterAccuracies() = runTest {
        // 即使老数据里 study/master 误带了 userSide & accuracy，MasteryRepository 也必须硬隔离
        games.insert(
            UserGameEntity(
                title = "名局污染测试", red = "胡荣华", black = "杨官璘", result = "1-0",
                startFen = Position.START_FEN, moves = "h2e2", source = "master",
                userSide = "red", playedAt = nowMs, accuracy = 99.5, analysisJson = "{}",
            ),
        )
        games.insert(
            UserGameEntity(
                title = "陪练局", red = "我", black = "业6", result = "1-0",
                startFen = Position.START_FEN, moves = "h2e2", source = "sparring",
                userSide = "red", playedAt = nowMs - 100, accuracy = 72.0, analysisJson = "{}",
            ),
        )
        val snap = mastery.snapshot()
        assertEquals(listOf(72.0), snap.inputs.recentAccuracies)
        assertEquals(1, mastery.personalAnalyzedGames(20).size)
        assertEquals("sparring", mastery.personalAnalyzedGames(20).single().source)
    }

    @Test
    fun revengeWithRefreshedBestMoveResolvesWithoutCreatingPhantomMistake() = runTest {
        // 3A-P1-1 (A): 复现旧数据中 CardEntity.expectedMove（c0e2 相七进五）与新 MistakeEntity.best（g3g4 兵三进一）不同步
        val pos = Position.startpos()
        val oldBest = "c0e2"
        val newBest = "g3g4"
        val playedBlunder = "c3c4"
        val initialMistakeId = mistakes.insert(
            MistakeEntity(
                fen = Position.START_FEN,
                positionKey = pos.canonicalKey,
                played = playedBlunder,
                best = newBest,
                cpLoss = 560,
                winDrop = 0.32,
                origin = MistakeOrigins.GAME,
                count = 3,
                resolved = false,
                createdAt = nowMs - 10_000L,
                lastAt = nowMs,
            ),
        )
        val staleCardId = cards.insertAll(
            listOf(
                CardEntity(
                    kind = CardKind.MISTAKE.name,
                    source = CardSources.MISTAKE,
                    sourceId = initialMistakeId,
                    title = "旧错题卡",
                    fen = Position.START_FEN,
                    positionKey = pos.canonicalKey,
                    expectedMove = oldBest,
                    userSide = "red",
                    cpDrop = 560,
                    wdlDrop = 0.32,
                    due = nowMs,
                ),
            ),
        ).single()
        mistakes.linkCard(initialMistakeId, staleCardId)

        val openBefore = mistakes.observeOpen().first().size
        assertEquals(1, openBefore)
        val mistake = mistakes.all().single()
        val item = training.mistakeReviewItem(mistake)
        assertNotNull(item)
        assertTrue("mistakeReviewItem 必须将最新 mistake.best 合并进 accepted", newBest in item!!.accepted)

        // 模拟复仇战前端走对最新正解（g3g4），传入 engineAccepted = true（即使旧卡 expectedMove 为 c0e2 也不得误判错）
        val outcome = training.submit(item, newBest, latencyMs = 1800L, engineAccepted = true)
        assertTrue("复仇走对正解必须判为 correct", outcome.correct)
        assertEquals("严禁反写一条骂正解的假错题", 1, mistakes.all().size)
        assertTrue("复仇成功后原错题必须标记 resolved = true", mistakes.all().single().resolved)
        assertEquals("首页未解错题计数必须严格减 1", openBefore - 1, mistakes.observeOpen().first().size)

        // 3A-P1-1 (B): 重犯再次记录同一局面更优正解（h2e2）时，应自动同步刷新已关联 CardEntity.expectedMove
        val syncedId = training.recordRevengeMistake(
            fen = Position.START_FEN,
            bestMove = Move.parse("h2e2"),
            playedMove = Move.parse(playedBlunder),
            cpLoss = 620,
            origin = MistakeOrigins.GAME,
        )
        assertEquals(initialMistakeId, syncedId)
        assertEquals("h2e2", cards.get(staleCardId)!!.expectedMove)
        assertTrue("旧 expectedMove 可安全保留在 altMoves", oldBest in cards.get(staleCardId)!!.acceptedMoves)
    }

    @Test
    fun pasteImportSourceCanBeClaimedAndFeedsGrowthCheckup() = runTest {
        // 3A-P1-2: 主力「导局抓漏」粘贴导入 source="paste" 必须在个人白名单内，可认领并计入 Tab 5 涨棋体检
        assertTrue(PersonalGameSources.isPersonal("paste"))
        val moves = listOf("h2e2", "h9g7", "e2e6", "g7e6").map(Move::parse)
        val rawReport = GameAnalyzer(FakeSearcher.searcher).analyze(Position.START_FEN, moves, SearchLimit(depth = 1), explain = true)
        val reliableReport = rawReport.copy(
            red = rawReport.red.copy(performance = rawReport.red.performance.copy(reliable = true)),
        )
        val pasteId = training.recordGame(
            UserGameEntity(
                title = "粘贴棋谱实战", red = "我", black = "对手", result = "0-1",
                startFen = Position.START_FEN, moves = moves.joinToString(" ") { it.uci },
                source = "paste", userSide = null, playedAt = nowMs,
            ),
            reliableReport,
        )
        assertTrue("source=paste 必须允许显性认领", training.claimGameSide(pasteId, Side.RED, reliableReport))
        val updated = games.get(pasteId)!!
        assertEquals("red", updated.userSide)
        assertNotNull(updated.accuracy)
        assertEquals(listOf(pasteId), mastery.personalAnalyzedGames(20).map { it.id })
    }
}
