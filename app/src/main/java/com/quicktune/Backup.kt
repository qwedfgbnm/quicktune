package com.quicktune

import android.content.Context
import android.graphics.Color
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置项的导出 / 导入（JSON）。
 * 只处理"设置"，不把 [last brightness/volume] 写回系统——那属于当前状态，突然改会吓人。
 */
object Backup {

    const val MIME = "application/json"

    /**
     * v2（App 1.3 起）：透明度改成 0..255 的 alpha，并加入滑块颜色 / 底部留白 / 调节范围。
     * v3（App 1.4 起）：数值显示改成三选一（valueMode），并加入图标开关、系统音量条开关。
     * v4（App 1.5 起）：加入设置页深色模式 themeMode。
     * v5（App 1.6 起）：加入四条音量流各自的调节范围 volumeRanges。
     * v6（App 1.7 起）：加入滑块互换 swapSliders、亮度曲线 brightnessGammaPct。
     * v7（App 1.9 起）：加入图标颜色/大小、胶囊粗细、两个振动开关。
     * v8（App 1.10 起）：加入选中高亮色、滑块操作方式/灵敏度、模糊强度、主题配色/保存的配色。
     */
    const val FORMAT_VERSION = 8

    fun defaultFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        return "quicktune-backup-$stamp.json"
    }

    fun toJson(context: Context): String {
        val settings = JSONObject().apply {
            put("autoStart", Prefs.autoStart(context))
            put("autoHideOnRelease", Prefs.autoHideOnRelease(context))
            put("animationMode", Prefs.animMode(context))
            // dimAlpha / cardAlpha 都是 0..255 的 alpha（v1.3 起）
            put("dimAlpha", Prefs.dimAlpha(context))
            put("cardColor", String.format(Locale.US, "#%06X", Prefs.cardColor(context) and 0xFFFFFF))
            put("cardAlpha", Prefs.cardAlpha(context))
            put("valueMode", Prefs.valueMode(context))
            put("showPercent", Prefs.valueMode(context) != Prefs.VALUE_NONE)
            put("showLabels", Prefs.showLabels(context))
            put("showIcons", Prefs.showIcons(context))
            put("showSystemVolumeUi", Prefs.showSystemVolumeUi(context))
            put("themeMode", Prefs.themeMode(context))
            val slider = Prefs.sliderColor(context)
            put(
                "sliderColor",
                if (slider < 0) "" else String.format(Locale.US, "#%06X", slider and 0xFFFFFF)
            )
            put("bottomGapAuto", Prefs.bottomGapAuto(context))
            put("bottomGapPx", Prefs.bottomGapPx(context))
            put("brightnessMin", Prefs.brightnessMin(context))
            put("brightnessMax", Prefs.brightnessMax(context))
            put("volumeMin", Prefs.volumeMin(context))
            put("volumeMax", DeviceControls.volumeRange(context)[1])
            // v5：四条音量流各自的范围
            val ranges = JSONObject()
            DeviceControls.VOLUME_STREAMS.forEach { item ->
                ranges.put(
                    item.id,
                    JSONObject().apply {
                        put("min", Prefs.volumeMin(context, item.id))
                        put("max", DeviceControls.volumeRange(context, item.stream)[1])
                    }
                )
            }
            put("volumeRanges", ranges)
            // v6
            put("swapSliders", Prefs.swapSliders(context))
            put("brightnessGammaPct", Prefs.brightnessGammaPct(context))
            // v7
            val iconColor = Prefs.iconColor(context)
            put(
                "iconColor",
                if (iconColor < 0) "" else String.format(Locale.US, "#%06X", iconColor and 0xFFFFFF)
            )
            put("iconSizeDp", Prefs.iconSizeDp(context))
            put("trackHeightDp", Prefs.trackHeightDp(context))
            put("hapticTap", Prefs.hapticTap(context))
            put("hapticDrag", Prefs.hapticDrag(context))
            // v8
            val highlight = Prefs.highlightColor(context)
            put(
                "highlightColor",
                if (highlight < 0) "" else String.format(Locale.US, "#%06X", highlight and 0xFFFFFF)
            )
            put("sliderMode", Prefs.sliderMode(context))
            put("relativeScalePct", Prefs.relativeScalePct(context))
            put("tapThrough", Prefs.tapThrough(context))
            put("blurLevel", Prefs.blurLevel(context))
            put("themePreset", Prefs.themePreset(context))
            put(
                "themeCustomColor",
                String.format(Locale.US, "#%06X", Prefs.themeCustomColor(context) and 0xFFFFFF)
            )
            val savedArr = org.json.JSONArray()
            Prefs.savedThemes(context).forEach { t ->
                savedArr.put(org.json.JSONObject().apply {
                    put("name", t.name)
                    put("color", String.format(Locale.US, "#%06X", t.color and 0xFFFFFF))
                    put("mode", t.mode)
                })
            }
            put("savedThemes", savedArr)
        }
        val lastValues = JSONObject().apply {
            put("brightness", Prefs.lastBrightness(context))
            put("volume", Prefs.lastVolume(context))
        }
        return JSONObject().apply {
            put("app", "QuickTune")
            put("package", context.packageName)
            put("backupVersion", FORMAT_VERSION)
            put("exportedAt", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            put("settings", settings)
            // 仅供参考，导入时不会写回系统
            put("lastValues", lastValues)
        }.toString(2)
    }

    /** 返回 true 表示识别成功并已应用 */
    fun applyJson(context: Context, text: String): Boolean {
        return try {
            val root = JSONObject(text)
            val settings = root.optJSONObject("settings") ?: return false
            // 老备份（v1）里透明度是 0..100 的百分比，要换算成 0..255 的 alpha
            val legacyAlpha = root.optInt("backupVersion", 1) < 2
            fun alphaValue(raw: Int): Int =
                if (legacyAlpha) Math.round(raw.coerceIn(0, 100) * 255f / 100f) else raw.coerceIn(0, 255)

            if (settings.has("autoStart")) {
                Prefs.setAutoStart(context, settings.optBoolean("autoStart", true))
            }
            if (settings.has("autoHideOnRelease")) {
                Prefs.setAutoHideOnRelease(context, settings.optBoolean("autoHideOnRelease", true))
            }
            settings.optString("animationMode", "").let { mode ->
                if (mode in Prefs.ALL_ANIM_MODES) Prefs.setAnimMode(context, mode)
            }
            if (settings.has("dimAlpha")) {
                Prefs.setDimAlpha(context, alphaValue(settings.optInt("dimAlpha", 70)))
            }
            settings.optString("cardColor", "").let { hex ->
                if (hex.isNotEmpty()) {
                    runCatching { Color.parseColor(hex) }
                        .onSuccess { Prefs.setCardColor(context, it and 0xFFFFFF) }
                }
            }
            if (settings.has("cardAlpha")) {
                Prefs.setCardAlpha(context, alphaValue(settings.optInt("cardAlpha", 95)))
            }
            // v3 存 valueMode；v1/v2 只有 showPercent 这个布尔值
            val storedMode = settings.optString("valueMode", "")
            if (storedMode.isNotEmpty() && storedMode in Prefs.ALL_VALUE_MODES) {
                Prefs.setValueMode(context, storedMode)
            } else if (settings.has("showPercent")) {
                Prefs.setValueMode(
                    context,
                    if (settings.optBoolean("showPercent", true)) {
                        Prefs.VALUE_PERCENT
                    } else {
                        Prefs.VALUE_NONE
                    }
                )
            }
            if (settings.has("showLabels")) {
                Prefs.setShowLabels(context, settings.optBoolean("showLabels", false))
            }
            if (settings.has("showIcons")) {
                Prefs.setShowIcons(context, settings.optBoolean("showIcons", true))
            }
            if (settings.has("showSystemVolumeUi")) {
                Prefs.setShowSystemVolumeUi(context, settings.optBoolean("showSystemVolumeUi", false))
            }
            val storedTheme = settings.optString("themeMode", "")
            if (storedTheme.isNotEmpty() && storedTheme in Prefs.ALL_THEME_MODES) {
                Prefs.setThemeMode(context, storedTheme)
            }
            // v6：滑块互换 + 亮度曲线
            if (settings.has("swapSliders")) {
                Prefs.setSwapSliders(context, settings.optBoolean("swapSliders", false))
            }
            if (settings.has("brightnessGammaPct")) {
                Prefs.setBrightnessGammaPct(
                    context,
                    settings.optInt("brightnessGammaPct", Prefs.DEFAULT_BRIGHT_GAMMA_PCT)
                )
            }
            // v7：图标颜色 / 大小 / 胶囊粗细 / 振动开关
            if (settings.has("iconColor")) {
                val hex = settings.optString("iconColor", "")
                if (hex.isEmpty()) {
                    Prefs.setIconAuto(context)
                } else {
                    runCatching { Color.parseColor(hex) }
                        .onSuccess { Prefs.setIconColor(context, it and 0xFFFFFF) }
                }
            }
            if (settings.has("iconSizeDp")) {
                Prefs.setIconSizeDp(context, settings.optInt("iconSizeDp", Prefs.DEFAULT_ICON_SIZE_DP))
            }
            if (settings.has("trackHeightDp")) {
                Prefs.setTrackHeightDp(
                    context,
                    settings.optInt("trackHeightDp", Prefs.DEFAULT_TRACK_HEIGHT_DP)
                )
            }
            if (settings.has("hapticTap")) {
                Prefs.setHapticTap(context, settings.optBoolean("hapticTap", true))
            }
            if (settings.has("hapticDrag")) {
                Prefs.setHapticDrag(context, settings.optBoolean("hapticDrag", true))
            }
            // v8
            if (settings.has("highlightColor")) {
                val hex = settings.optString("highlightColor", "")
                if (hex.isEmpty()) {
                    Prefs.setHighlightAuto(context)
                } else {
                    runCatching { Color.parseColor(hex) }
                        .onSuccess { Prefs.setHighlightColor(context, it and 0xFFFFFF) }
                }
            }
            if (settings.has("sliderMode")) {
                Prefs.setSliderMode(context, settings.optString("sliderMode", Prefs.SLIDER_DEFAULT))
            }
            if (settings.has("relativeScalePct")) {
                Prefs.setRelativeScalePct(
                    context,
                    settings.optInt("relativeScalePct", Prefs.RELATIVE_SCALE_DEFAULT)
                )
            }
            if (settings.has("tapThrough")) Prefs.setTapThrough(context, settings.getBoolean("tapThrough"))
            if (settings.has("blurLevel")) {
                Prefs.setBlurLevel(context, settings.optInt("blurLevel", 0))
            }
            if (settings.has("themePreset")) {
                Prefs.setThemePreset(context, settings.optString("themePreset", Prefs.THEME_PRESET_DEFAULT))
            }
            val themeHex = settings.optString("themeCustomColor", "")
            if (themeHex.isNotEmpty()) {
                runCatching { Color.parseColor(themeHex) }
                    .onSuccess { Prefs.setThemeCustomColor(context, it and 0xFFFFFF) }
            }
            settings.optJSONArray("savedThemes")?.let { arr ->
                val list = ArrayList<SavedTheme>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val color = runCatching { Color.parseColor(o.optString("color", "#6750A4")) }
                        .getOrDefault(0x6750A4) and 0xFFFFFF
                    list.add(
                        SavedTheme(
                            o.optString("name", "我的配色${i + 1}"),
                            color,
                            o.optString("mode", Prefs.THEME_SYSTEM)
                        )
                    )
                }
                Prefs.setSavedThemes(context, list)
            }
            if (settings.has("sliderColor")) {
                val hex = settings.optString("sliderColor", "")
                if (hex.isEmpty()) {
                    Prefs.setSliderAuto(context)
                } else {
                    runCatching { Color.parseColor(hex) }
                        .onSuccess { Prefs.setSliderColor(context, it and 0xFFFFFF) }
                }
            }
            if (settings.has("bottomGapAuto")) {
                Prefs.setBottomGapAuto(context, settings.optBoolean("bottomGapAuto", true))
            }
            if (settings.has("bottomGapPx")) {
                Prefs.setBottomGapPx(context, settings.optInt("bottomGapPx", 90))
            }
            if (settings.has("brightnessMin") || settings.has("brightnessMax")) {
                val min = settings.optInt("brightnessMin", 0).coerceIn(0, DeviceControls.MAX_BRIGHTNESS)
                val max = settings.optInt("brightnessMax", DeviceControls.MAX_BRIGHTNESS)
                    .coerceIn(0, DeviceControls.MAX_BRIGHTNESS)
                if (max > min) {
                    Prefs.setBrightnessMin(context, min)
                    Prefs.setBrightnessMax(context, max)
                }
            }
            if (settings.has("volumeMin") || settings.has("volumeMax")) {
                val systemMax = DeviceControls.maxVolume(context).coerceAtLeast(1)
                val min = settings.optInt("volumeMin", 0).coerceIn(0, systemMax)
                val max = settings.optInt("volumeMax", systemMax).coerceIn(0, systemMax)
                if (max > min) {
                    Prefs.setVolumeMin(context, "media", min)
                    Prefs.setVolumeMax(context, "media", max)
                }
            }
            // v5：四条流各自的范围（旧备份没有这一段就跳过）
            settings.optJSONObject("volumeRanges")?.let { ranges ->
                DeviceControls.VOLUME_STREAMS.forEach { item ->
                    val obj = ranges.optJSONObject(item.id) ?: return@forEach
                    val systemMax = DeviceControls.maxVolume(context, item.stream).coerceAtLeast(1)
                    val min = obj.optInt("min", 0).coerceIn(0, systemMax)
                    val max = obj.optInt("max", systemMax).coerceIn(0, systemMax)
                    if (max > min) {
                        Prefs.setVolumeMin(context, item.id, min)
                        Prefs.setVolumeMax(context, item.id, max)
                    }
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}