package com.quicktune

import android.content.Context
import android.media.AudioManager
import android.provider.Settings

/**
 * 真正跟系统打交道的部分：屏幕亮度 / 媒体音量。
 * 全部是本地系统 API，没有任何网络行为。
 */
object DeviceControls {

    const val MAX_BRIGHTNESS = 255

    // ---------- 亮度 ----------

    fun brightness(context: Context): Int {
        val value = Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS,
            -1
        )
        return if (value in 0..MAX_BRIGHTNESS) value else MAX_BRIGHTNESS / 2
    }

    fun canWriteSystemSettings(context: Context): Boolean = Settings.System.canWrite(context)

    fun isAutoBrightness(context: Context): Boolean {
        val mode = Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        return mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    }

    /**
     * 把亮度写入系统，同时把亮度的"自动"模式关掉（用户一拖动就变手动亮度）。
     * 没有 WRITE_SETTINGS 权限时返回 false，不抛异常。
     */
    fun setBrightness(context: Context, value: Int): Boolean {
        if (!Settings.System.canWrite(context)) return false
        return try {
            val resolver = context.contentResolver
            Settings.System.putInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS,
                value.coerceIn(0, MAX_BRIGHTNESS)
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    fun brightnessPercent(value: Int): Int =
        Math.round(value * 100f / MAX_BRIGHTNESS)

    // ---------- 自定义范围（限制型） ----------

    /**
     * 亮度可调范围 [min, max]。用户在设置里改的范围如果自相矛盾（max <= min），
     * 就退回系统默认 0..255，避免出现"滑块长度为 0"的死界面。
     */
    fun brightnessRange(context: Context): IntArray {
        val min = Prefs.brightnessMin(context).coerceIn(0, MAX_BRIGHTNESS)
        val max = Prefs.brightnessMax(context).coerceIn(0, MAX_BRIGHTNESS)
        return if (max > min) intArrayOf(min, max) else intArrayOf(0, MAX_BRIGHTNESS)
    }

    /** 媒体音量可调范围 [min, max]，上限不会超过系统给的档位上限（本机 150） */
    fun volumeRange(context: Context): IntArray {
        val systemMax = maxVolume(context).coerceAtLeast(1)
        val min = Prefs.volumeMin(context).coerceIn(0, systemMax)
        val stored = Prefs.volumeMax(context)
        val max = (if (stored < 0) systemMax else stored).coerceIn(0, systemMax)
        return if (max > min) intArrayOf(min, max) else intArrayOf(0, systemMax)
    }

    /** 在 [min, max] 这个区间里，value 相当于百分之几 */
    fun percent(value: Int, min: Int, max: Int): Int {
        if (max <= min) return 0
        return Math.round((value - min) * 100f / (max - min)).coerceIn(0, 100)
    }

    /** 区间里的百分比 → 具体数值 */
    fun fromPercent(percent: Int, min: Int, max: Int): Int {
        if (max <= min) return min
        val p = percent.coerceIn(0, 100)
        return (min + (max - min) * p / 100)
    }

    // ---------- 媒体音量 ----------

    private fun audioManager(context: Context): AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun volume(context: Context): Int =
        audioManager(context)?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0

    fun maxVolume(context: Context): Int =
        audioManager(context)?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 1

    fun setVolume(context: Context, value: Int): Boolean {
        val manager = audioManager(context) ?: return false
        return try {
            val max = maxVolume(context)
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, value.coerceIn(0, max), 0)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 让系统把音量条（按音量键时侧边弹出的那个）显示出来，但不改变音量。
     * ADJUST_SAME 表示"方向不变"，配合 FLAG_SHOW_UI 只是把面板刷出来，约 1.5 秒后系统自己收起。
     * 个别 ROM（包括部分 MIUI 版本）可能不响应，调用失败时静默忽略。
     */
    fun showVolumeUi(context: Context) {
        val manager = audioManager(context) ?: return
        try {
            manager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_SAME,
                AudioManager.FLAG_SHOW_UI
            )
        } catch (e: Exception) {
            // 忽略
        }
    }
}
