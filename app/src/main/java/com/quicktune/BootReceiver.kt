package com.quicktune

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 开机（以及 App 更新安装）后把常驻服务拉回来，做到"重启手机后自动恢复"。
 * 用户在设置里把"开机自启动 / 后台常驻"关掉时，这里什么都不做。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                if (!Prefs.autoStart(context)) return
                PanelService.startResident(context)
                restoreLastBrightness(context)
            }
        }
    }

    /** 把上次记住的亮度值恢复回去（只在系统处于手动亮度时写，避免跟自动亮度打架） */
    private fun restoreLastBrightness(context: Context) {
        val saved = Prefs.lastBrightness(context)
        if (saved < 0) return
        if (DeviceControls.isAutoBrightness(context)) return
        DeviceControls.setBrightness(context, saved)
    }
}