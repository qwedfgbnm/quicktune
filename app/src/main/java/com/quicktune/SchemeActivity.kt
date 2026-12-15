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
 *  - quicktune://brightness?value=50         亮度设为"自定义范围"的 50%
 *  - quicktune://brightness?delta=10         亮度 +10%
 *  - quicktune://volume?value=30             媒体音量设为"自定义范围"的 30%
 *  - quicktune://volume?delta=-10            媒体音量 -10%
 * （百分比是在设置里的 [最小, 最大] 区间内换算的，越不过上下限）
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
        val range = DeviceControls.brightnessRange(this)
        val min = range[0]
        val max = range[1]
        val currentPct = DeviceControls.percent(DeviceControls.brightness(this), min, max)
        val targetPct = when {
            value != null -> value.coerceIn(0, 100)
            delta != null -> (currentPct + delta).coerceIn(0, 100)
            else -> return
        }
        // 百分比是在"自定义范围"里换算的，所以外链也越不过用户设的上下限
        val target = DeviceControls.fromPercent(targetPct, min, max)
        if (DeviceControls.setBrightness(this, target)) {
            Prefs.setLastBrightness(this, target)
        }
    }

    private fun adjustVolume(value: Int?, delta: Int?) {
        val range = DeviceControls.volumeRange(this)
        val min = range[0]
        val max = range[1]
        val currentPct = DeviceControls.percent(DeviceControls.volume(this), min, max)
        val targetPct = when {
            value != null -> value.coerceIn(0, 100)
            delta != null -> (currentPct + delta).coerceIn(0, 100)
            else -> return
        }
        val target = DeviceControls.fromPercent(targetPct, min, max)
        if (DeviceControls.setVolume(this, target)) {
            Prefs.setLastVolume(this, target)
        }
    }
}