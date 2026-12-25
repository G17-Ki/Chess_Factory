package com.yijie.xiangqi.training.explain

/**
 * 离线与 BYOK 共用的私教口吻风格（DEC-005 边界：直白犀利但不油腻，禁用低俗网络烂梗）。
 */
enum class CoachTone(val label: String, val shortLabel: String, val blurb: String) {
    DIRECT(
        label = "直白实战派",
        shortLabel = "直白实战",
        blurb = "短促犀利、带实战拍案感，一针见血点破得失",
    ),
    CALM(
        label = "沉稳名师派",
        shortLabel = "沉稳名师",
        blurb = "儒雅克制、重棋理推演与心理拆解",
    ),
}
