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
 *  - quicktune://brightness?level=120         亮度直接设为 120（原始值 0-255）
 *  - quicktune://brightness?levelDelta=-20    亮度原始值 -20
 *  - quicktune://volume?level=90              媒体音量直接设为 90 档（0-150）
 *  - quicktune://volume?levelDelta=10         音量 +10 档
 *
 * 规则：百分比在设置里的 [最小, 最大] 区间内换算；level / levelDelta 是原始数值，
 * 但同样会被夹进 [最小, 最大]，越不过用户设的上下限；level 与 value 同时出现时 level 优先。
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
        // v1.4 新增：直接用原始数值控制（亮度 0-255 / 音量 0-150 档）
        val level = uri.getQueryParameter("level")?.toIntOrNull()
        val levelDelta = uri.getQueryParameter("levelDelta")?.toIntOrNull()
        // v1.7 新增：stream=media|ring|alarm|call（默认 media；也认几个别名）
        val streamId = normalizeStreamId(uri.getQueryParameter("stream"))

        when (action) {
            "panel" -> PanelService.show(this)
            "hide" -> PanelService.hide(this)
            "toggle" -> if (PanelService.isPanelVisible) PanelService.hide(this) else PanelService.show(this)
            "settings" -> startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )

            "brightness" -> adjustBrightness(value, delta, level, levelDelta)
            "volume" -> adjustVolume(streamId, value, delta, level, levelDelta)
            else -> Log.i("QuickTune", "unknown scheme action: $action")
        }
    }

    private fun adjustBrightness(value: Int?, delta: Int?, level: Int?, levelDelta: Int?) {
        val range = DeviceControls.brightnessRange(this)
        val min = range[0]
        val max = range[1]
        val current = DeviceControls.brightness(this)
        // level / levelDelta 是原始数值，优先级高于百分比的 value / delta
        val target = when {
            level != null -> level
            levelDelta != null -> current + levelDelta
            else -> {
                val currentPct = DeviceControls.percent(current, min, max)
                val targetPct = when {
                    value != null -> value.coerceIn(0, 100)
                    delta != null -> (currentPct + delta).coerceIn(0, 100)
                    else -> return
                }
                DeviceControls.fromPercent(targetPct, min, max)
            }
        }.coerceIn(min, max)
        if (DeviceControls.setBrightness(this, target)) {
            Prefs.setLastBrightness(this, target)
        }
    }

    /** stream 参数归一化：认 media/music、ring/ringer/铃声、alarm/闹钟、call/voice/通话，其它一律当 media */
    private fun normalizeStreamId(raw: String?): String {
        val s = raw?.trim()?.lowercase() ?: return "media"
        return when {
            s.isEmpty() -> "media"
            s == "media" || s == "music" -> "media"
            s == "ring" || s == "ringer" || s == "ringtone" -> "ring"
            s == "alarm" -> "alarm"
            s == "notification" || s == "notify" -> "notification"
            s == "call" || s == "voice" || s == "voicecall" -> "call"
            else -> "media"
        }
    }

    private fun adjustVolume(streamId: String, value: Int?, delta: Int?, level: Int?, levelDelta: Int?) {
        val item = DeviceControls.VOLUME_STREAMS.firstOrNull { it.id == streamId }
            ?: DeviceControls.VOLUME_STREAMS.first()
        val range = DeviceControls.volumeRange(this, item.stream)
        val min = range[0]
        val max = range[1]
        val current = DeviceControls.volume(this, item.stream)
        val target = when {
            level != null -> level
            levelDelta != null -> current + levelDelta
            else -> {
                val currentPct = DeviceControls.percent(current, min, max)
                val targetPct = when {
                    value != null -> value.coerceIn(0, 100)
                    delta != null -> (currentPct + delta).coerceIn(0, 100)
                    else -> return
                }
                DeviceControls.fromPercent(targetPct, min, max)
            }
        }.coerceIn(min, max)
        if (DeviceControls.setVolume(this, item.stream, target)) {
            // 只有媒体音量记到"上次值"里（和面板逻辑一致）
            if (item.id == "media") Prefs.setLastVolume(this, target)
        }
    }
}