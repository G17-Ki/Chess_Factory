package com.yijie.xiangqi.ui.screens.study

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** 打谱台专用线性图标（与 YiJieIcons 同一 24dp / 1.9 线宽风格）。 */
internal object StudyIcons {
    private fun icon(name: String, filled: Boolean = false, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (filled) path(fill = SolidColor(Color.Black), pathBuilder = block)
            else path(
                fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
            )
        }.build()

    /** 棋库：竖排书脊。 */
    val Library: ImageVector by lazy {
        icon("library") {
            moveTo(4f, 4.5f); horizontalLineTo(8f); verticalLineTo(19.5f); horizontalLineTo(4f); close()
            moveTo(9.5f, 4.5f); horizontalLineTo(13.5f); verticalLineTo(19.5f); horizontalLineTo(9.5f); close()
            moveTo(15f, 5.6f); lineTo(18.6f, 4.6f); lineTo(21f, 18.6f); lineTo(17.4f, 19.6f); close()
            moveTo(5f, 8f); horizontalLineTo(7f); moveTo(10.5f, 8f); horizontalLineTo(12.5f)
        }
    }

    /** 复盘：折线与坐标。 */
    val Analyze: ImageVector by lazy {
        icon("analyze") {
            moveTo(4f, 4f); verticalLineTo(20f); horizontalLineTo(20f)
            moveTo(6.5f, 15.5f); lineTo(10f, 11f); lineTo(13f, 13.5f); lineTo(18.5f, 7f)
            moveTo(15.5f, 7f); horizontalLineTo(18.5f); verticalLineTo(10f)
        }
    }

    /** 更多：三点。 */
    val More: ImageVector by lazy {
        icon("more", filled = true) {
            moveTo(5f, 10.2f); arcTo(1.8f, 1.8f, 0f, true, true, 5f, 13.8f); arcTo(1.8f, 1.8f, 0f, true, true, 5f, 10.2f); close()
            moveTo(12f, 10.2f); arcTo(1.8f, 1.8f, 0f, true, true, 12f, 13.8f); arcTo(1.8f, 1.8f, 0f, true, true, 12f, 10.2f); close()
            moveTo(19f, 10.2f); arcTo(1.8f, 1.8f, 0f, true, true, 19f, 13.8f); arcTo(1.8f, 1.8f, 0f, true, true, 19f, 10.2f); close()
        }
    }

    /** 搜索。 */
    val Search: ImageVector by lazy {
        icon("search") {
            moveTo(10.5f, 4.5f); arcTo(6f, 6f, 0f, true, true, 10.5f, 16.5f); arcTo(6f, 6f, 0f, true, true, 10.5f, 4.5f); close()
            moveTo(15f, 15f); lineTo(20f, 20f)
        }
    }

    /** 导入：托盘与向下箭头。 */
    val Import: ImageVector by lazy {
        icon("import") {
            moveTo(12f, 3.5f); verticalLineTo(14f); moveTo(8f, 10f); lineTo(12f, 14f); lineTo(16f, 10f)
            moveTo(4f, 14.5f); verticalLineTo(19.5f); horizontalLineTo(20f); verticalLineTo(14.5f)
        }
    }
}
