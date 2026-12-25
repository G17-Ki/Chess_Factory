package com.yijie.xiangqi.ui.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yijie.xiangqi.ui.icons.YiJieIcons
import kotlinx.coroutines.delay

/** 自动播放倍速。 */
enum class PlaybackSpeed(val factor: Float, val label: String) {
    HALF(0.5f, "0.5×"), NORMAL(1f, "1×"), DOUBLE(2f, "2×"), QUAD(4f, "4×");

    /** 每步间隔（毫秒）。 */
    val intervalMs: Long get() = (BASE_INTERVAL_MS / factor).toLong()

    fun next(): PlaybackSpeed = entries[(ordinal + 1) % entries.size]

    companion object {
        const val BASE_INTERVAL_MS = 1200L
    }
}

/**
 * 打谱控制条：首步/上一步/播放暂停/下一步/末步 + 倍速 + 时间轴滑块。
 * 无状态：ply 与播放状态由调用方持有；自动播放的节拍由 [AutoplayEffect] 驱动。
 */
@Composable
fun PlaybackControls(
    ply: Int,
    maxPly: Int,
    onPlyChange: (Int) -> Unit,
    playing: Boolean,
    onPlayingChange: (Boolean) -> Unit,
    speed: PlaybackSpeed,
    onSpeedChange: (PlaybackSpeed) -> Unit,
    modifier: Modifier = Modifier,
    showTimeline: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        if (showTimeline) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                Slider(
                    value = ply.toFloat(),
                    onValueChange = { onPlyChange(it.toInt().coerceIn(0, maxPly)) },
                    valueRange = 0f..maxPly.coerceAtLeast(1).toFloat(),
                    enabled = maxPly > 0,
                    colors = SliderDefaults.colors(
                        activeTrackColor = scheme.primary,
                        thumbColor = scheme.primary,
                        inactiveTrackColor = scheme.surfaceVariant,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .padding(horizontal = 8.dp),
                )
            }
        }
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                IconButton(onClick = { onPlayingChange(false); onPlyChange(0) }, enabled = ply > 0, modifier = Modifier.size(40.dp)) { Icon(YiJieIcons.First, "回到开局") }
                IconButton(onClick = { onPlayingChange(false); onPlyChange(ply - 1) }, enabled = ply > 0, modifier = Modifier.size(40.dp)) { Icon(YiJieIcons.Prev, "上一步") }
                FilledIconButton(
                    onClick = { onPlayingChange(!playing) },
                    enabled = playing || ply < maxPly,
                    modifier = Modifier.size(44.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
                ) { Icon(if (playing) YiJieIcons.Pause else YiJieIcons.Play, if (playing) "暂停" else "自动播放") }
                IconButton(onClick = { onPlayingChange(false); onPlyChange(ply + 1) }, enabled = ply < maxPly, modifier = Modifier.size(40.dp)) { Icon(YiJieIcons.Next, "下一步") }
                IconButton(onClick = { onPlayingChange(false); onPlyChange(maxPly) }, enabled = ply < maxPly, modifier = Modifier.size(40.dp)) { Icon(YiJieIcons.Last, "跳到末步") }
                TextButton(onClick = { onSpeedChange(speed.next()) }, modifier = Modifier.width(56.dp).height(36.dp)) {
                    Text(speed.label, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** 自动播放节拍：playing 时按倍速间隔调用 [onAdvance]，到达末步自动停止。 */
@Composable
fun AutoplayEffect(playing: Boolean, speed: PlaybackSpeed, ply: Int, maxPly: Int, onAdvance: () -> Unit, onFinished: () -> Unit) {
    val advance by rememberUpdatedState(onAdvance)
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(playing, speed, ply, maxPly) {
        if (!playing) return@LaunchedEffect
        if (ply >= maxPly) {
            finished()
            return@LaunchedEffect
        }
        delay(speed.intervalMs)
        advance()
    }
}
