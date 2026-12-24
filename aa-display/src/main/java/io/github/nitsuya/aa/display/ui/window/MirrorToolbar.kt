package io.github.nitsuya.aa.display.ui.window

import android.content.Context
import android.graphics.PointF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

class MirrorToolbar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    var onDragStart: (() -> Unit)? = null
    var onDrag: ((Float, Float) -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val down = PointF()
    private var pointerId = -1
    private var dragging = false

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                down.set(event.rawX, event.rawY)
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                // Intercept only after a drag starts so each zoom button still receives taps.
                // Apply this move here because intercepting sends a cancel to the child.
                return updateDrag(event)
            }
            MotionEvent.ACTION_POINTER_UP -> releasePointer(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> resetDrag()
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> updateDrag(event)
            MotionEvent.ACTION_POINTER_UP -> releasePointer(event)
            MotionEvent.ACTION_UP -> {
                if (!dragging && pointerId != -1) performClick()
                resetDrag()
            }
            MotionEvent.ACTION_CANCEL -> resetDrag()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun updateDrag(event: MotionEvent): Boolean {
        val index = event.findPointerIndex(pointerId)
        if (index < 0) return dragging

        val dx = event.getRawX(index) - down.x
        val dy = event.getRawY(index) - down.y
        if (!dragging) {
            if (abs(dx) <= touchSlop && abs(dy) <= touchSlop) return false
            dragging = true
            onDragStart?.invoke()
        }
        onDrag?.invoke(dx, dy)
        return true
    }

    private fun releasePointer(event: MotionEvent) {
        if (event.getPointerId(event.actionIndex) == pointerId) pointerId = -1
    }

    private fun resetDrag() {
        pointerId = -1
        dragging = false
    }
}
