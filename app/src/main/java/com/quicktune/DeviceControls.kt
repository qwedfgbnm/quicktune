package com.quicktune

import android.content.Context
import android.media.AudioManager
import android.provider.Settings

/**
 * 一条音量流的定义：面板底部的图标就是用这个列表生成的。
 */
data class VolumeStreamItem(
    val id: String,
    /** android.media.AudioManager.STREAM_* */
    val stream: Int,
    val iconResId: Int,
    val nameResId: Int,
)

/**
 * 真正跟系统打交道的部分：屏幕亮度 / 各种音量。
 * 全部是本地系统 API，没有任何网络行为。
 */
object DeviceControls {

    const val MAX_BRIGHTNESS = 255

    /** 面板支持切换的 4 条音量流（顺序就是面板图标从左到右的顺序） */
    val VOLUME_STREAMS = listOf(
        VolumeStreamItem("media", AudioManager.STREAM_MUSIC, R.drawable.ic_speaker, R.string.panel_volume),
        VolumeStreamItem("ring", AudioManager.STREAM_RING, R.drawable.ic_bell, R.string.panel_ring),
        VolumeStreamItem("alarm", AudioManager.STREAM_ALARM, R.drawable.ic_alarm, R.string.panel_alarm),
        VolumeStreamItem("call", AudioManager.STREAM_VOICE_CALL, R.drawable.ic_phone, R.string.panel_call),
    )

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

    /**
     * 独立切换系统"自动亮度"开关（v1.5）。只改模式，不动亮度数值。
     * 没有 WRITE_SETTINGS 权限时返回 false。
     */
    fun setAutoBrightness(context: Context, enabled: Boolean): Boolean {
        if (!Settings.System.canWrite(context)) return false
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (enabled) {
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                } else {
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                }
            )
            true
        } catch (e: Exception) {
            false
        }
    }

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

    /** 按 AudioManager 的 stream 常量找它在 [VOLUME_STREAMS] 里的 id */
    fun streamId(stream: Int): String =
        VOLUME_STREAMS.firstOrNull { it.stream == stream }?.id ?: "media"

    /**
     * 某条音量流的可调范围 [min, max]，v1.6 起四条流都能各自设范围。
     * 范围自相矛盾（max <= min）或超出系统上限时自动退回 0..系统上限。
     */
    fun volumeRange(context: Context, stream: Int = AudioManager.STREAM_MUSIC): IntArray {
        val systemMax = maxVolume(context, stream).coerceAtLeast(1)
        val id = streamId(stream)
        val min = Prefs.volumeMin(context, id).coerceIn(0, systemMax)
        val stored = Prefs.volumeMax(context, id)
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

    // ---------- 音量（媒体 / 铃声 / 闹钟 / 通话 四条流） ----------

    private fun audioManager(context: Context): AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun volume(context: Context, stream: Int): Int =
        audioManager(context)?.getStreamVolume(stream) ?: 0

    fun maxVolume(context: Context, stream: Int): Int =
        audioManager(context)?.getStreamMaxVolume(stream)?.coerceAtLeast(1) ?: 1

    fun setVolume(context: Context, stream: Int, value: Int): Boolean {
        val manager = audioManager(context) ?: return false
        return try {
            val max = maxVolume(context, stream)
            manager.setStreamVolume(stream, value.coerceIn(0, max), 0)
            true
        } catch (e: Exception) {
            // 个别流（例如勿扰模式下的铃声）系统会直接拒绝，静默失败
            false
        }
    }

    /** 兼容旧签名：默认操作媒体音量 */
    fun volume(context: Context): Int = volume(context, AudioManager.STREAM_MUSIC)

    fun maxVolume(context: Context): Int = maxVolume(context, AudioManager.STREAM_MUSIC)

    fun setVolume(context: Context, value: Int): Boolean =
        setVolume(context, AudioManager.STREAM_MUSIC, value)

    /**
     * 让系统把音量条（按音量键时侧边弹出的那个）显示出来，但不改变音量。
     * ADJUST_SAME 表示"方向不变"，配合 FLAG_SHOW_UI 只是把面板刷出来，约 1.5 秒后系统自己收起。
     * 个别 ROM（包括部分 MIUI 版本）可能不响应，调用失败时静默忽略。
     */
    fun showVolumeUi(context: Context, stream: Int = AudioManager.STREAM_MUSIC) {
        val manager = audioManager(context) ?: return
        try {
            manager.adjustStreamVolume(
                stream,
                AudioManager.ADJUST_SAME,
                AudioManager.FLAG_SHOW_UI
            )
        } catch (e: Exception) {
            // 忽略
        }
    }
}
