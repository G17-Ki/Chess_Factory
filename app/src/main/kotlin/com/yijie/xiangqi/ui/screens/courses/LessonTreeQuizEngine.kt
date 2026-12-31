package com.yijie.xiangqi.ui.screens.courses

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.ui.screens.study.VariationNature

/** 全讲变招树全局默写状态机阶段（纯 Kotlin，零 Android/Compose 依赖）。 */
enum class QuizPhase {
    /** 轮对手自动走一步（UI 经短暂节奏停顿后调用 [LessonTreeQuizEngine.stepOpponentMove]）。 */
    OPPONENT_TURN,
    /** 等待用户落子。 */
    USER_TURN,
    /** 用户走了本轮已默通分支，停在分叉口等待直接改走另一路或点「就重练这路」。 */
    ALREADY_PASSED_PROMPT,
    /** 当前单条变招走到叶节点，展示变例总结 +「考下一路未默变招 →」。 */
    VARIATION_FINISHED,
    /** 当前 startFen 组全部可考变招通关，且本讲还有下一组 startFen（前瞻兼容多局面讲次）。 */
    GROUP_FINISHED,
    /** 本讲全部可考变招 100% 通关。 */
    LESSON_ALL_PASSED,
}

/** 变招前缀树节点（严格精确 UCI 键匹配，绝不做全局镜像折叠）。 */
data class QuizNode(
    val ply: Int,
    val fen: String,
    val sideToMove: Side,
    /** 严格精确 UCI 键（[Move]），按子树最小原课序号保序排列。 */
    val children: Map<Move, QuizNode>,
    /** 在本节点终结的变例 ID 列表（兼容严格前缀嵌套）。 */
    val terminalVarIds: List<String>,
    /** 本节点及所有后代涵盖的全部可考变例 ID 集合。 */
    val subtreeVarIds: Set<String>,
    /** `subtreeVarIds` 全部属于 `⚠️陷阱 / ❌反例` 时为 true。 */
    val isPureBadSubtree: Boolean,
    /** 子树最小原课序号，供对手确定性优先按原课顺序出招。 */
    val minSortOrder: Int,
)

/** 单组相同 `startFen` 的课程变招默写树。 */
data class LessonQuizTree(
    val startFen: String,
    val root: QuizNode,
    val testableVars: List<CourseVariation>,
    val varById: Map<String, CourseVariation>,
    val natureById: Map<String, VariationNature>,
    val sortById: Map<String, Int>,
)

/** 整讲默写森林（按 `startFen` 保序分组，前瞻兼容未来多局面/残局/中局讲次）。 */
data class QuizForest(
    val trees: List<LessonQuizTree>,
    val totalTestableCount: Int,
    val skippedOnePlyCount: Int,
)

/** 步入纯反例 / 陷阱子树时的温和提示（绝不判错）。 */
data class QuizCautionNotice(
    /** true = 我方主动踩入反例/陷阱（看对手反击）；false = 对手踩入（我方走出反击正着）。 */
    val byUser: Boolean,
    val nature: VariationNature,
    val headline: String,
    /** 仅在我方踩入时可附带本步原声摘要，对手踩入时为 null 以防剧透后续反击着。 */
    val stepNote: CourseStepNote? = null,
)

/** 直跳最近未默分叉口的轻反馈横幅（零剧透）。 */
data class QuizForkJumpBanner(
    val forkPly: Int,
    val roundNumber: Int,
    val isUserTurn: Boolean,
    val remainingBranches: Int,
    val opponentMoveChinese: String? = null,
)

/** 单次交互后的瞬时反馈事件（供 UI 播音效、展示温和提示或原声解说）。 */
sealed interface QuizFeedback {
    data object None : QuizFeedback
    data class SymmetricStartHint(
        val attemptedMove: Move,
        val courseMove: Move,
        val courseChinese: String,
    ) : QuizFeedback
    data class WrongMove(
        val attemptedMove: Move,
        val expectedMove: Move,
        val expectedChinese: String,
        val stepNote: CourseStepNote?,
    ) : QuizFeedback
    data class HintShown(
        val expectedMove: Move,
        val expectedChinese: String,
        val stepNote: CourseStepNote?,
    ) : QuizFeedback
    data class AlreadyPassedBranch(
        val attemptedMove: Move,
        val attemptedChinese: String,
        val remainingBranches: Int,
    ) : QuizFeedback
    data class ShortVariationPassed(
        val variations: List<CourseVariation>,
    ) : QuizFeedback
    data class VariationCompleted(
        val variations: List<CourseVariation>,
        val wasReplay: Boolean,
        val endedByOpponentMoveChinese: String?,
        val lastMoveNote: CourseStepNote?,
    ) : QuizFeedback
}

/** 供 UI 渲染的不可变状态快照。 */
data class TreeQuizSnapshot(
    val userSide: Side,
    val forest: QuizForest,
    val treeIndex: Int,
    val phase: QuizPhase,
    val currentNode: QuizNode,
    val path: List<Move>,
    val notation: List<String>,
    val sessionPassedVarIds: Set<String>,
    val skippedOnePlyCount: Int,
    val replayingCompletedBranch: Boolean,
    val stepWrongCount: Int,
    val totalWrongCount: Int,
    val hintCount: Int,
    val wrongVarIds: Set<String>,
    val hintArrow: Move?,
    val alreadyPassedMove: Move?,
    val cautionNotice: QuizCautionNotice?,
    val forkJumpBanner: QuizForkJumpBanner?,
    val feedback: QuizFeedback,
    val lastMatchedVars: List<CourseVariation>,
) {
    val currentTree: LessonQuizTree? get() = forest.trees.getOrNull(treeIndex)
    val passedCount: Int get() = sessionPassedVarIds.size
    val totalTestableCount: Int get() = forest.totalTestableCount
    val hasMoreInCurrentTree: Boolean
        get() = currentTree?.let { t -> t.testableVars.any { it.id !in sessionPassedVarIds } } == true
    val hasNextGroup: Boolean get() = treeIndex < forest.trees.lastIndex
    val lastMove: Move? get() = path.lastOrNull()
    val currentPosition: Position get() = Fen.parse(currentNode.fen, strict = false)
}

/** 单次动作结果（包含本步新默通的变例 ID，供调用方即时持久化到 `Settings.learnedCourseVars`）。 */
data class QuizStepResult(
    val snapshot: TreeQuizSnapshot,
    val newlyPassedVarIds: List<String> = emptyList(),
    val moved: Move? = null,
    val isError: Boolean = false,
)

/**
 * Cycle 4B 纯 Kotlin 单讲「全讲变招树全局默写」状态机（`SPEC-CYCLE4B-TREE-QUIZ`）。
 *
 * 核心不变量：
 * 1. 每轮新开局 `sessionPassedVarIds` 必从空集起步，已学完的讲次随时可完整重考；
 * 2. 树内严格精确 UCI 匹配（保留全库 46 处镜像真变招），仅 `ply == 0` 对称初始盘面给不计错方位引导；
 * 3. 我方任意课内分支自动识别；仅课外错招计错并仅绘 1 条推荐未默箭头（优先 `!isPureBadSubtree`）；
 * 4. 对手确定性优先走未默分支（按子树最早未默变例原课 `sort` 最小），1 步内必落叶子或 `USER_TURN`，零死循环；
 * 5. `jumpToNextUnfinishedFork()` 自底向上必找到最近未默分叉口（最浅退回根节点），零死锁。
 */
class LessonTreeQuizEngine(
    allLessonVars: List<CourseVariation>,
    val userSide: Side,
) {
    val forest: QuizForest = buildForest(allLessonVars, userSide)

    private var treeIndex: Int = 0
    private val path = ArrayList<Move>()
    private val notation = ArrayList<String>()
    private val nodeStack = ArrayList<QuizNode>()
    private val sessionPassedVarIds = LinkedHashSet<String>()
    private val wrongVarIds = LinkedHashSet<String>()
    private var phase: QuizPhase = QuizPhase.LESSON_ALL_PASSED
    private var replayingCompletedBranch: Boolean = false
    private var stepWrongCount: Int = 0
    private var totalWrongCount: Int = 0
    private var hintCount: Int = 0
    private var hintArrow: Move? = null
    private var alreadyPassedMove: Move? = null
    private var cautionNotice: QuizCautionNotice? = null
    private var forkJumpBanner: QuizForkJumpBanner? = null
    private var feedback: QuizFeedback = QuizFeedback.None
    private var lastMatchedVars: List<CourseVariation> = emptyList()

    private val currentTreeOrNull: LessonQuizTree? get() = forest.trees.getOrNull(treeIndex)
    private val currentNode: QuizNode
        get() = nodeStack.lastOrNull()
            ?: QuizNode(
                ply = 0,
                fen = Position.START_FEN,
                sideToMove = Side.RED,
                children = emptyMap(),
                terminalVarIds = emptyList(),
                subtreeVarIds = emptySet(),
                isPureBadSubtree = false,
                minSortOrder = Int.MAX_VALUE,
            )

    init {
        initCurrentTree()
    }

    fun snapshot(): TreeQuizSnapshot = TreeQuizSnapshot(
        userSide = userSide,
        forest = forest,
        treeIndex = treeIndex,
        phase = phase,
        currentNode = currentNode,
        path = path.toList(),
        notation = notation.toList(),
        sessionPassedVarIds = sessionPassedVarIds.toSet(),
        skippedOnePlyCount = forest.skippedOnePlyCount,
        replayingCompletedBranch = replayingCompletedBranch,
        stepWrongCount = stepWrongCount,
        totalWrongCount = totalWrongCount,
        hintCount = hintCount,
        wrongVarIds = wrongVarIds.toSet(),
        hintArrow = hintArrow,
        alreadyPassedMove = alreadyPassedMove,
        cautionNotice = cautionNotice,
        forkJumpBanner = forkJumpBanner,
        feedback = feedback,
        lastMatchedVars = lastMatchedVars,
    )

    private fun initCurrentTree() {
        path.clear()
        notation.clear()
        nodeStack.clear()
        replayingCompletedBranch = false
        stepWrongCount = 0
        hintArrow = null
        alreadyPassedMove = null
        cautionNotice = null
        forkJumpBanner = null
        feedback = QuizFeedback.None
        lastMatchedVars = emptyList()

        val tree = currentTreeOrNull
        if (tree == null || forest.totalTestableCount == 0) {
            phase = QuizPhase.LESSON_ALL_PASSED
            return
        }
        nodeStack.add(tree.root)
        phase = when {
            tree.root.children.isEmpty() -> QuizPhase.LESSON_ALL_PASSED
            tree.root.sideToMove == userSide -> QuizPhase.USER_TURN
            else -> QuizPhase.OPPONENT_TURN
        }
    }

    private fun hasUnpassed(node: QuizNode): Boolean =
        node.subtreeVarIds.any { it !in sessionPassedVarIds }

    private fun earliestUnpassedSort(tree: LessonQuizTree, node: QuizNode): Int {
        var best = Int.MAX_VALUE
        for (id in node.subtreeVarIds) {
            if (id !in sessionPassedVarIds) {
                val s = tree.sortById[id] ?: Int.MAX_VALUE
                if (s < best) best = s
            }
        }
        return best
    }

    private fun pickRecommendedEdge(tree: LessonQuizTree, node: QuizNode): Map.Entry<Move, QuizNode>? {
        if (node.children.isEmpty()) return null
        val unpassed = node.children.entries.filter { hasUnpassed(it.value) }
        val pool = if (unpassed.isNotEmpty()) unpassed else node.children.entries.toList()
        val goodPool = pool.filter { !it.value.isPureBadSubtree }.ifEmpty { pool }
        return if (unpassed.isNotEmpty()) {
            goodPool.minWithOrNull(
                compareBy<Map.Entry<Move, QuizNode>> { earliestUnpassedSort(tree, it.value) }
                    .thenBy { it.value.minSortOrder },
            )
        } else {
            goodPool.minByOrNull { it.value.minSortOrder }
        }
    }

    private fun pickRepresentativeVar(tree: LessonQuizTree, node: QuizNode): CourseVariation? {
        val unpassedId = node.subtreeVarIds
            .asSequence()
            .filter { it !in sessionPassedVarIds }
            .minByOrNull { tree.sortById[it] ?: Int.MAX_VALUE }
        val chosenId = unpassedId ?: node.subtreeVarIds.minByOrNull { tree.sortById[it] ?: Int.MAX_VALUE }
        return chosenId?.let { tree.varById[it] }
    }

    private fun stepNoteFor(v: CourseVariation?, plyIndex: Int): CourseStepNote? =
        v?.line?.comments?.getOrNull(plyIndex)?.let { CourseStepNote.parse(it) }

    /**
     * 对手走一步（仅在 `OPPONENT_TURN` 调用）。
     * 确定性优先走未默分支（子树最早未默变例 `sort` 最小），妥善处理分叉下直接叶子，1 步必落叶子或 `USER_TURN`。
     */
    fun stepOpponentMove(): QuizStepResult {
        val tree = currentTreeOrNull
        if (phase != QuizPhase.OPPONENT_TURN || tree == null) {
            return QuizStepResult(snapshot())
        }
        val parent = currentNode
        if (parent.children.isEmpty()) {
            phase = resolveTerminalPhase(tree)
            return QuizStepResult(snapshot())
        }

        val unpassedEntries = parent.children.entries.filter { hasUnpassed(it.value) }
        val chosenEntry = if (!replayingCompletedBranch && unpassedEntries.isNotEmpty()) {
            unpassedEntries.minWith(
                compareBy<Map.Entry<Move, QuizNode>> { earliestUnpassedSort(tree, it.value) }
                    .thenBy { it.value.minSortOrder },
            )
        } else {
            parent.children.entries.minBy { it.value.minSortOrder }
        }

        val oppMove = chosenEntry.key
        val nextNode = chosenEntry.value
        val posBefore = Fen.parse(parent.fen, strict = false)
        val oppChinese = Notation.toChinese(posBefore, oppMove)

        // 若刚从对手分叉口跳回，更新横幅展示对手改走的应法
        forkJumpBanner?.let { banner ->
            if (!banner.isUserTurn && banner.forkPly == parent.ply && banner.opponentMoveChinese == null) {
                forkJumpBanner = banner.copy(opponentMoveChinese = oppChinese)
            }
        }

        // 对手首次步入纯反例/陷阱子树：零剧透提示棋友走出反击正着
        if (!parent.isPureBadSubtree && nextNode.isPureBadSubtree && nextNode.children.isNotEmpty()) {
            val repVar = pickRepresentativeVar(tree, nextNode)
            val nature = repVar?.let { tree.natureById[it.id] } ?: VariationNature.CAUTION
            cautionNotice = QuizCautionNotice(
                byUser = false,
                nature = nature,
                headline = "对手走出本讲${if (nature == VariationNature.MISTAKE) "反例" else "误区/陷阱"}，请按课程走出反击正着",
                stepNote = null,
            )
        }

        path.add(oppMove)
        notation.add(oppChinese)
        nodeStack.add(nextNode)
        hintArrow = null
        alreadyPassedMove = null

        val newlyPassed = ArrayList<String>()
        for (id in nextNode.terminalVarIds) {
            if (sessionPassedVarIds.add(id)) newlyPassed += id
        }
        val terminalVars = nextNode.terminalVarIds.mapNotNull { tree.varById[it] }
        if (terminalVars.isNotEmpty()) lastMatchedVars = terminalVars

        val shouldFinishHere = nextNode.children.isEmpty() ||
            (nextNode.terminalVarIds.isNotEmpty() && !hasUnpassed(nextNode) && !replayingCompletedBranch)

        if (shouldFinishHere) {
            val completedVars = terminalVars.ifEmpty {
                pickRepresentativeVar(tree, nextNode)?.let(::listOf).orEmpty()
            }
            val note = stepNoteFor(completedVars.firstOrNull(), parent.ply)
            feedback = QuizFeedback.VariationCompleted(
                variations = completedVars,
                wasReplay = replayingCompletedBranch && newlyPassed.isEmpty(),
                endedByOpponentMoveChinese = oppChinese,
                lastMoveNote = note,
            )
            phase = resolveTerminalPhase(tree)
            return QuizStepResult(snapshot(), newlyPassedVarIds = newlyPassed, moved = oppMove)
        }

        feedback = when {
            newlyPassed.isNotEmpty() -> QuizFeedback.ShortVariationPassed(newlyPassed.mapNotNull { tree.varById[it] })
            feedback is QuizFeedback.ShortVariationPassed -> feedback
            else -> QuizFeedback.None
        }
        phase = QuizPhase.USER_TURN
        return QuizStepResult(snapshot(), newlyPassedVarIds = newlyPassed, moved = oppMove)
    }

    /**
     * 提交用户落子（`USER_TURN` 与 `ALREADY_PASSED_PROMPT` 均可直接落子，无需先关提示条）。
     */
    fun submitUserMove(move: Move): QuizStepResult {
        val tree = currentTreeOrNull
        if ((phase != QuizPhase.USER_TURN && phase != QuizPhase.ALREADY_PASSED_PROMPT) || tree == null) {
            return QuizStepResult(snapshot())
        }
        val parent = currentNode
        val posBefore = Fen.parse(parent.fen, strict = false)
        if (!posBefore.isLegal(move)) {
            return QuizStepResult(snapshot(), isError = true)
        }

        val child = parent.children[move]
        // 1. 课外着法：先检查 ply == 0 唯一对称善意引导例外，其余才计错并仅画 1 条推荐未默箭头
        if (child == null) {
            if (parent.ply == 0 && tree.startFen == Position.START_FEN) {
                val mirrored = move.mirror()
                if (mirrored in parent.children) {
                    val courseChinese = Notation.toChinese(posBefore, mirrored)
                    hintArrow = mirrored
                    alreadyPassedMove = null
                    phase = QuizPhase.USER_TURN
                    feedback = QuizFeedback.SymmetricStartHint(
                        attemptedMove = move,
                        courseMove = mirrored,
                        courseChinese = courseChinese,
                    )
                    return QuizStepResult(snapshot(), isError = false)
                }
            }
            stepWrongCount++
            totalWrongCount++
            alreadyPassedMove = null
            phase = QuizPhase.USER_TURN
            val rec = pickRecommendedEdge(tree, parent)
            if (rec != null) {
                val targetVar = pickRepresentativeVar(tree, rec.value)
                if (targetVar != null) wrongVarIds += targetVar.id
                val expectedChinese = Notation.toChinese(posBefore, rec.key)
                hintArrow = rec.key
                feedback = QuizFeedback.WrongMove(
                    attemptedMove = move,
                    expectedMove = rec.key,
                    expectedChinese = expectedChinese,
                    stepNote = stepNoteFor(targetVar, parent.ply),
                )
            }
            return QuizStepResult(snapshot(), isError = true)
        }

        // 2. 重走本轮已默通分支：绝不判错，停在分叉口引导改走另一路或点「就重练这路」
        if (!hasUnpassed(child) && !replayingCompletedBranch && hasUnpassed(parent)) {
            val remaining = parent.children.values.count { hasUnpassed(it) }
            val attemptedChinese = Notation.toChinese(posBefore, move)
            alreadyPassedMove = move
            hintArrow = null
            phase = QuizPhase.ALREADY_PASSED_PROMPT
            feedback = QuizFeedback.AlreadyPassedBranch(
                attemptedMove = move,
                attemptedChinese = attemptedChinese,
                remainingBranches = remaining,
            )
            return QuizStepResult(snapshot(), isError = false)
        }

        // 3. 命中有效课内着法：顺畅收敛并推进
        return advanceUserIntoChild(tree, parent, posBefore, move, child)
    }

    /** 在 `ALREADY_PASSED_PROMPT` 下点击「就重练这路」：置 `replayingCompletedBranch = true` 并落入该分支。 */
    fun confirmReplayCompletedBranch(): QuizStepResult {
        val tree = currentTreeOrNull
        val move = alreadyPassedMove
        if (phase != QuizPhase.ALREADY_PASSED_PROMPT || tree == null || move == null) {
            return QuizStepResult(snapshot())
        }
        val parent = currentNode
        val child = parent.children[move] ?: return QuizStepResult(snapshot())
        val posBefore = Fen.parse(parent.fen, strict = false)
        replayingCompletedBranch = true
        return advanceUserIntoChild(tree, parent, posBefore, move, child)
    }

    private fun advanceUserIntoChild(
        tree: LessonQuizTree,
        parent: QuizNode,
        posBefore: Position,
        move: Move,
        child: QuizNode,
    ): QuizStepResult {
        val chinese = Notation.toChinese(posBefore, move)
        alreadyPassedMove = null
        hintArrow = null
        stepWrongCount = 0
        forkJumpBanner = null

        // 我方主动首次步入纯反例/陷阱子树：绝不判错，弹琥珀色柔和提示 + 本步原声摘要
        if (!parent.isPureBadSubtree && child.isPureBadSubtree) {
            val repVar = pickRepresentativeVar(tree, child)
            val nature = repVar?.let { tree.natureById[it.id] } ?: VariationNature.CAUTION
            val label = if (nature == VariationNature.MISTAKE) "反例" else "陷阱/误区"
            cautionNotice = QuizCautionNotice(
                byUser = true,
                nature = nature,
                headline = "已步入本讲${label}变招，看对手如何反击",
                stepNote = stepNoteFor(repVar, parent.ply),
            )
        }

        path.add(move)
        notation.add(chinese)
        nodeStack.add(child)

        val newlyPassed = ArrayList<String>()
        for (id in child.terminalVarIds) {
            if (sessionPassedVarIds.add(id)) newlyPassed += id
        }
        val terminalVars = child.terminalVarIds.mapNotNull { tree.varById[it] }
        if (terminalVars.isNotEmpty()) lastMatchedVars = terminalVars

        val shouldFinishHere = child.children.isEmpty() ||
            (child.terminalVarIds.isNotEmpty() && !hasUnpassed(child) && !replayingCompletedBranch)

        if (shouldFinishHere) {
            val completedVars = terminalVars.ifEmpty {
                pickRepresentativeVar(tree, child)?.let(::listOf).orEmpty()
            }
            val note = stepNoteFor(completedVars.firstOrNull(), parent.ply)
            feedback = QuizFeedback.VariationCompleted(
                variations = completedVars,
                wasReplay = replayingCompletedBranch && newlyPassed.isEmpty(),
                endedByOpponentMoveChinese = null,
                lastMoveNote = note,
            )
            phase = resolveTerminalPhase(tree)
            return QuizStepResult(snapshot(), newlyPassedVarIds = newlyPassed, moved = move)
        }

        feedback = if (newlyPassed.isNotEmpty()) {
            QuizFeedback.ShortVariationPassed(newlyPassed.mapNotNull { tree.varById[it] })
        } else {
            QuizFeedback.None
        }
        phase = QuizPhase.OPPONENT_TURN
        return QuizStepResult(snapshot(), newlyPassedVarIds = newlyPassed, moved = move)
    }

    private fun resolveTerminalPhase(tree: LessonQuizTree): QuizPhase {
        val currentTreeAllPassed = tree.testableVars.all { it.id in sessionPassedVarIds }
        if (!currentTreeAllPassed) return QuizPhase.VARIATION_FINISHED
        return if (treeIndex < forest.trees.lastIndex) {
            QuizPhase.GROUP_FINISHED
        } else {
            QuizPhase.LESSON_ALL_PASSED
        }
    }

    /** 求提示：仅画 1 条推荐未默分支箭头（优先非反例分支），不计错。 */
    fun requestHint(): QuizStepResult {
        val tree = currentTreeOrNull
        if ((phase != QuizPhase.USER_TURN && phase != QuizPhase.ALREADY_PASSED_PROMPT) || tree == null) {
            return QuizStepResult(snapshot())
        }
        val parent = currentNode
        val rec = pickRecommendedEdge(tree, parent) ?: return QuizStepResult(snapshot())
        val posBefore = Fen.parse(parent.fen, strict = false)
        val targetVar = pickRepresentativeVar(tree, rec.value)
        val expectedChinese = Notation.toChinese(posBefore, rec.key)
        hintCount++
        hintArrow = rec.key
        alreadyPassedMove = null
        phase = QuizPhase.USER_TURN
        feedback = QuizFeedback.HintShown(
            expectedMove = rec.key,
            expectedChinese = expectedChinese,
            stepNote = stepNoteFor(targetVar, parent.ply),
        )
        return QuizStepResult(snapshot())
    }

    /**
     * 自底向上直跳最近未默分叉口（`SPEC-CYCLE4B-TREE-QUIZ` 核心亮点）：
     * - 必存在唯一最优解（最浅退回当前树根节点），零死锁；
     * - 轮我方 → `USER_TURN` 并提示剩余未默路数（零剧透）；
     * - 轮对手 → `OPPONENT_TURN`，由 UI 自动播放对手改走另一路未默应法。
     */
    fun jumpToNextUnfinishedFork(): QuizStepResult {
        val tree = currentTreeOrNull ?: return QuizStepResult(snapshot())
        if (!hasUnpassed(tree.root)) {
            phase = if (treeIndex < forest.trees.lastIndex) QuizPhase.GROUP_FINISHED else QuizPhase.LESSON_ALL_PASSED
            return QuizStepResult(snapshot())
        }
        var targetDepth = 0
        for (d in (nodeStack.size - 1) downTo 0) {
            if (hasUnpassed(nodeStack[d])) {
                targetDepth = d
                break
            }
        }
        while (nodeStack.size > targetDepth + 1) nodeStack.removeAt(nodeStack.lastIndex)
        while (path.size > targetDepth) path.removeAt(path.lastIndex)
        while (notation.size > targetDepth) notation.removeAt(notation.lastIndex)

        replayingCompletedBranch = false
        stepWrongCount = 0
        hintArrow = null
        alreadyPassedMove = null
        cautionNotice = null
        feedback = QuizFeedback.None
        lastMatchedVars = emptyList()

        val forkNode = currentNode
        val remaining = forkNode.children.values.count { hasUnpassed(it) }
        val roundNum = targetDepth / 2 + 1
        val isUser = forkNode.sideToMove == userSide
        phase = if (isUser) QuizPhase.USER_TURN else QuizPhase.OPPONENT_TURN
        forkJumpBanner = QuizForkJumpBanner(
            forkPly = targetDepth,
            roundNumber = roundNum,
            isUserTurn = isUser,
            remainingBranches = remaining,
            opponentMoveChinese = null,
        )
        return QuizStepResult(snapshot())
    }

    /** 多 `startFen` 讲次在 `GROUP_FINISHED` 后进入下一组局面。 */
    fun advanceToNextGroup(): QuizStepResult {
        if (phase != QuizPhase.GROUP_FINISHED || treeIndex >= forest.trees.lastIndex) {
            return QuizStepResult(snapshot())
        }
        treeIndex++
        initCurrentTree()
        return QuizStepResult(snapshot())
    }

    /** 本轮清空重头全局默写。 */
    fun restart(): QuizStepResult {
        treeIndex = 0
        sessionPassedVarIds.clear()
        wrongVarIds.clear()
        totalWrongCount = 0
        hintCount = 0
        initCurrentTree()
        return QuizStepResult(snapshot())
    }

    companion object {
        fun isBadNature(nature: VariationNature): Boolean =
            nature == VariationNature.CAUTION || nature == VariationNature.MISTAKE

        /** 判断变例在给定 [userSide] 下是否至少包含 1 步己方落子（过滤如 `C03` 执黑时的 4 条红方单步演示）。 */
        fun hasMoveForSide(variation: CourseVariation, userSide: Side): Boolean {
            val pos = Fen.parse(variation.line.startFen, strict = false)
            for (m in variation.line.moves) {
                if (!pos.isLegal(m)) break
                if (pos.sideToMove == userSide) return true
                pos.makeMove(m)
            }
            return false
        }

        /** 统计本讲指定执方的可考变例数与跳过的单步演示数（供单讲工作台选边弹窗精准提示）。 */
        fun countTestable(lessonVars: List<CourseVariation>, userSide: Side): Pair<Int, Int> {
            val testable = lessonVars.count { hasMoveForSide(it, userSide) }
            return testable to (lessonVars.size - testable)
        }

        /** 推断本讲默认建议执方（按多数变例 `userSide` 决定，平局取红方）。 */
        fun defaultQuizSide(lessonVars: List<CourseVariation>): Side {
            val redCount = lessonVars.count { it.line.userSide == Side.RED }
            val blackCount = lessonVars.count { it.line.userSide == Side.BLACK }
            return if (blackCount > redCount) Side.BLACK else Side.RED
        }

        /** 100% 零剧透顶栏标题（绝不含变例名、招法名或性质徽标；执方由同栏「执红/黑 ⇄」胶囊常驻标识，避免窄屏截断）。 */
        fun formatQuizHeaderTitle(lesson: CourseLesson, userSide: Side): String =
            "第${lesson.number}讲 · 全讲默写"

        /** 100% 零剧透顶栏副标题（绝不含变例名、招法名或性质徽标）。 */
        fun formatQuizHeaderSubtitle(
            passedCount: Int,
            totalTestableCount: Int,
            skippedOnePlyCount: Int = 0,
            groupIndex: Int = 0,
            groupCount: Int = 1,
        ): String = buildString {
            append("本轮 $passedCount/$totalTestableCount 变")
            if (skippedOnePlyCount > 0) append(" · 已略 ${skippedOnePlyCount} 条红方单步")
            if (groupCount > 1) append(" · 第 ${groupIndex + 1}/$groupCount 组")
        }

        /**
         * 单变默写防误判辅助（`SkeletonSprintPane` 课内单变模式调用）：
         * 检查用户在当前前缀 [playedPrefix] 下走出的合法着法 [attemptedMove]，是否命中同讲其他有效兄弟变招。
         * 若命中则返回匹配到的代表变例（绝不判错），否则返回 null。
         */
        fun findSiblingVariationMatch(
            currentVar: CourseVariation?,
            lessonVars: List<CourseVariation>,
            playedPrefix: List<Move>,
            attemptedMove: Move,
        ): CourseVariation? {
            if (currentVar == null || lessonVars.size <= 1) return null
            val ply = playedPrefix.size
            val expected = currentVar.line.moves.getOrNull(ply)
            if (attemptedMove == expected) return null
            val fen = currentVar.line.startFen
            return lessonVars
                .asSequence()
                .filter { v ->
                    v.id != currentVar.id &&
                        v.line.startFen == fen &&
                        v.line.moves.size > ply &&
                        v.line.moves[ply] == attemptedMove &&
                        (0 until ply).all { i -> v.line.moves[i] == playedPrefix[i] }
                }
                .minByOrNull { it.sort }
        }

        /** 按 `startFen` 分组并过滤本方可考变招，构建不可变 [QuizForest]。 */
        fun buildForest(allLessonVars: List<CourseVariation>, userSide: Side): QuizForest {
            val ordered = allLessonVars.sortedBy { it.sort }
            val testable = ordered.filter { hasMoveForSide(it, userSide) }
            val skipped = ordered.size - testable.size
            if (testable.isEmpty()) {
                return QuizForest(emptyList(), totalTestableCount = 0, skippedOnePlyCount = skipped)
            }
            val grouped = testable.groupBy { it.line.startFen }
            val trees = grouped.map { (startFen, groupVars) -> buildSingleTree(startFen, groupVars) }
            return QuizForest(
                trees = trees,
                totalTestableCount = testable.size,
                skippedOnePlyCount = skipped,
            )
        }

        private class MutableNode(
            val ply: Int,
            val fen: String,
            val sideToMove: Side,
        ) {
            val children = LinkedHashMap<Move, MutableNode>()
            val terminalVarIds = ArrayList<String>()
            val subtreeVarIds = LinkedHashSet<String>()
        }

        private fun buildSingleTree(startFen: String, groupVars: List<CourseVariation>): LessonQuizTree {
            val sorted = groupVars.sortedBy { it.sort }
            val varById = sorted.associateBy { it.id }
            val natureById = sorted.associate { it.id to VariationNature.parse(it.explanation) }
            val sortById = sorted.associate { it.id to it.sort }

            val rootPos = Fen.parse(startFen, strict = false)
            val rootMut = MutableNode(ply = 0, fen = Fen.format(rootPos), sideToMove = rootPos.sideToMove)

            for (v in sorted) {
                val pos = Fen.parse(startFen, strict = false)
                var cur = rootMut
                cur.subtreeVarIds += v.id
                for (m in v.line.moves) {
                    if (!pos.isLegal(m)) break
                    pos.makeMove(m)
                    val next = cur.children.getOrPut(m) {
                        MutableNode(
                            ply = cur.ply + 1,
                            fen = Fen.format(pos),
                            sideToMove = pos.sideToMove,
                        )
                    }
                    next.subtreeVarIds += v.id
                    cur = next
                }
                cur.terminalVarIds += v.id
            }

            fun freeze(m: MutableNode): QuizNode {
                val frozenChildren = m.children.entries
                    .map { (mv, child) -> mv to freeze(child) }
                    .sortedBy { it.second.minSortOrder }
                    .associateTo(LinkedHashMap()) { it }
                val minSort = m.subtreeVarIds.minOfOrNull { sortById[it] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE
                val pureBad = m.subtreeVarIds.isNotEmpty() && m.subtreeVarIds.all { id ->
                    isBadNature(natureById[id] ?: VariationNature.UNKNOWN)
                }
                return QuizNode(
                    ply = m.ply,
                    fen = m.fen,
                    sideToMove = m.sideToMove,
                    children = frozenChildren,
                    terminalVarIds = m.terminalVarIds.toList(),
                    subtreeVarIds = m.subtreeVarIds.toSet(),
                    isPureBadSubtree = pureBad,
                    minSortOrder = minSort,
                )
            }

            return LessonQuizTree(
                startFen = startFen,
                root = freeze(rootMut),
                testableVars = sorted,
                varById = varById,
                natureById = natureById,
                sortById = sortById,
            )
        }
    }
}
