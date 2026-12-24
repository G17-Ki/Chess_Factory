package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.InfoLine
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.screens.common.DemoLines
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.delay

/**
 * 开局背谱：按内置主变逐步背诵。走对得到 ✓ 并由对手自动应着；走错播放错误音并逐级给出提示
 * （先高亮起点，再画出箭头）。支持执红/执黑与盲棋模式。
 */
@Composable
fun OpeningsScreen(modifier: Modifier = Modifier) {
    val feedback = LocalGameFeedback.current
    var lineIndex by rememberSaveable { mutableIntStateOf(0) }
    val line = DemoLines.all[lineIndex]
    val full = remember(line) { line.record() }
    var userSide by rememberSaveable { mutableStateOf(Side.RED) }
    var ply by rememberSaveable(lineIndex, userSide) { mutableIntStateOf(0) }
    var mistakes by rememberSaveable(lineIndex, userSide) { mutableIntStateOf(0) }
    var hintLevel by remember(lineIndex, userSide, ply) { mutableIntStateOf(0) }
    var blind by rememberSaveable { mutableStateOf(false) }
    var goodPly by remember(lineIndex, userSide) { mutableIntStateOf(-1) }
    val boardState = rememberBoardState()

    val position = full.positionAt(ply)
    val expected = full.moves.getOrNull(ply)
    val finished = ply >= full.size
    val userTurn = !finished && position.sideToMove == userSide

    // 对手按谱应着
    LaunchedEffect(lineIndex, userSide, ply) {
        if (expected != null && position.sideToMove != userSide) {
            delay(if (ply == 0) 700 else 520)
            feedback.move(position, expected)
            ply += 1
        }
    }
    var celebrated by remember(lineIndex, userSide) { mutableStateOf(false) }
    LaunchedEffect(finished) {
        if (finished && !celebrated && full.size > 0) {
            celebrated = true
            delay(250)
            feedback.success()
        }
    }

    val hints = if (userTurn && hintLevel >= 1 && expected != null) setOf(expected.from) else emptySet()
    val arrows = if (userTurn && hintLevel >= 2 && expected != null) listOf(BoardArrow(expected, ArrowKind.PRIMARY)) else emptyList()
    val lastMove = full.lastMoveAt(ply)
    val badges = if (goodPly > 0 && (ply == goodPly || ply == goodPly + 1)) {
        full.lastMoveAt(goodPly)?.let { listOf(BoardBadge(it.to, MoveBadge.GOOD)) } ?: emptyList()
    } else emptyList()

    val palette = LocalBoardPalette.current
    Column(modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("开局背谱", line.name) {
            StatusPill(
                text = when {
                    finished -> "背谱完成"
                    userTurn -> "轮到你走"
                    else -> "对手应着"
                },
                color = if (finished) MaterialTheme.colorScheme.tertiary else if (userTurn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { if (full.size == 0) 0f else ply.toFloat() / full.size },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = palette.redInk,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            drawStopIndicator = {},
        )
        Spacer(Modifier.height(6.dp))
        BoardWithSidebar { m ->
            XiangqiBoard(
                position = position,
                modifier = m,
                orientation = userSide,
                lastMove = lastMove,
                arrows = arrows,
                badges = badges,
                hints = hints,
                selectableSide = userSide,
                interactive = userTurn,
                blind = blind,
                state = boardState,
                onIllegalMove = { feedback.error() },
                onMove = { m2 ->
                    if (m2 == expected) {
                        feedback.move(position, m2)
                        goodPly = ply + 1
                        ply += 1
                    } else {
                        feedback.error()
                        mistakes += 1
                        hintLevel = (hintLevel + 1).coerceAtMost(2)
                    }
                },
            )
        }
        Spacer(Modifier.height(4.dp))
        MoveListStrip(
            labels = (1..ply).map { full.label(it) },
            currentPly = ply,
            onSelectPly = { target ->
                // 回到更早的一步重新背（只能回退到己方待走的局面）
                var t = target.coerceIn(0, ply)
                if (full.positionAt(t).sideToMove != userSide && t > 0) t -= 1
                ply = t
            },
        )
        InfoLine(
            text = when {
                finished -> "整条主变背诵完毕，失误 $mistakes 次。可换边或切换下一套定式。"
                userTurn && hintLevel >= 2 -> "按箭头走出正确着法。"
                userTurn && hintLevel == 1 -> "提示：闪烁的棋子该动了。"
                userTurn -> "第 ${position.fullmoveNumber} 回合，请走出谱着。"
                else -> "对手按谱应着中…"
            },
            accent = "${ply}/${full.size}",
        )
        Spacer(Modifier.height(8.dp))
        ToolBar {
            ToolButton(YiJieIcons.Hint, "提示", onClick = { hintLevel = (hintLevel + 1).coerceAtMost(2) }, enabled = userTurn)
            ToolButton(YiJieIcons.Blind, "盲棋", onClick = { blind = !blind }, selected = blind)
            ToolButton(YiJieIcons.Flip, if (userSide == Side.RED) "执黑" else "执红", onClick = { userSide = userSide.opponent })
            ToolButton(YiJieIcons.Openings, "换定式", onClick = { lineIndex = (lineIndex + 1) % DemoLines.all.size })
            ToolButton(YiJieIcons.Restart, "重来", onClick = { ply = 0; mistakes = 0; goodPly = -1; celebrated = false })
        }
        Spacer(Modifier.height(12.dp))
    }
}
