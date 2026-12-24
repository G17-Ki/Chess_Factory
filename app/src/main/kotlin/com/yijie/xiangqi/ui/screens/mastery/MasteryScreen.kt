package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.audio.MoveEvent
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.mastery.Dimension
import com.yijie.xiangqi.training.mastery.RankModel
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.LocalFeedbackSettings
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.BoardDisplayOptions
import com.yijie.xiangqi.ui.board.LocalBoardDisplay
import com.yijie.xiangqi.ui.board.PieceGlyphStyle
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.screens.common.DemoLines
import com.yijie.xiangqi.ui.theme.AppTheme
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalAppTheme
import com.yijie.xiangqi.ui.theme.YiJieTheme
import androidx.compose.runtime.CompositionLocalProvider

/**
 * 段位成长：业5~业9 段位阶梯与晋级要求（来自 RankModel），以及外观主题、棋子字形、
 * 坐标/动画、静音/音量/触感等全局偏好（即时生效）。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MasteryScreen(modifier: Modifier = Modifier) {
    val prefs = LocalAppPreferences.current
    val sound = LocalFeedbackSettings.current
    val feedback = LocalGameFeedback.current
    Column(modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("段位成长", "业5 → 业9 · 五维能力晋级")
        RankLadder()

        SectionCard("棋盘主题") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTheme.entries.forEach { t ->
                    ThemeCard(t, selected = prefs.theme == t, modifier = Modifier.weight(1f)) { prefs.theme = t }
                }
            }
        }

        SectionCard("棋子与棋盘") {
            Text("棋子字形", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                PieceGlyphStyle.entries.forEachIndexed { i, g ->
                    SegmentedButton(
                        selected = prefs.glyphStyle == g,
                        onClick = { prefs.glyphStyle = g },
                        shape = SegmentedButtonDefaults.itemShape(i, PieceGlyphStyle.entries.size),
                    ) { Text(if (g == PieceGlyphStyle.TRADITIONAL) "繁体 帥俥傌" else "简体 帅车马") }
                }
            }
            SwitchRow("显示棋盘坐标", "红方一~九在下，黑方 1~9 在上，翻转自动换位", prefs.showCoordinates) { prefs.showCoordinates = it }
            SwitchRow("走子动画", "约 150ms 弧线抬子与落影", prefs.animateMoves) { prefs.animateMoves = it }
        }

        SectionCard("声音与触感") {
            SwitchRow("静音", "关闭全部音效（触感不受影响）", sound.muted) { sound.muted = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("音量", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(56.dp))
                Slider(
                    value = sound.volume,
                    onValueChange = { sound.updateVolume(it) },
                    enabled = !sound.muted,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Text("${(sound.volume * 100).toInt()}", modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
            }
            SwitchRow("触感反馈", "落子轻 · 吃子中 · 将军/绝杀强", sound.hapticsEnabled) { sound.hapticsEnabled = it }
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { feedback.event(MoveEvent.MOVE) }, label = { Text("落子") })
                AssistChip(onClick = { feedback.event(MoveEvent.CAPTURE) }, label = { Text("吃子") })
                AssistChip(onClick = { feedback.event(MoveEvent.CHECK) }, label = { Text("将军") })
                AssistChip(onClick = { feedback.event(MoveEvent.MATE) }, label = { Text("绝杀") })
                AssistChip(onClick = { feedback.error() }, label = { Text("错误") })
                AssistChip(onClick = { feedback.success() }, label = { Text("成功") })
            }
        }

        SectionCard("关于") {
            Text(
                "弈阶 · 离线象棋训练。引擎 Pikafish（GPL-3.0），棋子与河界字体为霞鹜文楷子集（SIL OFL 1.1，改名 YiJie Kai）。音效全部程序化合成。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun RankLadder() {
    val scheme = MaterialTheme.colorScheme
    SectionCard("段位阶梯") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Rank.entries.forEach { r ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val warm = 0.35f + 0.13f * (r.ordinal)
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Brush.radialGradient(listOf(Color(0xFFD9483B).copy(alpha = warm), Color(0xFF8E1A12).copy(alpha = warm + 0.1f))))
                            .border(1.5.dp, Color(0xFFE9C27A), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${r.level}", color = Color(0xFFFFF4DF), fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = BrandKaiFamily)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(r.label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurface)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        RankModel.REQUIREMENTS.forEach { req ->
            val dims = Dimension.entries.joinToString("  ") { d -> "${d.label.take(2)}${req.minScores[d]?.toInt() ?: 0}" }
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("晋${req.target.label}", style = MaterialTheme.typography.titleSmall, color = scheme.primary, modifier = Modifier.width(52.dp))
                Column(Modifier.weight(1f)) {
                    Text(dims, style = MaterialTheme.typography.bodySmall, color = scheme.onSurface)
                    Text("考试 ${req.examGames} 局需 ≥ ${req.examPoints} 分", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 主题卡：用该主题实时渲染一块迷你棋盘（中炮开局 + 箭头 + 徽章）。 */
@Composable
private fun ThemeCard(theme: AppTheme, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val outer = MaterialTheme.colorScheme
    val record = remember { DemoLines.CentralCannonRook.record() }
    val pos = record.positionAt(3)
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) outer.primary else outer.outlineVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        YiJieTheme(theme) {
            CompositionLocalProvider(LocalBoardDisplay provides BoardDisplayOptions(showCoordinates = false, animateMoves = false, glyphStyle = LocalAppPreferences.current.glyphStyle)) {
                Box(Modifier.clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(LocalAppTheme.current.backdrop))) {
                    XiangqiBoard(
                        position = pos,
                        modifier = Modifier.fillMaxWidth(),
                        lastMove = record.lastMoveAt(3),
                        arrows = listOf(BoardArrow(Move.parse("i0h0"), ArrowKind.PRIMARY)),
                        badges = listOf(BoardBadge(record.lastMoveAt(3)!!.to, MoveBadge.GOOD)),
                        selectableSide = null,
                        interactive = false,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(theme.label, style = MaterialTheme.typography.labelLarge, color = if (selected) outer.primary else outer.onSurface, maxLines = 1, softWrap = false, fontSize = 12.sp, letterSpacing = 0.sp)
        Text(theme.blurb, style = MaterialTheme.typography.labelSmall, color = outer.onSurfaceVariant, maxLines = 1, fontSize = 9.sp)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
