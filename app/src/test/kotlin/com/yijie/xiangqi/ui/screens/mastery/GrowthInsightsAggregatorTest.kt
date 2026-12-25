package com.yijie.xiangqi.ui.screens.mastery

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.GameAnalysisJson
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.data.user.StoredAnalysis
import com.yijie.xiangqi.data.user.StoredPly
import com.yijie.xiangqi.data.user.StoredSide
import com.yijie.xiangqi.data.user.UserGameEntity
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.training.explain.Motif
import com.yijie.xiangqi.training.opening.BookEdgeRow
import com.yijie.xiangqi.training.opening.BookPositionRow
import com.yijie.xiangqi.training.opening.InMemoryOpeningSource
import com.yijie.xiangqi.training.opening.OpeningGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowthInsightsAggregatorTest {

    /**
     * 构造一盘合法的简化标准局（前 4 步：炮二平五 马8进7 炮五进四 马7进5），并可按参数注入指定数量的大漏/漏着和阶段步号。
     */
    private fun gameEntity(
        id: Long,
        source: String,
        userSide: String?,
        playedAt: Long,
        accuracy: Double,
        acpl: Int,
        blunderPlies: List<Int> = emptyList(),
        mistakePlies: List<Int> = emptyList(),
        movesUci: List<String> = listOf("h2e2", "h9g7", "e2e6", "g7e6"),
        withAnalysis: Boolean = true,
    ): UserGameEntity {
        val sideStr = userSide ?: "red"
        val pos = Position.startpos()
        val plies = ArrayList<StoredPly>()
        for ((idx, uci) in movesUci.withIndex()) {
            val plyNum = idx + 1
            val mover = if (pos.sideToMove == Side.RED) "red" else "black"
            val m = Move.parse(uci)
            val badge = when {
                mover == sideStr && plyNum in blunderPlies -> MoveBadge.BLUNDER.name
                mover == sideStr && plyNum in mistakePlies -> MoveBadge.MISTAKE.name
                else -> MoveBadge.GOOD.name
            }
            val best = if (badge != MoveBadge.GOOD.name) pos.legalMoves().firstOrNull { it != m }?.uci else uci
            plies += StoredPly(
                ply = plyNum,
                move = uci,
                chinese = uci,
                mover = mover,
                evalBeforeRed = 20,
                evalAfterRed = if (badge == MoveBadge.BLUNDER.name) -400 else 20,
                winBefore = 0.52,
                winAfter = if (badge == MoveBadge.BLUNDER.name) 0.18 else 0.52,
                cpLoss = if (badge == MoveBadge.BLUNDER.name) 420 else if (badge == MoveBadge.MISTAKE.name) 180 else 5,
                badge = badge,
                best = best,
                bestLine = listOfNotNull(best),
                accuracy = if (badge == MoveBadge.GOOD.name) 95.0 else 35.0,
            )
            pos.makeMove(m)
        }
        // 如需测试中残局阶段分布（ply > 20 / > 60），追加合成记录（不破坏前面合法走法前缀）
        for (extraPly in blunderPlies.filter { it > movesUci.size }) {
            plies += StoredPly(
                ply = extraPly, move = "h0g2", chinese = "马二进三", mover = sideStr,
                evalBeforeRed = 0, evalAfterRed = -350, winBefore = 0.5, winAfter = 0.2,
                cpLoss = 350, badge = MoveBadge.BLUNDER.name, best = "b0c2",
                bestLine = listOf("b0c2"), accuracy = 30.0,
            )
        }
        for (extraPly in mistakePlies.filter { it > movesUci.size }) {
            plies += StoredPly(
                ply = extraPly, move = "h0g2", chinese = "马二进三", mover = sideStr,
                evalBeforeRed = 0, evalAfterRed = -160, winBefore = 0.5, winAfter = 0.35,
                cpLoss = 160, badge = MoveBadge.MISTAKE.name, best = "b0c2",
                bestLine = listOf("b0c2"), accuracy = 55.0,
            )
        }
        val stored = StoredAnalysis(
            startFen = Position.START_FEN,
            plies = plies,
            evalCurve = listOf(20),
            winCurve = listOf(0.52),
            red = StoredSide(accuracy, acpl, mapOf(MoveBadge.BLUNDER.name to blunderPlies.size), "业6"),
            black = StoredSide(accuracy, acpl, mapOf(MoveBadge.BLUNDER.name to blunderPlies.size), "业6"),
            turningPoints = emptyList(),
        )
        return UserGameEntity(
            id = id,
            title = "测试局 $id",
            red = "红",
            black = "黑",
            result = "1-0",
            startFen = Position.START_FEN,
            moves = movesUci.joinToString(" "),
            source = source,
            userSide = userSide,
            playedAt = playedAt,
            accuracy = accuracy,
            acpl = acpl,
            analysisJson = if (withAnalysis) GameAnalysisJson.encode(stored) else null,
        )
    }

    @Test
    fun antiPollutionStrictlyExcludesNonPersonalAndUnclaimedGames() {
        val games = listOf(
            gameEntity(1, source = "master", userSide = "red", playedAt = 1000L, accuracy = 99.0, acpl = 5),
            gameEntity(2, source = "study", userSide = "red", playedAt = 2000L, accuracy = 98.0, acpl = 8),
            gameEntity(3, source = "pack:hu-ronghua", userSide = "red", playedAt = 3000L, accuracy = 97.0, acpl = 9),
            gameEntity(4, source = "import", userSide = null, playedAt = 4000L, accuracy = 50.0, acpl = 180),
            gameEntity(5, source = "clipboard", userSide = null, playedAt = 5000L, accuracy = 45.0, acpl = 200),
            gameEntity(6, source = "sparring", userSide = "red", playedAt = 6000L, accuracy = 78.0, acpl = 60, withAnalysis = false),
            // 0 手与仅走 1 手即退出的陪练废局也应自动剔除，绝不拉低准确率或伪造 0 大漏
            gameEntity(61, source = "sparring", userSide = "red", playedAt = 6100L, accuracy = 0.0, acpl = 0, movesUci = emptyList()),
            gameEntity(62, source = "sparring", userSide = "red", playedAt = 6200L, accuracy = 100.0, acpl = 0, movesUci = listOf("h2e2", "h9g7")),
        )
        val insights = GrowthInsightsAggregator.aggregate(games)
        assertEquals(GrowthStage.EMPTY, insights.stage)
        assertEquals(0, insights.totalGames)
        assertTrue(insights.accuracySeries.isEmpty())

        // 加入 1 盘认领的外部导入局 + 1 盘陪练局 -> 仅计入这 2 盘，仍处于 EARLY（1~2 盘）
        val withPersonal = games + listOf(
            gameEntity(7, source = "import", userSide = "red", playedAt = 7000L, accuracy = 80.0, acpl = 48, blunderPlies = listOf(3)),
            gameEntity(8, source = "sparring", userSide = "red", playedAt = 8000L, accuracy = 84.0, acpl = 36, mistakePlies = listOf(3)),
        )
        val early = GrowthInsightsAggregator.aggregate(withPersonal)
        assertEquals(GrowthStage.EARLY, early.stage)
        assertEquals(2, early.totalGames)
        assertEquals(listOf(7L, 8L), early.accuracySeries.map { it.gameId })
        assertEquals(82.0, early.accuracyRecent, 1e-6)
        assertNull(early.blundersEarlier)
        assertTrue(early.coachSummary(CoachTone.DIRECT).contains("82%"))
    }

    @Test
    fun readyStageComputesBlunderDropPhaseDistributionAndOpeningSurvival() {
        // 构造一个 2 步开局树：炮二平五 -> 马8进7（共 1 回合）
        val src = InMemoryOpeningSource()
        val p0 = Position.startpos()
        val m1 = Move.parse("h2e2")
        val p1 = p0.copy().also { it.makeMove(m1) }
        val m2 = Move.parse("h9g7")
        val p2 = p1.copy().also { it.makeMove(m2) }
        src.positions[p0.canonicalKey] = BookPositionRow(p0.canonicalKey, Fen.format(p0), 20, null, 20, m1.uci, 100)
        src.edgeMap.getOrPut(p0.canonicalKey) { mutableListOf() } += BookEdgeRow(
            p0.canonicalKey, p1.canonicalKey, m1.uci, "中炮", null, 100, 0.5, 0, "zhongpao",
        )
        src.positions[p1.canonicalKey] = BookPositionRow(p1.canonicalKey, Fen.format(p1), 20, null, 20, m2.uci, 80)
        src.edgeMap.getOrPut(p1.canonicalKey) { mutableListOf() } += BookEdgeRow(
            p1.canonicalKey, p2.canonicalKey, m2.uci, "屏风马", null, 80, 0.5, 0, "zhongpao",
        )
        // 第 3 手在开局库中应走马二进三 (h0g2)，测试局走炮五进四 (e2e6) 属于真实脱谱
        val m3Book = Move.parse("h0g2")
        val p3 = p2.copy().also { it.makeMove(m3Book) }
        src.positions[p2.canonicalKey] = BookPositionRow(p2.canonicalKey, Fen.format(p2), 20, null, 20, m3Book.uci, 60)
        src.edgeMap.getOrPut(p2.canonicalKey) { mutableListOf() } += BookEdgeRow(
            p2.canonicalKey, p3.canonicalKey, m3Book.uci, "马二进三", null, 60, 0.5, 0, "zhongpao",
        )
        val graph = OpeningGraph(src)

        // 前 3 盘每局 2 次大漏（开局 + 中局），后 3 盘每局 0~1 次大漏（残局）
        val games = listOf(
            gameEntity(1, "sparring", "red", 1000L, 65.0, 95, blunderPlies = listOf(3, 25)),
            gameEntity(2, "exam", "red", 2000L, 68.0, 90, blunderPlies = listOf(3, 35)),
            gameEntity(3, "clipboard", "red", 3000L, 70.0, 82, blunderPlies = listOf(3, 45)),
            gameEntity(4, "share_link", "red", 4000L, 84.0, 42, blunderPlies = listOf(65)),
            gameEntity(5, "file", "red", 5000L, 88.0, 32, blunderPlies = emptyList(), mistakePlies = listOf(70)),
            gameEntity(6, "sparring", "red", 6000L, 91.0, 24, blunderPlies = emptyList()),
        )
        val openMistake = MistakeEntity(
            id = 501,
            fen = Position.START_FEN,
            positionKey = Position.startpos().canonicalKey,
            played = "h2e2",
            best = "h2e2",
            cpLoss = 400,
            origin = MistakeOrigins.OCR,
            ply = 6,
            createdAt = 6000L,
            lastAt = 6000L,
        )

        val insights = GrowthInsightsAggregator.aggregate(
            games = games,
            openMistakes = listOf(openMistake),
            openingLookup = graph::lookup,
            systemNameResolver = { id -> if (id == "zhongpao") "中炮体系" else id },
        )
        assertEquals(GrowthStage.READY, insights.stage)
        assertEquals(6, insights.totalGames)
        assertEquals(3, insights.earlierWindowSize)
        assertEquals(3, insights.recentWindowSize)
        assertEquals(2.0, insights.blundersEarlier!!, 1e-6)
        assertEquals(1.0 / 3.0, insights.blundersRecent, 1e-6)
        assertNotNull(insights.blunderDeltaPct)
        assertTrue("大漏降幅应约 -83%: ${insights.blunderDeltaPct}", insights.blunderDeltaPct!! <= -80)
        assertEquals(3, insights.phaseDistribution.openingErrors)
        assertEquals(3, insights.phaseDistribution.middlegameErrors)
        assertEquals(2, insights.phaseDistribution.endgameErrors)
        assertEquals(1.0, insights.openingRoundsRecent!!, 1e-6)
        assertEquals("中炮体系", insights.topOffBookSystemName)
        assertTrue(insights.topWeaknesses.isNotEmpty())
        assertTrue(insights.coachSummary(CoachTone.DIRECT, proMode = true).contains("ACPL"))
        assertTrue(insights.coachSummary(CoachTone.CALM).contains("下降"))
    }

    @Test
    fun motifMappingCoversAllSixWeaknessBuckets() {
        assertEquals(WeaknessBucket.TACTICAL_FORK_PIN, GrowthInsightsAggregator.mapMotifsToBucket(setOf(Motif.FORK), 30))
        assertEquals(WeaknessBucket.TACTICAL_FORK_PIN, GrowthInsightsAggregator.mapMotifsToBucket(setOf(Motif.DISCOVERED_CHECK), 30))
        assertEquals(WeaknessBucket.BACK_RANK_SACRIFICE, GrowthInsightsAggregator.mapMotifsToBucket(setOf(Motif.MATE_DOUBLE_ROOK), 40))
        assertEquals(WeaknessBucket.BACK_RANK_SACRIFICE, GrowthInsightsAggregator.mapMotifsToBucket(setOf(Motif.SACRIFICE), 40))
        assertEquals(WeaknessBucket.ROOK_HORSE_INVASION, GrowthInsightsAggregator.mapMotifsToBucket(setOf(Motif.WOCAO_HORSE), 30))
        assertEquals(WeaknessBucket.GUARD_COLLAPSE, GrowthInsightsAggregator.mapMotifsToBucket(setOf(Motif.BREAK_ADVISOR), 30))
        assertEquals(WeaknessBucket.OPENING_TRAP_OFFBOOK, GrowthInsightsAggregator.mapMotifsToBucket(emptySet(), 12))
        assertEquals(WeaknessBucket.HANGING_PIECE, GrowthInsightsAggregator.mapMotifsToBucket(emptySet(), 34))
    }

    @Test
    fun twentyGamesAggregateCompletesWellUnderThirtyMilliseconds() {
        val games = (1..20).map { i ->
            gameEntity(
                id = i.toLong(),
                source = "sparring",
                userSide = "red",
                playedAt = i * 1000L,
                accuracy = 70.0 + i,
                acpl = 80 - i * 2,
                blunderPlies = listOf(3, 25),
                mistakePlies = listOf(45, 70),
            )
        }
        // JVM 预热 2 次后测 20 盘完整聚合耗时
        repeat(2) { GrowthInsightsAggregator.aggregate(games) }
        val t0 = System.nanoTime()
        val result = GrowthInsightsAggregator.aggregate(games)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertEquals(20, result.totalGames)
        assertTrue("20 盘聚合耗时应 < 30ms，实测 ${"%.2f".format(elapsedMs)}ms", elapsedMs < 30.0)
    }
}
