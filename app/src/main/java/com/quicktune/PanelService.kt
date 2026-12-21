package com.quicktune

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.database.ContentObserver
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
import android.widget.Toast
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

        /** 常驻通知被用户划掉（deleteIntent）时用它把通知重新贴回来 */
        const val ACTION_RESTORE = "com.quicktune.action.RESTORE_NOTIFICATION"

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

        private var live: java.lang.ref.WeakReference<PanelService>? = null
        fun show(context: Context) {
            val active = live?.get()
            if (Looper.myLooper() == Looper.getMainLooper() && active?.panelViews != null) {
                if (active.hiding) active.showPanel() else if (active.autoPending) active.scheduleAutoHide()
                return
            }
            send(context, ACTION_SHOW)
        }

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

    private var autoPending = false
    private val autoHideRunnable = Runnable { autoPending = false; hidePanel() }

    /** v1.10.1：开勿扰前是不是静音（用于关勿扰后正确恢复） */
    private var silentBeforeDnd: Boolean? = null

    /** v1.10.1：背景模糊动画 / 当前参数对象 */
    private var blurAnimator: android.animation.ValueAnimator? = null
    private var currentParams: WindowManager.LayoutParams? = null
    private var currentBlurPx = 0
    private var panelViews: PanelViews? = null
    private var hiding = false

    /** 面板显示期间同步系统亮度变化用的回调（wirePanel 里赋值） */
    private var brightnessSync: (() -> Unit)? = null

    /** 监听系统亮度 / 自动亮度变化：自动亮度会在背后一直改亮度，面板得跟着动 */
    private val brightnessObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            brightnessSync?.invoke()
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        live = java.lang.ref.WeakReference(this)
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
            // 通知被划掉了：重新贴回来（v1.6）
            ACTION_RESTORE -> restoreNotification()
            else -> Unit
        }
        return START_STICKY
    }

    /** 把常驻通知重新贴回来（被用户划掉后 / 每次弹收面板时都会刷一遍） */
    private fun restoreNotification() {
        try {
            startForeground(NOTIFICATION_ID, buildNotification())
        } catch (e: Exception) {
            Log.w(TAG, "restoreNotification failed", e)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        Log.i(TAG, "onDestroy")
        autoPending = false
        handler.removeCallbacks(autoHideRunnable)
        removeOverlay()
        isRunning = false
        live = null
        super.onDestroy()
    }

    // ---------------- 面板 ----------------

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val v = panelViews ?: return
        val lp = currentParams ?: return
        if (!hiding) {
            configureWindow(v,lp)
            windowManager.updateViewLayout(v.root,lp)
        }
    }
    private var floating = false
    private var backdrop: PanelRootView? = null
    private var backdropParams: WindowManager.LayoutParams? = null

    private fun releaseBackdrop() {
        val bg = backdrop ?: return
        backdrop = null
        backdropParams = null
        bg.animate().cancel()
        bg.panel = null
        runCatching { windowManager.removeViewImmediate(bg) }
    }

    private fun renderPin(v: PanelViews) {
        v.pin.setColorFilter(if (floating) v.accentColor else v.idleColor)
        v.root.dragEnabled = floating || Prefs.drag(this)
        v.pin.rotation = if (floating) 0f else 35f
        v.pin.contentDescription = if (floating) "取消悬浮" else "固定悬浮"
    }

    private fun revealBackdrop(show: Boolean) {
        val bg = backdrop ?: return
        bg.animate().cancel()
        if (show) bg.visibility = View.VISIBLE
        bg.animate().alpha(if (show) 1f else 0f).setDuration(140L).withEndAction {
            if (!show && floating && backdrop === bg) bg.visibility = View.GONE
        }.start()
        if (blurTarget > 0) animateBlurTo(if (show) blurTarget else 0, 140L)
    }

    private val blurTarget get() = (Prefs.blurLevel(this) * 0.3f * resources.displayMetrics.density).toInt()

    private fun configureWindow(v: PanelViews, lp: WindowManager.LayoutParams) {
        val dm = resources.displayMetrics
        val inset = (Prefs.inset(this) * dm.density).toInt()
        val child = v.panel.layoutParams as android.widget.FrameLayout.LayoutParams
        val gap = v.bottomGuardPx + v.bottomGapPx
        child.setMargins(0,0,0,0)
        v.panel.layoutParams = child
        v.root.setBackgroundColor(0)
        renderPin(v)
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.width = (dm.widthPixels - 2 * inset).coerceAtLeast(1)
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT
        lp.x = 0
        lp.y = gap
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
    }
    private fun showPanel() {
        if (!Settings.canDrawOverlays(this)) {
            notifyMissingOverlayPermission()
            if (!Prefs.autoStart(this)) stopSelf()
            return
        }
        panelViews?.let { existing ->
            if (autoPending) scheduleAutoHide()
            if (hiding) {
                hiding = false
                existing.root.animate().cancel()
                existing.panel.animate().cancel()
                existing.root.animate().alpha(1f).setDuration(140).start()
                existing.panel.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(160).start()
                if (!floating) revealBackdrop(true)
            }
            return
        }
        floating = Prefs.startsFloating(this)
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

        // Keep the panel surface unchanged when the backdrop is toggled.
        val bgParams = WindowManager.LayoutParams().apply {
            copyFrom(params)
            windowAnimations = 0
            if (Build.VERSION.SDK_INT >= 31 && blurTarget > 0) {
                flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                setBlurBehindRadius(0)
            }
        }
        val bg = PanelRootView(this).apply {
            backdropOnly = true
setOnTouchListener { _, _ -> floating || hiding }
            panel = views.panel
            dragEnabled = Prefs.drag(this@PanelService)
            onOutsideTap = views.root.onOutsideTap
            onDismissByDrag = views.root.onDismissByDrag
            setBackgroundColor(Prefs.dimAlpha(this@PanelService) shl 24)
            alpha = 0f
            visibility = if (floating) View.GONE else View.VISIBLE
        }
        backdrop = bg
        backdropParams = bgParams
        currentParams = params
        configureWindow(views, params)

        views.root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                Log.w(TAG, "overlay detached from window")
            }
        })

        try {
            windowManager.addView(bg, bgParams)
            windowManager.addView(views.root, params)
            panelViews = views
            isPanelVisible = true
            // v1.6：面板在屏幕上时监听系统亮度 / 自动亮度变化，滑块与图标要实时跟着动
            runCatching {
                contentResolver.registerContentObserver(
                    Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
                    false,
                    brightnessObserver
                )
                contentResolver.registerContentObserver(
                    Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE),
                    false,
                    brightnessObserver
                )
            }
            // 弹面板时顺手把常驻通知刷一遍（之前被划掉的话就回来了）
            restoreNotification()
            animateIn(views)
            if (!floating) revealBackdrop(true)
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
            releaseBackdrop()
            if (panelViews != null) removeOverlay()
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
        val showIcons = Prefs.showIcons(this)
        val showLabels = Prefs.showLabels(this)

        // ---------- 底部提示文字（平时"点空白处收起"，可被临时提示 / 超范围提示替换） ----------
        var baseTip: CharSequence = if (floating) "已悬浮 · 下滑面板收起" else getString(R.string.panel_tip)
        if (!writable) baseTip = getString(R.string.hint_need_write_settings)
        views.tip.text = baseTip
        // 0 = 正常底色文字；1 = 临时提示（会自动恢复）；2 = 超范围提示（恢复前一直显示）
        var tipMode = 0
        val revertTip = Runnable {
            if (tipMode == 1) {
                tipMode = 0
                views.tip.text = baseTip
            }
        }
        fun showTipTemp(text: CharSequence, durationMs: Long = 2400L) {
            handler.removeCallbacks(revertTip)
            tipMode = 1
            views.tip.text = text
            handler.postDelayed(revertTip, durationMs)
        }

        // ---------- 自动亮度图标（亮=自动 / 暗=手动） ----------
        fun renderAutoButton() {
            val on = DeviceControls.isAutoBrightness(this)
            views.autoBrightnessButton.setImageResource(
                if (on) R.drawable.ic_sun_auto else R.drawable.ic_sun
            )
            views.autoBrightnessButton.imageTintList =
                ColorStateList.valueOf(if (on) views.accentColor else views.idleColor)
            views.autoBrightnessButton.contentDescription =
                getString(if (on) R.string.panel_auto else R.string.panel_manual)
        }

        // ---------- 亮度滑块 + 自动亮度联动（含"超出设置范围"的处理） ----------
        val bMin = DeviceControls.brightnessRange(this)[0]
        val bMax = DeviceControls.brightnessRange(this)[1]
        var draggingBrightness = false

        // 真实值超出 [bMin, bMax] 时：滑块夹在端点，数值仍显示真实值并加 ↑/↓ 标记
        fun brightnessValueText(real: Int): String {
            val arrow = when {
                real > bMax -> " ↑"
                real < bMin -> " ↓"
                else -> ""
            }
            val body = when (valueMode) {
                Prefs.VALUE_PERCENT -> {
                    // v1.7：百分比按"滑块视觉位置"显示（亮度滑块是非线性曲线，和滑块看齐）
                    val frac = if (bMax > bMin) {
                        ((real - bMin).toFloat() / (bMax - bMin)).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val pct = Math.round(SliderCurve.visual(frac, views.brightnessBar.gamma) * 100f)
                    "$pct%"
                }
                Prefs.VALUE_NUMBER -> real.toString()
                else -> return ""
            }
            return body + arrow
        }

        fun syncBrightness() {
            if (draggingBrightness) return
            val real = DeviceControls.brightness(this)
            // v1.7：自动亮度/程序性变化带 200ms 动画，滑块平滑跟过去
            views.brightnessBar.animateTo(real.coerceIn(bMin, bMax) - bMin)
            views.brightnessBar.valueText = brightnessValueText(real)
            val overflow = real > bMax || real < bMin
            if (overflow) {
                tipMode = 2
                handler.removeCallbacks(revertTip)
                views.tip.text = "当前系统亮度 $real 超出你设的 $bMin–$bMax"
            } else if (tipMode == 2) {
                tipMode = 0
                views.tip.text = baseTip
            }
            renderAutoButton()
        }

        views.brightnessBar.isEnabled = writable
        views.brightnessBar.alpha = if (writable) 1f else 0.4f
        views.brightnessBar.maxProgress = (bMax - bMin).coerceAtLeast(1)

        // v1.8：亮度写入节流（Settings.System.putInt 走 ContentProvider，很慢；手一快就卡）
        // UI 立刻跟手，写系统每 ~50ms 最多一次，松手强制补写最后值
        var pendingBrightness: Int? = null
        var lastBrightnessWriteAt = 0L
        var brightnessFlushScheduled = false
        val flushBrightness = Runnable {
            val v = pendingBrightness ?: return@Runnable
            pendingBrightness = null
            lastBrightnessWriteAt = android.os.SystemClock.uptimeMillis()
            if (DeviceControls.setBrightness(this@PanelService, v)) {
                Prefs.setLastBrightness(this@PanelService, v)
            }
        }
        fun writeBrightnessThrottled(v: Int) {
            pendingBrightness = v
            if (brightnessFlushScheduled) return
            val elapsed = android.os.SystemClock.uptimeMillis() - lastBrightnessWriteAt
            if (elapsed >= 50) {
                flushBrightness.run()
            } else {
                brightnessFlushScheduled = true
                handler.postDelayed({ brightnessFlushScheduled = false; flushBrightness.run() }, 50 - elapsed)
            }
        }
        fun flushBrightnessNow() {
            if (pendingBrightness != null) flushBrightness.run()
        }

        views.brightnessBar.onProgressChanged = { progress ->
            val value = (progress + bMin).coerceIn(bMin, bMax)
            views.brightnessBar.valueText = brightnessValueText(value)
            writeBrightnessThrottled(value)
        }
        views.brightnessBar.onStartTracking = {
            cancelAutoHide()
            draggingBrightness = true
            if (writable && DeviceControls.isAutoBrightness(this)) {
                // 系统正开着"自动亮度"：一拖动就切手动，并给一次提示
                showTipTemp(getString(R.string.hint_switched_manual))
            }
            if (tipMode == 2) {
                // 用户开始手动控制，超范围提示收起来
                tipMode = 0
                views.tip.text = baseTip
            }
        }
        views.brightnessBar.onStopTracking = {
            draggingBrightness = false
            flushBrightnessNow()
            syncBrightness()
            scheduleAutoHide()
        }

        renderAutoButton()
        views.autoBrightnessButton.isEnabled = writable
        views.autoBrightnessButton.alpha = if (writable) 1f else 0.4f
        views.autoBrightnessButton.setOnClickListener {
            Haptics.tap(this)
            if (!writable) return@setOnClickListener
            DeviceControls.setAutoBrightness(this, !DeviceControls.isAutoBrightness(this))
            syncBrightness()
        }
        syncBrightness()
        brightnessSync = { syncBrightness() }

        // ---------- 音量：4 条流，点上方图标切换 ----------
        val systemVolumeUi = Prefs.showSystemVolumeUi(this)
        var streamIndex = 0

        // v1.8：音量写入节流（setStreamVolume 是 IPC；拖动时每帧都调会卡）
        var pendingVolume: Int? = null
        var pendingVolumeStream = 0
        var lastVolumeWriteAt = 0L
        var volumeFlushScheduled = false
        val flushVolume = Runnable {
            val v = pendingVolume ?: return@Runnable
            pendingVolume = null
            lastVolumeWriteAt = android.os.SystemClock.uptimeMillis()
            val stream = pendingVolumeStream
            if (DeviceControls.setVolume(this@PanelService, stream, v)) {
                if (stream == AudioManager.STREAM_MUSIC) {
                    Prefs.setLastVolume(this@PanelService, v)
                }
            }
            if (systemVolumeUi) DeviceControls.showVolumeUi(this@PanelService, stream)
        }
        fun writeVolumeThrottled(stream: Int, v: Int) {
            pendingVolumeStream = stream
            pendingVolume = v
            if (volumeFlushScheduled) return
            val elapsed = android.os.SystemClock.uptimeMillis() - lastVolumeWriteAt
            if (elapsed >= 50) {
                flushVolume.run()
            } else {
                volumeFlushScheduled = true
                handler.postDelayed({ volumeFlushScheduled = false; flushVolume.run() }, 50 - elapsed)
            }
        }
        fun flushVolumeNow() {
            if (pendingVolume != null) flushVolume.run()
        }

        fun renderStreamTints() {
            // v1.10.1：用户自定义了图标颜色时，选中的流图标也用他的颜色（之前被强制成反色白/黑）
            val hasCustomIconColor = Prefs.iconColor(this) >= 0
            views.streamButtons.forEachIndexed { index, icon ->
                val selected = index == streamIndex
                // v1.8：选中的流 = 实底高亮块 + 反色图标；其它 = 透明 + 灰图标（分段胶囊底）
                icon.imageTintList = ColorStateList.valueOf(
                    if (selected) {
                        if (hasCustomIconColor) views.idleColor else views.onAccentColor
                    } else {
                        views.idleColor
                    }
                )
                icon.background = if (selected) {
                    GradientDrawable().apply {
                        cornerRadius = views.streamPillRadiusPx.toFloat()
                        setColor(views.accentColor)
                    }
                } else {
                    null
                }
            }
        }

        fun bindStream(index: Int) {
            flushVolumeNow()
            streamIndex = index.coerceIn(0, DeviceControls.VOLUME_STREAMS.lastIndex)
            // v1.6.1：记住选中的音量流，下次弹面板还是这条
            Prefs.setVolumeStreamIndex(this, streamIndex)
            val item = DeviceControls.VOLUME_STREAMS[streamIndex]
            val range = DeviceControls.volumeRange(this, item.stream)
            val vMin = range[0]
            val vMax = range[1]
            views.volumeBar.maxProgress = (vMax - vMin).coerceAtLeast(1)
            val target = DeviceControls.volume(this, item.stream).coerceIn(vMin, vMax)
            // v1.7：切换音量流时平滑滑到新档位
            views.volumeBar.animateTo(target - vMin)
            views.volumeBar.valueText = formatValue(valueMode, target, vMin, vMax)
            // v1.6：滑块里的图标跟着当前流换（媒体=喇叭 / 铃声=铃铛 / 闹钟 / 通话）
            views.volumeBar.iconResId = if (showIcons) item.iconResId else 0
            views.volumeBar.labelText = if (showLabels) getString(item.nameResId) else ""
            views.volumeBar.contentDescription = getString(item.nameResId)
            renderStreamTints()
        }

        views.volumeBar.onProgressChanged = { progress ->
            val item = DeviceControls.VOLUME_STREAMS[streamIndex]
            val range = DeviceControls.volumeRange(this, item.stream)
            val vMin = range[0]
            val vMax = range[1]
            val value = (progress + vMin).coerceIn(vMin, vMax)
            views.volumeBar.valueText = formatValue(valueMode, value, vMin, vMax)
            writeVolumeThrottled(item.stream, value)
        }
        views.volumeBar.onStartTracking = { cancelAutoHide() }
        views.volumeBar.onStopTracking = {
            flushVolumeNow()
            scheduleAutoHide()
        }
        views.streamButtons.forEachIndexed { index, icon ->
            icon.setOnClickListener {
                Haptics.tap(this)
                bindStream(index)
            }
        }
        // 打开面板时沿用它上次停在的那条流
        bindStream(Prefs.volumeStreamIndex(this))

        // ---------- v1.7：第二行系统模式图标（深色 / 护眼 / 静音 / 勿扰） ----------
        fun renderModeButtons() {
            val accent = views.accentColor
            val idle = views.idleColor
            views.darkModeButton.imageTintList =
                ColorStateList.valueOf(if (DeviceControls.isNightMode(this)) accent else idle)
            // v1.7.1：勿扰开着时系统会把铃声模式置成静音，两个图标会一起亮。
            // 这里在勿扰期间不把"静音"算作开启，避免同时高亮。
            val dndOn = DeviceControls.isDndOn(this)
            views.silentButton.imageTintList = ColorStateList.valueOf(
                if (!dndOn && DeviceControls.isSilent(this)) accent else idle
            )
            views.dndButton.imageTintList =
                ColorStateList.valueOf(if (dndOn) accent else idle)
            val eyeSupported = DeviceControls.eyeCareSupported(this)
            // 护眼：系统不支持就置灰（点了会有一行提示）
            views.eyeCareButton.alpha = if (eyeSupported) 1f else 0.35f
            views.eyeCareButton.imageTintList = ColorStateList.valueOf(
                if (eyeSupported && DeviceControls.isEyeCareOn(this)) accent else idle
            )
        }
        renderModeButtons()

        views.darkModeButton.setOnClickListener {
            Haptics.tap(this)
            val want = !DeviceControls.isNightMode(this)
            if (DeviceControls.setNightMode(this, want)) {
                renderModeButtons()
            } else {
                // v1.7.4：小米等系统不允许第三方 App 切全局深色（权限由系统角色托管）
                // → 提示并直接打开系统的「深色模式」设置页，点一下就能切
                Toast.makeText(
                    this,
                    if (ShizukuBridge.isInstalled(this) && !ShizukuBridge.isGranted()) {
                        "系统限制直接切换，已打开深色设置页（设置→需要的权限 授权 Shizuku 后可一键切换）"
                    } else {
                        "当前系统限制第三方切换深色，已打开系统深色设置页"
                    },
                    Toast.LENGTH_LONG
                ).show()
                hidePanel()
                val opened = runCatching {
                    startActivity(
                        Intent("android.settings.DARK_THEME_SETTINGS")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.isSuccess
                if (!opened) {
                    runCatching {
                        startActivity(
                            Intent(Settings.ACTION_DISPLAY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        }
        views.silentButton.setOnClickListener {
            Haptics.tap(this)
            // v1.7.2：静音和勿扰各自独立（开勿扰时我们已把铃声模式恢复，见下方勿扰按钮）
            val want = !DeviceControls.isSilent(this)
            DeviceControls.setSilent(this, want)
            renderModeButtons()
            if (DeviceControls.isSilent(this) != want) {
                showTipTemp("当前系统状态不允许切换静音（可能被勿扰模式拦住）")
            }
        }
        views.dndButton.setOnClickListener {
            Haptics.tap(this)
            if (!DeviceControls.hasDndAccess(this)) {
                showTipTemp(getString(R.string.hint_need_dnd_access), 2500L)
                runCatching {
                    startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            } else {
                val wantOn = !DeviceControls.isDndOn(this)
                val wasSilent = DeviceControls.isSilent(this)
                if (DeviceControls.setDnd(this, wantOn)) {
                    // v1.10.1：系统置静音是异步的（开勿扰后过一会儿才变静音），
                    // 所以不能用"关勿扰那一刻的 isSilent"来判断，改成记住开勿扰之前的状态。
                    if (wantOn) {
                        silentBeforeDnd = wasSilent
                        // 开勿扰时系统会顺手把铃声置静音；如果之前不是静音，恢复成响铃
                        if (!wasSilent) DeviceControls.setSilent(this, false)
                    } else {
                        val ringBefore = silentBeforeDnd
                        silentBeforeDnd = null
                        // 关勿扰后：如果开勿扰前不是静音，现在却被系统置成静音了 → 恢复响铃
                        if (ringBefore != true && DeviceControls.isSilent(this)) {
                            DeviceControls.setSilent(this, false)
                        }
                    }
                    renderModeButtons()
                } else {
                    showTipTemp("切换勿扰模式失败")
                }
            }
        }
        views.eyeCareButton.setOnClickListener {
            Haptics.tap(this)
            val supported = DeviceControls.eyeCareSupported(this)
            Log.i(TAG, "eyeCare click supported=$supported on=${DeviceControls.isEyeCareOn(this)}")
            if (!supported) {
                showTipTemp(getString(R.string.hint_eye_unsupported))
            } else if (DeviceControls.setEyeCare(this, !DeviceControls.isEyeCareOn(this))) {
                renderModeButtons()
            } else {
                // v1.7.5：MIUI/HyperOS 把这个系统键列为"secure setting"，第三方 App 写入会被拒
                // （日志：IllegalArgumentException: You cannot keep your settings in the secure settings.）
                // → 提示并打开系统的护眼模式设置页（小米的 newpapermode 页面）
                Toast.makeText(
                    this,
                    if (ShizukuBridge.isInstalled(this) && !ShizukuBridge.isGranted()) {
                        "系统限制直接切换，已打开护眼设置页（设置→需要的权限 授权 Shizuku 后可一键切换）"
                    } else {
                        "系统限制第三方开关护眼，已打开系统护眼设置页"
                    },
                    Toast.LENGTH_LONG
                ).show()
                hidePanel()
                val opened = runCatching {
                    startActivity(
                        Intent().setClassName(
                            "com.android.settings",
                            "com.android.settings.display.newpapermode"
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.isSuccess
                if (!opened) {
                    runCatching {
                        startActivity(
                            Intent(Settings.ACTION_DISPLAY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        }

        // v1.8：点面板外空白 → 收起；在面板上向下拖（跟手、可反悔）松手后收起（托盘起来）
        views.root.onOutsideTap = { _, _ -> if (!floating) hidePanel() }
        views.root.onDismissByDrag = { hidePanel() }

        // v1.10：长按图标 → 左下角显示功能说明（尽量一行，2.6 秒后恢复）
        fun bindLongPressHint(icon: View, hint: String) {
            icon.setOnLongClickListener {
                Haptics.tap(this)
                showTipTemp(hint, 2600L)
                true
            }
        }
        bindLongPressHint(views.autoBrightnessButton, "自动亮度：开 / 关自动调亮")
        bindLongPressHint(views.darkModeButton, "深色模式：切系统深 / 浅色")
        bindLongPressHint(views.eyeCareButton, "护眼模式：开 / 关护眼")
        bindLongPressHint(views.silentButton, "静音：响铃 / 静音切换")
        bindLongPressHint(views.dndButton, "勿扰模式：开 / 关勿扰")
        bindLongPressHint(views.settingsButton, "设置")
        views.streamButtons.forEachIndexed { index, icon ->
            val item = DeviceControls.VOLUME_STREAMS.getOrNull(index) ?: return@forEachIndexed
            bindLongPressHint(icon, getString(item.nameResId))
        }

        views.pin.setOnClickListener {
            if (currentParams == null) return@setOnClickListener
            if (hiding || panelViews !== views) return@setOnClickListener
            handler.removeCallbacks(autoHideRunnable)
            autoPending = false
            floating = !floating
            Prefs.rememberFloat(this, floating)
            if (writable) {
                baseTip = if (floating) "已悬浮 · 下滑面板收起" else getString(R.string.panel_tip)
                if (tipMode == 0) views.tip.text = baseTip
            }
            renderPin(views)
            revealBackdrop(!floating)
        }
        var moving = false
        var startX = 0f
        var startY = 0f
        views.handle.setOnLongClickListener {
            moving = floating && !hiding
            if (moving) it.parent.requestDisallowInterceptTouchEvent(true)
            moving
        }
        views.handle.setOnTouchListener { _, event ->
            val lp = currentParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    moving = false
                    startX = event.rawX - lp.x
                    startY = event.rawY + lp.y
                }
                android.view.MotionEvent.ACTION_MOVE -> if (moving && floating) {
                    val screen = resources.displayMetrics
                    val dx = ((screen.widthPixels - views.root.width) / 2).coerceAtLeast(0)
                    lp.x = (event.rawX - startX).toInt().coerceIn(-dx, dx)
                    lp.y = (startY - event.rawY).toInt().coerceIn(0,(screen.heightPixels - views.root.height).coerceAtLeast(0))
                    windowManager.updateViewLayout(views.root, lp)
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> moving = false
            }
            false
        }
        views.settingsButton.setOnClickListener {
            if (hiding) return@setOnClickListener
            Haptics.tap(this)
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

    private fun cancelAutoHide() {
        autoPending = false
        handler.removeCallbacks(autoHideRunnable)
    }
    private fun scheduleAutoHide() {
        Log.i(TAG, "scheduleAutoHide")
        if (floating || !Prefs.autoHideOnRelease(this)) return
        autoPending = false
        handler.removeCallbacks(autoHideRunnable)
        autoPending = true
        handler.postDelayed(autoHideRunnable, Prefs.delayMs(this).toLong())
    }

    private fun hidePanel() {
        Log.i(TAG, "hidePanel called")
        autoPending = false
        handler.removeCallbacks(autoHideRunnable)
        val views = panelViews
        if (views == null) {
            if (!Prefs.autoStart(this)) stopSelf()
            return
        }
        if (hiding) return
        views.root.animate().cancel()
        views.panel.animate().cancel()
        hiding = true
        // v1.10.1：收起时把模糊也一起收掉
        if (!floating) revealBackdrop(false)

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
                    .withEndAction { if (hiding && views === panelViews) finishHide() }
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
                    .withEndAction { if (hiding && views === panelViews) finishHide() }
                    .start()
            }

            Prefs.ANIM_FADE -> {
                views.root.animate()
                    .alpha(0f)
                    .setDuration(140)
                    .withEndAction { if (hiding && views === panelViews) finishHide() }
                    .start()
            }

            else -> finishHide()
        }
    }

    private fun finishHide() {
        hiding = false
        removeOverlay()
        // 收面板时也把常驻通知刷一遍（万一之前被划掉了）
        restoreNotification()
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
                    if (hiding || panelViews !== views) return@post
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
                    if (hiding || panelViews !== views) return@post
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

    /** v1.10.1：动画改变背景模糊半径（避免弹出/收起时"啪"地突兀） */
    private fun animateBlurTo(target: Int, duration: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val params = backdropParams ?: return
        val root = backdrop ?: return
        blurAnimator?.cancel()
        val animator = android.animation.ValueAnimator.ofInt(currentBlurPx, target).apply {
            this.duration = duration
            addUpdateListener { anim ->
                currentBlurPx = anim.animatedValue as Int
                runCatching {
                    params.setBlurBehindRadius(currentBlurPx)
                    windowManager.updateViewLayout(root, params)
                }
            }
        }
        blurAnimator = animator
        animator.start()
    }

    private fun removeOverlay() {
        val views = panelViews ?: return
        blurAnimator?.cancel()
        blurAnimator = null
        releaseBackdrop()
        currentBlurPx = 0
        currentParams = null
        panelViews = null
        isPanelVisible = false
        hiding = false
        brightnessSync = null
        runCatching { contentResolver.unregisterContentObserver(brightnessObserver) }
        handler.removeCallbacksAndMessages(null)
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
        // v1.6：Android 13+ 允许用户手动划掉前台通知。用户划掉时系统会发这个 deleteIntent，
        // 收到就立刻把通知重新贴回来（否则划一次之后通知就再也不出现了）。
        val deleteIntent = PendingIntent.getService(
            this,
            9,
            Intent(this, PanelService::class.java).setAction(ACTION_RESTORE),
            immutable
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_panel)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(showIntent)
            .setDeleteIntent(deleteIntent)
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
