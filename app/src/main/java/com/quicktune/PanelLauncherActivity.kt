package com.quicktune

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/**
 * 桌面图标（入口 A）进入这里：自己没有界面，只是让常驻服务把悬浮面板弹出来，
 * 然后立刻关掉自己，所以看不到任何"跳进 App"的过程。
 * 下拉通知栏的磁贴（入口 D）同样落到这里。
 */
class PanelLauncherActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!Settings.canDrawOverlays(this)) {
            // 还没给悬浮窗权限，先去设置页
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        PanelService.show(this)
        finish()
    }
}