package com.yijie.xiangqi

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.LocalFeedbackSettings
import com.yijie.xiangqi.ui.YiJieAppShell
import com.yijie.xiangqi.ui.board.LocalBoardDisplay
import com.yijie.xiangqi.ui.board.VolumeKeyDispatcher
import com.yijie.xiangqi.ui.theme.YiJieTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as YiJieApp
        setContent {
            val prefs = app.preferences
            val theme = prefs.theme
            LaunchedEffect(theme) {
                val style = if (theme.isDark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            YiJieTheme(theme) {
                CompositionLocalProvider(
                    LocalAppPreferences provides prefs,
                    LocalFeedbackSettings provides app.feedbackSettings,
                    LocalGameFeedback provides app.feedback,
                    LocalBoardDisplay provides prefs.display,
                ) {
                    YiJieAppShell()
                }
            }
        }
    }

    /** 音量键翻步：仅当前页面注册了处理器时拦截，否则保持系统音量调节。 */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val delta = VolumeKeyDispatcher.deltaForKey(event.keyCode)
        if (delta != 0 && VolumeKeyDispatcher.global.hasHandler) {
            if (event.action == KeyEvent.ACTION_DOWN) VolumeKeyDispatcher.global.dispatch(delta)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
