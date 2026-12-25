package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.training.opening.BookLookup

/** 飞刀命中阶段：设伏前（对手即将走诱着）或对手已走诱着（轮到我方痛击反杀）。 */
enum class TrapHitStage {
    ON_SETUP,
    AFTER_BAIT,
}

/**
 * 盘面反查命中飞刀库的结果（已按用户盘面左右朝向自动反镜像对齐着法）。
 * @param backPlies 0 表示当前盘面即命中；1..2 表示从走步历史前 1~2 步回溯命中。
 */
data class TrapPositionHit(
    val trap: Trap,
    val stage: TrapHitStage,
    val mirrored: Boolean,
    val bait: Move,
    val refutation: Move,
    val safeMove: Move?,
    val backPlies: Int = 0,
)

/** 盘面反查命中《布局一点通》48 讲课程的结果（推荐着法已自动反镜像回用户实际朝向）。 */
data class CourseLookupHit(
    val hit: CoursePositionHit,
    val mirrored: Boolean,
    val actualNextMove: Move?,
)

/** 四层盘面反查汇总（飞刀库 + 48 讲课程 + 27,659 节点开局树；三者全空即为野路子脱谱，交由本地引擎破招）。 */
data class PositionLookupResult(
    val traps: List<TrapPositionHit>,
    val courses: List<CourseLookupHit>,
    val opening: BookLookup?,
) {
    val isOffBook: Boolean
        get() = traps.isEmpty() && courses.isEmpty() && (opening == null || opening.moves.isEmpty())
}
