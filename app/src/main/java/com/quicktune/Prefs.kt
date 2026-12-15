package com.quicktune

import android.content.Context
import android.content.SharedPreferences

/**
 * 所有数据都只落在本机 SharedPreferences 里：不联网、不登录、不上传。
 * 卸载 App 时由系统一并清除。
 */
object Prefs {

    private const val FILE = "quicktune_prefs"

    private const val KEY_AUTO_START = "auto_start"
    private const val KEY_AUTO_HIDE = "auto_hide_on_release"
    private const val KEY_LAST_BRIGHTNESS = "last_brightness"
    private const val KEY_LAST_VOLUME = "last_volume"

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 开机自启动 / 后台常驻开关，默认开启 */
    fun autoStart(context: Context): Boolean = sp(context).getBoolean(KEY_AUTO_START, true)

    fun setAutoStart(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_AUTO_START, value).apply()
    }

    /** 滑块松手后是否自动收起，默认开启 */
    fun autoHideOnRelease(context: Context): Boolean = sp(context).getBoolean(KEY_AUTO_HIDE, true)

    fun setAutoHideOnRelease(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_AUTO_HIDE, value).apply()
    }

    /** 上次调到的亮度（0..255），-1 表示没有记录 */
    fun lastBrightness(context: Context): Int = sp(context).getInt(KEY_LAST_BRIGHTNESS, -1)

    fun setLastBrightness(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_LAST_BRIGHTNESS, value).apply()
    }

    /** 上次调到的媒体音量档位，-1 表示没有记录 */
    fun lastVolume(context: Context): Int = sp(context).getInt(KEY_LAST_VOLUME, -1)

    fun setLastVolume(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_LAST_VOLUME, value).apply()
    }
}
