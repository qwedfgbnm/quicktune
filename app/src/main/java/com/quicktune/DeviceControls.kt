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
}
