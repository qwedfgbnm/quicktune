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
 * 外观参数（蒙层透明度 / 卡片颜色 / 卡片透明度 / 是否显示百分比和文字标签）都从 Prefs 读。
 */
class PanelViews(
    val root: FrameLayout,
    val panel: LinearLayout,
    val brightnessBar: CapsuleSeekBar,
    val brightnessTitle: TextView,
    val brightnessPercent: TextView,
    val brightnessHint: TextView,
    /** 自动亮度开关（小按钮：自动 / 手动） */
    val autoBrightnessButton: TextView,
    val volumeBar: CapsuleSeekBar,
    val volumeTitle: TextView,
    val volumePercent: TextView,
    /** 4 个音量流图标：媒体 / 铃声 / 闹钟 / 通话 */
    val streamButtons: List<ImageView>,
    val settingsButton: ImageView,
    internal val bottomGapPx: Int,
    /** 面板底边离屏幕底边要保持的距离（像素），用来避让手势导航条 */
    val bottomGuardPx: Int,
    /** 高亮色 / 普通色，用于切换自动亮度按钮和音量流图标的选中态 */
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
        // v1.3 起透明度直接用 alpha 0..255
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
        // 填充盖住图标时，图标用与填充色对比的颜色（滑块是浅色时改深色）
        val onFillColor = if (luminance(fillColor and 0xFFFFFF) > 0.6f) {
            0xFF14161C.toInt()
        } else {
            0xFFFFFFFF.toInt()
        }
        val hintColor = if (lightBg) 0xFF8A5200.toInt() else 0xFFF6C86B.toInt()
        val accentText = if (lightBg) 0xFF1565C0.toInt() else ACCENT_DARK

        // v1.4：数值显示三选一（不显示 / 百分比 / 原始数值），文字标签与图标各自独立
        val valueMode = Prefs.valueMode(context)
        val showValue = valueMode != Prefs.VALUE_NONE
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
            setPadding(dp(18), dp(14), dp(18), dp(10))
            background = GradientDrawable().apply {
                setColor(cardArgb)
                cornerRadius = dp(26).toFloat()
            }
        }

        // ---------- 亮度 ----------
        val brightnessTitle = TextView(context).apply {
            text = context.getString(R.string.panel_brightness)
            setTextColor(mainText)
            textSize = 15f
            // 关掉文字标签时用 INVISIBLE 保留行高，滑块位置才不会跟着文字开关跑来跑去
            visibility = if (showLabels) View.VISIBLE else View.INVISIBLE
        }
        val brightnessPercent = TextView(context).apply {
            text = "0%"
            setTextColor(dimText)
            textSize = 14f
            visibility = if (showValue) View.VISIBLE else View.INVISIBLE
        }
        // v1.5：自动亮度开关，独立于亮度滑块（只切"自动 / 手动"模式，不改亮度数值）
        val autoOn = DeviceControls.isAutoBrightness(context)
        val autoBrightnessButton = TextView(context).apply {
            text = context.getString(if (autoOn) R.string.panel_auto else R.string.panel_manual)
            textSize = 13f
            isClickable = true
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                setColor(if (autoOn) ((0x30 shl 24) or (accentText and 0xFFFFFF)) else 0x00000000)
                setStroke(dp(1), if (autoOn) accentText else idleStrokeColor(lightBg))
            }
            setTextColor(if (autoOn) accentText else dimText)
        }

        val brightnessRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                brightnessTitle,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                autoBrightnessButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(
                brightnessPercent,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val brightnessBar = buildCapsuleBar(
            context = context,
            // 关掉图标后传 0：滑块里不留图标位置，填充条从最左端铺起
            iconResId = if (showIcons) R.drawable.ic_sun else 0,
            fillColor = fillColor,
            trackColor = trackColor,
            iconColor = iconColor,
            onFillIconColor = onFillColor,
            contentDescription = context.getString(R.string.panel_brightness)
        )
        val brightnessHint = TextView(context).apply {
            text = context.getString(R.string.hint_switched_manual)
            setTextColor(hintColor)
            textSize = 12f
            // 同样用 INVISIBLE 预留高度：这句提示出现/消失时也不能让面板跳动
            visibility = View.INVISIBLE
            setPadding(0, dp(2), 0, dp(4))
        }

        // ---------- 音量 ----------
        val volumeTitle = TextView(context).apply {
            text = context.getString(R.string.panel_volume)
            setTextColor(mainText)
            textSize = 15f
            visibility = if (showLabels) View.VISIBLE else View.INVISIBLE
        }
        val volumePercent = TextView(context).apply {
            text = "0%"
            setTextColor(dimText)
            textSize = 14f
            visibility = if (showValue) View.VISIBLE else View.INVISIBLE
        }
        // v1.5：这一行放 4 个音量流图标（媒体 / 铃声 / 闹钟 / 通话），点哪个就切到哪条流
        val idleIconColor = if (lightBg) 0x9914161C.toInt() else 0x99FFFFFF.toInt()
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
        val volumeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                volumeTitle,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            streamButtons.forEach { icon ->
                addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)))
            }
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(
                volumePercent,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val volumeBar = buildCapsuleBar(
            context = context,
            iconResId = if (showIcons) R.drawable.ic_speaker else 0,
            fillColor = fillColor,
            trackColor = trackColor,
            iconColor = iconColor,
            onFillIconColor = onFillColor,
            contentDescription = context.getString(R.string.panel_volume)
        )

        // ---------- 底部：提示 + 设置 ----------
        val tip = TextView(context).apply {
            text = context.getString(R.string.panel_tip)
            setTextColor(tipColor)
            textSize = 12f
        }
        // v1.3：设置入口改成齿轮图标（只留图标，不带文字），点击区 48dp
        val settingsButton = ImageView(context).apply {
            setImageResource(R.drawable.ic_settings)
            imageTintList = ColorStateList.valueOf(accentText)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.action_settings)
            isClickable = true
            isFocusable = true
            setPadding(dp(13), dp(13), dp(13), dp(13))
        }
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(settingsButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

        // v1.4：两行标题行永远都在（内容用 INVISIBLE 隐藏，占位不变），
        // 这样文字开/关、亮度和音量的滑块位置在屏幕上永远固定，不会上下跳
        panel.addView(brightnessRow, matchWidth())
        panel.addView(brightnessBar, matchWidth())
        panel.addView(brightnessHint, matchWidth())
        panel.addView(volumeRow, matchWidth())
        panel.addView(volumeBar, matchWidth())
        panel.addView(footer, matchWidth())

        // 手动留白时：这个值本身就是"面板底边到屏幕底边的最终距离"，不再叠加那 10dp 呼吸留白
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
            brightnessTitle = brightnessTitle,
            brightnessPercent = brightnessPercent,
            brightnessHint = brightnessHint,
            autoBrightnessButton = autoBrightnessButton,
            volumeBar = volumeBar,
            volumeTitle = volumeTitle,
            volumePercent = volumePercent,
            streamButtons = streamButtons,
            settingsButton = settingsButton,
            bottomGapPx = bottomGap,
            bottomGuardPx = guard,
            accentColor = accentText,
            idleColor = if (lightBg) 0x9914161C.toInt() else 0x99FFFFFF.toInt()
        )
    }

    private fun buildCapsuleBar(
        context: Context,
        iconResId: Int,
        fillColor: Int,
        trackColor: Int,
        iconColor: Int,
        onFillIconColor: Int,
        contentDescription: String,
    ): CapsuleSeekBar = CapsuleSeekBar(context).apply {
        this.fillColor = fillColor
        this.trackColor = trackColor
        this.iconColor = iconColor
        this.onFillIconColor = onFillIconColor
        this.iconResId = iconResId
        this.contentDescription = contentDescription
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    /** 未选中元素（自动亮度按钮描边等）的淡边线颜色 */
    private fun idleStrokeColor(lightBg: Boolean): Int =
        if (lightBg) 0x3314161C else 0x33FFFFFF

    /** RGB 相对亮度（0..1），用来决定文字用深色还是浅色 */
    private fun luminance(rgb: Int): Float {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }

    /**
     * 底部要给小白条（手势导航条）/三键导航留出的空间。
     * 下限 30dp（保证不盖住小白条），上限 56dp（个别 ROM 上报的导航栏高度虚高，
     * 不设上限面板会悬在半空里，反而难看）。
     */
    private fun bottomGuard(context: Context, fallback: Int): Int {
        // v1.3：手动模式下直接用用户填的 px（= 面板底边到屏幕底边的最终距离）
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
}