package com.yijie.xiangqi.training

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.Score
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** 可续跑复盘：缓存命中不再搜索，结果与一次性复盘一致。 */
class GameAnalyzerCacheTest {

    /** 确定性假引擎：首选为第一个合法着法，分值由子力差决定。 */
    private class CountingSearcher : Searcher {
        var calls = 0
        override suspend fun search(fen: String, limit: SearchLimit, multiPv: Int): SearchResult {
            calls++
            val p = Fen.parse(fen, strict = false)
            val legal = p.legalMoves().take(multiPv)
            val stm = p.sideToMove
            val base = p.material(stm) - p.material(stm.opponent)
            val lines = legal.mapIndexed { i, m -> PvInfo(multipv = i + 1, depth = 8, score = Score(cp = base - i * 30), pv = listOf(m.uci)) }
            return SearchResult(fen, lines.firstOrNull()?.move, null, lines, stm)
        }
    }

    private val moves = listOf("h2e2", "h9g7", "h0g2", "i9h9", "e2e6", "g7e6").map(Move::parse)

    @Test
    fun resumesFromCacheAndMatchesPlainAnalysis() = runBlocking {
        val s = CountingSearcher()
        val analyzer = GameAnalyzer(s)
        val limit = SearchLimit(depth = 8)
        val progress = ArrayList<Int>()
        val plain = analyzer.analyze(Position.START_FEN, moves, limit, explain = false) { done, total ->
            progress += done
            assertEquals(moves.size + 1, total)
        }
        val plainCalls = s.calls
        assertEquals("倒序分析但进度回调必须单调递增 1..total", (1..moves.size + 1).toList(), progress)

        s.calls = 0
        val cache = HashMap<String, GameAnalyzer.NodeEval>()
        val seen = ArrayList<Int>()
        val first = analyzer.analyzeCached(Position.START_FEN, moves, limit, cache, explain = false) { i, _, total ->
            seen += i
            assertEquals(moves.size + 1, total)
        }
        assertEquals(plainCalls, s.calls)
        assertEquals("倒序扫描（终局→开局）以复用引擎置换表", (moves.size downTo 0).toList(), seen)
        assertEquals(plain.evalCurve, first.evalCurve)
        assertEquals(plain.plies.map { it.badge }, first.plies.map { it.badge })

        s.calls = 0
        val again = analyzer.analyzeCached(Position.START_FEN, moves, limit, cache, explain = false)
        assertEquals("全部命中缓存，不应再搜索", 0, s.calls)
        assertEquals(first.evalCurve, again.evalCurve)

        // 前缀局面全在缓存中；分出一步新变着只评估新增的 1 个局面
        s.calls = 0
        analyzer.analyzeCached(Position.START_FEN, moves.take(4), limit, cache, explain = false)
        assertEquals(0, s.calls)
        analyzer.analyzeCached(Position.START_FEN, moves.take(4) + Move.parse("b0c2"), limit, cache, explain = false)
        assertEquals(1, s.calls)
    }

    @Test
    fun cacheKeyDependsOnLimit() {
        val p = Position.startpos()
        assertNotEquals(GameAnalyzer.cacheKey(p, SearchLimit(depth = 10)), GameAnalyzer.cacheKey(p, SearchLimit(depth = 12)))
        assertEquals(GameAnalyzer.cacheKey(p, SearchLimit(depth = 10)), GameAnalyzer.cacheKey(p.copy(), SearchLimit(depth = 10)))
    }
}
