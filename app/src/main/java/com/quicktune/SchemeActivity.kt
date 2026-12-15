package com.quicktune

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log

/**
 * quicktune:// 的外部调用入口。
 *
 * 支持：
 *  - quicktune://panel                       弹出面板
 *  - quicktune://hide                        收起面板
 *  - quicktune://toggle                      有就收，没就弹
 *  - quicktune://settings                    打开设置页
 *  - quicktune://brightness?value=50         亮度设为 50%
 *  - quicktune://brightness?delta=10         亮度 +10%
 *  - quicktune://volume?value=30             媒体音量设为 30%
 *  - quicktune://volume?delta=-10            媒体音量 -10%
 *
 * 其它一律忽略，不做任何危险操作。
 */
class SchemeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { handle(intent?.data) }
            .onFailure { Log.w("QuickTune", "scheme handle failed", it) }
        finish()
    }

    private fun handle(uri: Uri?) {
        if (uri == null) return
        val action = (uri.host ?: uri.path?.trim('/'))?.lowercase() ?: return
        val value = uri.getQueryParameter("value")?.toIntOrNull()
        val delta = uri.getQueryParameter("delta")?.toIntOrNull()

        when (action) {
            "panel" -> PanelService.show(this)
            "hide" -> PanelService.hide(this)
            "toggle" -> if (PanelService.isPanelVisible) PanelService.hide(this) else PanelService.show(this)
            "settings" -> startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )

            "brightness" -> adjustBrightness(value, delta)
            "volume" -> adjustVolume(value, delta)
            else -> Log.i("QuickTune", "unknown scheme action: $action")
        }
    }

    private fun adjustBrightness(value: Int?, delta: Int?) {
        val currentPct = DeviceControls.brightnessPercent(DeviceControls.brightness(this))
        val targetPct = when {
            value != null -> value.coerceIn(0, 100)
            delta != null -> (currentPct + delta).coerceIn(0, 100)
            else -> return
        }
        val target = targetPct * DeviceControls.MAX_BRIGHTNESS / 100
        if (DeviceControls.setBrightness(this, target)) {
            Prefs.setLastBrightness(this, target)
        }
    }

    private fun adjustVolume(value: Int?, delta: Int?) {
        val max = DeviceControls.maxVolume(this).coerceAtLeast(1)
        val currentPct = DeviceControls.volume(this) * 100 / max
        val targetPct = when {
            value != null -> value.coerceIn(0, 100)
            delta != null -> (currentPct + delta).coerceIn(0, 100)
            else -> return
        }
        val target = targetPct * max / 100
        if (DeviceControls.setVolume(this, target)) {
            Prefs.setLastVolume(this, target)
        }
    }
}