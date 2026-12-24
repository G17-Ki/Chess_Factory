package com.yijie.xiangqi.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.yijie.xiangqi.audio.MutableFeedbackSettings
import com.yijie.xiangqi.ui.board.BoardDisplayOptions
import com.yijie.xiangqi.ui.board.PieceGlyphStyle
import com.yijie.xiangqi.ui.theme.AppTheme

/**
 * 界面外观偏好（进程内 Compose 状态）。:core-data 的设置仓库接入后可直接写入这些字段。
 */
@Stable
class AppPreferences(
    theme: AppTheme = AppTheme.WALNUT,
    glyphStyle: PieceGlyphStyle = PieceGlyphStyle.TRADITIONAL,
    showCoordinates: Boolean = true,
    animateMoves: Boolean = true,
) {
    var theme: AppTheme by mutableStateOf(theme)
    var glyphStyle: PieceGlyphStyle by mutableStateOf(glyphStyle)
    var showCoordinates: Boolean by mutableStateOf(showCoordinates)
    var animateMoves: Boolean by mutableStateOf(animateMoves)

    val display: BoardDisplayOptions
        get() = BoardDisplayOptions(glyphStyle = glyphStyle, showCoordinates = showCoordinates, animateMoves = animateMoves)
}

val LocalAppPreferences = staticCompositionLocalOf { AppPreferences() }

/** 音效/触感偏好（可变 Compose 状态；播放端只依赖只读接口 [FeedbackSettings]）。 */
val LocalFeedbackSettings = staticCompositionLocalOf { MutableFeedbackSettings() }
