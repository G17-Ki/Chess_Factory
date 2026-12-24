package com.yijie.xiangqi.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** 棋盘程序化材质类型。 */
enum class BoardTexture { WOOD, PAPER, JADE }

/**
 * 棋盘与棋子的完整配色。每套 [AppTheme] 定义一份，由 [LocalBoardPalette] 下发给棋盘引擎。
 *
 * 颜色分组：
 * - 盘面：[baseLight]/[baseDark] 为材质明暗两端，[grain] 为纹理（木纹/纸纤维/玉絮）颜色；
 * - 线条：[line] 网格线，[frame] 外框，[riverText] 楚河漢界，[coordinate] 纵线坐标；
 * - 棋子：[pieceFaceLight]/[pieceFaceMid]/[pieceFaceDark] 为光照渐变，[pieceEdge] 为侧面厚度，
 *   [pieceGroove] 为雕刻凹槽，[pieceShadow] 为落影；[redInk]/[blackInk] 为字色；
 * - 交互：选中光晕、合法落点、吃子红环、上一手角框、提示高亮。
 */
@Immutable
data class BoardPalette(
    val texture: BoardTexture,
    val baseLight: Color,
    val baseDark: Color,
    val grain: Color,
    val line: Color,
    val frame: Color,
    val riverText: Color,
    val coordinate: Color,
    val boardEdgeLight: Color,
    val boardEdgeDark: Color,
    val pieceFaceLight: Color,
    val pieceFaceMid: Color,
    val pieceFaceDark: Color,
    val pieceEdge: Color,
    val pieceGroove: Color,
    val pieceShadow: Color,
    val redInk: Color = RedInk,
    val blackInk: Color = BlackInk,
    val selection: Color,
    val legalDot: Color,
    val captureRing: Color,
    val lastMove: Color,
    val hint: Color,
) {
    companion object {
        val RedInk = Color(0xFFB82018)
        val BlackInk = Color(0xFF1A1A1A)
    }
}

/** 经典胡桃木：暖金木色盘面 + 深褐线条，象牙棋子。 */
val WalnutBoardPalette = BoardPalette(
    texture = BoardTexture.WOOD,
    baseLight = Color(0xFFE2B677),
    baseDark = Color(0xFFB98143),
    grain = Color(0xFF8A5425),
    line = Color(0xFF4A2A12),
    frame = Color(0xFF3E220E),
    riverText = Color(0xFF5C3315),
    coordinate = Color(0xFF5A3517),
    boardEdgeLight = Color(0xFFF0CE96),
    boardEdgeDark = Color(0xFF6E4220),
    pieceFaceLight = Color(0xFFFFF6E2),
    pieceFaceMid = Color(0xFFF1DDB4),
    pieceFaceDark = Color(0xFFD2B07A),
    pieceEdge = Color(0xFF9C6E3C),
    pieceGroove = Color(0xFF7A5632),
    pieceShadow = Color(0xFF1E0F04),
    selection = Color(0xFFFFD36B),
    legalDot = Color(0xFF2E7D4F),
    captureRing = Color(0xFFD7261E),
    lastMove = Color(0xFF1F6FB2),
    hint = Color(0xFF16A37A),
)

/** 宣纸古韵：米白宣纸 + 墨线，淡雅留白。 */
val RicePaperBoardPalette = BoardPalette(
    texture = BoardTexture.PAPER,
    baseLight = Color(0xFFF6EEDB),
    baseDark = Color(0xFFE6D6B4),
    grain = Color(0xFFB9A27A),
    line = Color(0xFF2B2420),
    frame = Color(0xFF231C18),
    riverText = Color(0xFF3A2E26),
    coordinate = Color(0xFF4A3D33),
    boardEdgeLight = Color(0xFFFFFBF0),
    boardEdgeDark = Color(0xFFB8A27C),
    pieceFaceLight = Color(0xFFFFFCF3),
    pieceFaceMid = Color(0xFFF4E8CF),
    pieceFaceDark = Color(0xFFD9C29A),
    pieceEdge = Color(0xFFA88C62),
    pieceGroove = Color(0xFF8A7352),
    pieceShadow = Color(0xFF3A2A18),
    selection = Color(0xFFE0A93B),
    legalDot = Color(0xFF3B7A57),
    captureRing = Color(0xFFC8231B),
    lastMove = Color(0xFF2F5F9E),
    hint = Color(0xFF1E8C6E),
)

/** 墨玉暗夜护眼：墨绿玉石盘面，低亮度、低蓝光，柔和线条。 */
val JadeNightBoardPalette = BoardPalette(
    texture = BoardTexture.JADE,
    baseLight = Color(0xFF2A4A40),
    baseDark = Color(0xFF14271F),
    grain = Color(0xFF4F7D6B),
    line = Color(0xFF9DBFAE),
    frame = Color(0xFFB4D0C0),
    riverText = Color(0xFFA9C8B8),
    coordinate = Color(0xFF8FB3A1),
    boardEdgeLight = Color(0xFF4C7565),
    boardEdgeDark = Color(0xFF07110D),
    pieceFaceLight = Color(0xFFEDE3CB),
    pieceFaceMid = Color(0xFFD9CBAA),
    pieceFaceDark = Color(0xFFB09C74),
    pieceEdge = Color(0xFF6E5E40),
    pieceGroove = Color(0xFF6A5A3E),
    pieceShadow = Color(0xFF000000),
    selection = Color(0xFFE8C56A),
    legalDot = Color(0xFF7FD3AE),
    captureRing = Color(0xFFE0483C),
    lastMove = Color(0xFF6FB6E8),
    hint = Color(0xFF7FE0B8),
)
