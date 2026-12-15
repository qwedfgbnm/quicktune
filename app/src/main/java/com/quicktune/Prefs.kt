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
    private const val KEY_ANIM_MODE = "animation_mode"
    private const val KEY_DISCLAIMER_ACK = "disclaimer_ack"
    private const val KEY_DIM_ALPHA = "dim_alpha"
    private const val KEY_CARD_COLOR = "card_color"
    private const val KEY_CARD_ALPHA = "card_alpha"
    private const val KEY_SHOW_PERCENT = "show_percent"
    private const val KEY_SHOW_LABELS = "show_labels"

    /** 蒙层（整屏黑幕）默认透明度，0..100 */
    const val DEFAULT_DIM_ALPHA = 70

    /** 面板卡片默认颜色（RGB，不含透明度）与默认透明度 */
    const val DEFAULT_CARD_COLOR = 0x1B1B1F
    const val DEFAULT_CARD_ALPHA = 95

    /** 面板可选底色（都是 RGB，透明度单独用滑块调） */
    val CARD_COLORS = listOf(
        0x1B1B1F, // 深黑
        0x33353C, // 深灰
        0xF2F2F4, // 白
        0x1F3B57, // 蓝
        0x3A2A4D, // 紫
        0x1F4034, // 绿
        0x4A3320, // 橙
        0x4A2334, // 粉
    )

    /** 弹出/收起的过渡动画 */
    const val ANIM_NONE = "none"
    const val ANIM_FADE = "fade"
    const val ANIM_SLIDE = "slide"
    const val ANIM_SCALE = "scale"
    const val ANIM_DEFAULT = ANIM_SLIDE

    val ALL_ANIM_MODES = listOf(ANIM_NONE, ANIM_FADE, ANIM_SLIDE, ANIM_SCALE)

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

    /** 过渡动画模式 */
    fun animMode(context: Context): String =
        sp(context).getString(KEY_ANIM_MODE, ANIM_DEFAULT) ?: ANIM_DEFAULT

    fun setAnimMode(context: Context, value: String) {
        sp(context).edit().putString(KEY_ANIM_MODE, value).apply()
    }

    /** 首次运行是否已经看过免责声明 */
    fun disclaimerAck(context: Context): Boolean = sp(context).getBoolean(KEY_DISCLAIMER_ACK, false)

    fun setDisclaimerAck(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_DISCLAIMER_ACK, value).apply()
    }

    /** 蒙层透明度 0..100（100 = 纯黑） */
    fun dimAlpha(context: Context): Int =
        sp(context).getInt(KEY_DIM_ALPHA, DEFAULT_DIM_ALPHA).coerceIn(0, 100)

    fun setDimAlpha(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_DIM_ALPHA, value.coerceIn(0, 100)).apply()
    }

    /** 面板卡片底色（RGB） */
    fun cardColor(context: Context): Int =
        sp(context).getInt(KEY_CARD_COLOR, DEFAULT_CARD_COLOR)

    fun setCardColor(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_CARD_COLOR, value).apply()
    }

    /** 面板卡片透明度 0..100 */
    fun cardAlpha(context: Context): Int =
        sp(context).getInt(KEY_CARD_ALPHA, DEFAULT_CARD_ALPHA).coerceIn(0, 100)

    fun setCardAlpha(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_CARD_ALPHA, value.coerceIn(0, 100)).apply()
    }

    /** 是否显示滑块右侧的百分比小字，默认显示 */
    fun showPercent(context: Context): Boolean = sp(context).getBoolean(KEY_SHOW_PERCENT, true)

    fun setShowPercent(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_SHOW_PERCENT, value).apply()
    }

    /** 是否显示"亮度 / 媒体音量"文字标签（默认不显示，改用图标） */
    fun showLabels(context: Context): Boolean = sp(context).getBoolean(KEY_SHOW_LABELS, false)

    fun setShowLabels(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_SHOW_LABELS, value).apply()
    }
}
