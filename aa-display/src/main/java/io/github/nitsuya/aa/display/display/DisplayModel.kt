package io.github.nitsuya.aa.display.display

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Pixels rendered by apps. The AA TextureView and phone viewport have independent sizes. */
data class RenderSize(val width: Int, val height: Int, val dpi: Int) {
    companion object {
        fun choose(w: Int, h: Int, configured: Int, phoneWidth: Int, enhanced: Boolean): RenderSize {
            require(w > 0 && h > 0)
            val base = if (configured > 50) configured else (min(w, h) * 160 / 600).coerceAtLeast(1)
            // Keep the same dp layout. Never reduce an existing car resolution or upscale
            // beyond 1.5x per axis, including on tablets and during transient small layouts.
            val target = if (enhanced && w >= h) min(phoneWidth, w + w / 2) else w
            if (target <= w) return RenderSize(w, h, base)
            val factor = target.toDouble() / w
            return RenderSize(target, (h * factor).roundToInt(), (base * factor).roundToInt())
        }
    }
}

/** The parent is the car slot. The TextureView itself always has source dimensions. */
internal data class CarFrame(val width: Int, val height: Int, val source: RenderSize) {
    init {
        require(width > 0 && height > 0 && source.width > 0 && source.height > 0)
    }
    val scaleX get() = width.toFloat() / source.width
    val scaleY get() = height.toFloat() / source.height
    fun ready(w: Int, h: Int) = w == source.width && h == source.height
}

data class RectPx(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right get() = left + width
    val bottom get() = top + height
    fun sourceX(local: Float, source: RenderSize) = local * source.width / width
    fun sourceY(local: Float, source: RenderSize) = local * source.height / height
}

/** Android's default display is 0. Mirroring a display into itself creates a compositor cycle. */
internal fun canMirrorToPhone(sourceId: Int, hostId: Int?, contextId: Int?) =
    sourceId > 0 && hostId == 0 && contextId == hostId

/** Floating point gesture state, with a single quantization step for composition. */
class Viewport(
    val source: RenderSize,
    val area: RectPx,
    handle: Int,
    private val homeSize: Int = 0,
    private val homeGap: Int = 0
) {
    private val band = handle.coerceIn(1, (area.height / 4).coerceAtLeast(1))
    private val bottom = area.bottom - homeSize - homeGap
    val fit = min(area.width.toFloat() / source.width,
        (bottom - area.top - band).coerceAtLeast(1).toFloat() / source.height)
    private val minZoom = min(1f, fit * .55f)
    private val maxZoom = maxOf(1f, fit * 2.5f)
    var zoom = fit
        private set
    private var x = 0f
    private var y = 0f
    private val width get() = (source.width * zoom).roundToInt().coerceAtLeast(1)
    private val height get() = (source.height * zoom).roundToInt().coerceAtLeast(1)
    val frame get() = RectPx(x.roundToInt(), y.roundToInt(), width, height)

    // Center on the visible portion, even when part of the preview is off-screen.
    fun homeBounds(frame: RectPx): RectPx {
        val left = maxOf(area.left, frame.left)
        val right = minOf(area.right, frame.right)
        val buttonX = ((left + right - homeSize) / 2)
            .coerceIn(area.left, maxOf(area.left, area.right - homeSize))
        return RectPx(buttonX, frame.bottom + homeGap, homeSize, homeSize)
    }

    init { reset() }

    fun reset() {
        zoom = fit
        x = area.left + (area.width - width) / 2f
        y = area.top + area.height * .4f - height / 2f
        move(0f, 0f)
    }

    fun move(dx: Float, dy: Float) {
        val visible = min(band, min(width, area.width))
        x = (x + dx).coerceIn((area.left + visible - width).toFloat(), (area.right - visible).toFloat())
        // A clear strip at the top is always reachable, even with the IME visible.
        val top = area.top + band
        // Keep Home reachable below the frame. For tall zooms pan between the two ends.
        val minY = min(top, bottom - height)
        val maxY = maxOf(top, bottom - height)
        y = (y + dy).coerceIn(minY.toFloat(), maxY.toFloat())
    }

    fun scale(factor: Float, focusX: Float, focusY: Float, settle: Boolean = false) {
        var next = (zoom * factor).coerceIn(minZoom, maxZoom)
        if (settle) {
            val snap = if (abs(next - 1f) < abs(next - fit)) 1f else fit
            if (abs(next - snap) <= snap * .04f) next = snap
        }
        val fx = focusX.coerceIn(x, x + width)
        val fy = focusY.coerceIn(y, y + height)
        val ratio = next / zoom
        x = fx + (x - fx) * ratio
        y = fy + (y - fy) * ratio
        zoom = next
        move(0f, 0f)
    }
}

/** Surface revisions increase within one Fragment view. IDs use elapsedRealtimeNanos across processes. */
class OutputLease {
    private var owner = 0L
    private var revision = 0L
    private var retired = false
    @Volatile private var active = 0L

    fun offer(id: Long, seq: Long): Boolean {
        if (id < owner || seq <= 0 || (id == owner && (retired || seq <= revision))) return false
        owner = id
        revision = seq
        retired = false
        active = seq
        return true
    }

    fun accepts(seq: Long) = seq > 0 && active == seq

    fun detach(id: Long, seq: Long): Boolean {
        if (owner != id || !accepts(seq)) return false
        active = 0
        return true
    }

    fun retire(id: Long): Boolean {
        if (owner != id || retired) return false
        active = 0
        retired = true
        return true
    }
}

fun remainingSeconds(deadlineMs: Long, nowMs: Long): Int =
    ((deadlineMs - nowMs).coerceAtLeast(0L) + 999L).div(1000L).toInt()
