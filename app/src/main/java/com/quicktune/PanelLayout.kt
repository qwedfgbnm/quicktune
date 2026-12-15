package com.quicktune

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * 悬浮面板用纯代码搭界面（不依赖 XML，也不在悬浮窗里跑 Compose）。
 */
class PanelViews(
    val root: FrameLayout,
    val panel: LinearLayout,
    val brightnessBar: SeekBar,
    val brightnessPercent: TextView,
    val brightnessHint: TextView,
    val volumeBar: SeekBar,
    val volumePercent: TextView,
    val settingsButton: TextView,
    internal val bottomGapPx: Int,
    /** 面板底边离屏幕底边要保持的距离（像素），用来避让手势导航条 */
    val bottomGuardPx: Int,
)

object PanelLayout {

    private const val ACCENT = 0xFF90CAF9.toInt()
    private const val PANEL_BG = 0xF21B1B1F.toInt()
    private const val TEXT_MAIN = 0xFFFFFFFF.toInt()
    private const val TEXT_DIM = 0xB3FFFFFF.toInt()
    private const val HINT_COLOR = 0xFFF6C86B.toInt()

    fun create(context: Context): PanelViews {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val root = FrameLayout(context).apply {
            // 蒙层：铺满整屏（含状态栏/手势条区域），约 70% 黑
            setBackgroundColor(0xB3000000.toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // 面板本体：点击它不算"点击外部"，所以要 clickable，消费掉触摸事件
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(20), dp(16), dp(20), dp(10))
            background = GradientDrawable().apply {
                setColor(PANEL_BG)
                cornerRadius = dp(24).toFloat()
            }
        }

        // ---- 亮度 ----
        val brightnessTitle = TextView(context).apply {
            text = context.getString(R.string.panel_brightness)
            setTextColor(TEXT_MAIN)
            textSize = 15f
        }
        val brightnessPercent = TextView(context).apply {
            text = "0%"
            setTextColor(TEXT_DIM)
            textSize = 14f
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
        val brightnessBar = buildSeekBar(context, DeviceControls.MAX_BRIGHTNESS).apply {
            contentDescription = context.getString(R.string.panel_brightness)
        }
        val brightnessHint = TextView(context).apply {
            text = context.getString(R.string.hint_switched_manual)
            setTextColor(HINT_COLOR)
            textSize = 12f
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(4))
        }

        // ---- 音量 ----
        val volumeTitle = TextView(context).apply {
            text = context.getString(R.string.panel_volume)
            setTextColor(TEXT_MAIN)
            textSize = 15f
        }
        val volumePercent = TextView(context).apply {
            text = "0%"
            setTextColor(TEXT_DIM)
            textSize = 14f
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
        val volumeBar = buildSeekBar(context, 1).apply {
            contentDescription = context.getString(R.string.panel_volume)
        }

        // ---- 底部：提示 + 设置 ----
        val tip = TextView(context).apply {
            text = context.getString(R.string.panel_tip)
            setTextColor(0x80FFFFFF.toInt())
            textSize = 12f
        }
        val settingsButton = TextView(context).apply {
            text = context.getString(R.string.action_settings)
            setTextColor(ACCENT)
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

        panel.addView(brightnessRow, matchWidth())
        panel.addView(brightnessBar, matchWidth())
        panel.addView(brightnessHint, matchWidth())
        panel.addView(volumeRow, matchWidth())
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

        val views = PanelViews(
            root = root,
            panel = panel,
            brightnessBar = brightnessBar,
            brightnessPercent = brightnessPercent,
            brightnessHint = brightnessHint,
            volumeBar = volumeBar,
            volumePercent = volumePercent,
            settingsButton = settingsButton,
            bottomGapPx = bottomGap,
            bottomGuardPx = guard
        )

        return views
    }

    private fun buildSeekBar(context: Context, max: Int): SeekBar = SeekBar(context).apply {
        this.max = if (max > 0) max else 1
        progressTintList = ColorStateList.valueOf(ACCENT)
        thumbTintList = ColorStateList.valueOf(ACCENT)
        splitTrack = false
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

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
