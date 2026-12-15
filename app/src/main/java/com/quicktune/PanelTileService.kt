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
 * 注意：Android 14+ 优先用"服务 PendingIntent"来弹面板，不经过任何 Activity，
 * 这样即使是从最近任务界面点磁贴，也不会把最近任务顶掉退回桌面。
 * 更低版本只能启动 Activity 才能收起通知栏，走透明入口。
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
        val immutable = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val serviceIntent = Intent(this, PanelService::class.java)
            .setAction(PanelService.ACTION_SHOW)
            .putExtra(PanelService.EXTRA_FROM_ENTRY, true)

        if (Build.VERSION.SDK_INT >= 34) {
            // 先试服务 PendingIntent：只弹面板、不碰任务栈
            runCatching {
                startActivityAndCollapse(
                    PendingIntent.getForegroundService(this, 0, serviceIntent, immutable)
                )
                return
            }
        }

        val activityIntent = Intent(this, PanelLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, activityIntent, immutable)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(activityIntent)
        }
    }
}