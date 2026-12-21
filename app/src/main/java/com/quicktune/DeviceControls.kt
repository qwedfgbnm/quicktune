package com.quicktune

import android.app.NotificationManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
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
        // v1.10：铃声=铃铛+震动弧线；通知=铃铛+小圆点
        VolumeStreamItem("ring", AudioManager.STREAM_RING, R.drawable.ic_ring, R.string.panel_ring),
        VolumeStreamItem("alarm", AudioManager.STREAM_ALARM, R.drawable.ic_alarm, R.string.panel_alarm),
        VolumeStreamItem(
            "notification",
            AudioManager.STREAM_NOTIFICATION,
            R.drawable.ic_notify,
            R.string.panel_notification
        ),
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

    // ---------- 系统模式开关（v1.7：深色 / 护眼 / 静音 / 勿扰） ----------

    /**
     * 当前系统是否深色。
     * v1.7.1：优先读系统存的 ui_night_mode（1=浅色 2=深色），因为 Service 里的 resources.configuration
     * 常常是陈旧的，会把"已深色"误判成"浅色"，于是点了"深色"只是又设了一遍深色 → 看起来没反应。
     */
    fun hasWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    fun isNightMode(context: Context): Boolean {
        val resolver = context.contentResolver
        // 1) MIUI / HyperOS 的深色开关（实测：系统切换深色时它会跟着变，是可靠的真实状态）
        val miui = runCatching { Settings.System.getInt(resolver, "dark_mode_enable") }.getOrNull()
        if (miui != null) return miui == 1
        // 2) 标准：Settings.Secure.ui_night_mode（2=深色 1=浅色）
        val stored = runCatching {
            Settings.Secure.getInt(resolver, "ui_night_mode", -1)
        }.getOrDefault(-1)
        if (stored == 2) return true
        if (stored == 1) return false
        // 3) 兜底：当前配置
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    /**
 * 切换系统深色模式。
 * 先走标准 UiModeManager（原生系统一般行）；小米/HyperOS 会拒绝（权限由系统角色托管）
 * → 退回用 Shizuku 以 shell 身份执行 `cmd uimode night yes|no`（v1.7 起）。
 */
    fun setNightMode(context: Context, dark: Boolean): Boolean {
        // v1.7.6：先看 Shizuku。小米上 UiModeManager.setNightMode 是"不抛异常但也不生效"，
        // 之前按"没抛异常=成功"提前返回，就没走到 Shizuku，所以深色一直不生效。
        if (ShizukuBridge.isGranted()) {
            if (ShizukuBridge.setNightMode(dark)) return true
        }
        // 标准 API（原生系统一般行；小米上大概率静默失败）
        val manager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            ?: return false
        return try {
            manager.setNightMode(
                if (dark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
            )
            true
        } catch (e: SecurityException) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun isSilent(context: Context): Boolean =
        audioManager(context)?.ringerMode == AudioManager.RINGER_MODE_SILENT

    /** 静音 ↔ 响铃 两态切换（需要 MODIFY_AUDIO_SETTINGS；勿扰开启时系统可能拒绝） */
    fun setSilent(context: Context, silent: Boolean): Boolean {
        val manager = audioManager(context) ?: return false
        return try {
            manager.setRingerMode(
                if (silent) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun notificationManager(context: Context): NotificationManager? =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    fun hasDndAccess(context: Context): Boolean =
        notificationManager(context)?.isNotificationPolicyAccessGranted == true

    fun isDndOn(context: Context): Boolean {
        val manager = notificationManager(context) ?: return false
        return manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    /** 切换勿扰（需要勿扰访问权限；没授权返回 false） */
    fun setDnd(context: Context, on: Boolean): Boolean {
        val manager = notificationManager(context) ?: return false
        if (!manager.isNotificationPolicyAccessGranted) return false
        return try {
            manager.setInterruptionFilter(
                if (on) NotificationManager.INTERRUPTION_FILTER_NONE else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 护眼模式探测（小米/HyperOS 没有公开 API，直接视为不支持）。
     * 其它系统如果 Settings.System 里存在这些候选 key（不同 ROM 命名不同）就当作可用。
     */
    private val EYE_CARE_KEYS = listOf(
        // 小米 / HyperOS 的护眼模式（实测 Settings.System 里有这个键）
        "screen_paper_mode_enabled",
        // 其它 ROM 的候选名
        "eye_protect_mode",
        "eye_protection_enabled",
        "eye_care_mode",
        "reading_mode_enabled",
    )

    private fun eyeCareKey(context: Context): String? {
        for (key in EYE_CARE_KEYS) {
            val value = runCatching { Settings.System.getInt(context.contentResolver, key) }.getOrNull()
            if (value != null) return key
        }
        return null
    }

    /** 给 Shizuku 用：当前系统护眼键的名字（没有则 null） */
    fun eyeCareKeyName(context: Context): String? = eyeCareKey(context)

    fun eyeCareSupported(context: Context): Boolean = eyeCareKey(context) != null

    fun isEyeCareOn(context: Context): Boolean {
        val key = eyeCareKey(context) ?: return false
        return runCatching { Settings.System.getInt(context.contentResolver, key) == 1 }.getOrDefault(false)
    }

    fun setEyeCare(context: Context, on: Boolean): Boolean {
        val key = eyeCareKey(context) ?: return false
        val canWrite = Settings.System.canWrite(context)
        if (!canWrite) {
            android.util.Log.i("QuickTune", "setEyeCare: canWrite=false -> 尝试 Shizuku")
            return ShizukuBridge.setPaperMode(context, on)
        }
        val result = runCatching {
            Settings.System.putInt(context.contentResolver, key, if (on) 1 else 0)
        }
        android.util.Log.i(
            "QuickTune",
            "setEyeCare: key=$key on=$on directOk=${result.isSuccess} err=${result.exceptionOrNull()}"
        )
        if (result.isSuccess) return true
        // 小米/HyperOS：provider 层拒绝第三方写这个键（IllegalArgumentException: You cannot keep ...）
        // → 走 Shizuku（shell 身份）写
        return ShizukuBridge.setPaperMode(context, on)
    }
}
