package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** 开局页专用线性图标（与 YiJieIcons 同一 24dp 网格 / 1.9 线宽风格）。 */
internal object OpeningIcons {
    private fun icon(name: String, filled: Boolean = false, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (filled) {
                path(fill = SolidColor(Color.Black), pathBuilder = block)
            } else {
                path(
                    fill = null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.9f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                    pathBuilder = block,
                )
            }
        }.build()

    val Back: ImageVector by lazy { icon("back") { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) } }

    val Up: ImageVector by lazy { icon("up") { moveTo(12f, 19f); verticalLineTo(5f); moveTo(6f, 11f); lineTo(12f, 5f); lineTo(18f, 11f) } }

    /** 云库：祥云。 */
    val Cloud: ImageVector by lazy {
        icon("cloud") {
            moveTo(7f, 18f); curveTo(4.2f, 18f, 3f, 16f, 3f, 14.3f); curveTo(3f, 12.3f, 4.6f, 10.8f, 6.6f, 10.9f)
            curveTo(7.2f, 8.2f, 9.4f, 6.5f, 12f, 6.5f); curveTo(15f, 6.5f, 17.2f, 8.6f, 17.4f, 11.2f)
            curveTo(19.4f, 11.3f, 21f, 12.8f, 21f, 14.7f); curveTo(21f, 16.5f, 19.6f, 18f, 17.6f, 18f); close()
            moveTo(9f, 14.5f); curveTo(10f, 13.2f, 11.6f, 13.2f, 12.5f, 14.3f)
        }
    }

    val Plus: ImageVector by lazy { icon("plus") { moveTo(12f, 5f); verticalLineTo(19f); moveTo(5f, 12f); horizontalLineTo(19f) } }

    /** 收录：书签加号。 */
    val Collect: ImageVector by lazy {
        icon("collect") {
            moveTo(6.5f, 3.5f); horizontalLineTo(17.5f); verticalLineTo(20.5f); lineTo(12f, 16.5f); lineTo(6.5f, 20.5f); close()
            moveTo(12f, 7.5f); verticalLineTo(12.5f); moveTo(9.5f, 10f); horizontalLineTo(14.5f)
        }
    }

    /** 导入：托盘与向下箭头。 */
    val Import: ImageVector by lazy {
        icon("import") {
            moveTo(12f, 3.5f); verticalLineTo(14f); moveTo(7.5f, 9.5f); lineTo(12f, 14f); lineTo(16.5f, 9.5f)
            moveTo(4f, 14.5f); verticalLineTo(19.5f); horizontalLineTo(20f); verticalLineTo(14.5f)
        }
    }

    /** 星图：分叉的变例树。 */
    val Tree: ImageVector by lazy {
        icon("tree") {
            moveTo(12f, 20f); verticalLineTo(12f); moveTo(12f, 12f); lineTo(6f, 6.5f); moveTo(12f, 12f); lineTo(18f, 6.5f); moveTo(12f, 12f); verticalLineTo(5f)
            moveTo(6f, 4.5f); arcToRelative(1.6f, 1.6f, 0f, true, true, 0f, 3.2f); arcToRelative(1.6f, 1.6f, 0f, true, true, 0f, -3.2f)
            moveTo(18f, 4.5f); arcToRelative(1.6f, 1.6f, 0f, true, true, 0f, 3.2f); arcToRelative(1.6f, 1.6f, 0f, true, true, 0f, -3.2f)
        }
    }

    val Lock: ImageVector by lazy {
        icon("lock") {
            moveTo(6f, 11f); horizontalLineTo(18f); verticalLineTo(20f); horizontalLineTo(6f); close()
            moveTo(8.5f, 11f); verticalLineTo(8f); curveTo(8.5f, 5.8f, 10f, 4.3f, 12f, 4.3f); curveTo(14f, 4.3f, 15.5f, 5.8f, 15.5f, 8f); verticalLineTo(11f)
            moveTo(12f, 14.5f); verticalLineTo(16.5f)
        }
    }

    /** 限时反射：秒表。 */
    val Timer: ImageVector by lazy {
        icon("timer") {
            moveTo(12f, 6.5f); arcToRelative(7f, 7f, 0f, true, true, 0f, 14f); arcToRelative(7f, 7f, 0f, true, true, 0f, -14f)
            moveTo(12f, 13.5f); verticalLineTo(9.5f); moveTo(10f, 3.5f); horizontalLineTo(14f); moveTo(18f, 6.5f); lineTo(19.5f, 5f)
        }
    }

    /** 备注：毛笔。 */
    val Note: ImageVector by lazy {
        icon("note") {
            moveTo(16.5f, 3.5f); lineTo(20.5f, 7.5f); lineTo(9f, 19f); lineTo(4f, 20f); lineTo(5f, 15f); close()
            moveTo(14f, 6f); lineTo(18f, 10f)
        }
    }

    /** 剪枝：剪刀。 */
    val Prune: ImageVector by lazy {
        icon("prune") {
            moveTo(6f, 4.5f); arcToRelative(2.5f, 2.5f, 0f, true, true, 0f, 5f); arcToRelative(2.5f, 2.5f, 0f, true, true, 0f, -5f)
            moveTo(6f, 14.5f); arcToRelative(2.5f, 2.5f, 0f, true, true, 0f, 5f); arcToRelative(2.5f, 2.5f, 0f, true, true, 0f, -5f)
            moveTo(8.2f, 8.2f); lineTo(20f, 17f); moveTo(8.2f, 15.8f); lineTo(20f, 7f)
        }
    }

    val Restore: ImageVector by lazy {
        icon("restore") {
            moveTo(4.5f, 12f); curveTo(4.5f, 7.9f, 7.9f, 4.5f, 12f, 4.5f); curveTo(16.1f, 4.5f, 19.5f, 7.9f, 19.5f, 12f); curveTo(19.5f, 16.1f, 16.1f, 19.5f, 12f, 19.5f)
            curveTo(9.6f, 19.5f, 7.5f, 18.4f, 6.1f, 16.6f); moveTo(4.5f, 8f); verticalLineTo(12f); horizontalLineTo(8.5f)
        }
    }

    /** 骨架：脊骨。 */
    val Skeleton: ImageVector by lazy {
        icon("skeleton") {
            moveTo(12f, 3.5f); verticalLineTo(20.5f)
            moveTo(7f, 6.5f); horizontalLineTo(17f); moveTo(8f, 10.5f); horizontalLineTo(16f); moveTo(8.5f, 14.5f); horizontalLineTo(15.5f); moveTo(9.5f, 18.5f); horizontalLineTo(14.5f)
        }
    }

    val Star: ImageVector by lazy {
        icon("star") {
            moveTo(12f, 3.8f); lineTo(14.4f, 9f); lineTo(20f, 9.6f); lineTo(15.8f, 13.4f); lineTo(17f, 19f); lineTo(12f, 16.1f)
            lineTo(7f, 19f); lineTo(8.2f, 13.4f); lineTo(4f, 9.6f); lineTo(9.6f, 9f); close()
        }
    }

    val Close: ImageVector by lazy { icon("close") { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) } }
}
