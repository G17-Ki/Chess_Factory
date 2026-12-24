package com.yijie.xiangqi.ui.screens.spar

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.data.knowledge.Puzzle
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.engine.Score
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/** 题型（kind 列）。 */
enum class PuzzleKindFilter(val label: String, val kind: String?) {
    ALL("全部", null),
    MATE("杀法计算", PuzzleKinds.MATE),
    TACTIC("战术组合", PuzzleKinds.TACTIC),
    PUNISH("抓失误", PuzzleKinds.PUNISH),
}

/**
 * 战术专题：由题目自带主题标签与解答着法（真实数据）推导。
 * - 弃子抢攻：解答中对方应着吃掉我方马 / 炮 / 车（主动弃子换取攻势）；
 * - 车马炮协同：我方解答着法动用了车、马、炮中的至少两种；
 * - 其余按库内主题标签归并。
 */
enum class PuzzleTheme(val label: String, val tags: Set<String>) {
    SACRIFICE("弃子抢攻", emptySet()),
    COORDINATION("车马炮协同", emptySet()),
    MATING("杀法", setOf("绝杀", "双车错", "铁门栓", "马后炮", "重炮", "天地炮", "卧槽马", "挂角马", "沉底炮", "闷宫")),
    WEAKNESS("阵型弱点打击", setOf("破士", "破象", "士象残缺", "塞象眼", "空头炮", "蹩马腿")),
    TRANSITION("攻防转换", setOf("先手夺势", "避捉", "一子双捉", "牵制", "抽将")),
    MATERIAL("得子", setOf("吃子")),
}

object PuzzleLogic {

    /** 题目所属专题（可多个）。 */
    fun themesOf(p: Puzzle): Set<PuzzleTheme> {
        val out = LinkedHashSet<PuzzleTheme>()
        for (t in PuzzleTheme.entries) if (t.tags.isNotEmpty() && p.themes.any { it in t.tags }) out += t
        val pos = runCatching { Fen.parse(p.fen, strict = false) }.getOrNull() ?: return out
        val solver = pos.sideToMove
        val used = HashSet<PieceType>()
        var sacrifice = false
        for ((i, m) in p.solution.withIndex()) {
            if (!pos.isLegal(m)) break
            val piece = pos[m.from]
            val captured = pos[m.to]
            if (i % 2 == 0) {
                used += Piece.type(piece)
            } else if (captured != 0 && Piece.side(captured) == solver) {
                val t = Piece.type(captured)
                if (t == PieceType.ROOK || t == PieceType.HORSE || t == PieceType.CANNON) sacrifice = true
            }
            pos.makeMove(m)
        }
        if (sacrifice) out += PuzzleTheme.SACRIFICE
        if (used.count { it == PieceType.ROOK || it == PieceType.HORSE || it == PieceType.CANNON } >= 2) out += PuzzleTheme.COORDINATION
        return out
    }

    /** 自适应等级分（Elo，K=32）：一次做对且未用提示记 1 分，其余记 0 分。 */
    fun updateRating(user: Int, puzzle: Int, clean: Boolean, k: Int = 32): Int {
        val expected = 1.0 / (1.0 + 10.0.pow((puzzle - user) / 400.0))
        val score = if (clean) 1.0 else 0.0
        return (user + k * (score - expected)).roundToInt().coerceIn(800, 2800)
    }

    /**
     * 选题：在过滤后的题池中，优先未做对过、且不在最近题目中的题，评分最接近用户等级分（±60 内随机）。
     */
    fun pick(pool: List<Puzzle>, rating: Int, solved: Set<Long>, recent: List<Long>, random: Random = Random.Default): Puzzle? {
        if (pool.isEmpty()) return null
        val fresh = pool.filter { it.id !in solved && it.id !in recent }
            .ifEmpty { pool.filter { it.id !in recent } }
            .ifEmpty { pool }
        val sorted = fresh.sortedBy { abs(it.rating - rating) }
        val nearest = abs(sorted.first().rating - rating)
        val band = sorted.takeWhile { abs(it.rating - rating) <= nearest + 60 }.take(12)
        return band[random.nextInt(band.size)]
    }

    /** 着法与解答的比对结果。 */
    enum class StepVerdict { MATCH, NEEDS_ENGINE }

    fun checkStep(p: Puzzle, step: Int, move: Move): StepVerdict =
        if (p.solution.getOrNull(step) == move) StepVerdict.MATCH else StepVerdict.NEEDS_ENGINE

    /**
     * 引擎复核非解答着：
     * - 杀法题：走后对方（待走方）被引擎判为“被杀”，即仍保持连杀；
     * - 其余：走后用户视角评估仍明显占优（≥ +1.5），且不比解答着差太多（max(60, 20%)）。
     * [afterUser] / [afterSolution] 均为“走后局面”的引擎分数（对方走子方视角）。
     */
    fun acceptAlternative(isMate: Boolean, afterUser: Score, afterSolution: Score?): Boolean {
        if (isMate) return afterUser.mate != null && afterUser.mate!! < 0
        val userCp = -afterUser.toCp()
        val solCp = afterSolution?.let { -it.toCp() } ?: userCp
        return userCp >= 150 && userCp >= solCp - maxOf(60, solCp / 5)
    }
}
