package com.yijie.xiangqi.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.yijie.xiangqi.audio.MutableFeedbackSettings
import com.yijie.xiangqi.data.settings.BoardTheme
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.ui.board.BoardDisplayOptions
import com.yijie.xiangqi.ui.board.PieceGlyphStyle
import com.yijie.xiangqi.ui.theme.AppTheme

/**
 * 界面外观偏好：DataStore 设置（[Settings]）的 Compose 只读镜像。
 * 修改请调用 `LocalDataGraph.current.settings.update { it.copy(...) }`，变化会自动回流到这里。
 */
@Stable
class AppPreferences(
    theme: AppTheme = AppTheme.WALNUT,
    glyphStyle: PieceGlyphStyle = PieceGlyphStyle.TRADITIONAL,
    showCoordinates: Boolean = true,
    animateMoves: Boolean = true,
) {
    var theme: AppTheme by mutableStateOf(theme)
        internal set
    var glyphStyle: PieceGlyphStyle by mutableStateOf(glyphStyle)
        internal set
    var showCoordinates: Boolean by mutableStateOf(showCoordinates)
        internal set
    var animateMoves: Boolean by mutableStateOf(animateMoves)
        internal set
    var volumeKeyStepping: Boolean by mutableStateOf(true)
        internal set
    var proMode: Boolean by mutableStateOf(false)
        internal set
    var coachTone: CoachTone by mutableStateOf(CoachTone.DIRECT)
        internal set

    val display: BoardDisplayOptions
        get() = BoardDisplayOptions(glyphStyle = glyphStyle, showCoordinates = showCoordinates, animateMoves = animateMoves)
}

/** 数据层主题 ↔ 界面主题。 */
fun BoardTheme.toAppTheme(): AppTheme = when (this) {
    BoardTheme.WALNUT -> AppTheme.WALNUT
    BoardTheme.PAPER -> AppTheme.RICE_PAPER
    BoardTheme.JADE_NIGHT -> AppTheme.JADE_NIGHT
}

fun AppTheme.toBoardTheme(): BoardTheme = when (this) {
    AppTheme.WALNUT -> BoardTheme.WALNUT
    AppTheme.RICE_PAPER -> BoardTheme.PAPER
    AppTheme.JADE_NIGHT -> BoardTheme.JADE_NIGHT
}

fun AppPreferences.applyFrom(s: Settings) {
    theme = s.theme.toAppTheme()
    glyphStyle = if (s.traditionalGlyphs) PieceGlyphStyle.TRADITIONAL else PieceGlyphStyle.SIMPLIFIED
    showCoordinates = s.showCoordinates
    animateMoves = s.animateMoves
    volumeKeyStepping = s.volumeKeyStepping
    proMode = s.proMode
    coachTone = s.coachTone
}

fun MutableFeedbackSettings.applyFrom(s: Settings) {
    muted = !s.soundOn
    updateVolume(s.soundVolume)
    hapticsEnabled = s.haptics
}

val LocalAppPreferences = staticCompositionLocalOf { AppPreferences() }

/** 音效/触感偏好（Compose 状态镜像；播放端只依赖只读接口 FeedbackSettings）。 */
val LocalFeedbackSettings = staticCompositionLocalOf { MutableFeedbackSettings() }
