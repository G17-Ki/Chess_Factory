package com.yijie.xiangqi.audio

import androidx.compose.runtime.staticCompositionLocalOf
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.TerminalStatus

/** 一步棋的反馈类别（声音 + 触感），强度递增。 */
enum class MoveEvent(val sfx: Sfx, val haptic: HapticLevel) {
    MOVE(Sfx.MOVE, HapticLevel.LIGHT),
    CAPTURE(Sfx.CAPTURE, HapticLevel.MEDIUM),
    CHECK(Sfx.CHECK, HapticLevel.STRONG),
    MATE(Sfx.MATE, HapticLevel.STRONG);

    companion object {
        /** 由走子前局面判定类别（纯函数，不修改 [before]）。 */
        fun classify(before: Position, move: Move): MoveEvent {
            val capture = before[move.to] != 0
            val after = before.copy().also { it.makeMove(move) }
            if (after.terminalStatus() == TerminalStatus.CHECKMATE) return MATE
            if (after.isInCheck(after.sideToMove)) return CHECK
            return if (capture) CAPTURE else MOVE
        }
    }
}

/** 游戏反馈出口：页面只调用这里，声音与触感由实现分发并遵从 [FeedbackSettings]。 */
interface GameFeedback {
    fun move(before: Position, move: Move) = event(MoveEvent.classify(before, move))
    fun event(event: MoveEvent)
    fun error()
    fun success()
    /** 高光时刻（妙手 / 飞刀命中 / 绝杀破冰）：清脆金鸣 + 触觉脉冲。 */
    fun strike() = success()

    /** 静默实现（预览与无声环境）。 */
    object Silent : GameFeedback {
        override fun event(event: MoveEvent) = Unit
        override fun error() = Unit
        override fun success() = Unit
        override fun strike() = Unit
    }
}

class SoundHapticFeedback(private val sound: SoundEngine, private val haptics: Haptics) : GameFeedback {
    override fun event(event: MoveEvent) {
        sound.play(event.sfx)
        haptics.perform(event.haptic)
    }

    override fun error() {
        sound.play(Sfx.ERROR)
        haptics.perform(HapticLevel.ERROR)
    }

    override fun success() {
        sound.play(Sfx.SUCCESS)
        haptics.perform(HapticLevel.SUCCESS)
    }

    override fun strike() {
        sound.play(Sfx.STRIKE)
        haptics.perform(HapticLevel.STRONG)
    }
}

val LocalGameFeedback = staticCompositionLocalOf<GameFeedback> { GameFeedback.Silent }
