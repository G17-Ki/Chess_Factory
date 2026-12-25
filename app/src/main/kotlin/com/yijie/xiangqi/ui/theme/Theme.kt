package com.yijie.xiangqi.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.yijie.xiangqi.core.Side

/** 三套新中式主题。 */
enum class AppTheme(val label: String, val blurb: String, val isDark: Boolean) {
    WALNUT("经典胡桃木", "温润木纹 · 象牙棋子", true),
    RICE_PAPER("宣纸古韵", "米白宣纸 · 墨线留白", false),
    JADE_NIGHT("墨玉暗夜护眼", "墨绿玉石 · 低亮护眼", true);

    val colorScheme: ColorScheme
        get() = when (this) {
            WALNUT -> WalnutColorScheme
            RICE_PAPER -> RicePaperColorScheme
            JADE_NIGHT -> JadeNightColorScheme
        }

    val boardPalette: BoardPalette
        get() = when (this) {
            WALNUT -> WalnutBoardPalette
            RICE_PAPER -> RicePaperBoardPalette
            JADE_NIGHT -> JadeNightBoardPalette
        }

    /** 界面背景的上下渐变（营造材质氛围）。 */
    val backdrop: List<Color>
        get() = when (this) {
            WALNUT -> listOf(Color(0xFF3A2416), Color(0xFF22150C))
            RICE_PAPER -> listOf(Color(0xFFF7F1E3), Color(0xFFEADFC8))
            JADE_NIGHT -> listOf(Color(0xFF111D19), Color(0xFF080F0C))
        }

    companion object {
        fun fromName(name: String?): AppTheme = entries.firstOrNull { it.name == name } ?: WALNUT
    }
}

private val WalnutColorScheme = darkColorScheme(
    primary = Color(0xFFE3B26A),
    onPrimary = Color(0xFF3A2208),
    primaryContainer = Color(0xFF5B3A1C),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = Color(0xFFE2735F),
    onSecondary = Color(0xFF3F0A04),
    secondaryContainer = Color(0xFF7A2418),
    onSecondaryContainer = Color(0xFFFFDAD2),
    tertiary = Color(0xFF8FC9A4),
    onTertiary = Color(0xFF0B3820),
    background = Color(0xFF2B1B10),
    onBackground = Color(0xFFF3E4C8),
    surface = Color(0xFF2E1D12),
    onSurface = Color(0xFFF3E4C8),
    surfaceVariant = Color(0xFF4A3322),
    onSurfaceVariant = Color(0xFFD9C2A0),
    surfaceContainerLowest = Color(0xFF1E120A),
    surfaceContainerLow = Color(0xFF2A1A10),
    surfaceContainer = Color(0xFF332215),
    surfaceContainerHigh = Color(0xFF3D2A1B),
    surfaceContainerHighest = Color(0xFF483322),
    outline = Color(0xFF9C7F5E),
    outlineVariant = Color(0xFF5E4430),
    error = Color(0xFFFFB4A8),
    onError = Color(0xFF5F1408),
)

private val RicePaperColorScheme = lightColorScheme(
    primary = Color(0xFFA8281C),
    onPrimary = Color(0xFFFFF8F0),
    primaryContainer = Color(0xFFF6D9CC),
    onPrimaryContainer = Color(0xFF410703),
    secondary = Color(0xFF5B4B3A),
    onSecondary = Color(0xFFFFF8F0),
    secondaryContainer = Color(0xFFE9DCC6),
    onSecondaryContainer = Color(0xFF231A0F),
    tertiary = Color(0xFF2F6B55),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF5EFE1),
    onBackground = Color(0xFF231D18),
    surface = Color(0xFFFAF6EC),
    onSurface = Color(0xFF231D18),
    surfaceVariant = Color(0xFFEBE1CD),
    onSurfaceVariant = Color(0xFF52463A),
    surfaceContainerLowest = Color(0xFFFFFDF7),
    surfaceContainerLow = Color(0xFFF8F2E6),
    surfaceContainer = Color(0xFFF2EBDC),
    surfaceContainerHigh = Color(0xFFECE4D3),
    surfaceContainerHighest = Color(0xFFE6DDCA),
    outline = Color(0xFF85776A),
    outlineVariant = Color(0xFFD4C7B2),
)

private val JadeNightColorScheme = darkColorScheme(
    primary = Color(0xFF8CCFB2),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF1E4A3D),
    onPrimaryContainer = Color(0xFFBFEBD6),
    secondary = Color(0xFFD9B872),
    onSecondary = Color(0xFF3B2A00),
    secondaryContainer = Color(0xFF4F3F18),
    onSecondaryContainer = Color(0xFFF5DFA6),
    tertiary = Color(0xFFE59A8C),
    onTertiary = Color(0xFF4A120A),
    background = Color(0xFF0C1512),
    onBackground = Color(0xFFC7D6CE),
    surface = Color(0xFF0F1A16),
    onSurface = Color(0xFFC7D6CE),
    surfaceVariant = Color(0xFF213129),
    onSurfaceVariant = Color(0xFF9FB4A9),
    surfaceContainerLowest = Color(0xFF070E0B),
    surfaceContainerLow = Color(0xFF111C18),
    surfaceContainer = Color(0xFF15221D),
    surfaceContainerHigh = Color(0xFF1B2A24),
    surfaceContainerHighest = Color(0xFF22332C),
    outline = Color(0xFF6C847A),
    outlineVariant = Color(0xFF2E4239),
)

val LocalAppTheme = staticCompositionLocalOf { AppTheme.WALNUT }
val LocalBoardPalette = staticCompositionLocalOf { WalnutBoardPalette }

/** 红方阵营强调色：三套主题均保持足够对比度。 */
@Composable
fun redSideAccent(): Color = when (LocalAppTheme.current) {
    AppTheme.WALNUT -> Color(0xFFE06D58)
    AppTheme.RICE_PAPER -> Color(0xFFB82018)
    AppTheme.JADE_NIGHT -> Color(0xFFE58A7B)
}

/** 黑方阵营强调色：深色主题用冷月银青，宣纸主题用深黛墨，杜绝“黑字融进深背景”。 */
@Composable
fun blackSideAccent(): Color = when (LocalAppTheme.current) {
    AppTheme.WALNUT -> Color(0xFF9CB8D4)
    AppTheme.RICE_PAPER -> Color(0xFF2B3A4A)
    AppTheme.JADE_NIGHT -> Color(0xFF9BC2D6)
}

/** 主题感知的红/黑阵营强调色。 */
@Composable
fun sideAccent(side: Side): Color = if (side == Side.RED) redSideAccent() else blackSideAccent()

/** 弈阶主题入口：Material 3 配色 + 新中式字体 + 棋盘配色。 */
@Composable
fun YiJieTheme(theme: AppTheme = AppTheme.WALNUT, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalAppTheme provides theme,
        LocalBoardPalette provides theme.boardPalette,
    ) {
        MaterialTheme(
            colorScheme = theme.colorScheme,
            typography = YiJieTypography,
            shapes = YiJieShapes,
            content = content,
        )
    }
}
