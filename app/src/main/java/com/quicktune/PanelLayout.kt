package com.quicktune

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.content.res.Configuration
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.quicktune.ui.theme.THEME_PRESETS
import com.quicktune.ui.theme.schemeFromSeed

/**
 * 悬浮面板用纯代码搭界面（不依赖 XML，也不在悬浮窗里跑 Compose）。
 *
 * v1.8 结构（画面一行 / 音量一行 / 两条胶囊 / 底部提示）：
 *
 * ```
 * [☀自动亮度][🌙深色][👁护眼]                        [⚙]   ← 画面类 + 右上角设置
 * [ (媒体|铃声|闹钟|通话) 分段胶囊 ][🔇静音][⛔勿扰]        ← 音量类；四流在分段胶囊里
 * [ (太阳) 亮度          ………            120 ]   ← 胶囊内部自带标签和数值
 * [ (喇叭) 媒体音量       ……             85 ]
 * [点空白处收起 ]
 * ```
 */
class PanelViews(
    val root: PanelRootView,
    val panel: LinearLayout,
    val brightnessBar: CapsuleSeekBar,
    /** 自动亮度开关（太阳图标，亮=自动 / 暗=手动） */
    val autoBrightnessButton: ImageView,
    val volumeBar: CapsuleSeekBar,
    /** 4 个音量流图标：媒体 / 铃声 / 闹钟 / 通话（装在分段胶囊里） */
    val streamButtons: List<ImageView>,
    /** 系统模式图标：深色 / 护眼（画面行）；静音 / 勿扰（音量行） */
    val darkModeButton: ImageView,
    val eyeCareButton: ImageView,
    val silentButton: ImageView,
    val dndButton: ImageView,
    /** 底部提示文字（平时是"点空白处收起"，有临时提示时会被替换） */
    val tip: TextView,
    val settingsButton: ImageView,
    val pin: ImageView, val handle: View,
    internal val bottomGapPx: Int,
    /** 面板底边离屏幕底边要保持的距离（像素），用来避让手势导航条 */
    val bottomGuardPx: Int,
    /** 高亮色 / 普通色，用于切换选中态 */
    val accentColor: Int,
    val idleColor: Int,
    /** 分段胶囊的圆角（px）：PanelService 画选中块时用 */
    val streamPillRadiusPx: Int,
    /** 高亮底色上的图标颜色（自动取黑/白，保证看得清） */
    val onAccentColor: Int,
) {
    internal lateinit var book: PaintBook
}

object PanelLayout {

    private const val ACCENT_DARK = 0xFF4FC3F7.toInt()
    private const val ACCENT_LIGHT = 0xFF1E88E5.toInt()

    fun create(context: Context, previewDark:Boolean?=null): PanelViews {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        // ---------- 外观参数 ----------
        // v1.10.2：选了主题配色（预设 / 自定义主色）时，整个悬浮面板也换成同一套主题配色：
        //          白/黑底色、胶囊填充、图标、高亮、轨道全部跟主题走（熊猫 = 白底黑胶黑白字）
        val themeSeed: Int? = when (Prefs.themePreset(context)) {
            Prefs.THEME_PRESET_DEFAULT -> null
            Prefs.THEME_PRESET_CUSTOM -> Prefs.themeCustomColor(context)
            else -> THEME_PRESETS.firstOrNull { it.id == Prefs.themePreset(context) }?.seed
        }
        val themeDark = previewDark ?: when (Prefs.themeMode(context)) {
            Prefs.THEME_LIGHT -> false
            Prefs.THEME_DARK -> true
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        val scheme = themeSeed?.let { schemeFromSeed(it, themeDark) }
        fun rgb(c: androidx.compose.ui.graphics.Color): Int = c.toArgb() and 0xFFFFFF

        val rawCardRgb = Prefs.cardColor(context) and 0xFFFFFF
        val cardRgb = if (scheme != null) rgb(scheme.background) else rawCardRgb
        val cardAlpha = Prefs.cardAlpha(context).coerceIn(0, 255)
        val cardArgb = (cardAlpha shl 24) or cardRgb
        val lightBg = luminance(cardRgb) > 0.55f

        val dimText = when {
            scheme != null -> (0xFF shl 24) or rgb(scheme.onSurfaceVariant)
            lightBg -> 0xB314161C.toInt()
            else -> 0xB3FFFFFF.toInt()
        }
        val tipColor = when {
            scheme != null -> (0xB3 shl 24) or rgb(scheme.onSurfaceVariant)
            lightBg -> 0x9914161C.toInt()
            else -> 0x80FFFFFF.toInt()
        }
        val iconColor = when {
            scheme != null -> (0xFF shl 24) or rgb(scheme.onSurfaceVariant)
            lightBg -> 0xE614161C.toInt()
            else -> 0xE6FFFFFF.toInt()
        }
        val customSlider = Prefs.sliderColor(context)
        val fillColor = when {
            scheme != null -> (0xFF shl 24) or rgb(scheme.primary)
            customSlider >= 0 -> 0xFF000000.toInt() or (customSlider and 0xFFFFFF)
            lightBg -> ACCENT_LIGHT
            else -> ACCENT_DARK
        }
        val trackColor = if (scheme != null) {
            (0xFF shl 24) or rgb(scheme.surfaceVariant)
        } else {
            (0x38 shl 24) or (fillColor and 0xFFFFFF)
        }
        val onFillColor = if (scheme != null) {
            (0xFF shl 24) or rgb(scheme.onPrimary)
        } else if (luminance(fillColor and 0xFFFFFF) > 0.6f) {
            0xFF14161C.toInt()
        } else {
            0xFFFFFFFF.toInt()
        }
        // v1.10：选中/开启的高亮色可自定义（主题模式下主题为主）
        val customHighlight = Prefs.highlightColor(context)
        val accentText = when {
            scheme != null -> (0xFF shl 24) or rgb(scheme.primary)
            customHighlight >= 0 -> 0xFF000000.toInt() or (customHighlight and 0xFFFFFF)
            lightBg -> 0xFF1565C0.toInt()
            else -> ACCENT_DARK
        }
        // v1.9：图标颜色可自定义（只改"未选中/未开启"的普通图标；选中高亮仍用 accentText）
        val customIcon = Prefs.iconColor(context)
        val baseIdleRgb = if (lightBg) 0x14161C else 0xFFFFFF
        val idleIconColor = when {
            scheme != null -> {
                // 主题模式：未激活图标 = onSurfaceVariant 往底色方向淡化一点，深色/浅色都柔和
                val c = mixColor(rgb(scheme.onSurfaceVariant), rgb(scheme.background), 0.35f)
                (0xFF shl 24) or c
            }
            customIcon >= 0 -> 0xFF000000.toInt() or (customIcon and 0xFFFFFF)
            else -> (0x99 shl 24) or baseIdleRgb
        }
        val iconSizeDp = Prefs.iconSizeDp(context)
        val trackDp = Prefs.trackHeightDp(context)
        fun iconPad(touchSizeDp: Int): Int = ((touchSizeDp - iconSizeDp) / 2).coerceAtLeast(0)
        val onAccent = if (scheme != null) {
            (0xFF shl 24) or rgb(scheme.onPrimary)
        } else if (luminance(accentText and 0xFFFFFF) > 0.65f) {
            0xFF14161C.toInt()
        } else {
            0xFFFFFFFF.toInt()
        }

        val showLabels = Prefs.showLabels(context)
        val showIcons = Prefs.showIcons(context)

        // ---------- 蒙层 ----------
        val dimArgb = Prefs.dimAlpha(context).coerceIn(0, 255) shl 24

        val root = PanelRootView(context).apply {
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
            setPadding(dp(14), dp(10), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(cardArgb)
                cornerRadius = dp(Prefs.radius(context)).toFloat()
            }
        }

        fun iconButton(iconRes: Int, descRes: Int, sizeDp: Int = 42): ImageView =
            ImageView(context).apply {
                setImageResource(iconRes)
                contentDescription = context.getString(descRes)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                isClickable = true
                isFocusable = true
                // v1.9：图标本体大小按设置缩放，点击区保持 42dp
                val pad = dp(iconPad(sizeDp))
                setPadding(pad, pad, pad, pad)
                imageTintList = ColorStateList.valueOf(idleIconColor)
                layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            }

        // ---------- 第一行：画面类（自动亮度 / 深色 / 护眼） + 右上角设置 ----------
        val autoOn = DeviceControls.isAutoBrightness(context)
        val autoBrightnessButton = ImageView(context).apply {
            setImageResource(if (autoOn) R.drawable.ic_sun_auto else R.drawable.ic_sun)
            imageTintList = ColorStateList.valueOf(if (autoOn) accentText else idleIconColor)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.panel_auto)
            isClickable = true
            isFocusable = true
            val pad = dp(iconPad(42))
            setPadding(pad, pad, pad, pad)
        }
        val darkModeButton = iconButton(R.drawable.ic_dark_mode, R.string.panel_dark_mode)
        val eyeCareButton = iconButton(R.drawable.ic_eye, R.string.panel_eye_care)
        val settingsButton = ImageView(context).apply {
            setImageResource(R.drawable.ic_settings)
            // v1.10.1：齿轮用普通图标色（之前用高亮色，看起来像"被选中"）
            imageTintList = ColorStateList.valueOf(idleIconColor)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.action_settings)
            isClickable = true
            isFocusable = true
            val pad = dp(iconPad(44))
            setPadding(pad, pad, pad, pad)
        }

        val pin = ImageView(context).apply {
            setImageResource(R.drawable.ic_pin)
            setPadding(dp(10),dp(10),dp(10),dp(10))
            visibility = if (Prefs.showPin(context)) View.VISIBLE else View.GONE
        }
        val handle = View(context)
        val displayRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(autoBrightnessButton, LinearLayout.LayoutParams(dp(42), dp(42)))
            addView(darkModeButton, LinearLayout.LayoutParams(dp(42), dp(42)))
            addView(eyeCareButton, LinearLayout.LayoutParams(dp(42), dp(42)))
            addView(handle, LinearLayout.LayoutParams(0, dp(44), 1f))
            addView(pin, LinearLayout.LayoutParams(dp(42), dp(42)))
            addView(settingsButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        }

        // ---------- 第二行：音量类（四流分段胶囊 + 静音 + 勿扰） ----------
        val streamButtons = DeviceControls.VOLUME_STREAMS.mapIndexed { index, item ->
            ImageView(context).apply {
                setImageResource(item.iconResId)
                contentDescription = context.getString(item.nameResId)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                isClickable = true
                isFocusable = true
                val pad = dp(iconPad(38))
                setPadding(pad, pad, pad, pad)
                // 选中的那个：实底高亮块；其它：透明（外面那层胶囊的底色就够区分了）
                if (index == 0) {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(15).toFloat()
                        setColor(accentText)
                    }
                    imageTintList = ColorStateList.valueOf(onAccent)
                } else {
                    imageTintList = ColorStateList.valueOf(idleIconColor)
                }
            }
        }
        val streamPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor((idleIconColor and 0xFFFFFF) or (0x1F shl 24))
            }
            streamButtons.forEach { icon ->
                addView(icon, LinearLayout.LayoutParams(dp(38), dp(38)))
            }
        }
        val silentButton = iconButton(R.drawable.ic_volume_off, R.string.panel_silent)
        val dndButton = iconButton(R.drawable.ic_dnd, R.string.panel_dnd)

        val audioRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(streamPill, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(View(context), LinearLayout.LayoutParams(dp(4), 1))
            addView(silentButton, LinearLayout.LayoutParams(dp(42), dp(42)))
            addView(dndButton, LinearLayout.LayoutParams(dp(42), dp(42)))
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
        volumeBar.valueText = ""
        // v1.7：亮度滑块用非线性曲线（贴近系统亮度条），音量保持线性
        brightnessBar.gamma = Prefs.brightnessGamma(context)
        volumeBar.gamma = 1f
        // v1.9：胶囊粗细 / 滑块内图标大小按设置走（图标不能比胶囊还高）
        val barIconDp = minOf(iconSizeDp, (trackDp - 6)).coerceAtLeast(10)
        brightnessBar.trackHeightDp = trackDp
        brightnessBar.iconSizeDp = barIconDp
        volumeBar.trackHeightDp = trackDp
        volumeBar.iconSizeDp = barIconDp
        // v1.10：滑块操作方式（绝对 / 相对）
        val relative = Prefs.sliderMode(context) == Prefs.SLIDER_RELATIVE
        val relScale = Prefs.relativeScalePct(context) / 100f
        brightnessBar.relativeMode = relative
        brightnessBar.relativeScale = relScale
        volumeBar.relativeMode = relative
        volumeBar.relativeScale = relScale

        // ---------- 底部：提示（齿轮已挪到右上角） ----------
        val tip = TextView(context).apply {
            text = context.getString(R.string.panel_tip)
            setTextColor(tipColor)
            textSize = 12f
        }
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        fun matchWidth(topMargin: Int = 0) = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { this.topMargin = topMargin }

        panel.addView(displayRow, matchWidth())
        panel.addView(audioRow, matchWidth(dp(2)))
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
        root.panel = panel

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
            settingsButton = settingsButton, pin = pin, handle = handle,
            bottomGapPx = bottomGap,
            bottomGuardPx = guard,
            accentColor = accentText,
            idleColor = idleIconColor,
            streamPillRadiusPx = dp(15),
            onAccentColor = onAccent
        ).also { views ->
            views.book=PaintBook(themeDark,Recipe.parse(Prefs.recipe(context)),Prefs.themePreset(context))
            views.book.setup(context,views,cardArgb)
        }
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

    /** v1.10.1：两个颜色按比例混合（t=0 取 a，t=1 取 b） */
    private fun mixColor(a: Int, b: Int, t: Float): Int {
        fun ch(v: Int, s: Int) = (v shr s) and 0xFF
        val r = (ch(a, 16) + (ch(b, 16) - ch(a, 16)) * t).toInt().coerceIn(0, 255)
        val g = (ch(a, 8) + (ch(b, 8) - ch(a, 8)) * t).toInt().coerceIn(0, 255)
        val bl = (ch(a, 0) + (ch(b, 0) - ch(a, 0)) * t).toInt().coerceIn(0, 255)
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or bl
    }

    /** RGB 相对亮度（0..1），用来决定文字用深色还是浅色 */
    private fun luminance(rgb: Int): Float {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }
}