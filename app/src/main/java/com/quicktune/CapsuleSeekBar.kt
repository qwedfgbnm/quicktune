package com.quicktune

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 自绘的"胶囊"滑块（参考控制中心那种，但细一些）：
 * 整条圆角轨道 + 已填充部分 + 左端图标 + 可选的小字标签 + 右端的数值文字。
 *
 * v1.6 起文字（"亮度 / 媒体音量"标签、百分比/数值）都画在胶囊**内部**，
 * 不再额外占行，所以面板高度永远固定、也不会留出一块空白。
 */
/** 非线性曲线换算的小工具（给 PanelService 算"视觉百分比"用） */
object SliderCurve {
    fun visual(fraction: Float, gamma: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        return if (gamma == 1f) f else f.pow(gamma.coerceIn(0.1f, 2f))
    }
}

class CapsuleSeekBar(context: Context) : View(context) {

    private val density = context.resources.displayMetrics.density

    /** 轨道高度固定 32dp（v1.6.1：去掉"图标关掉就变细"的行为，保持始终 32dp） */
    private val trackHeightPx: Int
        get() = (32 * density).toInt()

    private val verticalPaddingPx = (6 * density).toInt()
    private val iconInsetPx = (13 * density).toInt()
    private val iconSizePx = (16 * density).toInt()
    private val textEndInsetPx = (14 * density).toInt()
    private val labelGapPx = (6 * density).toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * density
    }
    private val boldTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13 * density
        isFakeBoldText = true
    }
    private val rect = RectF()
    private var icon: Drawable? = null

    private var progressValue = 0
    private var maxValue = 1

    /**
     * 视觉位置（0..1，连续 float）。v1.8：
     *  - 填充条 / 图标是否被覆盖 都用它 → 拖动时**连续跟手**（不再按整数档位一格一格跳）
     *  - 档位少的流（通话 0–15）和低 γ 的亮度，数字照旧量化，但拇指底下的位置是平滑的
     */
    private var visualFraction = 0f

    // 缓存数值文字宽度，避免每帧 measureText
    private var cachedValueStr = ""
    private var cachedValueWidth = 0f

    /**
     * 非线性曲线：滑块位置 = 归一化值的 γ 次幂（v1.7）。
     * γ = 1 就是线性；亮度默认 0.24（系统亮度条就是这种感知曲线：128 显示在 ~85% 处）。
     */
    var gamma: Float = 1f
        set(value) {
            field = value.coerceIn(0.1f, 2f)
            invalidate()
        }

    private var animator: ValueAnimator? = null

    private fun toVisual(fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        return if (gamma == 1f) f else f.pow(gamma)
    }

    private fun fromVisual(visual: Float): Float {
        val v = visual.coerceIn(0f, 1f)
        return if (gamma == 1f) v else v.pow(1f / gamma)
    }

    /** 当前位置的"视觉百分比"（给"显示百分比"用，和滑块看齐） */
    fun visualPercent(): Int =
        (visualFraction * 100f).roundToInt().coerceIn(0, 100)

    /** 数值 → 视觉位置用的曲线换算（给 Percentage 计算用） */
    fun visualFractionOf(value: Int): Float =
        toVisual(value.toFloat() / maxValue.coerceAtLeast(1))

    /** 程序性变化（自动亮度 / 切换音量流）带 200ms 缓动动画；拖动不会被动画干扰 */
    fun animateTo(target: Int, duration: Long = 200L) {
        val to = target.coerceIn(0, maxValue)
        val targetVisual = toVisual(to.toFloat() / maxValue)
        if (kotlin.math.abs(targetVisual - visualFraction) < 0.0005f) {
            progressValue = to
            return
        }
        animator?.cancel()
        animator = ValueAnimator.ofFloat(visualFraction, targetVisual).apply {
            this.duration = duration
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                visualFraction = anim.animatedValue as Float
                progressValue = (fromVisual(visualFraction) * maxValue).roundToInt().coerceIn(0, maxValue)
                invalidate()
            }
            start()
        }
    }

    /** 已填充部分的颜色（默认亮蓝） */
    var fillColor: Int = 0xFF4FC3F7.toInt()
        set(value) {
            field = value
            invalidate()
        }

    /** 未填充部分的颜色 */
    var trackColor: Int = 0x33FFFFFF
        set(value) {
            field = value
            invalidate()
        }

    /** 图标 / 左侧标签在没被填充覆盖时的颜色 */
    var iconColor: Int = 0xE6FFFFFF.toInt()
        set(value) {
            field = value
            invalidate()
        }

    /** 图标 / 左侧标签被填充覆盖时的颜色（滑块本身是浅色时由调用方换成深色） */
    var onFillIconColor: Int = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    /** 右侧数值文字的普通颜色 */
    var valueColor: Int = 0xB3FFFFFF.toInt()
        set(value) {
            field = value
            invalidate()
        }

    /** 右侧数值文字被填充覆盖时的颜色 */
    var onFillValueColor: Int = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    /** 轨道左端图标（0 表示不画图标） */
    var iconResId: Int = 0
        set(value) {
            field = value
            icon = if (value == 0) null else context.getDrawable(value)?.mutate()
            requestLayout()
            invalidate()
        }

    /** 胶囊里图标右侧的小字（"亮度" / "媒体音量"），空字符串表示不显示 */
    var labelText: CharSequence = ""
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    /** 胶囊右端的数值文字（百分比 / 原始数值 / 空） */
    var valueText: CharSequence = ""
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var maxProgress: Int
        get() = maxValue
        set(value) {
            maxValue = value.coerceAtLeast(1)
            progressValue = progressValue.coerceIn(0, maxValue)
            invalidate()
        }

    /** 程序化设置（不触发 onProgressChanged） */
    var progress: Int
        get() = progressValue
        set(value) {
            val clamped = value.coerceIn(0, maxValue)
            if (clamped != progressValue) {
                progressValue = clamped
                visualFraction = toVisual(clamped.toFloat() / maxValue)
                invalidate()
            }
        }

    /** 用户拖动导致的变化（fromUser 恒为 true） */
    var onProgressChanged: ((Int) -> Unit)? = null
    var onStartTracking: (() -> Unit)? = null
    var onStopTracking: (() -> Unit)? = null

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val wantHeight = trackHeightPx + verticalPaddingPx * 2
        setMeasuredDimension(width, resolveSize(wantHeight, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val trackH = trackHeightPx
        val radius = trackH / 2f
        val centerY = height / 2f
        val top = centerY - radius
        val bottom = centerY + radius
        val w = width.toFloat()

        // 轨道
        paint.color = trackColor
        rect.set(0f, top, w, bottom)
        canvas.drawRoundRect(rect, radius, radius, paint)

        // 已填充部分：用连续的 visualFraction（v1.8：不再按整数档位重建，拖动更顺）
        val fraction = visualFraction
        val fillWidth = (w * fraction).coerceIn(0f, w)
        if (fillWidth > 0f) {
            paint.color = fillColor
            // 只要有一点进度就至少画出一个圆头，避免出现尖角
            val right = fillWidth.coerceAtLeast(trackH.toFloat())
            rect.set(0f, top, right.coerceAtMost(w), bottom)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }

        // 左端图标
        var textStart = iconInsetPx.toFloat()
        icon?.let { d ->
            val covered = fillWidth >= iconInsetPx + iconSizePx
            d.setTint(if (covered) onFillIconColor else iconColor)
            val iconTop = (centerY - iconSizePx / 2f).toInt()
            d.setBounds(iconInsetPx, iconTop, iconInsetPx + iconSizePx, iconTop + iconSizePx)
            d.draw(canvas)
            textStart = (iconInsetPx + iconSizePx + labelGapPx).toFloat()
        }

        // 左侧小字标签（"亮度" / "媒体音量"）
        if (labelText.isNotEmpty()) {
            textPaint.color = if (fillWidth >= textStart) onFillIconColor else iconColor
            textPaint.textSize = 12 * density
            val baseLine = centerY - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(labelText.toString(), textStart, baseLine, textPaint)
        }

        // 右端数值文字（长度变了才重新 measureText，避免每帧重复量）
        if (valueText.isNotEmpty()) {
            val text = valueText.toString()
            boldTextPaint.textSize = 13 * density
            if (text != cachedValueStr) {
                cachedValueStr = text
                cachedValueWidth = boldTextPaint.measureText(text)
            }
            val textWidth = cachedValueWidth
            val x = w - textEndInsetPx - textWidth
            val covered = fillWidth >= x - (4 * density)
            boldTextPaint.color = if (covered) onFillValueColor else valueColor
            val baseLine = centerY - (boldTextPaint.descent() + boldTextPaint.ascent()) / 2f
            canvas.drawText(text, x, baseLine, boldTextPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 手指按下立刻掐掉动画，避免和拖动打架
                animator?.cancel()
                animator = null
                parent?.requestDisallowInterceptTouchEvent(true)
                onStartTracking?.invoke()
                updateFromTouch(event.x)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                updateFromTouch(event.x)
                return true
            }

            MotionEvent.ACTION_UP -> {
                updateFromTouch(event.x)
                onStopTracking?.invoke()
                performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                onStopTracking?.invoke()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateFromTouch(x: Float) {
        if (width <= 0) return
        val visual = (x / width).coerceIn(0f, 1f)
        // v1.8：视觉位置用连续 float —— 手指划到哪填充就到哪，不再一格一格跳
        visualFraction = visual
        val fraction = fromVisual(visual)
        val value = (fraction * maxValue).roundToInt().coerceIn(0, maxValue)
        invalidate()
        if (value != progressValue) {
            progressValue = value
            onProgressChanged?.invoke(value)
        }
    }
}