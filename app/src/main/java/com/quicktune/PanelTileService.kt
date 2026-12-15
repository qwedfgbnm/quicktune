package com.quicktune

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * 下拉通知栏里的"快捷调节"磁贴（入口 D）。
 * 点一下：收起通知栏 + 直接把悬浮面板弹出来。
 *
 * 注意：v1.1.0 曾试过用"服务 PendingIntent"调 startActivityAndCollapse（想避免碰任务栈），
 * 结果磁贴点了没反应（这个系统 API 只接受 Activity 的 PendingIntent），v1.2.0 已回退到 Activity 方案。
 */
class PanelTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = getString(R.string.tile_label)
            state = Tile.STATE_INACTIVE
            icon = Icon.createWithResource(this@PanelTileService, R.drawable.ic_tile_panel)
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, PanelLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

        if (Build.VERSION.SDK_INT >= 34) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}