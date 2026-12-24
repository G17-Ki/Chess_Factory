package com.yijie.xiangqi.ui.board

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.analysis.MoveBadge

/** Multi-PV 箭头类别：主选（翡翠金）、次选（青蓝）、对手威胁（猩红）。 */
enum class ArrowKind { PRIMARY, SECONDARY, THREAT }

/** 棋盘箭头叠层。 */
@Immutable
data class BoardArrow(val move: Move, val kind: ArrowKind = ArrowKind.PRIMARY)

/** 目标格右上角的招法质量徽章。 */
@Immutable
data class BoardBadge(val square: Int, val badge: MoveBadge)

/** 棋子字形：繁体（帥俥傌…）或简体（帅车马…）。 */
enum class PieceGlyphStyle(val label: String) {
    TRADITIONAL("繁体"),
    SIMPLIFIED("简体");

    fun glyph(piece: Int): Char {
        val red = Piece.isRed(piece)
        return when (Piece.type(piece)) {
            PieceType.KING -> if (red) (if (this == TRADITIONAL) '帥' else '帅') else (if (this == TRADITIONAL) '將' else '将')
            PieceType.ADVISOR -> if (red) '仕' else '士'
            PieceType.ELEPHANT -> if (red) '相' else '象'
            PieceType.HORSE -> if (this == TRADITIONAL) (if (red) '傌' else '馬') else '马'
            PieceType.ROOK -> if (this == TRADITIONAL) (if (red) '俥' else '車') else '车'
            PieceType.CANNON -> if (this == TRADITIONAL) (if (red) '炮' else '砲') else '炮'
            PieceType.PAWN -> if (red) '兵' else '卒'
        }
    }

    companion object {
        fun fromName(name: String?): PieceGlyphStyle = entries.firstOrNull { it.name == name } ?: TRADITIONAL
    }
}

/** 徽章配色与符号。 */
object BadgeStyle {
    fun color(badge: MoveBadge): Color = when (badge) {
        MoveBadge.BRILLIANT -> Color(0xFF0FA3A0)
        MoveBadge.STRIKE -> Color(0xFF7B3FC4)
        MoveBadge.GOOD -> Color(0xFF3C9A4E)
        MoveBadge.INACCURACY -> Color(0xFFE0A21B)
        MoveBadge.MISTAKE -> Color(0xFFE8711C)
        MoveBadge.BLUNDER -> Color(0xFFD62A24)
    }
}

/** 箭头配色（起点色 → 终点色渐变）。 */
object ArrowStyle {
    fun colors(kind: ArrowKind): Pair<Color, Color> = when (kind) {
        ArrowKind.PRIMARY -> Color(0xFF12A37A) to Color(0xFFE2B33C)
        ArrowKind.SECONDARY -> Color(0xFF22B8D8) to Color(0xFF3D6FE0)
        ArrowKind.THREAT -> Color(0xFFE0485A) to Color(0xFFB0102A)
    }

    /** 箭杆半宽（以格宽为单位）。 */
    fun shaftHalfWidth(kind: ArrowKind): Float = when (kind) {
        ArrowKind.PRIMARY -> 0.115f
        ArrowKind.SECONDARY -> 0.085f
        ArrowKind.THREAT -> 0.095f
    }
}

/** 棋盘方位：底部是哪一方。 */
typealias BoardOrientation = Side
