package com.quicktune

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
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
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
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

        /** 标记：这次 SHOW 来自"外部入口"（通知栏通知 / 磁贴），需要顺手把设置页关掉 */
        const val EXTRA_FROM_ENTRY = "from_entry"

        private const val TAG = "QuickTune"
        private const val CHANNEL_ID = "quicktune_resident"
        private const val NOTIFICATION_ID = 1001
        private const val PERMISSION_NOTIFICATION_ID = 1002

        /** 服务是否活着（同一进程内共享，设置页用来显示状态） */
        @Volatile
        var isRunning: Boolean = false
            private set

        /** 面板当前是否显示在屏幕上（给 quicktune://toggle 用） */
        @Volatile
        var isPanelVisible: Boolean = false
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
    private var hiding = false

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
            ACTION_SHOW -> {
                // 来自通知 / 磁贴的入口：顺手让后台的设置页关掉，避免"点入口却看到设置页"
                if (intent.getBooleanExtra(EXTRA_FROM_ENTRY, false)) {
                    requestCloseSettings()
                }
                showPanel()
            }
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
        panelViews?.let { existing ->
            // 正在播放收起动画时又点了入口：把动画掐掉、直接恢复显示
            if (hiding) {
                existing.root.animate().cancel()
                existing.panel.animate().cancel()
                existing.root.alpha = 1f
                existing.panel.translationY = 0f
                existing.panel.scaleX = 1f
                existing.panel.scaleY = 1f
                hiding = false
            }
            return
        }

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
            // FLAG_LAYOUT_NO_LIMITS：让蒙层铺满整屏，包括状态栏和手势导航条所在的区域
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // 关键：不让窗口按系统栏 inset 缩边，否则蒙层只盖到中间（状态栏/手势条区域露白）
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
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
            isPanelVisible = true
            // 按"面板底边到屏幕底边的真实距离"来定位，避免系统让过一次、我们又加一次导致留白过大
            views.root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val loc = IntArray(2)
                v.getLocationOnScreen(loc)
                val screenHeight = resources.displayMetrics.heightPixels
                val bottomOffset = screenHeight - (loc[1] + v.height)
                PanelLayout.applyBottomMargin(views, (views.bottomGuardPx - bottomOffset).coerceAtLeast(0))
            }
            Log.i(TAG, "overlay added")
            animateIn(views)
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

    /** 滑块右侧显示的文字：百分比 / 原始数值 / 空（不显示时其实用 INVISIBLE 占位） */
    private fun formatValue(mode: String, raw: Int, min: Int, max: Int): String = when (mode) {
        Prefs.VALUE_PERCENT -> "${DeviceControls.percent(raw, min, max)}%"
        Prefs.VALUE_NUMBER -> raw.toString()
        else -> ""
    }

    private fun wirePanel(views: PanelViews) {
        val writable = DeviceControls.canWriteSystemSettings(this)
        val valueMode = Prefs.valueMode(this)

        // 亮度滑块：可调范围 = 设置里的 [min, max]（限制型），滑块刻度是"范围里的偏移量"
        val bMin = DeviceControls.brightnessRange(this)[0]
        val bMax = DeviceControls.brightnessRange(this)[1]
        views.brightnessBar.isEnabled = writable
        views.brightnessBar.alpha = if (writable) 1f else 0.4f
        views.brightnessBar.maxProgress = bMax - bMin
        views.brightnessBar.progress = DeviceControls.brightness(this).coerceIn(bMin, bMax) - bMin
        views.brightnessPercent.text =
            formatValue(valueMode, views.brightnessBar.progress + bMin, bMin, bMax)
        if (!writable) {
            views.brightnessHint.text = getString(R.string.hint_need_write_settings)
            views.brightnessHint.visibility = View.VISIBLE
        }
        views.brightnessBar.onProgressChanged = { progress ->
            val value = (progress + bMin).coerceIn(bMin, bMax)
            views.brightnessPercent.text = formatValue(valueMode, value, bMin, bMax)
            if (DeviceControls.setBrightness(this, value)) {
                Prefs.setLastBrightness(this, value)
            }
        }

        // v1.5：自动亮度独立开关（只切模式，不改亮度数值）
        fun renderAutoButton() {
            val on = DeviceControls.isAutoBrightness(this)
            views.autoBrightnessButton.text =
                getString(if (on) R.string.panel_auto else R.string.panel_manual)
            views.autoBrightnessButton.setTextColor(if (on) views.accentColor else views.idleColor)
            val density = resources.displayMetrics.density
            val idleStroke = (views.idleColor and 0xFFFFFF) or (0x33 shl 24)
            views.autoBrightnessButton.background = GradientDrawable().apply {
                cornerRadius = 9 * density
                setColor(
                    if (on) {
                        (0x30 shl 24) or (views.accentColor and 0xFFFFFF)
                    } else {
                        0x00000000
                    }
                )
                setStroke((1 * density).toInt().coerceAtLeast(1), if (on) views.accentColor else idleStroke)
            }
        }
        renderAutoButton()
        views.autoBrightnessButton.isEnabled = writable
        views.autoBrightnessButton.alpha = if (writable) 1f else 0.4f
        views.autoBrightnessButton.setOnClickListener {
            if (!writable) return@setOnClickListener
            DeviceControls.setAutoBrightness(this, !DeviceControls.isAutoBrightness(this))
            renderAutoButton()
        }

        views.brightnessBar.onStartTracking = {
            if (DeviceControls.canWriteSystemSettings(this)) {
                // 系统正开着"自动亮度"时，一拖动就切手动，并给一次提示
                views.brightnessHint.text = getString(R.string.hint_switched_manual)
                views.brightnessHint.visibility =
                    if (DeviceControls.isAutoBrightness(this)) View.VISIBLE else View.INVISIBLE
            }
        }
        views.brightnessBar.onStopTracking = {
            // 拖完可能已经从自动切成了手动，按钮文字跟着更新
            renderAutoButton()
            scheduleAutoHide()
        }

        // 音量：4 条流（媒体 / 铃声 / 闹钟 / 通话），点上方图标切换，面板只放一条音量滑块
        val systemVolumeUi = Prefs.showSystemVolumeUi(this)
        var streamIndex = 0

        fun renderStreamTints() {
            views.streamButtons.forEachIndexed { index, icon ->
                icon.imageTintList = ColorStateList.valueOf(
                    if (index == streamIndex) views.accentColor else views.idleColor
                )
            }
        }

        fun bindStream(index: Int) {
            streamIndex = index.coerceIn(0, DeviceControls.VOLUME_STREAMS.lastIndex)
            val item = DeviceControls.VOLUME_STREAMS[streamIndex]
            val range = DeviceControls.volumeRange(this, item.stream)
            val vMin = range[0]
            val vMax = range[1]
            views.volumeBar.maxProgress = (vMax - vMin).coerceAtLeast(1)
            views.volumeBar.progress = DeviceControls.volume(this, item.stream).coerceIn(vMin, vMax) - vMin
            views.volumePercent.text =
                formatValue(valueMode, views.volumeBar.progress + vMin, vMin, vMax)
            views.volumeTitle.text = getString(item.nameResId)
            views.volumeBar.contentDescription = getString(item.nameResId)
            renderStreamTints()
        }

        views.volumeBar.onProgressChanged = { progress ->
            val item = DeviceControls.VOLUME_STREAMS[streamIndex]
            val range = DeviceControls.volumeRange(this, item.stream)
            val vMin = range[0]
            val vMax = range[1]
            val value = (progress + vMin).coerceIn(vMin, vMax)
            views.volumePercent.text = formatValue(valueMode, value, vMin, vMax)
            if (DeviceControls.setVolume(this, item.stream, value)) {
                // 只有媒体音量记到"上次值"里（铃声/闹钟/通话不参与备份的 lastValues）
                if (item.stream == AudioManager.STREAM_MUSIC) {
                    Prefs.setLastVolume(this, value)
                }
            }
            // 设置里打开了"调音量时显示系统音量条"：顺手把系统那条刷出来
            if (systemVolumeUi) DeviceControls.showVolumeUi(this, item.stream)
        }
        views.volumeBar.onStartTracking = { }
        views.volumeBar.onStopTracking = {
            scheduleAutoHide()
        }
        views.streamButtons.forEachIndexed { index, icon ->
            icon.setOnClickListener { bindStream(index) }
        }
        bindStream(0)

        // 点面板外面（蒙层）就退出
        views.root.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                hidePanel()
            }
            true
        }

        views.settingsButton.setOnClickListener {
            hidePanel()
            // 正常打开设置页：清掉"入口时间戳"，别让 onResume 的兜底逻辑把它关掉
            MainActivity.panelEntryAt = 0L
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 让还留在后台的设置页自己关掉（入口唤起面板时调用） */
    private fun requestCloseSettings() {
        MainActivity.panelEntryAt = android.os.SystemClock.uptimeMillis()
        sendBroadcast(Intent(MainActivity.ACTION_CLOSE_SETTINGS).setPackage(packageName))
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
        val views = panelViews
        if (views == null) {
            if (!Prefs.autoStart(this)) stopSelf()
            return
        }
        if (hiding) return
        hiding = true

        when (effectiveAnimMode()) {
            Prefs.ANIM_SLIDE -> {
                views.panel.animate()
                    .translationY((views.panel.height + 90).toFloat())
                    .setDuration(180)
                    .setInterpolator(AccelerateInterpolator())
                    .start()
                views.root.animate()
                    .alpha(0f)
                    .setDuration(180)
                    .withEndAction { finishHide() }
                    .start()
            }

            Prefs.ANIM_SCALE -> {
                views.panel.animate()
                    .scaleX(0.92f)
                    .scaleY(0.92f)
                    .setDuration(150)
                    .setInterpolator(AccelerateInterpolator())
                    .start()
                views.root.animate()
                    .alpha(0f)
                    .setDuration(150)
                    .withEndAction { finishHide() }
                    .start()
            }

            Prefs.ANIM_FADE -> {
                views.root.animate()
                    .alpha(0f)
                    .setDuration(140)
                    .withEndAction { finishHide() }
                    .start()
            }

            else -> finishHide()
        }
    }

    private fun finishHide() {
        hiding = false
        removeOverlay()
        // 用户把"常驻"关掉了的话，面板收起后服务就结束，不再占内存
        if (!Prefs.autoStart(this)) stopSelf()
    }

    /**
     * 系统里关了动画（无障碍 / 开发者选项）时统一降级为淡入淡出，
     * 避免在"减弱动画"的设备上还蹦动画。
     */
    private fun effectiveAnimMode(): String {
        val mode = Prefs.animMode(this)
        if (mode == Prefs.ANIM_NONE) return mode
        val scale = try {
            Settings.Global.getFloat(
                contentResolver,
                Settings.Global.TRANSITION_ANIMATION_SCALE,
                1f
            )
        } catch (e: Exception) {
            1f
        }
        return if (scale == 0f) Prefs.ANIM_FADE else mode
    }

    /** 面板出现时的入场动画 */
    private fun animateIn(views: PanelViews) {
        when (effectiveAnimMode()) {
            Prefs.ANIM_FADE -> {
                views.root.alpha = 0f
                views.root.animate().alpha(1f).setDuration(160).start()
            }

            Prefs.ANIM_SLIDE -> {
                views.root.alpha = 0f
                views.root.post {
                    views.panel.translationY = (views.panel.height + 90).toFloat()
                    views.panel.animate()
                        .translationY(0f)
                        .setDuration(230)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                    views.root.animate().alpha(1f).setDuration(170).start()
                }
            }

            Prefs.ANIM_SCALE -> {
                views.root.alpha = 0f
                views.root.post {
                    views.panel.scaleX = 0.92f
                    views.panel.scaleY = 0.92f
                    views.panel.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                    views.root.animate().alpha(1f).setDuration(170).start()
                }
            }

            else -> Unit
        }
    }

    private fun removeOverlay() {
        val views = panelViews ?: return
        panelViews = null
        isPanelVisible = false
        hiding = false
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
        // 点通知直接唤起常驻服务来弹面板，不经过任何 Activity。
        // 之前走 PanelLauncherActivity（透明 + 立刻 finish），在"最近任务界面点通知"时
        // 会把最近任务顶掉、直接退回桌面。
        val showIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                this,
                1,
                Intent(this, PanelService::class.java)
                    .setAction(ACTION_SHOW)
                    .putExtra(EXTRA_FROM_ENTRY, true),
                immutable
            )
        } else {
            PendingIntent.getService(
                this,
                1,
                Intent(this, PanelService::class.java)
                    .setAction(ACTION_SHOW)
                    .putExtra(EXTRA_FROM_ENTRY, true),
                immutable
            )
        }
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
