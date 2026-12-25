package com.yijie.xiangqi.ui.screens.editor

import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.ocr.GridBox

/** 摆盘 / 查飞刀编辑器的两种单手模式。 */
enum class EditorMode(val label: String) {
    /** 从标准开局（或当前摆好盘面）连走 3~6 步，实时四层反查飞刀与破招。 */
    WALK_OPENING("走步查谱"),

    /** 点选子力托盘单手摆子 / 拖子 / 橡皮擦，支持任意残局与 2C 识盘微调。 */
    SETUP_POSITION("自由摆盘"),
}

/**
 * 极简摆盘与 Cycle 2C 端侧截屏识盘无缝交接契约（DEC-006 / DEC-007）：
 * - Cycle 2B：从首页/打谱台/开局页、FEN 剪贴板或分享链接兜底打开；
 * - Cycle 2C：识盘引擎输出初稿 [initialFen] 与低置信度格集合 [uncertainSquares]，直接进入 [EditorMode.SETUP_POSITION] 做一键纠偏，
 *   并可选附带原图缓存路径 [ocrImagePath] 与定位网格 [ocrGridBox]，支持随时点击顶部「重框棋盘」二次微调。
 */
data class BoardEditorSeed(
    val initialFen: String = Position.START_FEN,
    val startMode: EditorMode = EditorMode.WALK_OPENING,
    val uncertainSquares: Set<Int> = emptySet(),
    val sourceLabel: String? = null,
    val ocrImagePath: String? = null,
    val ocrGridBox: GridBox? = null,
    val fromOcr: Boolean = false,
    val autoFlipped: Boolean = false,
)
