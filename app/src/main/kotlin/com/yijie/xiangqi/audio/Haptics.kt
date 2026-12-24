package com.yijie.xiangqi.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** 触感强度分级：落子 < 吃子 < 将军/绝杀。 */
enum class HapticLevel { LIGHT, MEDIUM, STRONG, ERROR, SUCCESS }

/**
 * 分级触感：优先使用 API 30+ 的 VibrationEffect 组合原语（马达支持时手感最细腻），
 * 退化为 API 29 预置效果（TICK/CLICK/HEAVY_CLICK/DOUBLE_CLICK），再退化为定长波形。
 */
class Haptics(context: Context, private val settings: FeedbackSettings) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val effects = HashMap<HapticLevel, VibrationEffect>()

    fun perform(level: HapticLevel) {
        if (!settings.hapticsEnabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val effect = effects.getOrPut(level) { build(v, level) }
        runCatching { v.vibrate(effect) }
    }

    private fun build(v: Vibrator, level: HapticLevel): VibrationEffect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) composition(v, level)?.let { return it }
        return when (level) {
            HapticLevel.LIGHT -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            HapticLevel.MEDIUM -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            HapticLevel.STRONG -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            HapticLevel.ERROR -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
            HapticLevel.SUCCESS -> VibrationEffect.createWaveform(longArrayOf(0, 18, 60, 28), intArrayOf(0, 120, 0, 200), -1)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    private fun composition(v: Vibrator, level: HapticLevel): VibrationEffect? {
        val tick = VibrationEffect.Composition.PRIMITIVE_TICK
        val click = VibrationEffect.Composition.PRIMITIVE_CLICK
        val thud = VibrationEffect.Composition.PRIMITIVE_THUD
        val needed = when (level) {
            HapticLevel.LIGHT -> intArrayOf(tick)
            HapticLevel.MEDIUM -> intArrayOf(click)
            HapticLevel.STRONG -> intArrayOf(click, thud)
            HapticLevel.ERROR -> intArrayOf(click)
            HapticLevel.SUCCESS -> intArrayOf(tick, click)
        }
        if (!v.areAllPrimitivesSupported(*needed)) return null
        val c = VibrationEffect.startComposition()
        when (level) {
            HapticLevel.LIGHT -> c.addPrimitive(tick, 0.55f)
            HapticLevel.MEDIUM -> c.addPrimitive(click, 0.8f)
            HapticLevel.STRONG -> c.addPrimitive(click, 1f).addPrimitive(thud, 1f, 40)
            HapticLevel.ERROR -> c.addPrimitive(click, 0.7f).addPrimitive(click, 0.7f, 90)
            HapticLevel.SUCCESS -> c.addPrimitive(tick, 0.6f).addPrimitive(click, 0.9f, 70)
        }
        return c.compose()
    }
}
