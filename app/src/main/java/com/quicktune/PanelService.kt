package com.quicktune

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * 常驻后台的服务：
 *  - 负责把悬浮面板加到屏幕上 / 移走
 *  - 负责前台常驻通知
 *  - 面板的触摸、滑块拖动都在这里处理
 */
class PanelService : Service() {

    companion object {
        const val ACTION_SHOW = "com.quicktune.action.SHOW"
        const val ACTION_HIDE = "com.quicktune.action.HIDE"
        const val ACTION_IDLE = "com.quicktune.action.IDLE"

        private const val TAG = "QuickTune"
        private const val CHANNEL_ID = "quicktune_resident"
        private const val NOTIFICATION_ID = 1001
        private const val PERMISSION_NOTIFICATION_ID = 1002

        /** 服务是否活着（同一进程内共享，设置页用来显示状态） */
        @Volatile
        var isRunning: Boolean = false
            private set

        fun show(context: Context) = send(context, ACTION_SHOW)

        fun hide(context: Context) {
            if (isRunning) send(context, ACTION_HIDE)
        }

        /** 只是把常驻服务拉起来，不弹面板（开机自启动走这个） */
        fun startResident(context: Context) = send(context, ACTION_IDLE)

        fun stop(context: Context) {
            context.stopService(Intent(context, PanelService::class.java))
        }

        private fun send(context: Context, action: String) {
            val intent = Intent(context, PanelService::class.java).setAction(action)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private lateinit var windowManager: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val autoHideRunnable = Runnable { hidePanel() }
    private var panelViews: PanelViews? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand action=${intent?.action}")
        when (intent?.action) {
            ACTION_SHOW -> showPanel()
            ACTION_HIDE -> hidePanel()
            else -> Unit
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        Log.i(TAG, "onDestroy")
        handler.removeCallbacks(autoHideRunnable)
        removeOverlay()
        isRunning = false
        super.onDestroy()
    }

    // ---------------- 面板 ----------------

    private fun showPanel() {
        if (!Settings.canDrawOverlays(this)) {
            notifyMissingOverlayPermission()
            if (!Prefs.autoStart(this)) stopSelf()
            return
        }
        if (panelViews != null) return

        val views = PanelLayout.create(this)
        wirePanel(views)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
        }

        views.root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                Log.w(TAG, "overlay detached from window")
            }
        })

        try {
            windowManager.addView(views.root, params)
            panelViews = views
            // 按"面板底边到屏幕底边的真实距离"来定位，避免系统让过一次、我们又加一次导致留白过大
            views.root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val loc = IntArray(2)
                v.getLocationOnScreen(loc)
                val screenHeight = resources.displayMetrics.heightPixels
                val bottomOffset = screenHeight - (loc[1] + v.height)
                PanelLayout.applyBottomMargin(views, (views.bottomGuardPx - bottomOffset).coerceAtLeast(0))
            }
            Log.i(TAG, "overlay added")
            // 排查机型差异用：面板底边离屏幕底边还有多少
            views.root.postDelayed({
                val rootLoc = IntArray(2)
                views.root.getLocationOnScreen(rootLoc)
                val barLoc = IntArray(2)
                views.brightnessBar.getLocationOnScreen(barLoc)
                val screenH = resources.displayMetrics.heightPixels
                val panelBottomOnScreen = rootLoc[1] + views.panel.bottom
                Log.d(
                    TAG,
                    "geom gapToBottom=${screenH - panelBottomOnScreen} screenH=$screenH" +
                        " brightnessY=${barLoc[1]} guard=${views.bottomGuardPx}"
                )
            }, 500)
        } catch (e: Exception) {
            panelViews = null
            Log.e(TAG, "addView failed", e)
        }
    }

    private fun wirePanel(views: PanelViews) {
        val writable = DeviceControls.canWriteSystemSettings(this)

        // 亮度滑块
        views.brightnessBar.isEnabled = writable
        views.brightnessBar.alpha = if (writable) 1f else 0.4f
        views.brightnessBar.progress = DeviceControls.brightness(this)
            .coerceIn(0, DeviceControls.MAX_BRIGHTNESS)
        views.brightnessPercent.text =
            "${DeviceControls.brightnessPercent(views.brightnessBar.progress)}%"
        if (!writable) {
            views.brightnessHint.text = getString(R.string.hint_need_write_settings)
            views.brightnessHint.visibility = View.VISIBLE
        }
        views.brightnessBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Log.i(TAG, "brightness progress=$progress fromUser")
                views.brightnessPercent.text = "${DeviceControls.brightnessPercent(progress)}%"
                if (DeviceControls.setBrightness(this@PanelService, progress)) {
                    Prefs.setLastBrightness(this@PanelService, progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                if (!DeviceControls.canWriteSystemSettings(this@PanelService)) return
                // 系统正开着"自动亮度"时，一拖动就切手动，并给一次提示
                views.brightnessHint.text = getString(R.string.hint_switched_manual)
                views.brightnessHint.visibility =
                    if (DeviceControls.isAutoBrightness(this@PanelService)) View.VISIBLE else View.GONE
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                scheduleAutoHide()
            }
        })

        // 音量滑块（只调媒体音量）
        val maxVolume = DeviceControls.maxVolume(this).coerceAtLeast(1)
        views.volumeBar.max = maxVolume
        views.volumeBar.progress = DeviceControls.volume(this).coerceIn(0, maxVolume)
        views.volumePercent.text = "${views.volumeBar.progress * 100 / maxVolume}%"
        views.volumeBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Log.i(TAG, "volume progress=$progress fromUser")
                views.volumePercent.text = "${progress * 100 / maxVolume}%"
                if (DeviceControls.setVolume(this@PanelService, progress)) {
                    Prefs.setLastVolume(this@PanelService, progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                scheduleAutoHide()
            }
        })

        // 点面板外面（蒙层）就退出
        views.root.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                hidePanel()
            }
            true
        }

        views.settingsButton.setOnClickListener {
            hidePanel()
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun scheduleAutoHide() {
        Log.i(TAG, "scheduleAutoHide")
        if (!Prefs.autoHideOnRelease(this)) return
        handler.removeCallbacks(autoHideRunnable)
        handler.postDelayed(autoHideRunnable, 280)
    }

    private fun hidePanel() {
        Log.i(TAG, "hidePanel called")
        handler.removeCallbacks(autoHideRunnable)
        removeOverlay()
        // 用户把"常驻"关掉了的话，面板收起后服务就结束，不再占内存
        if (!Prefs.autoStart(this)) stopSelf()
    }

    private fun removeOverlay() {
        val views = panelViews ?: return
        panelViews = null
        Log.i(TAG, "removeOverlay")
        try {
            windowManager.removeView(views.root)
        } catch (e: Exception) {
            // 已经被系统移除，忽略
        }
    }

    // ---------------- 通知 ----------------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.channel_description)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): Notification {
        val immutable = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val showIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, PanelLauncherActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            immutable
        )
        val settingsIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            immutable
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_panel)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(showIntent)
            .addAction(0, getString(R.string.action_settings), settingsIntent)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun notifyMissingOverlayPermission() {
        val immutable = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val intent = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            immutable
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_panel)
            .setContentTitle(getString(R.string.notification_need_permission_title))
            .setContentText(getString(R.string.notification_need_permission_text))
            .setContentIntent(intent)
            .setAutoCancel(true)
            .build()
        try {
            getSystemService(NotificationManager::class.java)
                .notify(PERMISSION_NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            // 通知权限没给，静默失败即可
        }
    }
}
