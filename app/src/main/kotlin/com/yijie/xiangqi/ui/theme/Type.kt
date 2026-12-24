package com.yijie.xiangqi.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.R

/**
 * 书法楷体子集（仅含棋子、楚河漢界、数字与「弈阶」字样，约 17KB）。
 * 源自 OFL 授权的 LXGW WenKai，按 OFL 保留字体名条款改名为 “YiJie Kai”，许可证见 assets/licenses。
 */
val BrandKaiFamily = FontFamily(Font(R.font.yijie_kai, FontWeight.Medium))

/** 标题使用系统衬线（中文回落到思源宋体/Noto Serif CJK），正文使用系统无衬线。 */
private val Serif = FontFamily.Serif

val YiJieTypography: Typography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = Serif, fontWeight = FontWeight.Bold),
        displayMedium = displayMedium.copy(fontFamily = Serif, fontWeight = FontWeight.Bold),
        displaySmall = displaySmall.copy(fontFamily = Serif, fontWeight = FontWeight.Bold),
        headlineLarge = headlineLarge.copy(fontFamily = Serif, fontWeight = FontWeight.Bold),
        headlineMedium = headlineMedium.copy(fontFamily = Serif, fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp),
        titleLarge = titleLarge.copy(fontFamily = Serif, fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
        titleMedium = titleMedium.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
        titleSmall = titleSmall.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
        labelMedium = labelMedium.copy(letterSpacing = 0.3.sp),
    )
}

/** 品牌字样（「弈阶」）样式。 */
val BrandTitleStyle = TextStyle(fontFamily = BrandKaiFamily, fontWeight = FontWeight.Medium, fontSize = 26.sp, letterSpacing = 4.sp)

val YiJieShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)
