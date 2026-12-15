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
 * 整条圆角轨道 + 已填充部分 + 左端图标，没有 thumb。
 */
class CapsuleSeekBar(context: Context) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val trackHeightPx = (32 * density).toInt()
    private val verticalPaddingPx = (8 * density).toInt()
    private val iconInsetPx = (14 * density).toInt()
    private val iconSizePx = (18 * density).toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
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

    /** 未填充部分的颜色（默认白色 20%） */
    var trackColor: Int = 0x33FFFFFF
        set(value) {
            field = value
            invalidate()
        }

    /** 图标在没被填充覆盖时的颜色 */
    var iconColor: Int = 0xE6FFFFFF.toInt()
        set(value) {
            field = value
            invalidate()
        }

    /** 图标被填充覆盖时的颜色：默认白色，滑块本身是浅色时由调用方换成深色 */
    var onFillIconColor: Int = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    /** 轨道左端图标（0 表示不画图标） */
    var iconResId: Int = 0
        set(value) {
            field = value
            icon = if (value == 0) null else context.getDrawable(value)?.mutate()
            invalidate()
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
        val radius = trackHeightPx / 2f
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
            val right = fillWidth.coerceAtLeast(trackHeightPx.toFloat())
            rect.set(0f, top, right.coerceAtMost(w), bottom)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }

        // 左端图标
        icon?.let { d ->
            val covered = fillWidth >= iconInsetPx + iconSizePx
            d.setTint(if (covered) onFillIconColor else iconColor)
            val iconTop = (centerY - iconSizePx / 2f).toInt()
            d.setBounds(iconInsetPx, iconTop, iconInsetPx + iconSizePx, iconTop + iconSizePx)
            d.draw(canvas)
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