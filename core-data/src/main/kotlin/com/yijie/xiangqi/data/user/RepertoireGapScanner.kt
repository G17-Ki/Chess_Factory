package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import com.yijie.xiangqi.data.knowledge.CoursePositionHit
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.training.Rank

/** Pro 武器库扫描出的单个高危未覆盖开局变例（盲区）。 */
data class RepertoireGap(
    val side: Side,
    val posKey: Long,
    val fen: String,
    /** 从初始局面到达该盲区的代表性着法路径（实际朝向）。 */
    val pathMoves: List<Move>,
    /** 中文纵线步序（与 pathMoves 等长）。 */
    val pathChinese: List<String>,
    /** 触发盲区的最后一步对手着法（实际朝向）。 */
    val opponentTriggerMove: Move?,
    val opponentTriggerChinese: String?,
    /** 路径上最近识别到的开局定式名称（可选）。 */
    val openingLabel: String?,
    /** 概率 BFS 算出的本段位累计遭遇概率（0..1）。 */
    val reachProb: Double,
    /** 近 20 盘个人实战中真实撞上该盲区的次数（严禁混入名局/课程/自由打谱）。 */
    val realHits: Int,
    /** 综合危险排序分：reachProb * (1 + 2 * min(realHits, 3)) * trapBoost。 */
    val dangerScore: Double,
    /** 推荐补漏应对着法（优先《布局一点通》course_pos → 次选开局星图最优/主流应着）。 */
    val recommendedMove: Move?,
    val recommendedChinese: String?,
    /** 若命中《布局一点通》48 讲课程，直指对应讲次与视频秒数。 */
    val courseHit: CoursePositionHit?,
    /** 该盲区是否紧邻高伤飞刀。 */
    val trapHitCount: Int,
)

/** 开局盲区扫描仪输出摘要。 */
data class RepertoireGapScanResult(
    val side: Side,
    val rank: Rank,
    val hasRepertoire: Boolean,
    /** 0..100，基于当前段位人类遭遇概率的武器库总覆盖率。 */
    val coveragePct: Double,
    val gaps: List<RepertoireGap>,
    val visitedNodes: Int,
    val elapsedMs: Long,
) {
    /** 标准模式柔和提示阈值：段位遭遇概率 >= 10% 或近 20 盘个人实战至少撞过 1 次。 */
    val highRiskGaps: List<RepertoireGap>
        get() = gaps.filter { it.reachProb >= 0.10 || it.realHits >= 1 }
}

/**
 * Pro 武器库「开局盲区扫描仪」：
 * 1. 纯离线概率 BFS（14 半回合 / 剪枝 <0.5% / 上限 600 节点 / canonicalKey 合并转置与镜像）；
 * 2. 结合目标段位（L5–L9）人类遭遇频率 `OpeningGraph.rankFrequencies`；
 * 3. 结合近 20 盘**个人实战**脱谱点 `×3` 危险加权（严守 `PersonalGameSources.isPersonal && userSide != null` 防污染红线）；
 * 4. 联动 48 讲《布局一点通》`course_pos` 与 `lookupTraps`，耗时 `< 50ms`。
 */
object RepertoireGapScanner {

    const val DEFAULT_MAX_DEPTH = 14
    const val DEFAULT_MIN_REACH_PROB = 0.005
    const val DEFAULT_MAX_VISITED = 600
    const val MAX_OPP_BRANCHES = 6
    const val RECENT_PERSONAL_GAME_LIMIT = 20

    private data class FrontierNode(
        val pos: Position,
        val pathMoves: List<Move>,
        val openingLabel: String?,
        var prob: Double,
    )

    fun canonicalMove(pos: Position, move: Move): Move {
        val m = if (pos.isCanonical) move else move.mirror()
        return if (pos.key == pos.mirrorKey) minOf(m.packed, m.mirror().packed).let(::Move) else m
    }

    fun scan(
        kb: KnowledgeBase,
        side: Side,
        rank: Rank,
        repertoireLines: List<RepertoireEntity>,
        obkMoves: List<RepertoireMoveEntity> = emptyList(),
        recentGames: List<UserGameEntity> = emptyList(),
        maxDepth: Int = DEFAULT_MAX_DEPTH,
        minReachProb: Double = DEFAULT_MIN_REACH_PROB,
        maxVisited: Int = DEFAULT_MAX_VISITED,
        topN: Int = 8,
    ): RepertoireGapScanResult {
        val startedNs = System.nanoTime()
        val sideStr = sideValue(side)
        val covered = buildCoverageMap(side, repertoireLines, obkMoves)
        if (covered.isEmpty()) {
            return RepertoireGapScanResult(
                side = side,
                rank = rank,
                hasRepertoire = false,
                coveragePct = 0.0,
                gaps = emptyList(),
                visitedNodes = 0,
                elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L,
            )
        }

        val realHits = countPersonalOffBookHits(side, sideStr, covered, recentGames)
        val start = Position.startpos()
        var frontier = LinkedHashMap<Long, FrontierNode>()
        frontier[start.canonicalKey] = FrontierNode(start, emptyList(), null, 1.0)

        val gapNodes = LinkedHashMap<Long, FrontierNode>()
        var visited = 0

        for (ply in 0 until maxDepth) {
            if (frontier.isEmpty() || visited >= maxVisited) break
            val nextFrontier = LinkedHashMap<Long, FrontierNode>()
            // 优先展开高概率节点，确保在节点预算内覆盖全部主流分支
            val ordered = frontier.values.sortedByDescending { it.prob }
            for (node in ordered) {
                if (visited >= maxVisited) break
                if (node.prob < minReachProb) continue
                visited++

                val pos = node.pos
                val posKey = pos.canonicalKey
                if (pos.sideToMove == side) {
                    val prepared = covered[posKey]
                    val validMoves = prepared?.mapNotNull { cm ->
                        val actual = actualMoveFor(pos, cm)
                        actual?.takeIf { pos.isLegal(it) }
                    }.orEmpty().distinct()

                    if (validMoves.isEmpty()) {
                        if (ply > 0) {
                            mergeNode(gapNodes, posKey, node)
                        }
                        continue
                    }
                    // 我方已有准备：多准备应对均分概率继续下探
                    val share = node.prob / validMoves.size.toDouble()
                    if (share < minReachProb) continue
                    val look = kb.graph.lookup(pos)
                    for (mv in validMoves) {
                        val child = pos.copy().also { it.makeMove(mv) }
                        val edgeName = look?.moves?.firstOrNull { canonicalMove(pos, it.move) == canonicalMove(pos, mv) }?.name
                        mergeNode(
                            nextFrontier,
                            child.canonicalKey,
                            FrontierNode(child, node.pathMoves + mv, edgeName ?: node.openingLabel, share),
                        )
                    }
                } else {
                    // 对手回合：按目标段位真实遭遇频率展开前 6 招主流应着
                    val look = kb.graph.lookup(pos) ?: continue
                    if (look.moves.isEmpty()) continue
                    val freqs = kb.graph.rankFrequencies(look, rank)
                    val topMoves = look.moves
                        .mapNotNull { bm -> freqs[bm.move]?.let { bm to it } }
                        .sortedByDescending { it.second }
                        .take(MAX_OPP_BRANCHES)
                    for ((bm, freq) in topMoves) {
                        val nextProb = node.prob * freq
                        if (nextProb < minReachProb) continue
                        val child = pos.copy().also { it.makeMove(bm.move) }
                        mergeNode(
                            nextFrontier,
                            child.canonicalKey,
                            FrontierNode(child, node.pathMoves + bm.move, bm.name ?: node.openingLabel, nextProb),
                        )
                    }
                }
            }
            frontier = nextFrontier
        }

        val totalGapMass = gapNodes.values.sumOf { it.prob }.coerceIn(0.0, 1.0)
        val coveragePct = ((1.0 - totalGapMass) * 100.0).coerceIn(0.0, 100.0)

        val gaps = gapNodes.entries.map { (posKey, node) ->
            val pos = node.pos
            val hits = realHits[posKey] ?: 0
            val courseHit = pickBestCourseHit(kb.courseMatchesAt(posKey))
            val trapCount = kb.lookupTraps(pos).size
            val trapBoost = if (trapCount > 0) 1.25 else 1.0
            val danger = node.prob * (1.0 + 2.0 * minOf(hits, 3)) * trapBoost

            val recMove = pickRecommendedMove(kb, pos, courseHit)
            val recCn = recMove?.let { runCatching { Notation.toChinese(pos, it) }.getOrNull() }
            val pathCn = runCatching { Notation.lineToChinese(Position.startpos(), node.pathMoves) }.getOrDefault(emptyList())
            val triggerMove = node.pathMoves.lastOrNull()
            val triggerCn = pathCn.lastOrNull()

            RepertoireGap(
                side = side,
                posKey = posKey,
                fen = Fen.format(pos),
                pathMoves = node.pathMoves,
                pathChinese = pathCn,
                opponentTriggerMove = triggerMove,
                opponentTriggerChinese = triggerCn,
                openingLabel = node.openingLabel,
                reachProb = node.prob,
                realHits = hits,
                dangerScore = danger,
                recommendedMove = recMove,
                recommendedChinese = recCn,
                courseHit = courseHit,
                trapHitCount = trapCount,
            )
        }.sortedWith(
            compareByDescending<RepertoireGap> { it.dangerScore }
                .thenByDescending { it.reachProb }
                .thenBy { it.pathMoves.size },
        ).take(topN)

        return RepertoireGapScanResult(
            side = side,
            rank = rank,
            hasRepertoire = true,
            coveragePct = coveragePct,
            gaps = gaps,
            visitedNodes = visited,
            elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L,
        )
    }

    /** 构造用户在指定阵营（未剪枝线 + OBK 合法着法）的规范覆膜表 `canonicalKey -> Set<canonicalMove>`。 */
    internal fun buildCoverageMap(
        side: Side,
        repertoireLines: List<RepertoireEntity>,
        obkMoves: List<RepertoireMoveEntity>,
    ): Map<Long, Set<Move>> {
        val sideStr = sideValue(side)
        val out = HashMap<Long, MutableSet<Move>>(256)
        for (line in repertoireLines) {
            if (line.pruned || line.side != sideStr) continue
            val pos = runCatching { Fen.parse(line.startFen, strict = false) }.getOrNull() ?: continue
            val tokens = line.moves.split(' ').filter { it.isNotBlank() }
            for (tok in tokens) {
                val mv = Move.parseOrNull(tok) ?: break
                if (!pos.isLegal(mv)) break
                if (pos.sideToMove == side) {
                    out.getOrPut(pos.canonicalKey) { LinkedHashSet(2) } += canonicalMove(pos, mv)
                }
                pos.makeMove(mv)
            }
        }
        for (rm in obkMoves) {
            val pos = runCatching { Fen.parse(rm.fen, strict = false) }.getOrNull() ?: continue
            if (pos.sideToMove != side) continue
            val mv = Move.parseOrNull(rm.move) ?: continue
            if (!pos.isLegal(mv)) continue
            out.getOrPut(pos.canonicalKey) { LinkedHashSet(2) } += canonicalMove(pos, mv)
        }
        return out
    }

    /**
     * 统计近 20 盘**个人实战**首次撞上盲区的频次：
     * 严守防污染红线——只计入 `PersonalGameSources.isPersonal(g.source) && g.userSide == sideStr`，
     * 绝不统计名局库、48 讲课程与 `source == "study"` 自由拆谱！
     */
    internal fun countPersonalOffBookHits(
        side: Side,
        sideStr: String,
        covered: Map<Long, Set<Move>>,
        recentGames: List<UserGameEntity>,
    ): Map<Long, Int> {
        val personal = recentGames
            .filter { PersonalGameSources.isPersonal(it.source) && it.userSide == sideStr }
            .sortedByDescending { it.playedAt }
            .take(RECENT_PERSONAL_GAME_LIMIT)
        if (personal.isEmpty()) return emptyMap()

        val hits = HashMap<Long, Int>()
        for (g in personal) {
            val pos = runCatching { Fen.parse(g.startFen, strict = false) }.getOrNull() ?: continue
            val tokens = g.moves.split(' ').filter { it.isNotBlank() }.take(16)
            var ply = 0
            var recorded = false
            for (tok in tokens) {
                if (ply > 0 && pos.sideToMove == side) {
                    val key = pos.canonicalKey
                    if (key !in covered) {
                        hits[key] = (hits[key] ?: 0) + 1
                        recorded = true
                        break // 每盘只计首个盲区脱谱点，防止下游连续步重复放大
                    }
                }
                val mv = Move.parseOrNull(tok) ?: break
                if (!pos.isLegal(mv)) break
                pos.makeMove(mv)
                ply++
            }
            if (!recorded && ply > 0 && pos.sideToMove == side) {
                val key = pos.canonicalKey
                if (key !in covered) {
                    hits[key] = (hits[key] ?: 0) + 1
                }
            }
        }
        return hits
    }

    private fun actualMoveFor(pos: Position, canonMove: Move): Move? {
        val direct = if (pos.isCanonical) canonMove else canonMove.mirror()
        val alt = direct.mirror()
        // 左右完全对称局面（如初始开局）优先呈现右翼常规走法（炮二平五/马二进三/兵三进一），贴合中国象棋谱面习惯
        if (pos.key == pos.mirrorKey && pos.isLegal(direct) && pos.isLegal(alt)) {
            val directFile = Square.file(direct.from)
            val altFile = Square.file(alt.from)
            return if (altFile > directFile) alt else direct
        }
        if (pos.isLegal(direct)) return direct
        return alt.takeIf { pos.isLegal(it) }
    }

    private fun mergeNode(map: MutableMap<Long, FrontierNode>, key: Long, candidate: FrontierNode) {
        val existing = map[key]
        if (existing == null) {
            map[key] = candidate
        } else {
            val combined = (existing.prob + candidate.prob).coerceAtMost(1.0)
            if (candidate.prob > existing.prob) {
                map[key] = candidate.copy(prob = combined)
            } else {
                existing.prob = combined
            }
        }
    }

    private fun pickBestCourseHit(hits: List<CoursePositionHit>): CoursePositionHit? =
        hits.sortedWith(
            compareByDescending<CoursePositionHit> { it.nextMoveUci != null }
                .thenByDescending { it.verification == "video" }
                .thenByDescending { it.totalPlies },
        ).firstOrNull()

    private fun pickRecommendedMove(kb: KnowledgeBase, pos: Position, courseHit: CoursePositionHit?): Move? {
        val courseMove = courseHit?.nextMoveUci?.let(Move::parseOrNull)?.let { m ->
            when {
                pos.isLegal(m) -> m
                pos.isLegal(m.mirror()) -> m.mirror()
                else -> null
            }
        }
        if (courseMove != null) return courseMove
        val look = kb.graph.lookup(pos) ?: return null
        return look.best?.takeIf { pos.isLegal(it) }
            ?: look.moves.firstOrNull { pos.isLegal(it.move) }?.move
    }
}
