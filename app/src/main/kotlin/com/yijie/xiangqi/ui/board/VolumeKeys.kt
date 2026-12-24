package com.yijie.xiangqi.ui.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * 音量键翻步分发器：页面注册处理器，Activity 在 dispatchKeyEvent 中转发音量键。
 * 后注册者优先（栈语义）；没有处理器时不拦截，音量键保持系统默认行为。
 */
class VolumeKeyDispatcher {
    fun interface Handler {
        /** delta：+1 下一步（音量减），-1 上一步（音量加）。返回是否已处理。 */
        fun onStep(delta: Int): Boolean
    }

    private val handlers = ArrayList<Handler>()

    val hasHandler: Boolean get() = synchronized(handlers) { handlers.isNotEmpty() }

    fun register(handler: Handler) = synchronized(handlers) { handlers.remove(handler); handlers.add(handler) }

    fun unregister(handler: Handler) = synchronized(handlers) { handlers.remove(handler) }

    fun dispatch(delta: Int): Boolean {
        val top = synchronized(handlers) { handlers.lastOrNull() } ?: return false
        return top.onStep(delta)
    }

    companion object {
        /** 进程级实例，由 MainActivity 转发按键。 */
        val global = VolumeKeyDispatcher()

        /** 按键码 → 步进方向（非音量键返回 0）。 */
        fun deltaForKey(keyCode: Int): Int = when (keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> 0
        }
    }
}

/** 在当前页面启用音量键翻步；[enabled] 为 false 或离开组合时自动注销。 */
@Composable
fun VolumeKeyStepper(enabled: Boolean = true, onStep: (Int) -> Unit) {
    val step by rememberUpdatedState(onStep)
    DisposableEffect(enabled) {
        val handler = VolumeKeyDispatcher.Handler { delta -> step(delta); true }
        if (enabled) VolumeKeyDispatcher.global.register(handler)
        onDispose { VolumeKeyDispatcher.global.unregister(handler) }
    }
}
