package com.quicktune

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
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
    val volumeBar: CapsuleSeekBar,
    val volumeTitle: TextView,
    val volumePercent: TextView,
    val settingsButton: TextView,
    internal val bottomGapPx: Int,
    /** 面板底边离屏幕底边要保持的距离（像素），用来避让手势导航条 */
    val bottomGuardPx: Int,
)

object PanelLayout {

    private const val ACCENT_DARK = 0xFF4FC3F7.toInt()
    private const val ACCENT_LIGHT = 0xFF1E88E5.toInt()

    fun create(context: Context): PanelViews {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        // ---------- 外观参数 ----------
        val cardRgb = Prefs.cardColor(context) and 0xFFFFFF
        val cardAlphaPct = Prefs.cardAlpha(context)
        val cardArgb = ((cardAlphaPct * 255 / 100) shl 24) or cardRgb
        val lightBg = luminance(cardRgb) > 0.55f

        val mainText = if (lightBg) 0xFF14161C.toInt() else 0xFFFFFFFF.toInt()
        val dimText = if (lightBg) 0xB314161C.toInt() else 0xB3FFFFFF.toInt()
        val tipColor = if (lightBg) 0x9914161C.toInt() else 0x80FFFFFF.toInt()
        val trackColor = if (lightBg) 0x3314161C else 0x33FFFFFF
        val iconColor = if (lightBg) 0xE614161C.toInt() else 0xE6FFFFFF.toInt()
        val fillColor = if (lightBg) ACCENT_LIGHT else ACCENT_DARK
        val hintColor = if (lightBg) 0xFF8A5200.toInt() else 0xFFF6C86B.toInt()
        val accentText = if (lightBg) 0xFF1565C0.toInt() else ACCENT_DARK

        val showPercent = Prefs.showPercent(context)
        val showLabels = Prefs.showLabels(context)

        // ---------- 蒙层 ----------
        val dimAlphaPct = Prefs.dimAlpha(context)
        val dimArgb = (dimAlphaPct * 255 / 100) shl 24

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
            visibility = if (showLabels) View.VISIBLE else View.GONE
        }
        val brightnessPercent = TextView(context).apply {
            text = "0%"
            setTextColor(dimText)
            textSize = 14f
            visibility = if (showPercent) View.VISIBLE else View.GONE
        }
        val brightnessRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                brightnessTitle,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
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
            iconResId = R.drawable.ic_sun,
            fillColor = fillColor,
            trackColor = trackColor,
            iconColor = iconColor,
            contentDescription = context.getString(R.string.panel_brightness)
        )
        val brightnessHint = TextView(context).apply {
            text = context.getString(R.string.hint_switched_manual)
            setTextColor(hintColor)
            textSize = 12f
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(4))
        }

        // ---------- 音量 ----------
        val volumeTitle = TextView(context).apply {
            text = context.getString(R.string.panel_volume)
            setTextColor(mainText)
            textSize = 15f
            visibility = if (showLabels) View.VISIBLE else View.GONE
        }
        val volumePercent = TextView(context).apply {
            text = "0%"
            setTextColor(dimText)
            textSize = 14f
            visibility = if (showPercent) View.VISIBLE else View.GONE
        }
        val volumeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                volumeTitle,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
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
            iconResId = R.drawable.ic_speaker,
            fillColor = fillColor,
            trackColor = trackColor,
            iconColor = iconColor,
            contentDescription = context.getString(R.string.panel_volume)
        )

        // ---------- 底部：提示 + 设置 ----------
        val tip = TextView(context).apply {
            text = context.getString(R.string.panel_tip)
            setTextColor(tipColor)
            textSize = 12f
        }
        val settingsButton = TextView(context).apply {
            text = context.getString(R.string.action_settings)
            setTextColor(accentText)
            textSize = 13f
            isClickable = true
            setPadding(dp(12), dp(8), 0, dp(8))
        }
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                settingsButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        // 有文字标签时把两行标题显示出来，没有标签时百分比行会空 —— 所以按需添加
        if (showLabels || showPercent) {
            panel.addView(brightnessRow, matchWidth())
        }
        panel.addView(brightnessBar, matchWidth())
        panel.addView(brightnessHint, matchWidth())
        if (showLabels || showPercent) {
            panel.addView(volumeRow, matchWidth())
        }
        panel.addView(volumeBar, matchWidth())
        panel.addView(footer, matchWidth())

        val bottomGap = dp(10)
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
            volumeBar = volumeBar,
            volumeTitle = volumeTitle,
            volumePercent = volumePercent,
            settingsButton = settingsButton,
            bottomGapPx = bottomGap,
            bottomGuardPx = guard
        )
    }

    private fun buildCapsuleBar(
        context: Context,
        iconResId: Int,
        fillColor: Int,
        trackColor: Int,
        iconColor: Int,
        contentDescription: String,
    ): CapsuleSeekBar = CapsuleSeekBar(context).apply {
        this.fillColor = fillColor
        this.trackColor = trackColor
        this.iconColor = iconColor
        this.iconResId = iconResId
        this.contentDescription = contentDescription
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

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