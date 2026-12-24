package com.yijie.xiangqi.ui.screens.study

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.ui.board.AutoplayEffect
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.EvalGraph
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.PlaybackControls
import com.yijie.xiangqi.ui.board.PlaybackSpeed
import com.yijie.xiangqi.ui.board.VolumeKeyStepper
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
import com.yijie.xiangqi.ui.screens.common.DemoLines
import com.yijie.xiangqi.ui.screens.common.rememberPikafish
import com.yijie.xiangqi.ui.screens.common.searcher
import kotlinx.coroutines.delay

/**
 * 高速打谱：棋谱回放（按钮 / 棋盘横滑 / 音量键 / 时间轴 / 0.5×–4× 自动播放），
 * 后台 Pikafish 复盘生成胜率曲线、转折点与逐步徽章；在任意一步走出新着即形成分支并重新复盘。
 */
@Composable
fun StudyScreen(modifier: Modifier = Modifier) {
    val feedback = LocalGameFeedback.current
    val engine = rememberPikafish()
    var lineIndex by rememberSaveable { mutableIntStateOf(1) }
    var record by remember(lineIndex) { mutableStateOf(DemoLines.all[lineIndex].record()) }
    var ply by rememberSaveable(lineIndex) { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var speed by rememberSaveable { mutableStateOf(PlaybackSpeed.NORMAL) }
    var orientation by rememberSaveable { mutableStateOf(Side.RED) }
    var report by remember(lineIndex) { mutableStateOf<GameReport?>(null) }
    var progress by remember { mutableStateOf(0 to 0) }
    var analysisError by remember { mutableStateOf<String?>(null) }
    val boardState = rememberBoardState()

    fun goTo(target: Int) {
        val t = target.coerceIn(0, record.size)
        if (t == ply + 1) record.moves.getOrNull(ply)?.let { feedback.move(record.positionAt(ply), it) }
        ply = t
    }

    VolumeKeyStepper { d -> playing = false; goTo(ply + d) }
    AutoplayEffect(playing, speed, ply, record.size, onAdvance = { goTo(ply + 1) }, onFinished = { playing = false })

    // 复盘分析（棋谱变化后防抖重跑）
    LaunchedEffect(record.moves) {
        report = null
        analysisError = null
        delay(500)
        val start = Fen.format(record.start)
        try {
            report = GameAnalyzer(engine.searcher()).analyze(
                startFen = start,
                moves = record.moves,
                limit = SearchLimit(depth = 11),
                explain = false,
                onProgress = { done, total -> progress = done to total },
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            analysisError = t.message ?: "引擎不可用"
        }
    }

    val r = report
    val badgeByPly: Map<Int, MoveBadge> = r?.plies?.associate { it.ply to it.badge } ?: emptyMap()
    val lastMove = record.lastMoveAt(ply)
    val badges = listOfNotNull(lastMove?.let { m -> badgeByPly[ply]?.let { BoardBadge(m.to, it) } })
    val evals: List<Int?> = r?.evalCurve ?: List(record.size + 1) { null }
    val redWin = r?.winCurve?.getOrNull(ply)?.toFloat()

    Column(modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("高速打谱", DemoLines.all[lineIndex].name) {
            StatusPill(
                when {
                    analysisError != null -> "复盘不可用"
                    r != null -> "复盘完成"
                    progress.second > 0 -> "复盘 ${progress.first}/${progress.second}"
                    else -> "准备复盘"
                },
            )
        }
        BoardWithSidebar(
            sidebar = { m ->
                if (redWin != null) WdlBar(redWin, 0f, 1f - redWin, m, orientation) else WdlBar(null, m, orientation)
            },
        ) { m ->
            XiangqiBoard(
                position = record.positionAt(ply),
                modifier = m,
                orientation = orientation,
                lastMove = lastMove,
                badges = badges,
                state = boardState,
                onSwipe = { d -> playing = false; goTo(ply + d) },
                onIllegalMove = { feedback.error() },
                onMove = { mv ->
                    playing = false
                    val before = record.positionAt(ply)
                    feedback.move(before, mv)
                    record = record.play(ply, mv)
                    ply += 1
                },
            )
        }
        Spacer(Modifier.height(4.dp))
        MoveListStrip(
            labels = (1..record.size).map { record.label(it) },
            currentPly = ply,
            onSelectPly = { playing = false; ply = it },
            badges = badgeByPly,
        )
        EvalGraph(
            evals = evals,
            currentPly = ply,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp).height(80.dp),
            turningPoints = r?.turningPoints ?: emptyList(),
            onSelectPly = { playing = false; ply = it },
        )
        val current = r?.plies?.getOrNull(ply - 1)
        InfoLine(
            text = when {
                analysisError != null -> "复盘失败：$analysisError"
                current != null -> "${current.chinese} · ${current.badge.label}" + if (current.cpLoss > 0) " · 损失 ${current.cpLoss}cp" else ""
                ply == 0 -> "滑动棋盘、按音量键或点按钮翻步；在任意一步落子可开辟变着。"
                else -> "分析中…"
            },
            accent = r?.let { "红 ${it.red.performance.label} · 黑 ${it.black.performance.label}" },
        )
        PlaybackControls(
            ply = ply,
            maxPly = record.size,
            onPlyChange = { goTo(it) },
            playing = playing,
            onPlayingChange = { playing = it },
            speed = speed,
            onSpeedChange = { speed = it },
        )
        ToolBar {
            ToolButton(YiJieIcons.Flip, "翻转", onClick = { orientation = orientation.opponent })
            ToolButton(YiJieIcons.Undo, "删除后续", onClick = { record = record.truncate(ply) }, enabled = ply < record.size)
            ToolButton(YiJieIcons.Study, "换棋谱", onClick = { playing = false; lineIndex = (lineIndex + 1) % DemoLines.all.size })
            ToolButton(YiJieIcons.Restart, "原谱", onClick = { playing = false; record = DemoLines.all[lineIndex].record(); ply = 0 })
        }
        Spacer(Modifier.height(12.dp))
    }
}
