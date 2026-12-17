package com.quicktune

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 悬浮面板用纯代码搭界面（不依赖 XML，也不在悬浮窗里跑 Compose）。
 *
 * v1.6 结构（三行，高度永远固定，没有任何空白占位行）：
 *
 * ```
 * [自动亮度图标] [媒体][铃声][闹钟][通话]
 * [ (太阳) 亮度          ………            120 ]   ← 胶囊内部自带标签和数值
 * [ (喇叭) 媒体音量       ……             85 ]
 * [点空白处收起                           ⚙ ]
 * ```
 */
class PanelViews(
    val root: FrameLayout,
    val panel: LinearLayout,
    val brightnessBar: CapsuleSeekBar,
    /** 自动亮度开关（太阳图标，亮=自动 / 暗=手动） */
    val autoBrightnessButton: ImageView,
    val volumeBar: CapsuleSeekBar,
    /** 4 个音量流图标：媒体 / 铃声 / 闹钟 / 通话 */
    val streamButtons: List<ImageView>,
    /** v1.7 第二行：深色 / 护眼 / 静音 / 勿扰 */
    val darkModeButton: ImageView,
    val eyeCareButton: ImageView,
    val silentButton: ImageView,
    val dndButton: ImageView,
    /** 底部提示文字（平时是"点空白处收起"，有临时提示时会被替换） */
    val tip: TextView,
    val settingsButton: ImageView,
    internal val bottomGapPx: Int,
    /** 面板底边离屏幕底边要保持的距离（像素），用来避让手势导航条 */
    val bottomGuardPx: Int,
    /** 高亮色 / 普通色，用于切换自动亮度图标和音量流图标的选中态 */
    val accentColor: Int,
    val idleColor: Int,
)

object PanelLayout {

    private const val ACCENT_DARK = 0xFF4FC3F7.toInt()
    private const val ACCENT_LIGHT = 0xFF1E88E5.toInt()

    fun create(context: Context): PanelViews {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        // ---------- 外观参数 ----------
        val cardRgb = Prefs.cardColor(context) and 0xFFFFFF
        val cardAlpha = Prefs.cardAlpha(context).coerceIn(0, 255)
        val cardArgb = (cardAlpha shl 24) or cardRgb
        val lightBg = luminance(cardRgb) > 0.55f

        val mainText = if (lightBg) 0xFF14161C.toInt() else 0xFFFFFFFF.toInt()
        val dimText = if (lightBg) 0xB314161C.toInt() else 0xB3FFFFFF.toInt()
        val tipColor = if (lightBg) 0x9914161C.toInt() else 0x80FFFFFF.toInt()
        val iconColor = if (lightBg) 0xE614161C.toInt() else 0xE6FFFFFF.toInt()
        // 滑块颜色：用户自选了就用他的，否则按面板深浅自动挑
        val customSlider = Prefs.sliderColor(context)
        val fillColor = when {
            customSlider >= 0 -> 0xFF000000.toInt() or (customSlider and 0xFFFFFF)
            lightBg -> ACCENT_LIGHT
            else -> ACCENT_DARK
        }
        // 未填充轨道 = 滑块颜色 22% 透明度（白面板配白滑块时也不会看不见）
        val trackColor = (0x38 shl 24) or (fillColor and 0xFFFFFF)
        // 填充盖住图标/文字时，用与填充色对比的颜色（滑块是浅色时改深色）
        val onFillColor = if (luminance(fillColor and 0xFFFFFF) > 0.6f) {
            0xFF14161C.toInt()
        } else {
            0xFFFFFFFF.toInt()
        }
        val accentText = if (lightBg) 0xFF1565C0.toInt() else ACCENT_DARK
        val idleIconColor = if (lightBg) 0x9914161C.toInt() else 0x99FFFFFF.toInt()

        val valueMode = Prefs.valueMode(context)
        val showLabels = Prefs.showLabels(context)
        val showIcons = Prefs.showIcons(context)

        // ---------- 蒙层 ----------
        val dimArgb = Prefs.dimAlpha(context).coerceIn(0, 255) shl 24

        val root = FrameLayout(context).apply {
            setBackgroundColor(dimArgb)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // 面板本体：点击它不算"点击外部"，所以要 clickable，消费掉触摸事件
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(14), dp(12), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(cardArgb)
                cornerRadius = dp(24).toFloat()
            }
        }

        // ---------- 第一行：自动亮度 + 4 个音量流图标 ----------
        val autoOn = DeviceControls.isAutoBrightness(context)
        val autoBrightnessButton = ImageView(context).apply {
            setImageResource(if (autoOn) R.drawable.ic_sun_auto else R.drawable.ic_sun)
            imageTintList = ColorStateList.valueOf(if (autoOn) accentText else idleIconColor)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.panel_auto)
            isClickable = true
            isFocusable = true
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }

        val streamButtons = DeviceControls.VOLUME_STREAMS.mapIndexed { index, item ->
            ImageView(context).apply {
                setImageResource(item.iconResId)
                contentDescription = context.getString(item.nameResId)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                isClickable = true
                isFocusable = true
                setPadding(dp(10), dp(10), dp(10), dp(10))
                imageTintList = ColorStateList.valueOf(if (index == 0) accentText else idleIconColor)
            }
        }

        val iconRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(autoBrightnessButton, LinearLayout.LayoutParams(dp(42), dp(42)))
            addView(View(context), LinearLayout.LayoutParams(dp(6), 1))
            streamButtons.forEach { icon ->
                addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)))
            }
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        }

        // ---------- 第二行：深色 / 护眼 / 静音 / 勿扰（v1.7） ----------
        fun modeButton(iconRes: Int, descRes: Int): ImageView = ImageView(context).apply {
            setImageResource(iconRes)
            contentDescription = context.getString(descRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            isClickable = true
            isFocusable = true
            setPadding(dp(10), dp(10), dp(10), dp(10))
            imageTintList = ColorStateList.valueOf(idleIconColor)
        }
        val darkModeButton = modeButton(R.drawable.ic_dark_mode, R.string.panel_dark_mode)
        val eyeCareButton = modeButton(R.drawable.ic_eye, R.string.panel_eye_care)
        val silentButton = modeButton(R.drawable.ic_volume_off, R.string.panel_silent)
        val dndButton = modeButton(R.drawable.ic_dnd, R.string.panel_dnd)
        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            listOf(darkModeButton, eyeCareButton, silentButton, dndButton).forEach { btn ->
                addView(btn, LinearLayout.LayoutParams(dp(42), dp(42)))
            }
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        }

        // ---------- 两条胶囊滑块（标签与数值都画在胶囊内部） ----------
        val brightnessBar = buildCapsuleBar(
            context = context,
            iconResId = if (showIcons) R.drawable.ic_sun else 0,
            label = if (showLabels) context.getString(R.string.panel_brightness) else "",
            fillColor = fillColor,
            trackColor = trackColor,
            iconColor = iconColor,
            onFillColor = onFillColor,
            valueColor = dimText,
            contentDescription = context.getString(R.string.panel_brightness)
        )

        val volumeBar = buildCapsuleBar(
            context = context,
            iconResId = if (showIcons) R.drawable.ic_speaker else 0,
            label = if (showLabels) context.getString(R.string.panel_volume) else "",
            fillColor = fillColor,
            trackColor = trackColor,
            iconColor = iconColor,
            onFillColor = onFillColor,
            valueColor = dimText,
            contentDescription = context.getString(R.string.panel_volume)
        )
        // valueMode 先留给 PanelService 填（这里只是避免未初始化）
        volumeBar.valueText = ""
        // v1.7：亮度滑块用非线性曲线（贴近系统亮度条），音量保持线性
        brightnessBar.gamma = Prefs.brightnessGamma(context)
        volumeBar.gamma = 1f

        // ---------- 底部：提示 + 齿轮 ----------
        val tip = TextView(context).apply {
            text = context.getString(R.string.panel_tip)
            setTextColor(tipColor)
            textSize = 12f
        }
        val settingsButton = ImageView(context).apply {
            setImageResource(R.drawable.ic_settings)
            imageTintList = ColorStateList.valueOf(accentText)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.action_settings)
            isClickable = true
            isFocusable = true
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(settingsButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        }

        fun matchWidth(topMargin: Int = 0) = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { this.topMargin = topMargin }

        panel.addView(iconRow, matchWidth())
        panel.addView(modeRow, matchWidth(dp(2)))
        // v1.7：亮度 / 音量胶囊可以互换位置（默认亮度在上）
        if (Prefs.swapSliders(context)) {
            panel.addView(volumeBar, matchWidth(dp(6)))
            panel.addView(brightnessBar, matchWidth(dp(4)))
        } else {
            panel.addView(brightnessBar, matchWidth(dp(6)))
            panel.addView(volumeBar, matchWidth(dp(4)))
        }
        panel.addView(footer, matchWidth(dp(2)))

        // 手动留白时：这个值本身就是"面板底边到屏幕底边的最终距离"，不再叠加 10dp 呼吸留白
        val manualGap = !Prefs.bottomGapAuto(context)
        val bottomGap = if (manualGap) 0 else dp(10)
        val guard = bottomGuard(context, dp(30))
        val panelParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            leftMargin = dp(16)
            rightMargin = dp(16)
            bottomMargin = bottomGap + guard
        }
        root.addView(panel, panelParams)

        return PanelViews(
            root = root,
            panel = panel,
            brightnessBar = brightnessBar,
            autoBrightnessButton = autoBrightnessButton,
            volumeBar = volumeBar,
            streamButtons = streamButtons,
            darkModeButton = darkModeButton,
            eyeCareButton = eyeCareButton,
            silentButton = silentButton,
            dndButton = dndButton,
            tip = tip,
            settingsButton = settingsButton,
            bottomGapPx = bottomGap,
            bottomGuardPx = guard,
            accentColor = accentText,
            idleColor = idleIconColor
        )
    }

    private fun buildCapsuleBar(
        context: Context,
        iconResId: Int,
        label: String,
        fillColor: Int,
        trackColor: Int,
        iconColor: Int,
        onFillColor: Int,
        valueColor: Int,
        contentDescription: String,
    ): CapsuleSeekBar = CapsuleSeekBar(context).apply {
        this.fillColor = fillColor
        this.trackColor = trackColor
        this.iconColor = iconColor
        this.onFillIconColor = onFillColor
        this.onFillValueColor = onFillColor
        this.valueColor = valueColor
        this.iconResId = iconResId
        this.labelText = label
        this.contentDescription = contentDescription
    }

    /**
     * 底部要给小白条（手势导航条）/三键导航留出的空间。
     * 下限 30dp（保证不盖住小白条），上限 56dp（个别 ROM 上报的导航栏高度虚高，
     * 不设上限面板会悬在半空里，反而难看）。
     */
    private fun bottomGuard(context: Context, fallback: Int): Int {
        // 手动模式下直接用用户填的 px（= 面板底边到屏幕底边的最终距离）
        if (!Prefs.bottomGapAuto(context)) return Prefs.bottomGapPx(context)
        val res = context.resources
        val id = res.getIdentifier("navigation_bar_height", "dimen", "android")
        val navHeight = if (id > 0) {
            try {
                res.getDimensionPixelSize(id)
            } catch (e: Exception) {
                fallback
            }
        } else {
            fallback
        }
        val maxGuard = (56 * res.displayMetrics.density).toInt()
        return maxOf(navHeight, fallback).coerceAtMost(maxOf(maxGuard, fallback))
    }

    fun applyBottomMargin(views: PanelViews, bottomPx: Int) {
        val params = views.panel.layoutParams as? FrameLayout.LayoutParams ?: return
        val desired = bottomPx + views.bottomGapPx
        if (params.bottomMargin != desired) {
            params.bottomMargin = desired
            views.panel.layoutParams = params
        }
    }

    /** RGB 相对亮度（0..1），用来决定文字用深色还是浅色 */
    private fun luminance(rgb: Int): Float {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }
}