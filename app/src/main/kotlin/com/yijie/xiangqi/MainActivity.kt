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
import com.yijie.xiangqi.ui.nav.AppNavigator
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver

class MainActivity : ComponentActivity() {
    /** 仅在窗口重新获得前台焦点时递增（严格遵守 Android 10+ 剪贴板读取时机限制）。 */
    private val windowFocusTick = mutableIntStateOf(0)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) windowFocusTick.intValue++
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as YiJieApp
        // 冷启动时等待首个设置值（DataStore 读取通常 <50ms），避免主题从默认值闪变
        splash.setKeepOnScreenCondition { !app.settingsLoaded }
        setContent {
            val nav = rememberSaveableNavigator()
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
                    LocalDataGraph provides app.graph,
                    LocalAppNavigator provides nav,
                ) {
                    YiJieAppShell(focusTick = windowFocusTick.intValue)
                }
            }
        }
    }

    /** 当前 Tab 跨配置变更/进程重建保留；跨页请求为瞬时状态不保存。 */
    @Composable
    private fun rememberSaveableNavigator(): AppNavigator =
        rememberSaveable(saver = Saver<AppNavigator, Int>(save = { it.tab.ordinal }, restore = { AppNavigator(AppTab.entries[it]) })) {
            AppNavigator()
        }

    /** 音量键翻步：仅当前页面注册了处理器时拦截，否则保持系统音量调节。 */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val delta = VolumeKeyDispatcher.deltaForKey(event.keyCode)
        if (delta != 0 && VolumeKeyDispatcher.global.hasHandler && (application as YiJieApp).preferences.volumeKeyStepping) {
            if (event.action == KeyEvent.ACTION_DOWN) VolumeKeyDispatcher.global.dispatch(delta)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
