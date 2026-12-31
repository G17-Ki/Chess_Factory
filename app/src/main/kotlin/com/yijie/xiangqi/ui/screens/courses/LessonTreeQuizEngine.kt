package com.yijie.xiangqi.ui.screens.courses

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.training.explain.StepNoteSource
import com.yijie.xiangqi.training.explain.StepQuality
import com.yijie.xiangqi.ui.screens.study.VariationNature

/** 全讲变招树全局默写模式（Cycle 4C · `DEC-016`：默认保持全量 `ALL`，可选 `USER_GOOD_ONLY`）。 */
enum class TreeQuizMode(val label: String) {
    /** 全讲全量（含反例与陷阱演示，严守 DEC-014 默认完全体）。 */
    ALL("全讲全量"),
    /** 只考我方正着（剔除我方需主动走 `⚠️/❌` 的线，100% 保留对手踩陷阱、我方反杀的正着线）。 */
    USER_GOOD_ONLY("只考我方正着"),
}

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
    /** `subtreeVarIds` 全部属于执方视角 `⚠️陷阱 / ❌反例` 时为 true。 */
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
    val filteredBadVarCount: Int = 0,
)

/**
 * 用户刚走出一步合法课内着法后的持久判性结果（Cycle 4C · `FB-005`）：
 * - 落子前严格零剧透，落子命中课内着法后立即生成；
 * - **绝不因 440ms 后 `stepOpponentMove()` 而清空**，确保棋友从容读完点评或点击「悔一步改走正着」；
 * - 仅在下次用户落子、悔步、回退、分叉直跳或重开时刷新/清空。
 */
data class UserMoveVerdict(
    /** 1-based 步数（即落子后的 `path.size`）。 */
    val ply: Int,
    val move: Move,
    val chinese: String,
    val quality: StepQuality,
    /** 落子前父节点是否存在 >= 2 条分支（分叉口）。 */
    val wasFork: Boolean,
    val stepNote: CourseStepNote?,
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

/** 单变默写命中同讲兄弟变招的详细结果（Cycle 4C · 同步携带该步 `StepQuality` 与原声摘要）。 */
data class SiblingMatchResult(
    val variation: CourseVariation,
    val quality: StepQuality,
    val stepNote: CourseStepNote?,
)

/** 顶栏 `k/N ▾` 零剧透「本轮通关清单」条目：未默通条目严格剥离 `variation` 与 `sideNature`，从数据层杜绝泄露。 */
data class QuizChecklistEntry(
    val displayNumber: Int,
    val isPassed: Boolean,
    val hadWrong: Boolean,
    val variation: CourseVariation?,
    val sideNature: VariationNature?,
)

/** 大讲中途退出断点快照（序列化存入 DataStore `course_tree_quiz_checkpoints`，最多保留 10 条）。 */
data class TreeQuizCheckpoint(
    val lessonId: String,
    val side: Side,
    val mode: TreeQuizMode,
    val passedVarIds: List<String>,
    val wrongVarIds: List<String>,
    val totalWrongCount: Int,
    val hintCount: Int,
    val pathUci: List<String>,
    val treeIndex: Int,
    val elapsedMs: Long,
    val updatedAtMs: Long,
) {
    val key: String get() = checkpointKey(lessonId, side, mode)

    companion object {
        const val MAX_STORED = 10

        fun checkpointKey(lessonId: String, side: Side, mode: TreeQuizMode): String =
            "$lessonId:${side.name}:${mode.name}"

        /** 纯 Kotlin 零依赖 JSON 编码（不依赖 Android `org.json` 或序列化插件）。 */
        fun encodeList(items: List<TreeQuizCheckpoint>): String {
            val trimmed = items.sortedByDescending { it.updatedAtMs }.take(MAX_STORED)
            if (trimmed.isEmpty()) return ""
            return buildString {
                append('[')
                trimmed.forEachIndexed { idx, cp ->
                    if (idx > 0) append(',')
                    append('{')
                    append("\"lessonId\":"); appendStr(cp.lessonId)
                    append(",\"side\":"); appendStr(cp.side.name)
                    append(",\"mode\":"); appendStr(cp.mode.name)
                    append(",\"passedVarIds\":"); appendStrList(cp.passedVarIds)
                    append(",\"wrongVarIds\":"); appendStrList(cp.wrongVarIds)
                    append(",\"totalWrongCount\":"); append(cp.totalWrongCount)
                    append(",\"hintCount\":"); append(cp.hintCount)
                    append(",\"pathUci\":"); appendStrList(cp.pathUci)
                    append(",\"treeIndex\":"); append(cp.treeIndex)
                    append(",\"elapsedMs\":"); append(cp.elapsedMs)
                    append(",\"updatedAtMs\":"); append(cp.updatedAtMs)
                    append('}')
                }
                append(']')
            }
        }

        /** 容错解码：空串或损坏 JSON 安全返回空列表，绝不抛异常。 */
        fun decodeList(raw: String?): List<TreeQuizCheckpoint> {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty() || !s.startsWith("[")) return emptyList()
            return runCatching {
                val parsed = MiniJsonReader(s).readValue() as? List<*> ?: return emptyList()
                parsed.mapNotNull { elem ->
                    val obj = elem as? Map<*, *> ?: return@mapNotNull null
                    val lessonId = obj["lessonId"] as? String ?: return@mapNotNull null
                    val side = (obj["side"] as? String)?.let { n -> Side.entries.firstOrNull { it.name == n } }
                        ?: return@mapNotNull null
                    val mode = (obj["mode"] as? String)?.let { n -> TreeQuizMode.entries.firstOrNull { it.name == n } }
                        ?: TreeQuizMode.ALL
                    TreeQuizCheckpoint(
                        lessonId = lessonId,
                        side = side,
                        mode = mode,
                        passedVarIds = (obj["passedVarIds"] as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
                        wrongVarIds = (obj["wrongVarIds"] as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
                        totalWrongCount = (obj["totalWrongCount"] as? Number)?.toInt() ?: 0,
                        hintCount = (obj["hintCount"] as? Number)?.toInt() ?: 0,
                        pathUci = (obj["pathUci"] as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
                        treeIndex = (obj["treeIndex"] as? Number)?.toInt() ?: 0,
                        elapsedMs = (obj["elapsedMs"] as? Number)?.toLong() ?: 0L,
                        updatedAtMs = (obj["updatedAtMs"] as? Number)?.toLong() ?: 0L,
                    )
                }
            }.getOrDefault(emptyList())
        }

        fun upsert(raw: String?, cp: TreeQuizCheckpoint): String {
            val existing = decodeList(raw).filterNot { it.key == cp.key }
            return encodeList(listOf(cp) + existing)
        }

        fun remove(raw: String?, lessonId: String, side: Side, mode: TreeQuizMode): String {
            val k = checkpointKey(lessonId, side, mode)
            val filtered = decodeList(raw).filterNot { it.key == k }
            return encodeList(filtered)
        }

        fun find(raw: String?, lessonId: String, side: Side, mode: TreeQuizMode): TreeQuizCheckpoint? {
            val k = checkpointKey(lessonId, side, mode)
            return decodeList(raw).firstOrNull { it.key == k }
        }

        private fun StringBuilder.appendStr(v: String) {
            append('"')
            for (c in v) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(c)
                }
            }
            append('"')
        }

        private fun StringBuilder.appendStrList(list: List<String>) {
            append('[')
            list.forEachIndexed { idx, s ->
                if (idx > 0) append(',')
                appendStr(s)
            }
            append(']')
        }

        private class MiniJsonReader(private val s: String) {
            private var i = 0
            private fun skipWs() { while (i < s.length && s[i] <= ' ') i++ }
            fun readValue(): Any? {
                skipWs()
                if (i >= s.length) return null
                return when (s[i]) {
                    '{' -> readObj()
                    '[' -> readArr()
                    '"' -> readStr()
                    't' -> { i += 4; true }
                    'f' -> { i += 5; false }
                    'n' -> { i += 4; null }
                    else -> readNum()
                }
            }
            private fun readObj(): Map<String, Any?> {
                val out = LinkedHashMap<String, Any?>()
                i++ // '{'
                skipWs()
                if (i < s.length && s[i] == '}') { i++; return out }
                while (i < s.length) {
                    skipWs()
                    val k = readStr()
                    skipWs()
                    require(s[i++] == ':')
                    out[k] = readValue()
                    skipWs()
                    when (s[i++]) {
                        '}' -> return out
                        ',' -> continue
                        else -> error("Invalid JSON object")
                    }
                }
                return out
            }
            private fun readArr(): List<Any?> {
                val out = ArrayList<Any?>()
                i++ // '['
                skipWs()
                if (i < s.length && s[i] == ']') { i++; return out }
                while (i < s.length) {
                    out += readValue()
                    skipWs()
                    when (s[i++]) {
                        ']' -> return out
                        ',' -> continue
                        else -> error("Invalid JSON array")
                    }
                }
                return out
            }
            private fun readStr(): String {
                require(s[i++] == '"')
                val sb = StringBuilder()
                while (i < s.length) {
                    val c = s[i++]
                    when (c) {
                        '"' -> return sb.toString()
                        '\\' -> when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> sb.append(e)
                        }
                        else -> sb.append(c)
                    }
                }
                error("Unterminated JSON string")
            }
            private fun readNum(): Number {
                val start = i
                while (i < s.length && s[i] in "-+0123456789.eE") i++
                val tok = s.substring(start, i)
                return tok.toLongOrNull() ?: tok.toDouble()
            }
        }
    }
}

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
    val mode: TreeQuizMode = TreeQuizMode.ALL,
    val forest: QuizForest,
    val treeIndex: Int,
    val phase: QuizPhase,
    val currentNode: QuizNode,
    val path: List<Move>,
    val notation: List<String>,
    val sessionPassedVarIds: Set<String>,
    val skippedOnePlyCount: Int,
    val filteredBadVarCount: Int = 0,
    val replayingCompletedBranch: Boolean,
    val stepWrongCount: Int,
    val totalWrongCount: Int,
    val hintCount: Int,
    val wrongVarIds: Set<String>,
    val hintArrow: Move?,
    val alreadyPassedMove: Move?,
    val cautionNotice: QuizCautionNotice?,
    val forkJumpBanner: QuizForkJumpBanner?,
    val lastUserMoveVerdict: UserMoveVerdict? = null,
    val rewindNonce: Int = 0,
    val canUndoUserMove: Boolean = false,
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
 * Cycle 4B + Cycle 4C 纯 Kotlin 单讲「全讲变招树全局默写」状态机（`SPEC-CYCLE4B-TREE-QUIZ` & `SPEC-CYCLE4C`）。
 *
 * 核心不变量：
 * 1. 每轮新开局 `sessionPassedVarIds` 必从空集起步，已学完的讲次随时可完整重考；
 * 2. 树内严格精确 UCI 匹配（保留全库 46 处镜像真变招），仅 `ply == 0` 对称初始盘面给不计错方位引导；
 * 3. 落子前 100% 零剧透；落子命中课内着法后按单步 `StepQuality` 生成持久 `lastUserMoveVerdict`（不因对手 440ms 应着而消失）；
 * 4. `USER_GOOD_ONLY` 精准过滤“我方含 `⚠️/❌` 步”的变例，100% 保留对手踩陷阱、我方反杀的正着线；
 * 5. `undoLastUserMove()` & `rewindToPly()` 严格无损（绝不扣 `sessionPassedVarIds` 或加错次），`rewindNonce` 杜绝协程竞态；
 * 6. `restorePrefix()` 与 `exportCheckpoint()`/`restoreCheckpoint()` 支持单变切全讲断点续考与大讲退出断点恢复。
 */
class LessonTreeQuizEngine(
    allLessonVars: List<CourseVariation>,
    val userSide: Side,
    val mode: TreeQuizMode = TreeQuizMode.ALL,
) {
    val forest: QuizForest = buildForest(allLessonVars, userSide, mode)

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
    private var lastUserMoveVerdict: UserMoveVerdict? = null
    private var rewindNonce: Int = 0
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

    private fun findUndoTargetDepth(): Int? {
        if (nodeStack.size < 2) return null
        if (phase == QuizPhase.OPPONENT_TURN && nodeStack[nodeStack.lastIndex - 1].sideToMove == userSide) {
            return nodeStack.size - 2
        }
        for (d in (nodeStack.size - 2) downTo 0) {
            if (nodeStack[d].sideToMove == userSide) return d
        }
        return null
    }

    fun snapshot(): TreeQuizSnapshot = TreeQuizSnapshot(
        userSide = userSide,
        mode = mode,
        forest = forest,
        treeIndex = treeIndex,
        phase = phase,
        currentNode = currentNode,
        path = path.toList(),
        notation = notation.toList(),
        sessionPassedVarIds = sessionPassedVarIds.toSet(),
        skippedOnePlyCount = forest.skippedOnePlyCount,
        filteredBadVarCount = forest.filteredBadVarCount,
        replayingCompletedBranch = replayingCompletedBranch,
        stepWrongCount = stepWrongCount,
        totalWrongCount = totalWrongCount,
        hintCount = hintCount,
        wrongVarIds = wrongVarIds.toSet(),
        hintArrow = hintArrow,
        alreadyPassedMove = alreadyPassedMove,
        cautionNotice = cautionNotice,
        forkJumpBanner = forkJumpBanner,
        lastUserMoveVerdict = lastUserMoveVerdict,
        rewindNonce = rewindNonce,
        canUndoUserMove = findUndoTargetDepth() != null && phase != QuizPhase.LESSON_ALL_PASSED && phase != QuizPhase.GROUP_FINISHED,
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
        lastUserMoveVerdict = null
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
        val nonWarnPool = pool.filter { (mv, child) ->
            val (q, _) = resolveEdgeQuality(tree, node, mv, child)
            !q.isWarning && !child.isPureBadSubtree
        }.ifEmpty {
            pool.filter { !it.value.isPureBadSubtree }.ifEmpty { pool }
        }
        return if (unpassed.isNotEmpty()) {
            nonWarnPool.minWithOrNull(
                compareBy<Map.Entry<Move, QuizNode>> { earliestUnpassedSort(tree, it.value) }
                    .thenBy { it.value.minSortOrder },
            )
        } else {
            nonWarnPool.minByOrNull { it.value.minSortOrder }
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
     * Cycle 4C 单步优先判性规则（`SPEC-CYCLE4C` B.1）：
     * 1. 收集共享边 `(parent -> move -> child)` 的全部活跃变例在第 `parent.ply` 步的 `CourseStepNote.quality`；
     * 2. 若至少 1 条变例标为非警示（`✅/⚔️/⚖️/🧭`），取非坏优解（优先未默/靠前变例的非警示定性）；
     * 3. 若全部共享变例均标为警示（`⚠️/❌`），取最严级别（`❌ > ⚠️`）并取最贴切原声警示注；
     * 4. 仅当全部共享变例 `quality == null`（旧格式测试桩）时，回退至 `child.isPureBadSubtree` / `VariationNature`。
     */
    private fun resolveEdgeQuality(
        tree: LessonQuizTree,
        parent: QuizNode,
        move: Move,
        child: QuizNode,
    ): Pair<StepQuality, CourseStepNote?> {
        val plyIdx = parent.ply
        val candidates = child.subtreeVarIds
            .asSequence()
            .mapNotNull { id -> tree.varById[id]?.let { v -> (tree.sortById[id] ?: Int.MAX_VALUE) to v } }
            .sortedBy { it.first }
            .map { (_, v) ->
                val note = stepNoteFor(v, plyIdx)
                Triple(v, note, note?.quality)
            }
            .toList()

        val withQuality = candidates.filter { it.third != null }
        if (withQuality.isNotEmpty()) {
            val warnOnes = withQuality.filter { it.third!!.isWarning }
            // 若整个子树均为反例/陷阱且至少一条共享变例已标警示，强制取警示级以杜绝正着/反例双卡矛盾
            if (child.isPureBadSubtree && warnOnes.isNotEmpty()) {
                val worst = warnOnes.maxWith(
                    compareBy<Triple<CourseVariation, CourseStepNote?, StepQuality?>>(
                        { it.third!!.severity },
                        { if (it.second?.source == StepNoteSource.ORIGINAL_VOICE) 1 else 0 },
                        { -(tree.sortById[it.first.id] ?: Int.MAX_VALUE) },
                    ),
                )
                return worst.third!! to worst.second
            }
            val goodOnes = withQuality.filter { !it.third!!.isWarning }
            if (goodOnes.isNotEmpty()) {
                val best = goodOnes.minWith(
                    compareBy<Triple<CourseVariation, CourseStepNote?, StepQuality?>>(
                        { it.first.id in sessionPassedVarIds },
                        { it.second?.source != StepNoteSource.ORIGINAL_VOICE },
                        { it.third!!.severity },
                        { tree.sortById[it.first.id] ?: Int.MAX_VALUE },
                    ),
                )
                return best.third!! to best.second
            }
            val worst = warnOnes.maxWith(
                compareBy<Triple<CourseVariation, CourseStepNote?, StepQuality?>>(
                    { it.third!!.severity },
                    { if (it.second?.source == StepNoteSource.ORIGINAL_VOICE) 1 else 0 },
                    { -(tree.sortById[it.first.id] ?: Int.MAX_VALUE) },
                ),
            )
            return worst.third!! to worst.second
        }

        // Legacy / synthetic fixture fallback when quality == null
        val repVar = pickRepresentativeVar(tree, child)
        val note = stepNoteFor(repVar, plyIdx)
        val q = if (child.isPureBadSubtree) {
            val nat = repVar?.let { tree.natureById[it.id] } ?: VariationNature.CAUTION
            if (nat == VariationNature.MISTAKE) StepQuality.MISTAKE else StepQuality.CAUTION
        } else {
            StepQuality.GOOD
        }
        return q to note
    }

    /**
     * 对手走一步（仅在 `OPPONENT_TURN` 调用）。
     * - 确定性优先走未默分支（子树最早未默变例 `sort` 最小），1 步必落叶子或 `USER_TURN`；
     * - **绝不清空 `lastUserMoveVerdict`**，确保用户刚走出的正着/警告评语留存至下一次用户操作。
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

        // 对手踩入反例/陷阱步：零剧透提示棋友走出反击正着（严禁附带 stepNote 剧透后续反击着）
        val (oppQuality, _) = resolveEdgeQuality(tree, parent, oppMove, nextNode)
        if (nextNode.children.isNotEmpty()) {
            if (oppQuality.isWarning) {
                val nature = VariationNature.fromStepQuality(oppQuality)
                cautionNotice = QuizCautionNotice(
                    byUser = false,
                    nature = nature,
                    headline = "对手走出本讲${if (oppQuality == StepQuality.MISTAKE) "反例" else "误区/陷阱"}，请按课程走出反击正着",
                    stepNote = null,
                )
            } else if (!parent.isPureBadSubtree && nextNode.isPureBadSubtree) {
                val repVar = pickRepresentativeVar(tree, nextNode)
                val nature = repVar?.let { tree.natureById[it.id] } ?: VariationNature.CAUTION
                cautionNotice = QuizCautionNotice(
                    byUser = false,
                    nature = nature,
                    headline = "对手走出本讲${if (nature == VariationNature.MISTAKE) "反例" else "误区/陷阱"}，请按课程走出反击正着",
                    stepNote = null,
                )
            }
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
                    lastUserMoveVerdict = null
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
            lastUserMoveVerdict = null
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
        // 4B-P3-1：同步清空 forkJumpBanner，消除双蓝卡堆叠
        if (!hasUnpassed(child) && !replayingCompletedBranch && hasUnpassed(parent)) {
            val remaining = parent.children.values.count { hasUnpassed(it) }
            val attemptedChinese = Notation.toChinese(posBefore, move)
            alreadyPassedMove = move
            hintArrow = null
            forkJumpBanner = null
            phase = QuizPhase.ALREADY_PASSED_PROMPT
            feedback = QuizFeedback.AlreadyPassedBranch(
                attemptedMove = move,
                attemptedChinese = attemptedChinese,
                remainingBranches = remaining,
            )
            return QuizStepResult(snapshot(), isError = false)
        }

        // 3. 命中有效课内着法：顺畅收敛并推进，同时生成单步即时判性 verdict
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

        val (edgeQuality, edgeNote) = resolveEdgeQuality(tree, parent, move, child)
        val wasFork = parent.children.size >= 2

        // 更新单步即时判性（持久留存，不随 440ms 后对手应着而消失）
        lastUserMoveVerdict = UserMoveVerdict(
            ply = path.size + 1,
            move = move,
            chinese = chinese,
            quality = edgeQuality,
            wasFork = wasFork,
            stepNote = edgeNote,
        )

        // 我方主动走出警示步或首次步入纯反例/陷阱子树：绝不判错，同步更新 cautionNotice
        if (edgeQuality.isWarning) {
            val nature = VariationNature.fromStepQuality(edgeQuality)
            val label = if (edgeQuality == StepQuality.MISTAKE) "反例" else "陷阱/误区"
            cautionNotice = QuizCautionNotice(
                byUser = true,
                nature = nature,
                headline = "已步入本讲${label}变招，看对手如何反击",
                stepNote = edgeNote,
            )
        } else if (!parent.isPureBadSubtree && child.isPureBadSubtree) {
            val repVar = pickRepresentativeVar(tree, child)
            val nature = repVar?.let { tree.natureById[it.id] } ?: VariationNature.CAUTION
            val label = if (nature == VariationNature.MISTAKE) "反例" else "陷阱/误区"
            cautionNotice = QuizCautionNotice(
                byUser = true,
                nature = nature,
                headline = "已步入本讲${label}变招，看对手如何反击",
                stepNote = edgeNote ?: stepNoteFor(repVar, parent.ply),
            )
        } else {
            // 走出非警示步时清除旧的对手/己方警示条
            cautionNotice = null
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
            val note = edgeNote ?: stepNoteFor(completedVars.firstOrNull(), parent.ply)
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

    /** 求提示：仅画 1 条推荐未默分支箭头（优先非警示/非反例分支），不计错。 */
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
     * Cycle 4C 无损悔一步（工具栏「悔一步」& 警告卡「悔一步改走正着」）：
     * - 绝不扣减 `sessionPassedVarIds`，绝不增加 `totalWrongCount`/`stepWrongCount`；
     * - 若当前在 `OPPONENT_TURN`（我方刚落子、对手尚未应着）退 1 步直回我方局面；
     * - 否则退回最近一个属于 `userSide` 落子的祖先节点（通常 2 步，正好回到踩陷阱前那一手）。
     */
    fun undoLastUserMove(): QuizStepResult {
        val targetDepth = findUndoTargetDepth() ?: return QuizStepResult(snapshot())
        return rewindInternal(targetDepth)
    }

    /**
     * Cycle 4C 步数条点击任意历史步无损回退（`0 <= targetPly < path.size`，不可前跳，0 剧透）：
     * - 绝不扣减 `sessionPassedVarIds` 或增加错误数；
     * - 递增 `rewindNonce` 以令 UI 安全取消未落地的对手自动应着协程。
     */
    fun rewindToPly(targetPly: Int): QuizStepResult {
        if (targetPly < 0 || targetPly >= path.size) return QuizStepResult(snapshot())
        return rewindInternal(targetPly)
    }

    private fun rewindInternal(targetDepth: Int): QuizStepResult {
        if (targetDepth < 0 || targetDepth >= nodeStack.size) return QuizStepResult(snapshot())
        while (nodeStack.size > targetDepth + 1) nodeStack.removeAt(nodeStack.lastIndex)
        while (path.size > targetDepth) path.removeAt(path.lastIndex)
        while (notation.size > targetDepth) notation.removeAt(notation.lastIndex)

        replayingCompletedBranch = false
        stepWrongCount = 0
        hintArrow = null
        alreadyPassedMove = null
        cautionNotice = null
        forkJumpBanner = null
        lastUserMoveVerdict = null
        feedback = QuizFeedback.None
        lastMatchedVars = emptyList()
        rewindNonce++

        phase = if (currentNode.sideToMove == userSide) QuizPhase.USER_TURN else QuizPhase.OPPONENT_TURN
        return QuizStepResult(snapshot())
    }

    /**
     * Cycle 4C（`4B-P3-2`）：单变默写命中兄弟变招后无缝切入全讲全局默写并恢复已走前缀。
     * 沿当前树根节点校验推进至目标局面，并触发最后一步的即时性质判性。
     */
    fun restorePrefix(moves: List<Move>): QuizStepResult {
        val tree = currentTreeOrNull ?: return QuizStepResult(snapshot())
        initCurrentTree()
        rewindNonce++
        if (moves.isEmpty()) return QuizStepResult(snapshot())

        val newlyPassed = ArrayList<String>()
        var lastUserParent: QuizNode? = null
        var lastUserMove: Move? = null
        var lastUserChild: QuizNode? = null
        var lastUserChinese: String? = null
        var lastUserPly = 0

        for (mv in moves) {
            val parent = currentNode
            val child = parent.children[mv] ?: break
            val posBefore = Fen.parse(parent.fen, strict = false)
            val ch = Notation.toChinese(posBefore, mv)
            val moverWasUser = parent.sideToMove == userSide
            path.add(mv)
            notation.add(ch)
            nodeStack.add(child)

            for (id in child.terminalVarIds) {
                if (sessionPassedVarIds.add(id)) newlyPassed += id
            }
            if (child.terminalVarIds.isNotEmpty()) {
                lastMatchedVars = child.terminalVarIds.mapNotNull { tree.varById[it] }
            }
            if (moverWasUser) {
                lastUserParent = parent
                lastUserMove = mv
                lastUserChild = child
                lastUserChinese = ch
                lastUserPly = path.size
            }
        }

        // 若最后推进的步属于我方（或前缀中包含我方最后落子），生成即时判性 verdict
        if (lastUserParent != null && lastUserMove != null && lastUserChild != null && lastUserChinese != null) {
            val (q, note) = resolveEdgeQuality(tree, lastUserParent, lastUserMove, lastUserChild)
            lastUserMoveVerdict = UserMoveVerdict(
                ply = lastUserPly,
                move = lastUserMove,
                chinese = lastUserChinese,
                quality = q,
                wasFork = lastUserParent.children.size >= 2,
                stepNote = note,
            )
            if (q.isWarning) {
                cautionNotice = QuizCautionNotice(
                    byUser = true,
                    nature = VariationNature.fromStepQuality(q),
                    headline = "已步入本讲${if (q == StepQuality.MISTAKE) "反例" else "陷阱/误区"}变招，看对手如何反击",
                    stepNote = note,
                )
            }
        }

        val cur = currentNode
        val shouldFinishHere = cur.children.isEmpty() ||
            (cur.terminalVarIds.isNotEmpty() && !hasUnpassed(cur))
        if (shouldFinishHere) {
            val completedVars = cur.terminalVarIds.mapNotNull { tree.varById[it] }.ifEmpty {
                pickRepresentativeVar(tree, cur)?.let(::listOf).orEmpty()
            }
            feedback = QuizFeedback.VariationCompleted(
                variations = completedVars,
                wasReplay = false,
                endedByOpponentMoveChinese = if (lastUserPly < path.size) notation.lastOrNull() else null,
                lastMoveNote = stepNoteFor(completedVars.firstOrNull(), (path.size - 1).coerceAtLeast(0)),
            )
            phase = resolveTerminalPhase(tree)
        } else {
            phase = if (cur.sideToMove == userSide) QuizPhase.USER_TURN else QuizPhase.OPPONENT_TURN
        }
        return QuizStepResult(snapshot(), newlyPassedVarIds = newlyPassed, moved = path.lastOrNull())
    }

    /** 导出未完进度断点（仅在 `0 < passedCount < totalTestableCount` 时返回非空）。 */
    fun exportCheckpoint(lessonId: String, elapsedMs: Long, nowMs: Long): TreeQuizCheckpoint? {
        if (sessionPassedVarIds.isEmpty() || sessionPassedVarIds.size >= forest.totalTestableCount) return null
        return TreeQuizCheckpoint(
            lessonId = lessonId,
            side = userSide,
            mode = mode,
            passedVarIds = sessionPassedVarIds.toList(),
            wrongVarIds = wrongVarIds.toList(),
            totalWrongCount = totalWrongCount,
            hintCount = hintCount,
            pathUci = path.map { it.uci },
            treeIndex = treeIndex,
            elapsedMs = elapsedMs.coerceAtLeast(0L),
            updatedAtMs = nowMs,
        )
    }

    /**
     * 恢复未完断点（`SPEC-CYCLE4C` B.5）：
     * - 校验断点全部 `passedVarIds` 在当前森林中均仍有效且尚未全部通关；
     * - 若保存时的 `pathUci` 位于叶节点或无未默后代，自动执行 [jumpToNextUnfinishedFork] 直达下个分叉口。
     */
    fun restoreCheckpoint(cp: TreeQuizCheckpoint): Boolean {
        if (cp.side != userSide || cp.mode != mode) return false
        val allTestableIds = forest.trees.flatMap { it.testableVars }.map { it.id }.toSet()
        if (cp.passedVarIds.isEmpty() || !cp.passedVarIds.all { it in allTestableIds }) return false
        if (cp.passedVarIds.size >= allTestableIds.size) return false

        sessionPassedVarIds.clear()
        sessionPassedVarIds.addAll(cp.passedVarIds)
        wrongVarIds.clear()
        wrongVarIds.addAll(cp.wrongVarIds.filter { it in allTestableIds })
        totalWrongCount = cp.totalWrongCount.coerceAtLeast(0)
        hintCount = cp.hintCount.coerceAtLeast(0)
        treeIndex = cp.treeIndex.coerceIn(0, (forest.trees.lastIndex).coerceAtLeast(0))
        initCurrentTree()

        // 若保存时的 treeIndex 已全通，前移到第一个仍有未默变例的树
        while (treeIndex < forest.trees.lastIndex && !hasUnpassed(currentTreeOrNull!!.root)) {
            treeIndex++
            initCurrentTree()
        }

        // 沿保存的 pathUci 推进
        for (uci in cp.pathUci) {
            val mv = Move.parseOrNull(uci) ?: break
            val parent = currentNode
            val child = parent.children[mv] ?: break
            val posBefore = Fen.parse(parent.fen, strict = false)
            path.add(mv)
            notation.add(Notation.toChinese(posBefore, mv))
            nodeStack.add(child)
        }

        rewindNonce++
        if (currentNode.children.isEmpty() || !hasUnpassed(currentNode)) {
            jumpToNextUnfinishedFork()
        } else {
            phase = if (currentNode.sideToMove == userSide) QuizPhase.USER_TURN else QuizPhase.OPPONENT_TURN
        }
        return true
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
        lastUserMoveVerdict = null
        feedback = QuizFeedback.None
        lastMatchedVars = emptyList()
        rewindNonce++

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
        rewindNonce++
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
        rewindNonce++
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

        /**
         * Cycle 4C 「只考我方正着」执方精确过滤规则（`SPEC-CYCLE4C` B.2）：
         * 保留变例 [variation] 当且仅当：
         * 1. [hasMoveForSide] 为 true；
         * 2. 该变例中所有属于 [userSide] 的步均未标为 `⚠️` 或 `❌`（若单步均无 quality 编码，则回退至执方感知 `VariationNature.parseForSide`）。
         * 由此：对手踩陷阱、我方走出精准反杀的实战必考线 100% 保留！
         */
        fun isUserGoodVariation(variation: CourseVariation, userSide: Side): Boolean {
            if (!hasMoveForSide(variation, userSide)) return false
            val pos = Fen.parse(variation.line.startFen, strict = false)
            var sawTaggedUserPly = false
            for ((idx, m) in variation.line.moves.withIndex()) {
                if (!pos.isLegal(m)) break
                if (pos.sideToMove == userSide) {
                    val q = CourseStepNote.parse(variation.line.comments.getOrNull(idx))?.quality
                    if (q != null) {
                        sawTaggedUserPly = true
                        if (q.isWarning) return false
                    }
                }
                pos.makeMove(m)
            }
            if (sawTaggedUserPly) return true
            return !isBadNature(VariationNature.parseForSide(variation.explanation, userSide))
        }

        /** 统计本讲指定执方与模式的可考变例数与跳过的单步演示数（默认 `ALL` 保持向后兼容）。 */
        fun countTestable(
            lessonVars: List<CourseVariation>,
            userSide: Side,
            mode: TreeQuizMode = TreeQuizMode.ALL,
        ): Pair<Int, Int> {
            val sideTestable = lessonVars.filter { hasMoveForSide(it, userSide) }
            val skippedOnePly = lessonVars.size - sideTestable.size
            val testable = when (mode) {
                TreeQuizMode.ALL -> sideTestable.size
                TreeQuizMode.USER_GOOD_ONLY -> sideTestable.count { isUserGoodVariation(it, userSide) }
            }
            return testable to skippedOnePly
        }

        /** 统计本讲指定执方「只考我方正着」模式下的可考变招数（供选边弹窗与 0 条兜底使用）。 */
        fun countGoodOnly(lessonVars: List<CourseVariation>, userSide: Side): Int =
            lessonVars.count { isUserGoodVariation(it, userSide) }

        /** 推断本讲默认建议执方（按多数变例 `userSide` 决定，平局取红方）。 */
        fun defaultQuizSide(lessonVars: List<CourseVariation>): Side {
            val redCount = lessonVars.count { it.line.userSide == Side.RED }
            val blackCount = lessonVars.count { it.line.userSide == Side.BLACK }
            return if (blackCount > redCount) Side.BLACK else Side.RED
        }

        /** 100% 零剧透顶栏标题（绝不含变例名、招法名或性质徽标）。 */
        fun formatQuizHeaderTitle(lesson: CourseLesson, userSide: Side): String =
            "第${lesson.number}讲 · 全讲默写"

        /** 100% 零剧透顶栏副标题（绝不含变例名、招法名或性质徽标）。 */
        fun formatQuizHeaderSubtitle(
            passedCount: Int,
            totalTestableCount: Int,
            skippedOnePlyCount: Int = 0,
            groupIndex: Int = 0,
            groupCount: Int = 1,
            mode: TreeQuizMode = TreeQuizMode.ALL,
        ): String = buildString {
            if (mode == TreeQuizMode.USER_GOOD_ONLY) append("只考正着 · ")
            append("本轮 $passedCount/$totalTestableCount 变")
            if (skippedOnePlyCount > 0) append(" · 已略 ${skippedOnePlyCount} 条红方单步")
            if (groupCount > 1) append(" · 第 ${groupIndex + 1}/$groupCount 组")
        }

        /**
         * 构建顶栏 `k/N ▾` 零剧透「本轮通关清单」数据：
         * - 已默通变招完整展示标题、执方性质徽标与状态；
         * - 未默通变招严格打码，不传出 `CourseVariation` 与 `VariationNature`，从根源杜绝任何剧透。
         */
        fun buildChecklistEntries(snap: TreeQuizSnapshot): List<QuizChecklistEntry> {
            val allVars = snap.forest.trees.flatMap { it.testableVars }
            val passedVars = allVars.filter { it.id in snap.sessionPassedVarIds }
            val unpassedCount = (allVars.size - passedVars.size).coerceAtLeast(0)
            val out = ArrayList<QuizChecklistEntry>(allVars.size)
            passedVars.forEachIndexed { idx, v ->
                out += QuizChecklistEntry(
                    displayNumber = idx + 1,
                    isPassed = true,
                    hadWrong = v.id in snap.wrongVarIds,
                    variation = v,
                    sideNature = VariationNature.parseForSide(v.explanation, snap.userSide),
                )
            }
            for (k in 1..unpassedCount) {
                out += QuizChecklistEntry(
                    displayNumber = passedVars.size + k,
                    isPassed = false,
                    hadWrong = false,
                    variation = null,
                    sideNature = null,
                )
            }
            return out
        }

        /**
         * 单变默写防误判辅助（`SkeletonSprintPane` 课内单变模式调用）：
         * 检查用户在当前前缀 [playedPrefix] 下走出的合法着法 [attemptedMove]，是否命中同讲其他有效兄弟变招。
         */
        fun findSiblingVariationMatch(
            currentVar: CourseVariation?,
            lessonVars: List<CourseVariation>,
            playedPrefix: List<Move>,
            attemptedMove: Move,
        ): CourseVariation? = findSiblingVariationMatchDetail(currentVar, lessonVars, playedPrefix, attemptedMove)?.variation

        /**
         * Cycle 4C 升级版单变兄弟变招匹配：同步返回该兄弟着法的单步 [StepQuality] 与原声 [CourseStepNote]，
         * 供 `SkeletonSprintPane` 直观提示「是本讲另一路变招（✅ 正着 / ⚠️ 误区·陷阱），不计错」。
         */
        fun findSiblingVariationMatchDetail(
            currentVar: CourseVariation?,
            lessonVars: List<CourseVariation>,
            playedPrefix: List<Move>,
            attemptedMove: Move,
        ): SiblingMatchResult? {
            if (currentVar == null || lessonVars.size <= 1) return null
            val ply = playedPrefix.size
            val expected = currentVar.line.moves.getOrNull(ply)
            if (attemptedMove == expected) return null
            val fen = currentVar.line.startFen
            val matches = lessonVars
                .asSequence()
                .filter { v ->
                    v.id != currentVar.id &&
                        v.line.startFen == fen &&
                        v.line.moves.size > ply &&
                        v.line.moves[ply] == attemptedMove &&
                        (0 until ply).all { i -> v.line.moves[i] == playedPrefix[i] }
                }
                .sortedBy { it.sort }
                .toList()
            if (matches.isEmpty()) return null

            val pos = Fen.parse(fen, strict = false)
            for (m in playedPrefix) {
                if (!pos.isLegal(m)) break
                pos.makeMove(m)
            }
            val moverSide = pos.sideToMove

            val annotated = matches.map { v ->
                val note = CourseStepNote.parse(v.line.comments.getOrNull(ply))
                Triple(v, note, note?.quality)
            }
            val withQ = annotated.filter { it.third != null }
            if (withQ.isNotEmpty()) {
                val good = withQ.filter { !it.third!!.isWarning }
                val picked = if (good.isNotEmpty()) {
                    good.minWith(compareBy({ it.third!!.severity }, { it.first.sort }))
                } else {
                    withQ.maxWith(compareBy({ it.third!!.severity }, { -it.first.sort }))
                }
                return SiblingMatchResult(picked.first, picked.third!!, picked.second)
            }
            val first = matches.first()
            val note = CourseStepNote.parse(first.line.comments.getOrNull(ply))
            val nat = VariationNature.parseForSide(first.explanation, moverSide)
            val fallbackQ = when (nat) {
                VariationNature.MISTAKE -> StepQuality.MISTAKE
                VariationNature.CAUTION -> StepQuality.CAUTION
                VariationNature.SHARP -> StepQuality.SHARP
                VariationNature.BALANCED -> StepQuality.BALANCED
                VariationNature.PRINCIPLE -> StepQuality.PRINCIPLE
                else -> StepQuality.GOOD
            }
            return SiblingMatchResult(first, fallbackQ, note)
        }

        /** 按 `startFen` 分组并过滤本方可考变招（支持 `ALL` 与 `USER_GOOD_ONLY`），构建不可变 [QuizForest]。 */
        fun buildForest(
            allLessonVars: List<CourseVariation>,
            userSide: Side,
            mode: TreeQuizMode = TreeQuizMode.ALL,
        ): QuizForest {
            val ordered = allLessonVars.sortedBy { it.sort }
            val sideTestable = ordered.filter { hasMoveForSide(it, userSide) }
            val skipped = ordered.size - sideTestable.size
            val testable = when (mode) {
                TreeQuizMode.ALL -> sideTestable
                TreeQuizMode.USER_GOOD_ONLY -> sideTestable.filter { isUserGoodVariation(it, userSide) }
            }
            val filteredBad = sideTestable.size - testable.size
            if (testable.isEmpty()) {
                return QuizForest(
                    trees = emptyList(),
                    totalTestableCount = 0,
                    skippedOnePlyCount = skipped,
                    filteredBadVarCount = filteredBad,
                )
            }
            val grouped = testable.groupBy { it.line.startFen }
            val trees = grouped.map { (startFen, groupVars) -> buildSingleTree(startFen, groupVars, userSide) }
            return QuizForest(
                trees = trees,
                totalTestableCount = testable.size,
                skippedOnePlyCount = skipped,
                filteredBadVarCount = filteredBad,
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

        private fun buildSingleTree(
            startFen: String,
            groupVars: List<CourseVariation>,
            userSide: Side,
        ): LessonQuizTree {
            val sorted = groupVars.sortedBy { it.sort }
            val varById = sorted.associateBy { it.id }
            val natureById = sorted.associate { it.id to VariationNature.parseForSide(it.explanation, userSide) }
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
