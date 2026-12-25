package com.yijie.xiangqi.ui.screens.spar

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette

// ---------------------------------------------------------------- 胜率（与赛后复盘同一模型）

/**
 * 实时胜率条与赛后复盘使用同一胜率来源：GameAnalyzer.humanWin（cp 平滑逻辑映射，杀棋饱和），
 * 避免 Pikafish 原生 WDL 与复盘曲线两套口径。返回红方视角的 Wdl（千分比，无和棋段）。
 */
fun redWinWdl(res: SearchResult, line: PvInfo? = res.best): Wdl? {
    val pv = line ?: return null
    val w = GameAnalyzer.humanWin(pv)
    val red = if (res.sideToMove == Side.RED) w else 1.0 - w
    val r = (red * 1000).toInt().coerceIn(0, 1000)
    return Wdl(r, 0, 1000 - r)
}

/** 红方胜率百分比文本。 */
fun Wdl.redPercent(): Int = if (total == 0) 50 else (win * 100 / total)

// ---------------------------------------------------------------- 本地进度（等级分 / 星级）

/**
 * 进阶实战的小型本地进度：战术等级分、做对过的题、残局星级。
 * FSRS 卡片与作答日志仍写入用户库（TrainingRepository），这里只保存界面需要的轻量状态。
 */
class SparProgressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("spar_progress", Context.MODE_PRIVATE)

    var puzzleRating: Int
        get() = prefs.getInt(K_RATING, 1200)
        set(v) { prefs.edit().putInt(K_RATING, v).apply() }

    var puzzleAttempts: Int
        get() = prefs.getInt(K_ATTEMPTS, 0)
        set(v) { prefs.edit().putInt(K_ATTEMPTS, v).apply() }

    val solvedPuzzles: Set<Long>
        get() = prefs.getStringSet(K_SOLVED, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    fun markSolved(id: Long) {
        val s = prefs.getStringSet(K_SOLVED, emptySet()).orEmpty().toMutableSet()
        s += id.toString()
        prefs.edit().putStringSet(K_SOLVED, s).apply()
    }

    /** 残局 id → 最佳星级（1..3）。 */
    val endgameStars: Map<Long, Int>
        get() = prefs.getString(K_STARS, "").orEmpty().split(',').mapNotNull {
            val (id, st) = it.split(':').takeIf { p -> p.size == 2 } ?: return@mapNotNull null
            (id.toLongOrNull() ?: return@mapNotNull null) to (st.toIntOrNull() ?: return@mapNotNull null)
        }.toMap()

    fun recordStars(id: Long, stars: Int) {
        val m = endgameStars.toMutableMap()
        m[id] = maxOf(m[id] ?: 0, stars)
        prefs.edit().putString(K_STARS, m.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
    }

    private companion object {
        const val K_RATING = "puzzle_rating"
        const val K_ATTEMPTS = "puzzle_attempts"
        const val K_SOLVED = "puzzle_solved"
        const val K_STARS = "endgame_stars"
    }
}

// ---------------------------------------------------------------- 图标（与 YiJieIcons 同一简笔风格）

object SparIcons {
    private fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
            )
        }.build()

    /** 认输：小旗。 */
    val Resign: ImageVector by lazy {
        icon("resign") {
            moveTo(6f, 21f); verticalLineTo(4f)
            moveTo(6f, 4.5f); curveTo(9f, 3f, 12f, 6.5f, 18.5f, 4.8f); verticalLineTo(12.5f); curveTo(12f, 14.2f, 9f, 10.7f, 6f, 12.2f)
        }
    }

    /** 求和：天平。 */
    val Draw: ImageVector by lazy {
        icon("draw") {
            moveTo(12f, 4f); verticalLineTo(20f); moveTo(8f, 20f); horizontalLineTo(16f)
            moveTo(4.5f, 7f); horizontalLineTo(19.5f)
            moveTo(4.5f, 7f); lineTo(2.5f, 13f); curveTo(3.5f, 14.5f, 5.5f, 14.5f, 6.5f, 13f); close()
            moveTo(19.5f, 7f); lineTo(17.5f, 13f); curveTo(18.5f, 14.5f, 20.5f, 14.5f, 21.5f, 13f); close()
        }
    }

    /** 列表 / 选关。 */
    val List: ImageVector by lazy {
        icon("list") {
            moveTo(9f, 6f); horizontalLineTo(20f); moveTo(9f, 12f); horizontalLineTo(20f); moveTo(9f, 18f); horizontalLineTo(20f)
            moveTo(4.5f, 6f); lineTo(5f, 6f); moveTo(4.5f, 12f); lineTo(5f, 12f); moveTo(4.5f, 18f); lineTo(5f, 18f)
        }
    }

    /** 下一题：双箭头。 */
    val Skip: ImageVector by lazy {
        icon("skip") { moveTo(5f, 6f); lineTo(11f, 12f); lineTo(5f, 18f); moveTo(12f, 6f); lineTo(18f, 12f); lineTo(12f, 18f) }
    }

    /** 答案：眼睛。 */
    val Reveal: ImageVector by lazy {
        icon("reveal") {
            moveTo(2.5f, 12f); curveTo(5f, 7f, 8.5f, 5.5f, 12f, 5.5f); curveTo(15.5f, 5.5f, 19f, 7f, 21.5f, 12f)
            curveTo(19f, 17f, 15.5f, 18.5f, 12f, 18.5f); curveTo(8.5f, 18.5f, 5f, 17f, 2.5f, 12f); close()
            moveTo(12f, 9f); curveTo(13.7f, 9f, 15f, 10.3f, 15f, 12f); curveTo(15f, 13.7f, 13.7f, 15f, 12f, 15f)
            curveTo(10.3f, 15f, 9f, 13.7f, 9f, 12f); curveTo(9f, 10.3f, 10.3f, 9f, 12f, 9f); close()
        }
    }
}

// ---------------------------------------------------------------- 组件

/** 顶部三段式切换（宣纸底 + 朱砂选中）。 */
@Composable
fun SegmentedTabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) scheme.primaryContainer else Color.Transparent, label = "seg-bg")
            Box(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(bg)
                    .clickable(role = Role.Tab) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontFamily = BrandKaiFamily,
                    fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 横向可滚动的单选标签行。 */
@Composable
fun <T> ChoiceChips(
    items: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            FilterChip(
                selected = item == selected,
                onClick = { onSelect(item) },
                enabled = enabled,
                label = { Text(label(item), maxLines = 1) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
    }
}

/** 底部主操作按钮（朱砂印章风格，便于单手拇指点按）。 */
@Composable
fun SealButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, secondary: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val bg = if (secondary) scheme.surfaceContainerHigh else ink
    val fg = if (secondary) scheme.onSurface else Color(0xFFFFF6E8)
    Box(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, if (secondary) scheme.outlineVariant else ink.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontFamily = BrandKaiFamily, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** 底部按钮行容器。 */
@Composable
fun SealRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 小号键值格（复盘面板用）。 */
@Composable
fun StatCell(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.7f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 「样本不足」这类四字结论在四等分格里放不下 20sp，按字数收缩避免被截成「样本」
        val size = if (value.length >= 4 && value.none { it.isDigit() }) 14.sp else 20.sp
        Text(value, color = valueColor, fontFamily = BrandKaiFamily, fontSize = size, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Text(label, color = scheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1)
    }
}

/** 星级文本。 */
fun starsText(n: Int, max: Int = 3): String = "★".repeat(n.coerceIn(0, max)) + "☆".repeat((max - n).coerceIn(0, max))
