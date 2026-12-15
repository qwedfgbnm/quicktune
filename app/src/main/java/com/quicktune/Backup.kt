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
    const val FORMAT_VERSION = 1

    fun defaultFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        return "quicktune-backup-$stamp.json"
    }

    fun toJson(context: Context): String {
        val settings = JSONObject().apply {
            put("autoStart", Prefs.autoStart(context))
            put("autoHideOnRelease", Prefs.autoHideOnRelease(context))
            put("animationMode", Prefs.animMode(context))
            put("dimAlpha", Prefs.dimAlpha(context))
            put("cardColor", String.format(Locale.US, "#%06X", Prefs.cardColor(context) and 0xFFFFFF))
            put("cardAlpha", Prefs.cardAlpha(context))
            put("showPercent", Prefs.showPercent(context))
            put("showLabels", Prefs.showLabels(context))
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
                Prefs.setDimAlpha(context, settings.optInt("dimAlpha", Prefs.DEFAULT_DIM_ALPHA))
            }
            settings.optString("cardColor", "").let { hex ->
                if (hex.isNotEmpty()) {
                    runCatching { Color.parseColor(hex) }
                        .onSuccess { Prefs.setCardColor(context, it and 0xFFFFFF) }
                }
            }
            if (settings.has("cardAlpha")) {
                Prefs.setCardAlpha(context, settings.optInt("cardAlpha", Prefs.DEFAULT_CARD_ALPHA))
            }
            if (settings.has("showPercent")) {
                Prefs.setShowPercent(context, settings.optBoolean("showPercent", true))
            }
            if (settings.has("showLabels")) {
                Prefs.setShowLabels(context, settings.optBoolean("showLabels", false))
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}