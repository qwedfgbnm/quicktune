package com.quicktune

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * 面板的根容器（v1.8）。
 *  - 点面板外的空白处 → [onOutsideTap]（收起）
 *  - 在面板上**向下拖**（横向拖动滑块不会触发，因为要求 dy > dx）→ 1:1 跟手地下移、
 *    蒙层同时变淡；松手时若拖过 1/4 高度或甩得够快 → [onDismissByDrag]（收起），
 *    否则弹回原位（"可反悔"，和系统侧边返回一个思路）
 */
class PanelRootView(context: Context) : FrameLayout(context) {

    var panel: View? = null

    /** v1.10：点空白处回调会带上屏幕坐标（用于"顺便把这次点击透传给下层 App"） */
    var onOutsideTap: ((Float, Float) -> Unit)? = null
    var onDismissByDrag: (() -> Unit)? = null
    var backdropOnly = false
    var dragEnabled: Boolean = true


    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var downX = 0f
    private var downRawX = 0f
    private var downRawY = 0f
    private var downOnPanel = false
    private var dragging = false
    private var tracker: VelocityTracker? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = ev.y
                downX = ev.x
                dragging = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                val p = panel
                downOnPanel = !backdropOnly && p != null && runCatching {
                    val r = Rect()
                    p.getHitRect(r)
                    r.contains(ev.x.toInt(), ev.y.toInt())
                }.getOrDefault(false)
            }

            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(ev)
                if (dragEnabled && downOnPanel) {
                    val dy = ev.y - downY
                    val dx = abs(ev.x - downX)
                    if (dy > slop && dy > dx) {
                        dragging = true
                        return true
                    }
                }
            }

            else -> tracker?.addMovement(ev)
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val p = panel ?: return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // v1.10：空白处按下先不立刻收起 —— 等抬手时区分"点一下"还是"往下拖"（空白处也能跟手收起）
                if (!downOnPanel) {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                // v1.10：空白处也可以开始"下滑跟手收起"
                if (!dragging && dragEnabled) {
                    val dy = ev.y - downY
                    val dx = abs(ev.x - downX)
                    if (dy > slop && dy > dx) dragging = true
                }
                if (dragging) {
                    tracker?.addMovement(ev)
                    val dy = (ev.y - downY).coerceAtLeast(0f)
                    p.translationY = dy
                    // 蒙层跟着拖动变淡（跟手）
                    val frac = (dy / height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    alpha = (1f - 0.7f * frac).coerceAtLeast(0.25f)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    var vy = 0f
                    tracker?.let {
                        it.addMovement(ev)
                        it.computeCurrentVelocity(1000)
                        vy = it.yVelocity
                    }
                    val dy = p.translationY
                    val vh = p.height.coerceAtLeast(1)
                    val dismiss = ev.actionMasked == MotionEvent.ACTION_UP &&
                        (dy > vh * 0.25f || vy > 1500f)
                    if (dismiss) {
                        onDismissByDrag?.invoke()
                    } else {
                        // 没拖够 / 中途反悔 → 弹回原位
                        p.animate().translationY(0f).setDuration(150).start()
                        animate().alpha(1f).setDuration(150).start()
                    }
                } else if (!downOnPanel && ev.actionMasked == MotionEvent.ACTION_UP) {
                    // 空白处点一下：收起（并把坐标交给上层，看看能不能把这次点击透传给下面的 App）
                    onOutsideTap?.invoke(downRawX, downRawY)
                }
                tracker?.recycle()
                tracker = null
                return true
            }
        }
        return super.onTouchEvent(ev)
    }
}