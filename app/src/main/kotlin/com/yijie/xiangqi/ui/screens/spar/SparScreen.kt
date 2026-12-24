package com.yijie.xiangqi.ui.screens.spar

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.TerminalStatus
import com.yijie.xiangqi.engine.Wdl
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.sparring.HumanLikePlayer
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.WdlBar
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.InfoLine
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.screens.common.rememberPikafish
import com.yijie.xiangqi.ui.screens.common.searcher
import kotlinx.coroutines.delay

/**
 * 进阶实战：与拟人化分段陪练（业5~业9，Pikafish Multi-PV + WDL）对弈。
 * 陪练思考时棋盘输入锁定；侧栏显示陪练搜索得到的胜和负概率。
 */
@Composable
fun SparScreen(modifier: Modifier = Modifier) {
    val feedback = LocalGameFeedback.current
    val engine = rememberPikafish()
    val player = remember(engine) { HumanLikePlayer(engine.searcher()) }
    var rank by rememberSaveable { mutableStateOf(Rank.L7) }
    var userSide by rememberSaveable { mutableStateOf(Side.RED) }
    var record by remember { mutableStateOf(GameRecord.of()) }
    var gameId by remember { mutableIntStateOf(0) }
    var thinking by remember { mutableStateOf(false) }
    var wdl by remember { mutableStateOf<Wdl?>(null) }
    var reason by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val boardState = rememberBoardState()

    val position = record.positionAt(record.size)
    val terminal = position.terminalStatus()

    LaunchedEffect(gameId, record.size, userSide) {
        if (terminal != null || position.sideToMove == userSide) return@LaunchedEffect
        thinking = true
        error = null
        try {
            val started = System.currentTimeMillis()
            val choice = player.choose(position.copy(), HumanLikePlayer.Params(rank))
            val elapsed = System.currentTimeMillis() - started
            if (elapsed < 450) delay(450 - elapsed)
            choice.search?.redWdl()?.let { wdl = it }
            reason = choice.reason.label
            feedback.move(position, choice.move)
            record = record.play(record.size, choice.move)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            error = t.message ?: "陪练引擎不可用"
        } finally {
            thinking = false
        }
    }

    val statusText = when {
        terminal == TerminalStatus.CHECKMATE -> if (position.sideToMove == userSide) "你被将死" else "绝杀取胜"
        terminal == TerminalStatus.STALEMATE -> if (position.sideToMove == userSide) "你被困毙" else "困毙取胜"
        thinking -> "${rank.label} 思考中…"
        error != null -> "引擎异常"
        else -> "轮到你走"
    }

    Column(modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("进阶实战", "拟人化陪练 · ${rank.label} · 你执${if (userSide == Side.RED) "红" else "黑"}") {
            StatusPill(
                statusText,
                color = when {
                    terminal != null && position.sideToMove != userSide -> MaterialTheme.colorScheme.tertiary
                    terminal != null || error != null -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                },
            )
        }
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Rank.entries.forEach { r ->
                FilterChip(
                    selected = r == rank,
                    onClick = { rank = r },
                    label = { Text(r.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }
        BoardWithSidebar(
            sidebar = { m -> WdlBar(wdl, m, userSide) },
        ) { m ->
            XiangqiBoard(
                position = position,
                modifier = m,
                orientation = userSide,
                lastMove = record.lastMoveAt(record.size),
                selectableSide = userSide,
                interactive = terminal == null,
                inputLocked = thinking,
                state = boardState,
                onIllegalMove = { feedback.error() },
                onMove = { mv ->
                    feedback.move(position, mv)
                    record = record.play(record.size, mv)
                },
            )
        }
        Spacer(Modifier.height(4.dp))
        MoveListStrip(
            labels = (1..record.size).map { record.label(it) },
            currentPly = record.size,
            onSelectPly = {},
        )
        InfoLine(
            text = error?.let { "陪练暂不可用：$it" } ?: reason?.let { "陪练上一手：$it" } ?: "选择段位后直接落子开局；执黑时陪练先行。",
            accent = wdl?.let { w -> if (w.total > 0) "红胜率 ${(w.expectation * 100).toInt()}%" else null },
        )
        Spacer(Modifier.height(8.dp))
        ToolBar {
            ToolButton(
                YiJieIcons.Undo, "悔棋",
                onClick = {
                    // 退回到己方待走的局面
                    var target = record.size - 1
                    while (target > 0 && record.positionAt(target).sideToMove != userSide) target--
                    record = record.truncate(target.coerceAtLeast(0))
                    gameId++
                },
                enabled = !thinking && record.size > 0,
            )
            ToolButton(YiJieIcons.Flip, if (userSide == Side.RED) "执黑" else "执红", onClick = {
                userSide = userSide.opponent
                record = GameRecord.of()
                wdl = null
                reason = null
                gameId++
            })
            ToolButton(YiJieIcons.Restart, "新局", onClick = {
                record = GameRecord.of()
                wdl = null
                reason = null
                error = null
                gameId++
            })
        }
        Spacer(Modifier.height(12.dp))
    }
}
