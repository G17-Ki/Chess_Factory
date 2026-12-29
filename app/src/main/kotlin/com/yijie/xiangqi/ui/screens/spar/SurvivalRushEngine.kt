package com.yijie.xiangqi.ui.screens.spar

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Puzzle
import com.yijie.xiangqi.data.knowledge.PuzzleKinds
import com.yijie.xiangqi.data.knowledge.Trap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** 连杀排雷节奏档位（DEC-010 选项 A：默认 5 分钟标准，1 行胶囊可切 3 分快闪 / 无限时 3 命）。 */
enum class SurvivalPreset(
    val id: String,
    val label: String,
    val shortLabel: String,
    /** 初始倒计时秒数；null 表示无限时 3 命模式。 */
    val initialTimeSec: Int?,
) {
    BLITZ_3M("blitz3m", "3分快闪", "3分快闪", 180),
    STANDARD_5M("std5m", "5分标准", "5分标准", 300),
    ENDLESS_3LIVES("endless", "无限时3命", "无限3命", null);

    val isTimed: Boolean get() = initialTimeSec != null
}

/** 连杀排雷题池主题。 */
enum class SurvivalTheme(val id: String, val label: String, val blurb: String) {
    MIXED("mixed", "综合排雷", "杀法 + 战术 + 抓失误 + 飞刀"),
    MATE_ONLY("mate", "纯杀法冲刺", "连将绝杀专注冲分"),
    TRAP_ONLY("trap", "飞刀排雷", "反杀痛击与识破躲坑交错"),
}

/** 6 阶新中式朱砂称号方印。 */
data class SurvivalTitle(val name: String, val minSolved: Int, val blurb: String) {
    companion object {
        val TIERS = listOf(
            SurvivalTitle("弈林绝尘", 40, "算度如神，四十连斩罕逢敌手"),
            SurvivalTitle("杀法宗师", 30, "杀招凌厉，深水多步杀手到擒来"),
            SurvivalTitle("连营破阵", 22, "破阵如破竹，中局嗅觉已达高段"),
            SurvivalTitle("快刀斩麻", 15, "稳准狠连破组合，算力手感火热"),
            SurvivalTitle("崭露头角", 8, "渐入佳境，已摸到组合杀门槛"),
            SurvivalTitle("初试锋芒", 0, "热身开刃，再冲一局刷新连杀纪录"),
        )

        fun forSolved(solved: Int): SurvivalTitle = TIERS.first { solved >= it.minSolved }
    }
}

enum class SurvivalItemKind { PUZZLE, TRAP_REFUTE, TRAP_SAFE }

/** 连杀排雷单题（零引擎 `<1ms` 规则判定，50% 随机左右镜像扩展至等效 2,472 题）。 */
data class SurvivalItem(
    val uid: String,
    val sourceId: Long,
    val kind: SurvivalItemKind,
    val fen: String,
    val solverSide: Side,
    /** 从 [fen] 起算的完整参考解（偶数下标为解题方，奇数下标为对方自动应着）。 */
    val solution: List<Move>,
    val rating: Int,
    val title: String,
    val subtitle: String,
    val explanation: String,
    val mirrored: Boolean,
    val mate: Int? = null,
    val cpDrop: Int = 0,
) {
    val solverMovesCount: Int get() = (solution.size + 1) / 2
}

/** 本局绊脚石（最多 3 道，对应 3 条命的失误现场，支持结算页逐步复盘与一键收进 FSRS 复仇错题）。 */
data class SurvivalMiss(
    val item: SurvivalItem,
    val failStep: Int,
    val fenAtFail: String,
    val wrongMove: Move,
    val expectedMove: Move,
    val wrongChinese: String,
    val expectedChinese: String,
)

/** 本局攻克的最高评分瞬间（供新中式连杀战报分享图定格棋盘）。 */
data class SurvivalHighlight(
    val item: SurvivalItem,
    val beforeFen: String,
    val afterFen: String,
    val winningMove: Move,
)

enum class SurvivalPhase {
    /** 尚未开始 / 等待加载题池。 */
    IDLE,
    /** 首题就绪，等待棋友走出第一手（此时钟表严格暂停冻结，不偷跑毫秒）。 */
    WAITING_FIRST_MOVE,
    /** 实战读秒中（唯一允许计时器走表的阶段）。 */
    PLAYING,
    /** 对方 220ms 自动应着期间（钟表严格冻结）。 */
    OPPONENT_AUTO_MOVE,
    /** 答错后 0.65s 红箭头提示期间（钟表严格冻结）。 */
    WRONG_FEEDBACK,
    /** 刚解完一题的 220ms 过渡反馈期间（钟表严格冻结）。 */
    SOLVED_TRANSITION,
    /** 挑战结束，展示结算页与战报分享图。 */
    FINISHED,
}

enum class SurvivalEndReason(val label: String) {
    TIME_UP("时间到"),
    OUT_OF_LIVES("三命耗尽"),
    POOL_EXHAUSTED("题池通关"),
    QUIT("已结算"),
}

/** 连杀排雷纯不可变状态快照（可 100% 在 JVM 直接单测停表冻结、加时扣命与镜像合法性）。 */
data class SurvivalRushState(
    val preset: SurvivalPreset = SurvivalPreset.STANDARD_5M,
    val theme: SurvivalTheme = SurvivalTheme.MIXED,
    val phase: SurvivalPhase = SurvivalPhase.IDLE,
    val lives: Int = MAX_LIVES,
    val maxLives: Int = MAX_LIVES,
    val remainingMs: Long = (SurvivalPreset.STANDARD_5M.initialTimeSec ?: 0) * 1000L,
    val solvedCount: Int = 0,
    val attemptedCount: Int = 0,
    val streak: Int = 0,
    val maxStreak: Int = 0,
    val totalSolverMoves: Int = 0,
    val correctSolverMoves: Int = 0,
    val currentItem: SurvivalItem? = null,
    val currentFen: String = Position.START_FEN,
    val currentStep: Int = 0,
    val lastMove: Move? = null,
    val wrongMove: Move? = null,
    val expectedMove: Move? = null,
    val lastTimeDeltaSec: Int = 0,
    val timeDeltaSeq: Int = 0,
    val misses: List<SurvivalMiss> = emptyList(),
    val bestHighlight: SurvivalHighlight? = null,
    val endReason: SurvivalEndReason? = null,
    val previousBest: Int = 0,
    val isNewRecord: Boolean = false,
) {
    /**
     * 公平停表红线：
     * 首步落子前（WAITING_FIRST_MOVE）、对手 220ms 自动应着（OPPONENT_AUTO_MOVE）、
     * 答错 0.65s 红箭头提示（WRONG_FEEDBACK）、切题过渡（SOLVED_TRANSITION）一律严格冻结！
     */
    val clockRunning: Boolean
        get() = phase == SurvivalPhase.PLAYING && preset.isTimed

    val canUserMove: Boolean
        get() = (phase == SurvivalPhase.WAITING_FIRST_MOVE || phase == SurvivalPhase.PLAYING) && currentItem != null

    /** 当前界面展示题号：在 0.65s 误着反馈 / 0.22s 过题闪烁期间保持当前题号，切到下一题后再递增。 */
    val displayQuestionNumber: Int
        get() = when (phase) {
            SurvivalPhase.WRONG_FEEDBACK, SurvivalPhase.SOLVED_TRANSITION -> attemptedCount.coerceAtLeast(1)
            else -> attemptedCount + 1
        }

    val accuracyPct: Int
        get() = if (totalSolverMoves <= 0) 100 else ((correctSolverMoves * 100.0) / totalSolverMoves).roundToInt().coerceIn(0, 100)

    val titleTier: SurvivalTitle
        get() = SurvivalTitle.forSolved(solvedCount)

    val recordKey: String
        get() = recordKey(preset, theme)

    companion object {
        const val MAX_LIVES = 3
        const val WRONG_TIME_PENALTY_SEC = 5
        const val OPPONENT_REPLY_DELAY_MS = 220L
        const val WRONG_FEEDBACK_DELAY_MS = 650L
        const val SOLVED_TRANSITION_DELAY_MS = 220L

        fun recordKey(preset: SurvivalPreset, theme: SurvivalTheme): String = "${preset.id}:${theme.id}"

        /**
         * 象棋校准连击加时（按连续走对步数计）：
         * 5 连击 +8s，12 连击 +12s，20 连击 +15s，此后每 +10 连击 +15s。
         */
        fun streakBonusSec(newStreak: Int): Int = when {
            newStreak == 5 -> 8
            newStreak == 12 -> 12
            newStreak == 20 -> 15
            newStreak > 20 && (newStreak - 20) % 10 == 0 -> 15
            else -> 0
        }

        /** 4 阶早进高潮难度曲线（0-indexed 题号）。 */
        fun targetRatingRange(questionIndex: Int): IntRange = when {
            questionIndex < 5 -> 1000..1249
            questionIndex < 14 -> 1250..1499
            questionIndex < 24 -> 1500..1749
            else -> 1750..2800
        }
    }
}

/** 走子判定反馈事件（驱动界面音效与触感）。 */
enum class SurvivalMoveFeedback {
    IGNORED,
    CORRECT_STEP,
    CORRECT_STEP_WITH_BONUS,
    ITEM_SOLVED,
    ITEM_SOLVED_WITH_BONUS,
    WRONG,
}

/**
 * 连杀排雷纯规则题池构建器与状态推进引擎：
 * - 100% 确定性规则校验，0 次引擎调用，单步判定 < 1ms；
 * - 严格不修改用户战术等级分 `puzzleRating`。
 */
object SurvivalRushEngine {

    /** `puzzles.mate` 字段本身即以“步”为单位（如 mate=2 为 2 步杀，sol_plies=3），切勿再除 2。 */
    fun formatMateSteps(mate: Int?): String? = mate?.takeIf { it > 0 }?.let { "${it}步杀" }

    /** 过滤内部题库编号（如 E184 / A172 / K057 / 0001），无中文字符的编号一律转易读中文战术标签。 */
    private fun cleanPuzzleTitle(raw: String, tagHint: String, kindName: String): String {
        val t = raw.trim()
        val hasCjk = t.any { it in '\u4E00'..'\u9FFF' }
        return if (hasCjk) t else tagHint.ifBlank { "${kindName}精选" }
    }

    /**
     * 从知识库原始题库 + 飞刀库组装指定主题的无歧义题池：
     * - 题目仅保留 `mate != null || gapCp >= 200`（1,002 道无歧义题，防多解争议）；
     * - 飞刀仅保留 `cpDrop >= 450`（234 把 3~5 星高伤飞刀），每把派生反杀痛击与安全躲坑（若 `safeMove` 合法）。
     */
    fun buildBasePool(
        puzzles: List<Puzzle>,
        traps: List<Trap>,
        theme: SurvivalTheme,
    ): List<SurvivalItem> {
        val out = ArrayList<SurvivalItem>(puzzles.size + traps.size * 2)

        if (theme == SurvivalTheme.MIXED || theme == SurvivalTheme.MATE_ONLY) {
            for (p in puzzles) {
                if (p.solution.isEmpty()) continue
                if (p.mate == null && p.gapCp < 200) continue
                if (theme == SurvivalTheme.MATE_ONLY && p.kind != PuzzleKinds.MATE && p.mate == null) continue
                val startPos = runCatching { Fen.parse(p.fen, strict = false) }.getOrNull() ?: continue
                if (!isSolutionLegal(startPos, p.solution)) continue
                val kindName = when (p.kind) {
                    PuzzleKinds.MATE -> formatMateSteps(p.mate) ?: "杀法"
                    PuzzleKinds.TACTIC -> "战术组合"
                    PuzzleKinds.PUNISH -> "抓失误"
                    else -> "中局"
                }
                val tagHint = p.themes.take(2).joinToString(" · ")
                val cleanTitle = cleanPuzzleTitle(p.title, tagHint, kindName)
                out += SurvivalItem(
                    uid = "p:${p.id}",
                    sourceId = p.id,
                    kind = SurvivalItemKind.PUZZLE,
                    fen = Fen.format(startPos),
                    solverSide = startPos.sideToMove,
                    solution = p.solution,
                    rating = p.rating,
                    title = cleanTitle,
                    subtitle = if (tagHint.isNotBlank()) "$kindName · $tagHint" else kindName,
                    explanation = p.explanation,
                    mirrored = false,
                    mate = p.mate,
                    cpDrop = p.gapCp,
                )
            }
        }

        if (theme == SurvivalTheme.MIXED || theme == SurvivalTheme.TRAP_ONLY) {
            for (t in traps) {
                if (t.cpDrop < 450) continue
                val setupPos = runCatching { Fen.parse(t.setupFen, strict = false) }.getOrNull() ?: continue
                if (!setupPos.isLegal(t.bait)) continue
                val afterBait = setupPos.copy().also { it.makeMove(t.bait) }
                val trapRating = estimateTrapRating(t, spreadAcrossAllBands = (theme == SurvivalTheme.TRAP_ONLY))

                if (afterBait.isLegal(t.refutation)) {
                    val baitCn = runCatching { Notation.toChinese(setupPos, t.bait) }.getOrNull()
                    out += SurvivalItem(
                        uid = "tr:${t.id}",
                        sourceId = t.id,
                        kind = SurvivalItemKind.TRAP_REFUTE,
                        fen = Fen.format(afterBait),
                        solverSide = afterBait.sideToMove,
                        solution = listOf(t.refutation),
                        rating = trapRating,
                        title = "反杀飞刀 · ${t.name}",
                        subtitle = if (baitCn != null) "对手误走「$baitCn」，一招痛击" else "对手中计，一招痛击",
                        explanation = t.explanation,
                        mirrored = false,
                        cpDrop = t.cpDrop,
                    )
                }

                val safe = t.safeMove
                if (safe != null && setupPos.isLegal(safe) && safe != t.bait) {
                    out += SurvivalItem(
                        uid = "ts:${t.id}",
                        sourceId = t.id,
                        kind = SurvivalItemKind.TRAP_SAFE,
                        fen = Fen.format(setupPos),
                        solverSide = setupPos.sideToMove,
                        solution = listOf(safe),
                        rating = (trapRating + 60).coerceAtMost(1900),
                        title = "排雷躲坑 · ${t.name}",
                        subtitle = "识破对手暗伏飞刀，走出稳健正招",
                        explanation = t.explanation,
                        mirrored = false,
                        cpDrop = t.cpDrop,
                    )
                }
            }
        }

        return out
    }

    /** 50% 随机左右镜像变换，保持规则 100% 合法。 */
    fun maybeMirror(item: SurvivalItem, mirror: Boolean): SurvivalItem {
        if (!mirror) return item
        val pos = runCatching { Fen.parse(item.fen, strict = false) }.getOrNull() ?: return item
        val mirroredPos = pos.mirrored()
        val mirroredSol = item.solution.map { it.mirror() }
        if (!isSolutionLegal(mirroredPos, mirroredSol)) return item
        return item.copy(
            fen = Fen.format(mirroredPos),
            solverSide = mirroredPos.sideToMove,
            solution = mirroredSol,
            mirrored = true,
        )
    }

    /**
     * 按 4 阶难度曲线选取下一题：
     * - `Q1..5` (1000–1249)、`Q6..14` (1250–1499)、`Q15..24` (1500–1749)、`Q25+` (1750+)；
     * - 综合排雷前 14 题自然混入 ~25% 高伤飞刀；
     * - 档位题池耗尽时动态向邻近区间平滑扩宽，绝不断档。
     */
    fun pickNextItem(
        pool: List<SurvivalItem>,
        usedUids: Set<String>,
        questionIndex: Int,
        theme: SurvivalTheme,
        random: Random = Random.Default,
    ): SurvivalItem? {
        val remaining = pool.filter { it.uid !in usedUids }
        if (remaining.isEmpty()) return null

        val preferTrap = theme == SurvivalTheme.MIXED &&
            questionIndex < 16 &&
            (questionIndex % 4 == 2) &&
            remaining.any { it.kind != SurvivalItemKind.PUZZLE }

        val target = SurvivalRushState.targetRatingRange(questionIndex)
        val center = (target.first + target.last) / 2

        val primarySet = if (preferTrap) {
            remaining.filter { it.kind != SurvivalItemKind.PUZZLE }
        } else if (theme == SurvivalTheme.MIXED && questionIndex >= 14) {
            // 第 15 题起优先进入真多步组合硬仗
            remaining.filter { it.kind == SurvivalItemKind.PUZZLE }.ifEmpty { remaining }
        } else {
            remaining
        }

        val inBand = primarySet.filter { it.rating in target }
        val pickedBase = when {
            inBand.isNotEmpty() -> inBand[random.nextInt(inBand.size)]
            else -> {
                // 动态扩宽区间（按距离目标档位中心最近的前 16 题随机抽）
                val sorted = primarySet.sortedBy { abs(it.rating - center) }
                val cap = minOf(16, sorted.size)
                sorted[random.nextInt(cap)]
            }
        }
        return maybeMirror(pickedBase, mirror = random.nextBoolean())
    }

    /** 初始化一局新挑战（进入 WAITING_FIRST_MOVE，钟表冻结直到首手落子）。 */
    fun startSession(
        preset: SurvivalPreset,
        theme: SurvivalTheme,
        firstItem: SurvivalItem?,
        previousBest: Int = 0,
    ): SurvivalRushState {
        val initMs = (preset.initialTimeSec ?: 0) * 1000L
        if (firstItem == null) {
            return SurvivalRushState(
                preset = preset,
                theme = theme,
                phase = SurvivalPhase.IDLE,
                remainingMs = initMs,
                previousBest = previousBest,
            )
        }
        return SurvivalRushState(
            preset = preset,
            theme = theme,
            phase = SurvivalPhase.WAITING_FIRST_MOVE,
            lives = SurvivalRushState.MAX_LIVES,
            maxLives = SurvivalRushState.MAX_LIVES,
            remainingMs = initMs,
            currentItem = firstItem,
            currentFen = firstItem.fen,
            currentStep = 0,
            previousBest = previousBest,
        )
    }

    /**
     * 计时器滴答：仅在 [SurvivalRushState.clockRunning] 为 true 时扣减毫秒。
     * 首步前、对手自动应着、答错红箭头、切题过渡期严格返回原状态（0ms 流失）。
     */
    fun tick(state: SurvivalRushState, deltaMs: Long): SurvivalRushState {
        if (!state.clockRunning || deltaMs <= 0L) return state
        val nextMs = (state.remainingMs - deltaMs).coerceAtLeast(0L)
        if (nextMs == 0L) {
            return state.copy(
                remainingMs = 0L,
                phase = SurvivalPhase.FINISHED,
                endReason = SurvivalEndReason.TIME_UP,
            )
        }
        return state.copy(remainingMs = nextMs)
    }

    /**
     * 提交棋友走子（<1ms 纯规则判定，零引擎延迟）：
     * - 走对参考着法或直接将死/困毙对方即判定通过；
     * - 走错则连击归零、扣 1 命、计时档扣 5 秒、进入 0.65s 红箭头停表提示并记录绊脚石。
     */
    fun submitMove(state: SurvivalRushState, move: Move): Pair<SurvivalRushState, SurvivalMoveFeedback> {
        if (!state.canUserMove) return state to SurvivalMoveFeedback.IGNORED
        val item = state.currentItem ?: return state to SurvivalMoveFeedback.IGNORED
        val before = runCatching { Fen.parse(state.currentFen, strict = false) }.getOrNull()
            ?: return state to SurvivalMoveFeedback.IGNORED
        if (before.sideToMove != item.solverSide || !before.isLegal(move)) {
            return state to SurvivalMoveFeedback.IGNORED
        }

        val expected = item.solution.getOrNull(state.currentStep)
            ?: return state to SurvivalMoveFeedback.IGNORED
        val after = before.copy().also { it.makeMove(move) }
        val isMateOrStalemate = after.terminalStatus() != null
        val isCorrect = (move == expected) || isMateOrStalemate

        if (isCorrect) {
            val newStreak = state.streak + 1
            val newMaxStreak = maxOf(state.maxStreak, newStreak)
            val rawBonus = SurvivalRushState.streakBonusSec(newStreak)
            val appliedBonus = if (state.preset.isTimed) rawBonus else 0
            val nextMs = state.remainingMs + appliedBonus * 1000L
            val nextStep = state.currentStep + 1
            val itemCompleted = nextStep >= item.solution.size || isMateOrStalemate
            val afterFen = Fen.format(after)

            if (itemCompleted) {
                val newSolved = state.solvedCount + 1
                val highlight = if (state.bestHighlight == null || item.rating >= state.bestHighlight.item.rating) {
                    SurvivalHighlight(
                        item = item,
                        beforeFen = state.currentFen,
                        afterFen = afterFen,
                        winningMove = move,
                    )
                } else state.bestHighlight

                val nextState = state.copy(
                    phase = SurvivalPhase.SOLVED_TRANSITION,
                    remainingMs = nextMs,
                    solvedCount = newSolved,
                    attemptedCount = state.attemptedCount + 1,
                    streak = newStreak,
                    maxStreak = newMaxStreak,
                    totalSolverMoves = state.totalSolverMoves + 1,
                    correctSolverMoves = state.correctSolverMoves + 1,
                    currentFen = afterFen,
                    currentStep = nextStep,
                    lastMove = move,
                    wrongMove = null,
                    expectedMove = null,
                    lastTimeDeltaSec = if (appliedBonus > 0) appliedBonus else state.lastTimeDeltaSec,
                    timeDeltaSeq = if (appliedBonus > 0) state.timeDeltaSeq + 1 else state.timeDeltaSeq,
                    bestHighlight = highlight,
                )
                val fb = if (appliedBonus > 0) SurvivalMoveFeedback.ITEM_SOLVED_WITH_BONUS else SurvivalMoveFeedback.ITEM_SOLVED
                return nextState to fb
            } else {
                val nextState = state.copy(
                    phase = SurvivalPhase.OPPONENT_AUTO_MOVE,
                    remainingMs = nextMs,
                    streak = newStreak,
                    maxStreak = newMaxStreak,
                    totalSolverMoves = state.totalSolverMoves + 1,
                    correctSolverMoves = state.correctSolverMoves + 1,
                    currentFen = afterFen,
                    currentStep = nextStep,
                    lastMove = move,
                    wrongMove = null,
                    expectedMove = null,
                    lastTimeDeltaSec = if (appliedBonus > 0) appliedBonus else state.lastTimeDeltaSec,
                    timeDeltaSeq = if (appliedBonus > 0) state.timeDeltaSeq + 1 else state.timeDeltaSeq,
                )
                val fb = if (appliedBonus > 0) SurvivalMoveFeedback.CORRECT_STEP_WITH_BONUS else SurvivalMoveFeedback.CORRECT_STEP
                return nextState to fb
            }
        }

        // 走错：扣 1 命、连击清零、计时档扣 5s、进入 0.65s 红箭头冻结反馈并收录本局绊脚石
        val newLives = (state.lives - 1).coerceAtLeast(0)
        val penaltySec = if (state.preset.isTimed) SurvivalRushState.WRONG_TIME_PENALTY_SEC else 0
        val nextMs = if (state.preset.isTimed) (state.remainingMs - penaltySec * 1000L).coerceAtLeast(0L) else state.remainingMs
        val wrongCn = runCatching { Notation.toChinese(before, move) }.getOrDefault(move.uci)
        val expCn = runCatching { Notation.toChinese(before, expected) }.getOrDefault(expected.uci)
        val miss = SurvivalMiss(
            item = item,
            failStep = state.currentStep,
            fenAtFail = state.currentFen,
            wrongMove = move,
            expectedMove = expected,
            wrongChinese = wrongCn,
            expectedChinese = expCn,
        )
        val nextState = state.copy(
            phase = SurvivalPhase.WRONG_FEEDBACK,
            lives = newLives,
            remainingMs = nextMs,
            attemptedCount = state.attemptedCount + 1,
            streak = 0,
            totalSolverMoves = state.totalSolverMoves + 1,
            wrongMove = move,
            expectedMove = expected,
            lastTimeDeltaSec = if (penaltySec > 0) -penaltySec else state.lastTimeDeltaSec,
            timeDeltaSeq = if (penaltySec > 0) state.timeDeltaSeq + 1 else state.timeDeltaSeq,
            misses = (state.misses + miss).take(SurvivalRushState.MAX_LIVES),
        )
        return nextState to SurvivalMoveFeedback.WRONG
    }

    /** 执行对手 220ms 自动应着并恢复计时。 */
    fun applyOpponentReply(state: SurvivalRushState): Triple<SurvivalRushState, Position, Move>? {
        if (state.phase != SurvivalPhase.OPPONENT_AUTO_MOVE) return null
        val item = state.currentItem ?: return null
        val reply = item.solution.getOrNull(state.currentStep) ?: return null
        val before = runCatching { Fen.parse(state.currentFen, strict = false) }.getOrNull() ?: return null
        if (!before.isLegal(reply)) return null
        val after = before.copy().also { it.makeMove(reply) }
        val nextStep = state.currentStep + 1
        val nextState = if (nextStep >= item.solution.size) {
            state.copy(
                phase = SurvivalPhase.SOLVED_TRANSITION,
                solvedCount = state.solvedCount + 1,
                attemptedCount = state.attemptedCount + 1,
                currentFen = Fen.format(after),
                currentStep = nextStep,
                lastMove = reply,
            )
        } else {
            state.copy(
                phase = SurvivalPhase.PLAYING,
                currentFen = Fen.format(after),
                currentStep = nextStep,
                lastMove = reply,
            )
        }
        return Triple(nextState, before, reply)
    }

    /** 结束 SOLVED_TRANSITION 或 WRONG_FEEDBACK，切入下一题或进入结算。 */
    fun advanceAfterTransition(state: SurvivalRushState, nextItem: SurvivalItem?): SurvivalRushState {
        if (state.phase != SurvivalPhase.SOLVED_TRANSITION && state.phase != SurvivalPhase.WRONG_FEEDBACK) {
            return state
        }
        if (state.lives <= 0) {
            return state.copy(phase = SurvivalPhase.FINISHED, endReason = SurvivalEndReason.OUT_OF_LIVES)
        }
        if (state.preset.isTimed && state.remainingMs <= 0L) {
            return state.copy(phase = SurvivalPhase.FINISHED, endReason = SurvivalEndReason.TIME_UP)
        }
        if (nextItem == null) {
            return state.copy(phase = SurvivalPhase.FINISHED, endReason = SurvivalEndReason.POOL_EXHAUSTED)
        }
        return state.copy(
            phase = SurvivalPhase.PLAYING,
            currentItem = nextItem,
            currentFen = nextItem.fen,
            currentStep = 0,
            lastMove = null,
            wrongMove = null,
            expectedMove = null,
        )
    }

    fun quit(state: SurvivalRushState): SurvivalRushState =
        if (state.phase == SurvivalPhase.FINISHED || state.phase == SurvivalPhase.IDLE) state
        else state.copy(phase = SurvivalPhase.FINISHED, endReason = SurvivalEndReason.QUIT)

    private fun isSolutionLegal(start: Position, solution: List<Move>): Boolean {
        if (solution.isEmpty()) return false
        val pos = start.copy()
        for (m in solution) {
            if (!pos.isLegal(m)) return false
            pos.makeMove(m)
        }
        return true
    }

    private fun estimateTrapRating(t: Trap, spreadAcrossAllBands: Boolean): Int {
        if (!spreadAcrossAllBands) {
            return when {
                t.cpDrop >= 900 -> 1140
                t.cpDrop >= 650 -> 1280
                else -> 1390
            }
        }
        // 纯飞刀排雷主题：将 234 把飞刀平滑分布到 4 阶难度曲线（高杀伤直观飞刀靠前，隐蔽低 gap 飞刀靠后）
        val subtlety = (1200 - t.cpDrop.coerceAtMost(1200)) + (400 - t.gapCp.coerceAtMost(400))
        return (1080 + subtlety * 0.62).roundToInt().coerceIn(1040, 1920)
    }
}
