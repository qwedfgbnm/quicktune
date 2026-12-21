package com.quicktune

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class SavedTheme(val name: String, val color: Int, val mode: String,
    val preset: String = Prefs.THEME_PRESET_CUSTOM, val colors: List<Int> = emptyList(), val recipe:String="", val shade:Int=-1) {
    fun restore(c: Context) {
        Prefs.saveRecipe(c,recipe)
        if(shade in 0..255) Prefs.setDimAlpha(c,shade)
        if (colors.size != 5) return
        Prefs.setCardColor(c,colors[0]); Prefs.setCardAlpha(c,colors[1]); if (colors[2] < 0) Prefs.setSliderAuto(c) else Prefs.setSliderColor(c,colors[2])
        if (colors[3] < 0) Prefs.setIconAuto(c) else Prefs.setIconColor(c,colors[3]); if (colors[4] < 0) Prefs.setHighlightAuto(c) else Prefs.setHighlightColor(c,colors[4])
    }
}
fun encodeThemes(list: List<SavedTheme>) = JSONArray().apply {
    list.forEach { t -> put(JSONObject().put("name",t.name).put("mode",t.mode).put("preset",t.preset)
        .put("color",t.color).put("colors",JSONArray(t.colors)).put("recipe",t.recipe).put("shade",t.shade)) }
}.toString()
fun decodeThemes(text: String): List<SavedTheme> {
    val a = JSONArray(text)
    return List(a.length()) { i ->
        val o = a.getJSONObject(i)
        val colors = o.optJSONArray("colors")?.let { v -> List(v.length()) { v.getInt(it) } }.orEmpty()
        require(colors.isEmpty() || (colors.size == 5 && colors[1] in 0..255 && colors.all { it in -1..0xFFFFFF }))
        val color = if (o.get("color") is String) android.graphics.Color.parseColor(o.getString("color")) else o.getInt("color")
        SavedTheme(o.getString("name").also { require(it.isNotBlank()) }, color and 0xFFFFFF,
            o.optString("mode",Prefs.THEME_SYSTEM).also { require(it in listOf("system","light","dark")) },
            o.optString("preset",Prefs.THEME_PRESET_CUSTOM),colors,o.optString("recipe","").also { Recipe.parse(it) },o.optInt("shade",-1))
    }
}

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
    private const val KEY_SHOW_PERCENT = "show_percent"
    private const val KEY_SHOW_LABELS = "show_labels"
    private const val KEY_CARD_COLOR = "card_color"

    /** v1.2 及更早：0..100 的百分比，只用于把老值换算成 0..255 的新值 */
    private const val KEY_DIM_ALPHA_LEGACY = "dim_alpha"
    private const val KEY_CARD_ALPHA_LEGACY = "card_alpha"

    /** v1.3 起：透明度直接用 alpha 0..255（越大越不透明） */
    private const val KEY_DIM_ALPHA = "dim_alpha_255"
    private const val KEY_CARD_ALPHA = "card_alpha_255"

    /** 滑块颜色覆盖；[SLIDER_AUTO] 表示跟随面板深浅自动选色 */
    private const val KEY_SLIDER_COLOR = "slider_color"
    private const val KEY_BOTTOM_GAP_AUTO = "bottom_gap_auto"
    private const val KEY_BOTTOM_GAP_PX = "bottom_gap_px"
    private const val KEY_BRIGHT_MIN = "brightness_min"
    private const val KEY_BRIGHT_MAX = "brightness_max"
    private const val KEY_VOL_MIN = "volume_min"
    private const val KEY_VOL_MAX = "volume_max"

    /** 滑块右侧数值显示：不显示 / 百分比 / 原始数值（v1.4 起三选一） */
    private const val KEY_VALUE_MODE = "value_mode"

    /** 是否画太阳 / 喇叭图标 */
    private const val KEY_SHOW_ICONS = "show_icons"

    /** 调音量时是否顺带把系统音量条显示出来 */
    private const val KEY_SYSTEM_VOLUME_UI = "system_volume_ui"

    /** 设置页的深色模式：跟随系统 / 浅色 / 深色 */
    private const val KEY_THEME_MODE = "theme_mode"

    /** 面板上次选中的音量流下标（0=媒体 1=铃声 2=闹钟 3=通话），下次打开沿用 */
    private const val KEY_VOLUME_STREAM = "volume_stream_index"

    /** 亮度在上还是音量在上（v1.7） */
    private const val KEY_SWAP_SLIDERS = "swap_sliders"

    /**
     * 亮度滑块的 γ×100（15..100，100=线性）。
     * 默认 34：实测系统亮度条"中点 = 亮度 35"，反推 γ≈0.34（此时 128 显示在 ~79% 处）。
     */
    private const val KEY_BRIGHT_GAMMA = "brightness_gamma_pct"

    /** 蒙层（整屏黑幕）默认 alpha 0..255（旧版 70% → 179） */
    const val DEFAULT_DIM_ALPHA = 179

    /** 面板卡片默认颜色（RGB，不含透明度）与默认 alpha（旧版 95% → 242） */
    const val DEFAULT_CARD_COLOR = 0x1B1B1F
    const val DEFAULT_CARD_ALPHA = 242

    /** 滑块颜色：-1 = 跟随面板自动 */
    const val SLIDER_AUTO = -1

    /** 面板底部留白（手动）允许的范围，单位 px */
    const val MAX_BOTTOM_GAP_PX = 600

    /** 亮度滑块 γ 默认值 ×100（34 → γ=0.34，贴合系统亮度条：中点≈亮度 35） */
    const val DEFAULT_BRIGHT_GAMMA_PCT = 34

    // ---------- v1.9：图标 / 胶囊粗细 / 触感 ----------
    private const val KEY_ICON_COLOR = "icon_color"
    private const val KEY_ICON_SIZE = "icon_size_dp"
    private const val KEY_TRACK_HEIGHT = "track_height_dp"
    private const val KEY_HAPTIC_TAP = "haptic_tap"
    private const val KEY_HAPTIC_DRAG = "haptic_drag"

    /** 图标颜色：-1 = 自动（跟随面板深浅） */
    const val ICON_AUTO = -1
    const val DEFAULT_ICON_SIZE_DP = 20
    const val DEFAULT_TRACK_HEIGHT_DP = 32

    /** v1.10.1：图标 / 高亮色用的明亮色板（原来的 CARD_COLORS 是面板底色用的深色系，当图标色会发暗） */
    val ICON_COLORS = listOf(
        0xFF4FC3F7.toInt() and 0xFFFFFF, // 亮蓝
        0xFFFFD54F.toInt() and 0xFFFFFF, // 黄
        0xFFFF8A65.toInt() and 0xFFFFFF, // 橙
        0xFF81C784.toInt() and 0xFFFFFF, // 绿
        0xFF4DD0E1.toInt() and 0xFFFFFF, // 青
        0xFFBA68C8.toInt() and 0xFFFFFF, // 紫
        0xFFF06292.toInt() and 0xFFFFFF, // 粉
        0xFFF2F2F4.toInt() and 0xFFFFFF, // 白
    )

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

    /** 滑块右侧显示什么：不显示 / 百分比 / 原始数值 */
    const val VALUE_NONE = "none"
    const val VALUE_PERCENT = "percent"
    const val VALUE_NUMBER = "number"
    const val VALUE_DEFAULT = VALUE_PERCENT

    val ALL_VALUE_MODES = listOf(VALUE_NONE, VALUE_PERCENT, VALUE_NUMBER)

    /** 设置页主题：跟随系统 / 始终浅色 / 始终深色 */
    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"
    const val THEME_DEFAULT = THEME_SYSTEM

    val ALL_THEME_MODES = listOf(THEME_SYSTEM, THEME_LIGHT, THEME_DARK)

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

    /** 蒙层不透明度 alpha 0..255（255 = 纯黑，0 = 完全透明） */
    fun dimAlpha(context: Context): Int {
        val prefs = sp(context)
        if (prefs.contains(KEY_DIM_ALPHA)) {
            return prefs.getInt(KEY_DIM_ALPHA, DEFAULT_DIM_ALPHA).coerceIn(0, 255)
        }
        // 老版本存的是 0..100 的百分比，换算成 0..255（70% → 179）
        val legacy = prefs.getInt(KEY_DIM_ALPHA_LEGACY, 70).coerceIn(0, 100)
        val converted = Math.round(legacy * 255f / 100f)
        prefs.edit().putInt(KEY_DIM_ALPHA, converted).apply()
        return converted
    }

    fun setDimAlpha(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_DIM_ALPHA, value.coerceIn(0, 255)).apply()
    }

    /** 面板卡片底色（RGB） */
    fun cardColor(context: Context): Int =
        sp(context).getInt(KEY_CARD_COLOR, DEFAULT_CARD_COLOR)

    fun setCardColor(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_CARD_COLOR, value).apply()
    }

    /** 面板卡片不透明度 alpha 0..255（255 = 完全不透明） */
    fun cardAlpha(context: Context): Int {
        val prefs = sp(context)
        if (prefs.contains(KEY_CARD_ALPHA)) {
            return prefs.getInt(KEY_CARD_ALPHA, DEFAULT_CARD_ALPHA).coerceIn(0, 255)
        }
        // 老版本 0..100 百分比换算（95% → 242）
        val legacy = prefs.getInt(KEY_CARD_ALPHA_LEGACY, 95).coerceIn(0, 100)
        val converted = Math.round(legacy * 255f / 100f)
        prefs.edit().putInt(KEY_CARD_ALPHA, converted).apply()
        return converted
    }

    fun setCardAlpha(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_CARD_ALPHA, value.coerceIn(0, 255)).apply()
    }

    /** 滑块填充色（RGB）；返回 [SLIDER_AUTO] 表示跟随面板自动选色 */
    fun sliderColor(context: Context): Int = sp(context).getInt(KEY_SLIDER_COLOR, SLIDER_AUTO)

    fun setSliderColor(context: Context, rgb: Int) {
        sp(context).edit().putInt(KEY_SLIDER_COLOR, rgb and 0xFFFFFF).apply()
    }

    fun setSliderAuto(context: Context) {
        sp(context).edit().putInt(KEY_SLIDER_COLOR, SLIDER_AUTO).apply()
    }

    /** 面板底部留白：true（默认）= 自动按系统导航栏高度算 */
    fun bottomGapAuto(context: Context): Boolean = sp(context).getBoolean(KEY_BOTTOM_GAP_AUTO, true)

    fun setBottomGapAuto(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_BOTTOM_GAP_AUTO, value).apply()
    }

    /** 面板底部留白（手动），单位 px：面板底边到屏幕底边的最终距离 */
    fun bottomGapPx(context: Context): Int =
        sp(context).getInt(KEY_BOTTOM_GAP_PX, 90).coerceIn(0, MAX_BOTTOM_GAP_PX)

    fun setBottomGapPx(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_BOTTOM_GAP_PX, value.coerceIn(0, MAX_BOTTOM_GAP_PX)).apply()
    }

    // ---------- 调节范围（限制型：滑块端点就是这两个数） ----------

    /** 亮度下限 0..255，默认 0 */
    fun brightnessMin(context: Context): Int =
        sp(context).getInt(KEY_BRIGHT_MIN, 0).coerceIn(0, DeviceControls.MAX_BRIGHTNESS)

    fun setBrightnessMin(context: Context, value: Int) {
        sp(context).edit()
            .putInt(KEY_BRIGHT_MIN, value.coerceIn(0, DeviceControls.MAX_BRIGHTNESS)).apply()
    }

    /** 亮度上限 0..255，默认 255 */
    fun brightnessMax(context: Context): Int =
        sp(context).getInt(KEY_BRIGHT_MAX, DeviceControls.MAX_BRIGHTNESS)
            .coerceIn(0, DeviceControls.MAX_BRIGHTNESS)

    fun setBrightnessMax(context: Context, value: Int) {
        sp(context).edit()
            .putInt(KEY_BRIGHT_MAX, value.coerceIn(0, DeviceControls.MAX_BRIGHTNESS)).apply()
    }

    /**
     * 某条音量流的下限，默认 0。id 取值见 [DeviceControls.VOLUME_STREAMS]：
     * "media" / "ring" / "alarm" / "call"；媒体流沿用老的两个 key，保持向后兼容。
     */
    fun volumeMin(context: Context, id: String = "media"): Int {
        val key = if (id == "media") KEY_VOL_MIN else "${KEY_VOL_MIN}_$id"
        return sp(context).getInt(key, 0).coerceAtLeast(0)
    }

    fun setVolumeMin(context: Context, id: String, value: Int) {
        val key = if (id == "media") KEY_VOL_MIN else "${KEY_VOL_MIN}_$id"
        sp(context).edit().putInt(key, value.coerceAtLeast(0)).apply()
    }

    /** 某条音量流的上限；-1 表示"没设过，用系统最大值" */
    fun volumeMax(context: Context, id: String = "media"): Int {
        val key = if (id == "media") KEY_VOL_MAX else "${KEY_VOL_MAX}_$id"
        return sp(context).getInt(key, -1)
    }

    fun setVolumeMax(context: Context, id: String, value: Int) {
        val key = if (id == "media") KEY_VOL_MAX else "${KEY_VOL_MAX}_$id"
        sp(context).edit().putInt(key, value.coerceAtLeast(1)).apply()
    }

    /** 滑块右侧显示什么：不显示 / 百分比 / 原始数值（默认百分比） */
    fun valueMode(context: Context): String {
        val prefs = sp(context)
        val stored = prefs.getString(KEY_VALUE_MODE, null)
        if (stored != null && stored in ALL_VALUE_MODES) return stored
        // 老版本只有一个"显示百分比"开关，换算成三选一
        val legacy = prefs.getBoolean(KEY_SHOW_PERCENT, true)
        val mode = if (legacy) VALUE_PERCENT else VALUE_NONE
        prefs.edit().putString(KEY_VALUE_MODE, mode).apply()
        return mode
    }

    fun setValueMode(context: Context, mode: String) {
        sp(context).edit().putString(KEY_VALUE_MODE, mode).apply()
    }

    /** 是否显示滑块里的太阳 / 喇叭图标（默认显示） */
    fun showIcons(context: Context): Boolean = sp(context).getBoolean(KEY_SHOW_ICONS, true)

    fun setShowIcons(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_SHOW_ICONS, value).apply()
    }

    /** 调音量时是否顺便把系统音量条显示出来（默认关闭） */
    fun showSystemVolumeUi(context: Context): Boolean =
        sp(context).getBoolean(KEY_SYSTEM_VOLUME_UI, false)

    fun setShowSystemVolumeUi(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_SYSTEM_VOLUME_UI, value).apply()
    }

    /** 面板上次选中的音量流下标；越界自动夹回 */
    fun volumeStreamIndex(context: Context): Int =
        sp(context).getInt(KEY_VOLUME_STREAM, 0)
            .coerceIn(0, DeviceControls.VOLUME_STREAMS.lastIndex)

    fun setVolumeStreamIndex(context: Context, index: Int) {
        sp(context).edit()
            .putInt(KEY_VOLUME_STREAM, index.coerceIn(0, DeviceControls.VOLUME_STREAMS.lastIndex))
            .apply()
    }

    /** 亮度/音量胶囊是否互换位置（true = 音量在上） */
    fun swapSliders(context: Context): Boolean = sp(context).getBoolean(KEY_SWAP_SLIDERS, false)

    fun setSwapSliders(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_SWAP_SLIDERS, value).apply()
    }

    /** 亮度滑块的 γ（返回 0.15..1.00；1.00 = 线性） */
    fun brightnessGamma(context: Context): Float =
        sp(context).getInt(KEY_BRIGHT_GAMMA, DEFAULT_BRIGHT_GAMMA_PCT).coerceIn(15, 100) / 100f

    fun brightnessGammaPct(context: Context): Int =
        sp(context).getInt(KEY_BRIGHT_GAMMA, DEFAULT_BRIGHT_GAMMA_PCT).coerceIn(15, 100)

    fun setBrightnessGammaPct(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_BRIGHT_GAMMA, value.coerceIn(15, 100)).apply()
    }

    // ---------- v1.9 ----------

    /** 图标颜色（RGB）；返回 [ICON_AUTO] 表示跟随面板自动 */
    fun iconColor(context: Context): Int = sp(context).getInt(KEY_ICON_COLOR, ICON_AUTO)

    fun setIconColor(context: Context, rgb: Int) {
        sp(context).edit().putInt(KEY_ICON_COLOR, rgb and 0xFFFFFF).apply()
    }

    fun setIconAuto(context: Context) {
        sp(context).edit().putInt(KEY_ICON_COLOR, ICON_AUTO).apply()
    }

    // ---------- v1.10 ----------
    private const val KEY_HIGHLIGHT_COLOR = "highlight_color"
    private const val KEY_SLIDER_MODE = "slider_mode"
    private const val KEY_RELATIVE_SCALE = "relative_scale_pct"
    private const val KEY_THEME_PRESET = "theme_preset"
    private const val KEY_THEME_CUSTOM = "theme_custom_color"
    private const val KEY_SAVED_THEMES = "saved_themes"
    private const val KEY_BLUR_LEVEL = "blur_level"

    const val HIGHLIGHT_AUTO = -1
    const val SLIDER_ABSOLUTE = "absolute"
    const val SLIDER_RELATIVE = "relative"
    const val SLIDER_DEFAULT = SLIDER_ABSOLUTE
    const val RELATIVE_SCALE_DEFAULT = 100
    const val THEME_PRESET_DEFAULT = "default"
    const val THEME_PRESET_CUSTOM = "custom"


    /** 被选中 / 开启时的高亮色（RGB）；[HIGHLIGHT_AUTO] = 自动（按面板深浅） */
    fun highlightColor(context: Context): Int = sp(context).getInt(KEY_HIGHLIGHT_COLOR, HIGHLIGHT_AUTO)

    fun setHighlightColor(context: Context, rgb: Int) {
        sp(context).edit().putInt(KEY_HIGHLIGHT_COLOR, rgb and 0xFFFFFF).apply()
    }

    fun setHighlightAuto(context: Context) {
        sp(context).edit().putInt(KEY_HIGHLIGHT_COLOR, HIGHLIGHT_AUTO).apply()
    }

    /** 滑块操作方式：绝对 / 相对 */
    fun sliderMode(context: Context): String {
        val v = sp(context).getString(KEY_SLIDER_MODE, SLIDER_DEFAULT)
        return if (v == SLIDER_RELATIVE) SLIDER_RELATIVE else SLIDER_ABSOLUTE
    }

    fun setSliderMode(context: Context, mode: String) {
        sp(context).edit().putString(KEY_SLIDER_MODE, mode).apply()
    }

    /** 相对模式的灵敏度（50..200，单位 %，默认 100） */
    fun relativeScalePct(context: Context): Int =
        sp(context).getInt(KEY_RELATIVE_SCALE, RELATIVE_SCALE_DEFAULT).coerceIn(50, 200)

    fun setRelativeScalePct(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_RELATIVE_SCALE, value.coerceIn(50, 200)).apply()
    }

    /** 设置页主题配色预设 id（default / blue / green / amber / pink / graphite / custom） */
    fun themePreset(context: Context): String =
        sp(context).getString(KEY_THEME_PRESET, THEME_PRESET_DEFAULT) ?: THEME_PRESET_DEFAULT

    fun setThemePreset(context: Context, preset: String) {
        sp(context).edit().putString(KEY_THEME_PRESET, preset).apply()
    }

    /** 自定义主色（用于 custom 预设 / 保存的配色） */
    fun themeCustomColor(context: Context): Int =
        sp(context).getInt(KEY_THEME_CUSTOM, 0xFF6750A4.toInt())

    fun setThemeCustomColor(context: Context, rgb: Int) {
        sp(context).edit().putInt(KEY_THEME_CUSTOM, rgb and 0xFFFFFF).apply()
    }

    /** 本地配色库，兼容旧版主色记录 */
    private var cachedThemes:Pair<String,List<SavedTheme>>?=null
    @Synchronized fun savedThemes(context: Context): List<SavedTheme> {
        val raw = sp(context).getString(KEY_SAVED_THEMES, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        cachedThemes?.let { if(it.first==raw) return it.second }
        val result=runCatching { decodeThemes(raw) }.getOrDefault(emptyList())
        cachedThemes=raw to result
        return result
    }

    fun addSavedTheme(context: Context, theme: SavedTheme): Boolean {
        val list = savedThemes(context).toMutableList()

        list.add(theme)
        saveThemes(context, list)
        return true
    }

    fun removeSavedTheme(context: Context, index: Int) {
        val list = savedThemes(context).toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            saveThemes(context, list)
        }
    }

    fun setSavedThemes(context: Context, list: List<SavedTheme>) = saveThemes(context, list)

    private fun saveThemes(context: Context, list: List<SavedTheme>) {
        sp(context).edit().putString(KEY_SAVED_THEMES, encodeThemes(list)).apply()
    }
    fun radius(c: Context) = sp(c).getInt("radius",24).coerceIn(0,48)
    fun inset(c: Context) = sp(c).getInt("inset",16).coerceIn(0,32)
    fun drag(c: Context) = sp(c).getBoolean("drag",true)
    fun layout(c: Context, radius: Int = radius(c), inset: Int = inset(c), drag: Boolean = drag(c)) {
        sp(c).edit().putInt("radius",radius).putInt("inset",inset).putBoolean("drag",drag).apply()
    }
    fun recipe(c: Context) = sp(c).getString("paint_recipe","").orEmpty()
    fun saveRecipe(c: Context, raw:String) = sp(c).edit().putString("paint_recipe",raw).apply()
    fun launchMode(c: Context) = sp(c).getInt("open_mode",0)
    fun showPin(c: Context) = sp(c).getBoolean("show_pin",true)
    fun delayMs(c: Context) = sp(c).getInt("hide_delay",280).coerceIn(0,3000)
    fun rememberFloat(c: Context, on: Boolean) = sp(c).edit().putBoolean("last_float",on).apply()
    fun startsFloating(c: Context) = when(launchMode(c)) {
        1 -> true
        2 -> sp(c).getBoolean("last_float",false)
        else -> false
    }
    fun interaction(c: Context, mode: Int = launchMode(c), pin: Boolean = showPin(c), delay: Int = delayMs(c)) {
        sp(c).edit().putInt("open_mode",mode.coerceIn(0,2)).putBoolean("show_pin",pin)
            .putInt("hide_delay",delay.coerceIn(0,3000)).apply()
    }
    fun reset(c: Context, group: String) {
        val keys = when(group) {
            "APPEARANCE" -> listOf("radius","inset",KEY_BLUR_LEVEL,KEY_SHOW_ICONS,KEY_SHOW_LABELS,KEY_SWAP_SLIDERS,KEY_TRACK_HEIGHT,KEY_ICON_SIZE,KEY_BOTTOM_GAP_AUTO,KEY_BOTTOM_GAP_PX)
            "THEME" -> listOf("paint_recipe",KEY_DIM_ALPHA,KEY_DIM_ALPHA_LEGACY,KEY_CARD_ALPHA,KEY_CARD_ALPHA_LEGACY,KEY_CARD_COLOR,KEY_SLIDER_COLOR,KEY_ICON_COLOR,KEY_HIGHLIGHT_COLOR,KEY_THEME_MODE,KEY_THEME_PRESET,KEY_THEME_CUSTOM)
            "BEHAVIOR" -> listOf("drag",KEY_AUTO_HIDE,KEY_SLIDER_MODE,KEY_RELATIVE_SCALE,"open_mode","show_pin","hide_delay","last_float")
            "ANIMATION" -> listOf(KEY_ANIM_MODE,KEY_HAPTIC_TAP,KEY_HAPTIC_DRAG)
            "PERMISSIONS" -> listOf(KEY_AUTO_START)
            "RANGE" -> listOf(KEY_SYSTEM_VOLUME_UI,KEY_VALUE_MODE,KEY_SHOW_PERCENT,KEY_BRIGHT_GAMMA,KEY_BRIGHT_MIN,KEY_BRIGHT_MAX) + sp(c).all.keys.filter { it.startsWith(KEY_VOL_MIN) || it.startsWith(KEY_VOL_MAX) }
            else -> return
        }
        sp(c).edit().also { e -> keys.forEach { e.remove(it) } }.apply()
    }
    fun blurLevel(context: Context): Int = sp(context).getInt(KEY_BLUR_LEVEL, 0).coerceIn(0, 100)

    fun setBlurLevel(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_BLUR_LEVEL, value.coerceIn(0, 100)).apply()
    }

    /** 图标大小 dp（14..28） */
    fun iconSizeDp(context: Context): Int =
        sp(context).getInt(KEY_ICON_SIZE, DEFAULT_ICON_SIZE_DP).coerceIn(14, 28)

    fun setIconSizeDp(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_ICON_SIZE, value.coerceIn(14, 28)).apply()
    }

    /** 胶囊粗细 dp（20..48） */
    fun trackHeightDp(context: Context): Int =
        sp(context).getInt(KEY_TRACK_HEIGHT, DEFAULT_TRACK_HEIGHT_DP).coerceIn(20, 48)

    fun setTrackHeightDp(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_TRACK_HEIGHT, value.coerceIn(20, 48)).apply()
    }

    /** 点击图标时振动（默认开） */
    fun hapticTap(context: Context): Boolean = sp(context).getBoolean(KEY_HAPTIC_TAP, true)

    fun setHapticTap(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_HAPTIC_TAP, value).apply()
    }

    /** 拖动滑块时振动（默认开） */
    fun hapticDrag(context: Context): Boolean = sp(context).getBoolean(KEY_HAPTIC_DRAG, true)

    fun setHapticDrag(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_HAPTIC_DRAG, value).apply()
    }

    /** 设置页深色模式（只影响设置页；悬浮面板用自己设定的颜色，不受影响） */
    fun themeMode(context: Context): String {
        val stored = sp(context).getString(KEY_THEME_MODE, THEME_DEFAULT)
        return if (stored != null && stored in ALL_THEME_MODES) stored else THEME_DEFAULT
    }

    fun setThemeMode(context: Context, mode: String) {
        sp(context).edit().putString(KEY_THEME_MODE, mode).apply()
    }

    /** 是否显示"亮度 / 媒体音量"文字标签（默认不显示，改用图标） */
    fun showLabels(context: Context): Boolean = sp(context).getBoolean(KEY_SHOW_LABELS, false)

    fun setShowLabels(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_SHOW_LABELS, value).apply()
    }
}
