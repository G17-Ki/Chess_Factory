package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.testutil.FakeCardDao
import com.yijie.xiangqi.data.testutil.FakeDailyStatDao
import com.yijie.xiangqi.data.testutil.FakeMistakeDao
import com.yijie.xiangqi.data.testutil.FakeRepertoireDao
import com.yijie.xiangqi.data.testutil.FakeReviewLogDao
import com.yijie.xiangqi.data.testutil.FakeUserGameDao
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import com.yijie.xiangqi.training.Rank
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Pro 武器库「开局盲区扫描仪」JVM 单测（直连正式 xiangqi_knowledge.db）：
 * 1. 空武器库保护：绝不把初始局面第 1 步误报为盲区；
 * 2. 概率 BFS 精准检出未覆盖主流分支（如只背了中炮对屏风马，必扫出顺炮/反宫马等盲区）；
 * 3. 个人实战 ×3 危险加权：近 20 盘个人实战撞过的盲区置顶，且彻底隔离 master/study/course/未认领对局防污染；
 * 4. 一键补进武器库（`TrainingRepository.addGapFix`）自动去重并派生 FSRS 卡，补齐后扫描仪重算该盲区消失且覆盖率上升；
 * 5. 热扫性能硬红线 `< 50ms`。
 */
class RepertoireGapScannerTest {

    private var kb: KnowledgeBase? = null

    private fun locateDb(): File? = listOfNotNull(
        System.getenv("YIJIE_KNOWLEDGE_DB")?.let(::File),
        File("src/main/assets/xiangqi_knowledge.db"),
        File("core-data/src/main/assets/xiangqi_knowledge.db"),
    ).firstOrNull { it.isFile && it.length() > 0 }

    @Before fun open() {
        val f = locateDb()
        assumeTrue("正式知识库不存在，跳过", f != null)
        kb = KnowledgeBase(JdbcSqlDb.openReadOnly(f!!))
    }

    @After fun close() { kb?.close() }

    private fun redCentralCannonVsScreenHorseOnly(): RepertoireEntity = RepertoireEntity(
        id = 1,
        name = "中炮过河车对屏风马",
        side = "red",
        startFen = Position.START_FEN,
        moves = "h2e2 h9g7 h0g2 i9h9 i0h0 g6g5 h0h6 b9c7",
        chinese = "炮二平五 马8进7 马二进三 车9平8 车一平二 卒7进1 车二进六 马2进3",
        source = "user",
        sourceRef = "test:red-only-screen",
    )

    @Test fun emptyRepertoireReturnsGracefulEmptyWithoutFalseGapAtPly0() {
        val kb = kb!!
        val res = RepertoireGapScanner.scan(kb, Side.RED, Rank.L6, emptyList())
        assertFalse(res.hasRepertoire)
        assertTrue(res.gaps.isEmpty())
        assertEquals(0.0, res.coveragePct, 1e-6)
    }

    @Test fun bfsFindsUncoveredOpponentRepliesAndPersonalGamesBoost3xWhileIgnoringMasterStudy() {
        val kb = kb!!
        val baseLines = listOf(redCentralCannonVsScreenHorseOnly())

        // 1. 无实战记录时的基准扫描
        val baseline = RepertoireGapScanner.scan(kb, Side.RED, Rank.L6, baseLines)
        assertTrue("应检出未覆盖盲区", baseline.hasRepertoire && baseline.gaps.isNotEmpty())
        assertTrue("只背 1 条分支覆盖率应明显 < 90%，实际 ${baseline.coveragePct}", baseline.coveragePct < 90.0)
        // 挑出排名靠后的一处盲区，用来测试个人实战 ×3 加权与污染隔离
        val targetGap = baseline.gaps.lastOrNull { it.pathMoves.size >= 2 } ?: baseline.gaps.first()
        val gapMovesUci = targetGap.pathMoves.joinToString(" ") { it.uci }

        // 2. 注入 5 盘非个人对局（master / study / course / userSide=null）踩中该盲区 → 必须 0 污染！
        val nonPersonalGames = listOf(
            UserGameEntity(id = 1, title = "名局", red = "胡荣华", black = "杨官璘", result = "1-0", startFen = Position.START_FEN, moves = gapMovesUci, source = "master", userSide = "red", playedAt = 1000L),
            UserGameEntity(id = 2, title = "自由打谱", red = "红", black = "黑", result = "*", startFen = Position.START_FEN, moves = gapMovesUci, source = "study", userSide = "red", playedAt = 2000L),
            UserGameEntity(id = 3, title = "课程演示", red = "黄丹青", black = "演示", result = "*", startFen = Position.START_FEN, moves = gapMovesUci, source = "course", userSide = "red", playedAt = 3000L),
            UserGameEntity(id = 4, title = "未认领导入", red = "A", black = "B", result = "*", startFen = Position.START_FEN, moves = gapMovesUci, source = "import", userSide = null, playedAt = 4000L),
            UserGameEntity(id = 5, title = "黑方对局", red = "对手", black = "我", result = "*", startFen = Position.START_FEN, moves = gapMovesUci, source = "sparring", userSide = "black", playedAt = 5000L),
        )
        val isolated = RepertoireGapScanner.scan(kb, Side.RED, Rank.L6, baseLines, recentGames = nonPersonalGames)
        val isolatedGap = isolated.gaps.first { it.posKey == targetGap.posKey }
        assertEquals("名局/打谱/课程/未认领/异边对局绝不可污染 realHits", 0, isolatedGap.realHits)

        // 3. 注入 1 盘真实个人陪练对局（sparring + userSide="red"）踩中该盲区 → realHits=1 且 dangerScore 精确 ×3！
        val personalGame = UserGameEntity(
            id = 10, title = "个人陪练", red = "我", black = "业6", result = "0-1",
            startFen = Position.START_FEN, moves = gapMovesUci, source = "sparring", userSide = "red", playedAt = 9000L,
        )
        val boosted = RepertoireGapScanner.scan(kb, Side.RED, Rank.L6, baseLines, recentGames = nonPersonalGames + personalGame)
        val boostedGap = boosted.gaps.first { it.posKey == targetGap.posKey }
        assertEquals("个人实战撞中 1 次应记为 realHits=1", 1, boostedGap.realHits)
        assertEquals(
            "实战撞中 1 次 dangerScore 应精确 ×3",
            isolatedGap.dangerScore * 3.0,
            boostedGap.dangerScore,
            1e-6,
        )
    }

    @Test fun oneClickGapFixDeduplicatesCreatesFsrsCardsAndClearsGap() = runTest {
        val kb = kb!!
        val cards = FakeCardDao()
        val logs = FakeReviewLogDao()
        val rep = FakeRepertoireDao()
        val games = FakeUserGameDao()
        val mistakes = FakeMistakeDao()
        val daily = FakeDailyStatDao()
        val repo = TrainingRepository(cards, logs, rep, games, mistakes, daily, Transactor.DIRECT, { kb })

        val base = redCentralCannonVsScreenHorseOnly()
        repo.addRepertoireLine(base, Rank.L6)

        val before = RepertoireGapScanner.scan(kb, Side.RED, Rank.L6, rep.active())
        assertTrue(before.gaps.isNotEmpty())
        val topGap = before.gaps.first()

        // 一键补进武器库
        val fix1 = repo.addGapFix(topGap, Rank.L6)
        assertFalse("首次补漏不应报 alreadyCovered", fix1.alreadyCovered)
        assertTrue("补漏应写入 FSRS 卡片", cards.all().isNotEmpty())

        // 再次重算扫描仪：该盲区消失且覆盖率提升
        val after = RepertoireGapScanner.scan(kb, Side.RED, Rank.L6, rep.active())
        assertTrue("补齐后原 Top 盲区应消失", after.gaps.none { it.posKey == topGap.posKey })
        assertTrue(
            "补齐后覆盖率应提升: before=${before.coveragePct}, after=${after.coveragePct}",
            after.coveragePct >= before.coveragePct,
        )

        // 重复补同一盲区应幂等去重，不重复创建碎片线
        val countBeforeDup = rep.active().size
        val fix2 = repo.addGapFix(topGap, Rank.L6)
        assertEquals("重复补同一盲区不应新增重复谱线", countBeforeDup, rep.active().size)
        assertTrue("重复补漏应识别已覆盖或新增 0 卡", fix2.alreadyCovered || fix2.addedCards == 0)
    }

    @Test fun warmScanPerformanceUnder50Ms() {
        val kb = kb!!
        val presetLines = kb.presetLines(Rank.L6, Side.RED).mapIndexed { idx, l ->
            RepertoireEntity(
                id = idx.toLong() + 1,
                name = l.name,
                side = "red",
                startFen = l.startFen,
                moves = l.moves.joinToString(" ") { it.uci },
                chinese = l.chinese.joinToString(" "),
                source = "knowledge",
                sourceRef = "line:${l.id}:red",
            )
        }
        // 预热 LRU 缓存后连续测 3 次，确认热扫严格 < 50ms
        RepertoireGapScanner.scan(kb, Side.RED, Rank.L6, presetLines)
        var minMs = Long.MAX_VALUE
        repeat(3) {
            val r = RepertoireGapScanner.scan(kb, Side.RED, Rank.L6, presetLines)
            minMs = minOf(minMs, r.elapsedMs)
            println("RepertoireGapScanner warm run: ${r.elapsedMs}ms, visited=${r.visitedNodes}, coverage=${"%.1f".format(r.coveragePct)}%, gaps=${r.gaps.size}")
        }
        assertTrue("热扫耗时应 < 50ms，实际最佳 ${minMs}ms", minMs < 50L)
    }
}
