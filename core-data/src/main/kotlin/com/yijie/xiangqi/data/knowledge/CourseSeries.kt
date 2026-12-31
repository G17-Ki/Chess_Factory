package com.yijie.xiangqi.data.knowledge

/** 讲师课程系列上线状态。 */
enum class CourseSeriesStatus {
    AVAILABLE,
    COMING_SOON,
}

/**
 * 顶层平级讲师课程系列元数据（零数据库迁移，通过 [dbCourseKey] 绑定 `course_lessons.course`）。
 * 严守 DEC-014：课程系列一律完全体开放，不做任何段位或步数门槛过滤。
 */
data class CourseSeries(
    val id: String,
    val lecturer: String,
    val lecturerTitle: String,
    val title: String,
    val subtitle: String,
    val tagline: String,
    val status: CourseSeriesStatus,
    val dbCourseKey: String?,
    val sealLabel: String,
    val plannedTopics: List<String> = emptyList(),
) {
    val isAvailable: Boolean get() = status == CourseSeriesStatus.AVAILABLE
}

/** 讲师课程系列目录：黄丹青与大境象棋保持严格平级并列，后续接入新讲师仅需追加配置与对应库记录。 */
object CourseSeriesCatalog {
    const val HDQ_BUJU_ID = "hdq_buju"
    const val DAJING_ID = "dajing_xiangqi"

    val all: List<CourseSeries> = listOf(
        CourseSeries(
            id = HDQ_BUJU_ID,
            lecturer = "黄丹青",
            lecturerTitle = "布局体系精讲",
            title = "布局一点通",
            subtitle = "原声逐着精讲 · 全变招完整开放",
            tagline = "系统拆解中炮、屏风马、顺炮、反宫马、仙人指路等八大布局卷，每讲所有变招全量开放，支持分支树切变、本地视频联动与全讲/单变默写。",
            status = CourseSeriesStatus.AVAILABLE,
            dbCourseKey = "布局一点通",
            sealLabel = "丹青",
        ),
        CourseSeries(
            id = DAJING_ID,
            lecturer = "大境象棋",
            lecturerTitle = "大局实战体系",
            title = "大境象棋体系课",
            subtitle = "筹备中 · 即将上线",
            tagline = "围绕象棋大局观建构、中盘运子逻辑与实战典型阵型展开系统精讲，后续将与《布局一点通》同级上线并完整开放全部变招。",
            status = CourseSeriesStatus.COMING_SOON,
            dbCourseKey = null,
            sealLabel = "大境",
            plannedTopics = listOf(
                "布局大局观与行棋节奏体系精讲",
                "中盘子力协同与结构攻防逐着拆解",
                "实战典型局面全变招分支树与默写巩固",
                "上线后同样完整开放全部讲次与变招，不设段位门槛",
            ),
        ),
    )

    fun byId(id: String?): CourseSeries? = all.firstOrNull { it.id == id }

    fun defaultAvailable(): CourseSeries = all.first { it.isAvailable }
}
