package com.yijie.xiangqi.ui.screens.common

import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.ui.board.GameRecord

/** 内置示范谱（均为经典定式主变，单元测试保证每一步合法）。 */
object DemoLines {
    data class Line(val name: String, val summary: String, val uci: List<String>) {
        fun record(): GameRecord = GameRecord.fromUci(Position.startpos(), uci)
    }

    /** 中炮过河车对屏风马平炮兑车（红方主动进攻的经典体系）。 */
    val CentralCannonRook = Line(
        name = "中炮过河车对屏风马平炮兑车",
        summary = "红方开局主干：先手抢占要道，过河车压制黑马。",
        uci = listOf(
            "h2e2", "h9g7", // 炮二平五 马8进7
            "h0g2", "i9h9", // 马二进三 车9平8
            "i0h0", "g6g5", // 车一平二 卒7进1
            "h0h6", "b9c7", // 车二进六 马2进3
            "c3c4", "h7i7", // 兵七进一 炮8平9
            "h6g6", "i7i8", // 车二平三 炮9退1
            "b0c2", "d9e8", // 马八进七 士4进5
            "c2d4", "i8g8", // 马七进六 炮9平7
            "g6f6", "g7h5", // 车三平四 马7进8
        ),
    )

    /** 仙人指路对卒底炮（灵活多变的柔性开局）。 */
    val PawnOpening = Line(
        name = "仙人指路对卒底炮",
        summary = "先进七兵试探，黑方卒底炮针锋相对。",
        uci = listOf(
            "c3c4", "b7c7", // 兵七进一 炮2平3
            "h2e2", "c9e7", // 炮二平五 象3进5
            "h0g2", "b9a7", // 马二进三 马2进1
            "i0h0", "a9b9", // 车一平二 车1平2
            "b0a2", "h9g7", // 马八进九 马8进7
            "b2c2", "b9b5", // 炮八平七 车2进4
            "a0b0", "b5d5", // 车九平八 车2平4
        ),
    )

    val all: List<Line> = listOf(CentralCannonRook, PawnOpening)
}
