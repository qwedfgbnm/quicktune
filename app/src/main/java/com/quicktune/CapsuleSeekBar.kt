package com.quicktune

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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

    /** 轨道高度 dp（v1.9：可在设置里自定义 20–48，默认 32） */
    var trackHeightDp: Int = 32
        set(value) {
            field = value.coerceIn(16, 64)
            requestLayout()
            invalidate()
        }

    private val trackHeightPx: Int
        get() = (trackHeightDp * density).toInt()

/** 左端图标大小 dp（v1.9：跟设置里的"图标大小"走） */
    var iconSizeDp: Int = 16
        set(value) {
            field = value.coerceIn(10, 32)
            invalidate()
        }

    private val verticalPaddingPx = (6 * density).toInt()
    private val iconInsetPx = (13 * density).toInt()
    private val iconSizePx: Int
        get() = (iconSizeDp * density).toInt()
    private val textEndInsetPx = (14 * density).toInt()
    private val labelGapPx = (6 * density).toInt()

    // v1.9：图标/标签"被填充覆盖"的滞回状态（避免在阈值附近抖来抖去、以及每帧重建 tint）
    private var iconCoveredState = false
    private var labelCoveredState = false
    private var lastIconTint = 0
    private var cachedLabelWidth = 0f

    // v1.9：拖动微振动
    private var lastTouchX = 0f
    private var lastTouchTime = 0L
    private var lastHapticAt = 0L
    private var hapticRestAtEndpoint = false
    private var lastEdgeAt = 0L

    /** v1.10：相对模式（按下不改值，横向移动按位移增减；整条宽度 ≈ 整个量程 × relativeScale） */
    var relativeMode: Boolean = false
    var relativeScale: Float = 1f
    private var relStartValue = 0
    private var relAnchorX = 0f
    private var relStartVisual = 0f

    /** v1.10.1：相对模式里让填充平滑跟到新档位（不再一格一格硬跳） */
    private var relVisualAnimator: ValueAnimator? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * density
    }
    private val boldTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13 * density
        isFakeBoldText = true
    }
    private val rect = RectF()
    private val trackPath = Path()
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
            // v1.9.5：换图标（切换音量流）时必须清掉 tint 缓存 ——
            // 否则新 Drawable 从没被 setTint 过（默认就是白色），而缓存又"看起来一样"被跳过 → 图标变白
            lastIconTint = Int.MIN_VALUE
            iconCoveredState = false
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

    private var fillBrush: Brush? = null
    private var trackBrush: Brush? = null
    private var border=0
    private var labels=0
    private var litLabels=0
    private var lastStyle:Map<String,Ink>?=null
    private var recoloring:ValueAnimator?=null
    internal fun recolor(next:Map<String,Ink>) {
        val previous=lastStyle
        if(next==previous) return
        recoloring?.cancel()
        lastStyle=next
        fun install(style:Map<String,Ink>) {
            fun c(key:String)=style.getValue(key).first
            fillBrush=Brush(style.getValue("fill"));trackBrush=Brush(style.getValue("track"))
            iconColor=c("icon");onFillIconColor=c("covered");labels=c("label");litLabels=c("litLabel")
            valueColor=c("value");onFillValueColor=c("litValue");border=c("edge")
            invalidate()
        }
        if(previous==null || !isAttachedToWindow) install(next) else {
            recoloring=ValueAnimator.ofFloat(0f,1f).apply {
                duration=175
                addUpdateListener { anim ->
                    val f=anim.animatedFraction
                    if(f>=1f) install(next) else install(next.mapValues { (k,dst) ->
                        val src=previous.getValue(k)
                        val shape=if(src.stops.size>dst.stops.size) src else dst
                        shape.copy(stops=shape.stops.indices.map { i ->
                            androidx.core.graphics.ColorUtils.blendARGB(src.stops[i.coerceAtMost(src.stops.lastIndex)],dst.stops[i.coerceAtMost(dst.stops.lastIndex)],f)
                        })
                    })
                }
                start()
            }
        }
    }
    override fun onDraw(canvas: Canvas) {
        val trackH = trackHeightPx
        val radius = trackH / 2f
        val centerY = height / 2f
        val top = centerY - radius
        val bottom = centerY + radius
        val w = width.toFloat()

        trackBrush?.use(paint,w,trackH.toFloat(),top)
        rect.set(0f,top,w,bottom)
        canvas.drawRoundRect(rect, radius, radius, paint)

        // 已填充部分：用连续的 visualFraction（v1.8：不再按整数档位重建，拖动更顺）
        val fraction = visualFraction
        // v1.9.5：按系统那样画——"平直的填充 + 被胶囊外形裁切"；
        // 而且填充**完全跟手（按 visualFraction）**，不再用整数档位去卡：
        // 档位少的流（通话 0–15）或小数值也能拖出"只有几像素"的填充，0→1 不再一下蹦一大块
        val fillWidth = (w * fraction).coerceIn(0f, w)
        if (fillWidth > 0f) {
            paint.color=fillColor
            fillBrush?.let { it.use(paint,if(it.ink.stretch) fillWidth else w,trackH.toFloat(),top) }
            val save = canvas.save()
            trackPath.reset()
            trackPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.clipPath(trackPath)
            canvas.drawRect(0f, top, fillWidth, bottom, paint)
            canvas.restoreToCount(save)
        }

        paint.shader=null
        if(border!=0){
            paint.style=Paint.Style.STROKE;paint.strokeWidth=density;paint.color=border
            canvas.drawRoundRect(density/2,top+density/2,w-density/2,bottom-density/2,radius,radius,paint)
            paint.style=Paint.Style.FILL
        }
        // 左端图标（v1.9：滞回 2dp + 只在状态变化时 setTint，避免在阈值附近白/灰抖来抖去）
        var textStart = iconInsetPx.toFloat()
        icon?.let { d ->
            val threshold = (iconInsetPx + iconSizePx).toFloat()
            val hyst = 2 * density
            if (iconCoveredState) {
                if (fillWidth < threshold - hyst) iconCoveredState = false
            } else {
                if (fillWidth >= threshold + hyst) iconCoveredState = true
            }
            val tint = if (iconCoveredState) onFillIconColor else iconColor
            if (tint != lastIconTint) {
                d.setTint(tint)
                lastIconTint = tint
            }
            val iconTop = (centerY - iconSizePx / 2f).toInt()
            d.setBounds(iconInsetPx, iconTop, iconInsetPx + iconSizePx, iconTop + iconSizePx)
            d.draw(canvas)
            textStart = (iconInsetPx + iconSizePx + labelGapPx).toFloat()
        }

        // 左侧小字标签（"亮度" / "媒体音量"），同样带滞回
        if (labelText.isNotEmpty()) {
            textPaint.textSize = 12 * density
            val labelWidth = textPaint.measureText(labelText.toString())
            val textEnd = textStart + labelWidth
            val hyst = 2 * density
            if (labelCoveredState) {
                if (fillWidth < textEnd - hyst) labelCoveredState = false
            } else {
                if (fillWidth >= textEnd + hyst) labelCoveredState = true
            }
            textPaint.color = if (labelCoveredState) litLabels else labels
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

    var sampleOnly=false
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (sampleOnly) return super.onTouchEvent(event)
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 手指按下立刻掐掉动画，避免和拖动打架
                animator?.cancel()
                animator = null
                relVisualAnimator?.cancel()
                relVisualAnimator = null
                parent?.requestDisallowInterceptTouchEvent(true)
                onStartTracking?.invoke()
                lastTouchX = event.x
                lastTouchTime = event.eventTime
                lastHapticAt = 0L
                hapticRestAtEndpoint = (progressValue == 0 || progressValue == maxValue)
                if (relativeMode) {
                    // 相对模式：按下不跳值，记住起点（数值 + 当前视觉位置）
                    relStartValue = progressValue
                    relAnchorX = event.x
                    relStartVisual = visualFraction
                } else {
                    updateFromTouch(event.x, event.eventTime)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (relativeMode) updateFromRelativeTouch(event.x, event.eventTime)
                else updateFromTouch(event.x, event.eventTime)
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (relativeMode) {
                    updateFromRelativeTouch(event.x, event.eventTime)
                    settleRelativeVisual()
                } else updateFromTouch(event.x, event.eventTime)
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

    private fun updateFromTouch(x: Float, time: Long) {
        if (width <= 0) return
        val visual = (x / width).coerceIn(0f, 1f)
        // v1.8：视觉位置用连续 float —— 手指划到哪填充就到哪，不再一格一格跳
        visualFraction = visual
        val fraction = fromVisual(visual)
        // v1.9.6：不再"填充有一点、数值却是 0" ——
        // 正常还是四舍五入（保持各档位占的宽度均匀），但只要有可见填充（>0.15% 宽，约 1~2px），
        // 数值至少是 1；只有真的贴在最左端才是 0。
        val rawValue = fraction * maxValue
        var value = rawValue.roundToInt().coerceIn(0, maxValue)
        if (value == 0 && visual > 0.0015f) value = 1
        // v1.9.7：最大值要"真的拉到头"才出现 —— 之前 round 在约 95% 宽就给出满值（比如通话音量 11）
        if (maxValue > 1 && value >= maxValue && visual < 0.995f) {
            value = maxValue - 1
        }
        invalidate()
        val valueChanged = value != progressValue
        if (valueChanged) {
            progressValue = value
            onProgressChanged?.invoke(value)
        }

        // v1.9.4：拖动微振动 **只在值真的跨过刻度时** 才响（上下拖、或不挪位置就不会震）
        // 划得越快，单位时间跨的刻度越多 → 间隔也压得更短（110ms → 22ms）
        val dt = time - lastTouchTime
        if (dt > 0) {
            val speed = kotlin.math.abs(x - lastTouchX) / dt  // px/ms
            val strength = (speed / 2f).coerceIn(0f, 1f)
            if (valueChanged) {
                val interval = (110f - (110f - 22f) * strength).toLong()
                if (lastHapticAt == 0L || time - lastHapticAt >= interval) {
                    Haptics.dragTick(context, strength)
                    lastHapticAt = time
                }
            }
            lastTouchX = x
            lastTouchTime = time
        }

        // v1.9.2：到达两端（0 / 100%）时只响一下"撞墙"的强振（不重复震）
        val atEdge = (value == 0 || value == maxValue)
        if (atEdge && !hapticRestAtEndpoint) {
            Haptics.edge(context)
            hapticRestAtEndpoint = true
        } else if (!atEdge) {
            hapticRestAtEndpoint = false
        }
    }

    /**
     * v1.10.2 相对模式：填充**连续跟手**（不再一格一格跳），数值按档位取整。
     * 手指横向移动 dx：视觉位置按 dx / 宽度 × 灵敏度 连续变化（整条宽度 ≈ 整个量程 × relativeScale），
     * 松手后再缓动吸附到最近的档位位置。
     */
    private fun updateFromRelativeTouch(x: Float, time: Long) {
        if (width <= 0) return
        val dx = x - relAnchorX
        val contVisual = (relStartVisual + dx / width * relativeScale).coerceIn(0f, 1f)
        visualFraction = contVisual
        val fraction = fromVisual(contVisual)
        // 和绝对模式同一套取值规则（避免"有一点填充却显示0""没到头就显示最大值"）
        val rawValue = fraction * maxValue
        var value = rawValue.roundToInt().coerceIn(0, maxValue)
        if (value == 0 && contVisual > 0.0015f) value = 1
        if (maxValue > 1 && value >= maxValue && contVisual < 0.995f) value = maxValue - 1
        invalidate()
        val valueChanged = value != progressValue
        if (valueChanged) {
            progressValue = value
            onProgressChanged?.invoke(value)
        }
        val dt = time - lastTouchTime
        if (dt > 0) {
            val speed = kotlin.math.abs(x - lastTouchX) / dt
            val strength = (speed / 2f).coerceIn(0f, 1f)
            if (valueChanged) {
                val interval = (110f - (110f - 22f) * strength).toLong()
                if (lastHapticAt == 0L || time - lastHapticAt >= interval) {
                    Haptics.dragTick(context, strength)
                    lastHapticAt = time
                }
            }
            lastTouchX = x
            lastTouchTime = time
        }
        val atEdge = (value == 0 || value == maxValue)
        if (atEdge && !hapticRestAtEndpoint) {
            Haptics.edge(context)
            hapticRestAtEndpoint = true
        } else if (!atEdge) {
            hapticRestAtEndpoint = false
        }
    }

    /** v1.10.2：相对模式松手后，把连续填充缓动吸附到当前档位的位置 */
    private fun settleRelativeVisual() {
        val target = toVisual(progressValue.toFloat() / maxValue)
        if (kotlin.math.abs(target - visualFraction) < 0.004f) {
            visualFraction = target
            invalidate()
            return
        }
        relVisualAnimator?.cancel()
        relVisualAnimator = ValueAnimator.ofFloat(visualFraction, target).apply {
            duration = 150L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                visualFraction = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }
}