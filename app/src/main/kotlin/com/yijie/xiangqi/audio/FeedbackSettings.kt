package com.yijie.xiangqi.audio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 音效与触感的全局偏好。保持为极小接口，后续由 :core-data 的设置仓库实现并驱动
 * （例如把 DataStore 的 Flow 收集到实现类的字段中）。
 */
interface FeedbackSettings {
    /** 全局静音。 */
    val muted: Boolean
    /** 音效音量 0..1。 */
    val volume: Float
    /** 是否启用触感反馈。 */
    val hapticsEnabled: Boolean
}

/** 由 Compose 状态承载的可变实现：界面开关立即生效，且读取方会自动重组。 */
class MutableFeedbackSettings(
    muted: Boolean = false,
    volume: Float = 0.85f,
    hapticsEnabled: Boolean = true,
) : FeedbackSettings {
    override var muted: Boolean by mutableStateOf(muted)
    override var volume: Float by mutableFloatStateOf(volume.coerceIn(0f, 1f))
    override var hapticsEnabled: Boolean by mutableStateOf(hapticsEnabled)

    fun updateVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
    }

    /** 实际播放增益：静音或音量为 0 时返回 0。 */
    val effectiveGain: Float get() = if (muted) 0f else volume
}

/** 计算实际增益（静音优先）。 */
fun FeedbackSettings.gain(): Float = if (muted) 0f else volume.coerceIn(0f, 1f)
