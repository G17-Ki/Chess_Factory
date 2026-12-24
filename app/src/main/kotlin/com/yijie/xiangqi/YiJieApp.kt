package com.yijie.xiangqi

import android.app.Application
import com.yijie.xiangqi.audio.GameFeedback
import com.yijie.xiangqi.audio.Haptics
import com.yijie.xiangqi.audio.MutableFeedbackSettings
import com.yijie.xiangqi.audio.SoundEngine
import com.yijie.xiangqi.audio.SoundHapticFeedback
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.ui.AppPreferences
import com.yijie.xiangqi.ui.applyFrom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 进程级单例：数据层容器 [DataGraph]、外观偏好、音效/触感设置与反馈出口。
 * 外观与反馈偏好是 DataStore 设置的 Compose 镜像：设置流每次变化都会同步到这两个状态对象，
 * 写入统一走 `graph.settings.update { ... }`，界面自动重组。
 */
class YiJieApp : Application() {
    val graph: DataGraph by lazy { DataGraph.get(this) }
    val preferences = AppPreferences()
    val feedbackSettings = MutableFeedbackSettings()

    val sound: SoundEngine by lazy { SoundEngine(this, feedbackSettings) }
    val haptics: Haptics by lazy { Haptics(this, feedbackSettings) }
    val feedback: GameFeedback by lazy { SoundHapticFeedback(sound, haptics) }

    /** 首次设置值是否已经同步（避免冷启动时主题从默认值闪变）。 */
    @Volatile var settingsLoaded: Boolean = false
        private set

    override fun onCreate() {
        super.onCreate()
        // 提前在后台合成并预载音效，首步落子即可发声
        sound
        graph.scope.launch {
            graph.settings.settings
                .catch { emit(Settings()) }
                .collect { s ->
                    withContext(Dispatchers.Main) {
                        preferences.applyFrom(s)
                        feedbackSettings.applyFrom(s)
                        settingsLoaded = true
                    }
                }
        }
        // 后台预装知识库（首启约 10MB 拷贝），进入任何页面时即可秒开
        graph.scope.launch(Dispatchers.IO) { runCatching { graph.knowledge() } }
    }
}
