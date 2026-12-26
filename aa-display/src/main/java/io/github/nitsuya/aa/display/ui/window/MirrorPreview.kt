package io.github.nitsuya.aa.display.ui.window

import android.annotation.SuppressLint
import android.graphics.Insets
import android.util.Log
import android.view.*
import androidx.core.view.updateLayoutParams
import io.github.nitsuya.aa.display.databinding.WindowMirrorBinding
import io.github.nitsuya.aa.display.display.*
import io.github.nitsuya.aa.display.ui.aa.AaVirtualDisplayAdapter
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Owns one SurfaceView child and one gesture at a time. The parent does not split pointers. */
@SuppressLint("ClickableViewAccessibility")
internal class MirrorPreview(
    private val binding: WindowMirrorBinding,
    private val adapter: AaVirtualDisplayAdapter,
    private var source: RenderSize,
    private val exit: () -> Unit
) : SurfaceHolder.Callback {
    private val root = binding.root
    private val surface = binding.svMirror
    private val home = binding.ibHome
    private val homeGap = (root.resources.displayMetrics.density * 10).roundToInt()
    private val slop = ViewConfiguration.get(root.context).scaledTouchSlop
    private val band = (root.resources.displayMetrics.density * 52).roundToInt()
    private var parent: SurfaceControl? = null
    private var viewport: Viewport? = null
    private var showing = false
    private var queued = false
    private var dragging = false
    private var multi = false
    private var consumed = false
    private var lastX = 0f
    private var lastY = 0f
    private var span = 0f
    private var focusX = 0f
    private var focusY = 0f
    private var applicationTouch = false
    private val reset = Runnable {
        consumed = true
        viewport?.reset()
        render()
    }
    private val update = Runnable {
        queued = false
        render()
    }

    init {
        home.setOnClickListener { if (showing) adapter.startLauncher() }
        root.isMotionEventSplittingEnabled = false
        root.setOnTouchListener { _, event -> background(event) }
        binding.vMirrorStrip.setOnTouchListener { _, event -> background(event) }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layout() }
        root.setOnApplyWindowInsetsListener { _, insets -> layout(insets); insets }
        surface.holder.addCallback(this)
        surface.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                applicationTouch = parent != null && view.width > 0 && view.height > 0
            }
            if (applicationTouch && view.width > 0 && view.height > 0) {
                val copy = remapTouch(event, view.width, view.height, source)
                try {
                    adapter.onTouch(copy)
                } finally {
                    copy.recycle()
                }
            }
            if (event.actionMasked == MotionEvent.ACTION_CANCEL || event.actionMasked == MotionEvent.ACTION_UP) {
                applicationTouch = false
            }
            true
        }
    }

    fun open() {
        showing = true
        viewport = null
        surface.holder.setFixedSize(source.width, source.height)
        surface.visibility = View.VISIBLE
        layout()
    }

    fun resize(newSize: RenderSize) {
        if (source == newSize) return
        applicationTouch = false
        source = newSize
        if (showing) open()
    }

    fun close() {
        showing = false
        applicationTouch = false
        root.removeCallbacks(reset)
        root.removeCallbacks(update)
        queued = false
        viewport = null
        detach()
        surface.visibility = View.GONE
        home.visibility = View.INVISIBLE
        binding.vMirrorStrip.visibility = View.GONE
    }

    private fun layout(insets: WindowInsets? = root.rootWindowInsets) {
        if (!showing || root.width == 0 || root.height == 0) return
        val edges = insets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        ) ?: Insets.NONE
        val area = RectPx(edges.left, edges.top, root.width - edges.left - edges.right,
            root.height - edges.top - edges.bottom)
        if (area.width < 2 || area.height < 2 || viewport?.area == area) return
        viewport = Viewport(source, area, band, home.layoutParams.width, homeGap)
        render()
    }

    private fun render() {
        val state = viewport ?: return
        val frame = state.frame
        val button = state.homeBounds(frame)
        home.translationX = button.left.toFloat()
        home.translationY = button.top.toFloat()
        home.visibility = View.VISIBLE
        // During a pan only the translations change, without resizing the surface.
        surface.translationX = frame.left.toFloat()
        surface.translationY = frame.top.toFloat()
        if (surface.layoutParams.width != frame.width || surface.layoutParams.height != frame.height) {
            surface.updateLayoutParams {
                width = frame.width
                height = frame.height
            }
        }
        val strip = state.area.top + minOf(band, state.area.height / 4)
        binding.vMirrorStrip.apply {
            if (layoutParams.height != strip) updateLayoutParams { height = strip }
            visibility = if (frame.top < strip) View.VISIBLE else View.GONE
        }
    }

    private fun schedule() {
        if (queued) return
        queued = true
        root.postOnAnimation(update)
    }

    private fun background(e: MotionEvent): Boolean {
        val state = viewport ?: return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                multi = false
                consumed = false
                lastX = e.x
                lastY = e.y
                root.removeCallbacks(reset)
                root.postDelayed(reset, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                root.removeCallbacks(reset)
                multi = true
                consumed = true
                span = distance(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (multi && e.pointerCount == 2) {
                    val next = distance(e)
                    focusX = (e.getX(0) + e.getX(1)) / 2
                    focusY = (e.getY(0) + e.getY(1)) / 2
                    if (span > 1 && next > 1) state.scale(next / span, focusX, focusY)
                    span = next
                    schedule()
                } else if (!multi && !consumed) {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    if (!dragging && hypot(dx, dy) <= slop) return true
                    root.removeCallbacks(reset)
                    dragging = true
                    state.move(dx, dy)
                    lastX = e.x
                    lastY = e.y
                    schedule()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.pointerCount == 2) state.scale(1f, focusX, focusY, settle = true)
                span = 0f
                schedule()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                root.removeCallbacks(reset)
                if (e.actionMasked == MotionEvent.ACTION_UP && !consumed && !dragging) exit()
                else Log.i("AADisplay_Preview", "source=$source frame=${state.frame}")
            }
        }
        return true
    }

    private fun distance(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (!showing) return
        val target = surface.surfaceControl
        if (parent === target) return
        detach()
        if (runCatching { adapter.addMirror(surface) }.getOrDefault(false)) {
            parent = target
        } else {
            root.post { if (showing && parent == null) exit() }
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        Log.i("AADisplay_Preview", "buffer=${width}x$height frame=${viewport?.frame}")
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = detach()

    private fun detach() {
        parent?.let { adapter.removeMirror(it) }
        parent = null
    }
}
