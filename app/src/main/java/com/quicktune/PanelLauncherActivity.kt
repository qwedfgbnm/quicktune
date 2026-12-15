package com.quicktune

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/**
 * 桌面图标（入口 A）进入这里：自己没有界面，只是让常驻服务把悬浮面板弹出来，
 * 然后立刻关掉自己，所以看不到任何"跳进 App"的过程。
 * 下拉通知栏的磁贴（入口 D）在 Android 14 以下同样落到这里；
 * 常驻通知的点击已改为直接唤起服务，不经过 Activity。
 */
class PanelLauncherActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 第一次运行：先让用户看一次免责声明（不强制同意，点"我知道了"即可）
        if (!Prefs.disclaimerAck(this)) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_SHOW_DISCLAIMER, true)
            )
            finish()
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            // 还没给悬浮窗权限，先去设置页
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        // 修复：从图标 / 磁贴 / 常驻通知进入时，如果设置页还留在后台，它会被系统顶到前台
        // （结果看到的是设置页而不是面板）。广播 + 静态标记双保险，让设置页自己关掉。
        MainActivity.panelEntryAt = android.os.SystemClock.uptimeMillis()
        sendBroadcast(
            Intent(MainActivity.ACTION_CLOSE_SETTINGS).setPackage(packageName)
        )

        PanelService.show(this)
        finish()
    }
}