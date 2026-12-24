package com.yijie.xiangqi

import android.app.Application
import com.yijie.xiangqi.audio.GameFeedback
import com.yijie.xiangqi.audio.Haptics
import com.yijie.xiangqi.audio.MutableFeedbackSettings
import com.yijie.xiangqi.audio.SoundEngine
import com.yijie.xiangqi.audio.SoundHapticFeedback
import com.yijie.xiangqi.ui.AppPreferences

/** 进程级单例：外观偏好、音效/触感设置与反馈出口。 */
class YiJieApp : Application() {
    val preferences = AppPreferences()
    val feedbackSettings = MutableFeedbackSettings()

    val sound: SoundEngine by lazy { SoundEngine(this, feedbackSettings) }
    val haptics: Haptics by lazy { Haptics(this, feedbackSettings) }
    val feedback: GameFeedback by lazy { SoundHapticFeedback(sound, haptics) }

    override fun onCreate() {
        super.onCreate()
        // 提前在后台合成并预载音效，首步落子即可发声
        sound
    }
}
