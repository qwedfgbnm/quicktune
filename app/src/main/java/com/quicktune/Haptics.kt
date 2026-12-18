package com.quicktune

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * 微振动（v1.9）。用 Vibrator 而不是 HapticFeedback 的原因：后者没法调强弱、也不受我们控。
 * 需要 VIBRATE 权限（普通权限，安装即给）。
 */
object Haptics {

    private fun vibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            mgr?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private fun one(context: Context, ms: Long, amplitude: Int) {
        runCatching {
            val v = vibrator(context) ?: return
            if (!v.hasVibrator()) return
            val amp = amplitude.coerceIn(1, 255)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (v.hasAmplitudeControl()) {
                    v.vibrate(VibrationEffect.createOneShot(ms, amp))
                } else {
                    v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                }
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(ms)
            }
        }
    }

    /** 点击图标：一次很短的低幅轻震 */
    fun tap(context: Context) {
        if (!Prefs.hapticTap(context)) return
        one(context, 12, 70)
    }

    /**
     * 拖动中的一个"刻度"：strength 0..1（越大说明划得越快 → 稍微重一点点）
     * 频率由调用方控制（CapsuleSeekBar 里按速度算间隔）
     */
    fun dragTick(context: Context, strength: Float) {
        if (!Prefs.hapticDrag(context)) return
        one(context, 7, (40 + 45 * strength.coerceIn(0f, 1f)).toInt())
    }

    /**
     * 到端点（0 或 100%）的那一下"咔哒"（v1.9.1：比普通刻度明显强一点，表示"到头了"）
     */
    fun edge(context: Context) {
        if (!Prefs.hapticDrag(context)) return
        one(context, 24, 180)
    }
}