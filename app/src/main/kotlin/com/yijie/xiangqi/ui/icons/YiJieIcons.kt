package com.yijie.xiangqi.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 弈阶自绘线性图标（24dp 网格，2dp 线宽），统一新中式简笔风格，避免引入庞大的图标库。
 */
object YiJieIcons {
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

    /** 课程书院：带卷首签条的典籍讲堂。 */
    val Courses: ImageVector by lazy {
        icon("courses") {
            moveTo(4.5f, 5f); horizontalLineTo(19.5f); verticalLineTo(19.5f); horizontalLineTo(4.5f); close()
            moveTo(8.5f, 5f); verticalLineTo(19.5f)
            moveTo(11.5f, 9f); horizontalLineTo(16.8f)
            moveTo(11.5f, 12.5f); horizontalLineTo(16.8f)
            moveTo(11.5f, 16f); horizontalLineTo(15f)
            moveTo(14.5f, 3f); verticalLineTo(5f)
        }
    }

    /** 开局背谱：展开的卷轴书。 */
    val Openings: ImageVector by lazy {
        icon("openings") {
            moveTo(12f, 6.5f); curveTo(9.5f, 4.8f, 6.5f, 4.5f, 3.5f, 5f); verticalLineTo(18.5f); curveTo(6.5f, 18f, 9.5f, 18.3f, 12f, 20f)
            curveTo(14.5f, 18.3f, 17.5f, 18f, 20.5f, 18.5f); verticalLineTo(5f); curveTo(17.5f, 4.5f, 14.5f, 4.8f, 12f, 6.5f); close()
            moveTo(12f, 6.5f); verticalLineTo(20f)
            moveTo(6f, 9f); lineTo(9.5f, 9.6f); moveTo(6f, 12f); lineTo(9.5f, 12.6f)
            moveTo(14.5f, 9.6f); lineTo(18f, 9f); moveTo(14.5f, 12.6f); lineTo(18f, 12f)
        }
    }

    /** 飞刀实验室：短刀。 */
    val Traps: ImageVector by lazy {
        icon("traps") {
            moveTo(19.5f, 4.5f); lineTo(9.5f, 14.5f); lineTo(8f, 13f); lineTo(16f, 4.5f); close()
            moveTo(6.5f, 11.5f); lineTo(12.5f, 17.5f)
            moveTo(9.5f, 14.5f); lineTo(5f, 19f)
            moveTo(4f, 18f); lineTo(6f, 20f)
        }
    }

    /** 高速打谱：棋盘格与播放。 */
    val Study: ImageVector by lazy {
        icon("study") {
            moveTo(4f, 4f); horizontalLineTo(20f); verticalLineTo(20f); horizontalLineTo(4f); close()
            moveTo(4f, 12f); horizontalLineTo(20f)
            moveTo(9.3f, 4f); verticalLineTo(9f); moveTo(14.7f, 4f); verticalLineTo(9f)
            moveTo(10f, 14.5f); lineTo(14.5f, 16.5f); lineTo(10f, 18.5f); close()
        }
    }

    /** 进阶实战：棋子与交叉双剑。 */
    val Spar: ImageVector by lazy {
        icon("spar") {
            moveTo(12f, 12f); moveTo(5f, 4.5f); lineTo(15.5f, 15f); moveTo(19f, 4.5f); lineTo(8.5f, 15f)
            moveTo(13.5f, 17f); lineTo(17.5f, 13f); moveTo(6.5f, 13f); lineTo(10.5f, 17f)
            moveTo(15.8f, 17.2f); lineTo(18.8f, 20.2f); moveTo(8.2f, 17.2f); lineTo(5.2f, 20.2f)
        }
    }

    /** 段位成长：阶梯与旗。 */
    val Mastery: ImageVector by lazy {
        icon("mastery") {
            moveTo(3.5f, 20f); horizontalLineTo(20.5f)
            moveTo(5f, 20f); verticalLineTo(16f); horizontalLineTo(9f); verticalLineTo(12f); horizontalLineTo(13f); verticalLineTo(8f); horizontalLineTo(17f); verticalLineTo(20f)
            moveTo(17f, 8f); verticalLineTo(3.5f); lineTo(20.5f, 5f); lineTo(17f, 6.5f)
        }
    }

    val First: ImageVector by lazy { icon("first", true) { moveTo(6f, 5f); horizontalLineTo(8f); verticalLineTo(19f); horizontalLineTo(6f); close(); moveTo(19f, 5.5f); verticalLineTo(18.5f); lineTo(9.5f, 12f); close() } }
    val Prev: ImageVector by lazy { icon("prev", true) { moveTo(16.5f, 5.5f); verticalLineTo(18.5f); lineTo(7f, 12f); close() } }
    val Next: ImageVector by lazy { icon("next", true) { moveTo(7.5f, 5.5f); verticalLineTo(18.5f); lineTo(17f, 12f); close() } }
    val Last: ImageVector by lazy { icon("last", true) { moveTo(16f, 5f); horizontalLineTo(18f); verticalLineTo(19f); horizontalLineTo(16f); close(); moveTo(5f, 5.5f); verticalLineTo(18.5f); lineTo(14.5f, 12f); close() } }
    val Play: ImageVector by lazy { icon("play", true) { moveTo(8f, 5f); verticalLineTo(19f); lineTo(19f, 12f); close() } }
    val Pause: ImageVector by lazy { icon("pause", true) { moveTo(7f, 5f); horizontalLineTo(10.5f); verticalLineTo(19f); horizontalLineTo(7f); close(); moveTo(13.5f, 5f); horizontalLineTo(17f); verticalLineTo(19f); horizontalLineTo(13.5f); close() } }

    /** 翻转棋盘。 */
    val Flip: ImageVector by lazy {
        icon("flip") {
            moveTo(7f, 4f); verticalLineTo(18f); moveTo(4f, 7f); lineTo(7f, 4f); lineTo(10f, 7f)
            moveTo(17f, 20f); verticalLineTo(6f); moveTo(14f, 17f); lineTo(17f, 20f); lineTo(20f, 17f)
        }
    }

    /** 提示：灯笼。 */
    val Hint: ImageVector by lazy {
        icon("hint") {
            moveTo(12f, 3f); verticalLineTo(5f)
            moveTo(8f, 6f); horizontalLineTo(16f); curveTo(19f, 9f, 19f, 14f, 16f, 17f); horizontalLineTo(8f); curveTo(5f, 14f, 5f, 9f, 8f, 6f); close()
            moveTo(12f, 6f); verticalLineTo(17f)
            moveTo(10f, 17f); verticalLineTo(19.5f); horizontalLineTo(14f); verticalLineTo(17f)
            moveTo(12f, 19.5f); verticalLineTo(21.5f)
        }
    }

    /** 悔棋：回旋箭头。 */
    val Undo: ImageVector by lazy {
        icon("undo") {
            moveTo(9f, 5f); lineTo(4.5f, 9.5f); lineTo(9f, 14f)
            moveTo(4.5f, 9.5f); horizontalLineTo(14f); curveTo(17.5f, 9.5f, 19.5f, 12f, 19.5f, 14.75f); curveTo(19.5f, 17.5f, 17.5f, 20f, 14f, 20f); horizontalLineTo(10f)
        }
    }

    /** 重新开始：圆环箭头。 */
    val Restart: ImageVector by lazy {
        icon("restart") {
            moveTo(19f, 12f); curveTo(19f, 15.9f, 15.9f, 19f, 12f, 19f); curveTo(8.1f, 19f, 5f, 15.9f, 5f, 12f); curveTo(5f, 8.1f, 8.1f, 5f, 12f, 5f); curveTo(14.4f, 5f, 16.5f, 6.2f, 17.8f, 8f)
            moveTo(18.2f, 3.8f); verticalLineTo(8.4f); horizontalLineTo(13.6f)
        }
    }

    /** 盲棋：闭目。 */
    val Blind: ImageVector by lazy {
        icon("blind") {
            moveTo(3f, 11f); curveTo(7f, 15.5f, 17f, 15.5f, 21f, 11f)
            moveTo(6f, 13.6f); lineTo(4.5f, 16f); moveTo(10f, 14.8f); lineTo(9.5f, 17.5f); moveTo(14f, 14.8f); lineTo(14.5f, 17.5f); moveTo(18f, 13.6f); lineTo(19.5f, 16f)
        }
    }

    /** 镜像：左右对称。 */
    val Mirror: ImageVector by lazy {
        icon("mirror") {
            moveTo(12f, 3f); verticalLineTo(21f)
            moveTo(9f, 6f); lineTo(3.5f, 17f); horizontalLineTo(9f); close()
            moveTo(15f, 6f); lineTo(20.5f, 17f); horizontalLineTo(15f); close()
        }
    }

    /** 跳至胜负手：闪电。 */
    val Decisive: ImageVector by lazy {
        icon("decisive") { moveTo(13.5f, 3f); lineTo(6f, 13.5f); horizontalLineTo(11.5f); lineTo(10.5f, 21f); lineTo(18f, 10.5f); horizontalLineTo(12.5f); close() }
    }

    /** 声音。 */
    val Sound: ImageVector by lazy {
        icon("sound") {
            moveTo(4f, 9.5f); horizontalLineTo(7.5f); lineTo(12f, 5.5f); verticalLineTo(18.5f); lineTo(7.5f, 14.5f); horizontalLineTo(4f); close()
            moveTo(15f, 9f); curveTo(16.3f, 10.5f, 16.3f, 13.5f, 15f, 15f)
            moveTo(17.8f, 6.5f); curveTo(20.5f, 9.5f, 20.5f, 14.5f, 17.8f, 17.5f)
        }
    }

    val Check: ImageVector by lazy { icon("check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) } }

    /** 返回：左折箭头。 */
    val Back: ImageVector by lazy { icon("back") { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) } }

    /** 分享战报图。 */
    val Share: ImageVector by lazy {
        icon("share") {
            moveTo(12f, 3.5f); verticalLineTo(14.5f)
            moveTo(8f, 7.5f); lineTo(12f, 3.5f); lineTo(16f, 7.5f)
            moveTo(5f, 13.5f); verticalLineTo(19f); horizontalLineTo(19f); verticalLineTo(13.5f)
        }
    }

    /** 导局 / 摆盘。 */
    val Import: ImageVector by lazy {
        icon("import") {
            moveTo(12f, 3.5f); verticalLineTo(14.5f)
            moveTo(8f, 10.5f); lineTo(12f, 14.5f); lineTo(16f, 10.5f)
            moveTo(5f, 15.5f); verticalLineTo(19.5f); horizontalLineTo(19f); verticalLineTo(15.5f)
        }
    }
}
