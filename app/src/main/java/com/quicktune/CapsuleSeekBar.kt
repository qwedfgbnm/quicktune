package com.quicktune

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/**
 * 自绘的"胶囊"滑块（参考控制中心那种，但细一些）：
 * 整条圆角轨道 + 已填充部分 + 左端图标 + 可选的小字标签 + 右端的数值文字。
 *
 * v1.6 起文字（"亮度 / 媒体音量"标签、百分比/数值）都画在胶囊**内部**，
 * 不再额外占行，所以面板高度永远固定、也不会留出一块空白。
 */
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

        // 已填充部分
        val fraction = progressValue.toFloat() / maxValue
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

        // 右端数值文字
        if (valueText.isNotEmpty()) {
            val text = valueText.toString()
            boldTextPaint.textSize = 13 * density
            val textWidth = boldTextPaint.measureText(text)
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
        val fraction = (x / width).coerceIn(0f, 1f)
        val value = (fraction * maxValue).roundToInt().coerceIn(0, maxValue)
        if (value != progressValue) {
            progressValue = value
            invalidate()
            onProgressChanged?.invoke(value)
        }
    }
}