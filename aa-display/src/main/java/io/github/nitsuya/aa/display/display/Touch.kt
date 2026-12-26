package io.github.nitsuya.aa.display.display

import android.view.MotionEvent

/** Both hosts deliver local coordinates. Keep pointer IDs, tool properties and pressure. */
fun remapTouch(event: MotionEvent, width: Int, height: Int, source: RenderSize,
               down: Long = event.downTime, time: Long = event.eventTime): MotionEvent {
    val rect = RectPx(0, 0, width, height)
    val properties = Array(event.pointerCount) { i ->
        MotionEvent.PointerProperties().also { event.getPointerProperties(i, it) }
    }
    val coordinates = Array(event.pointerCount) { i ->
        MotionEvent.PointerCoords().apply {
            event.getPointerCoords(i, this)
            x = rect.sourceX(x, source)
            y = rect.sourceY(y, source)
        }
    }
    return MotionEvent.obtain(down, time, event.action, event.pointerCount, properties, coordinates,
        event.metaState, event.buttonState, event.xPrecision, event.yPrecision, event.deviceId,
        event.edgeFlags, event.source, event.flags)
}
