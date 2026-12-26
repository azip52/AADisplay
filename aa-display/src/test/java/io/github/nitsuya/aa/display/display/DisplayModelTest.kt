package io.github.nitsuya.aa.display.display

import org.junit.Assert.*
import org.junit.Test

class DisplayModelTest {
    private val source = RenderSize(1080, 540, 143)
    private val area = RectPx(0, 80, 1080, 2200)

    @Test fun mirrorRequiresAnAttachedPhoneAndADifferentSource() {
        assertTrue(canMirrorToPhone(22, 0, 0))
        assertFalse(canMirrorToPhone(22, 22, 22))
        assertFalse(canMirrorToPhone(22, 22, 0))
        assertFalse(canMirrorToPhone(22, 0, 22))
        assertFalse(canMirrorToPhone(22, 7, 7))
        assertFalse(canMirrorToPhone(22, null, 0))
        assertFalse(canMirrorToPhone(22, 0, null))
        assertFalse(canMirrorToPhone(0, 0, 0))
        assertFalse(canMirrorToPhone(-1, 0, 0))
    }

    @Test fun actualCarProfile() {
        assertEquals(source, RenderSize.choose(800, 400, 0, 1080, true))
        assertEquals(RenderSize(800, 400, 106), RenderSize.choose(800, 400, 0, 1080, false))
        assertEquals(216, RenderSize.choose(800, 400, 160, 1080, true).dpi)
        assertEquals(143, RenderSize.choose(800, 400, 50, 1080, true).dpi)
    }

    @Test fun neverDownscaleAndLimitCost() {
        assertEquals(RenderSize(1920, 720, 192), RenderSize.choose(1920, 720, 0, 1080, true))
        assertEquals(RenderSize(1200, 600, 159), RenderSize.choose(800, 400, 0, 2560, true))
        assertEquals(RenderSize(400, 800, 106), RenderSize.choose(400, 800, 0, 1080, true))
    }

    @Test fun appTouchIsLocalEvenWhenCropped() {
        for (r in listOf(RectPx(0, 0, 800, 400), RectPx(-410, 210, 1620, 810))) {
            for (p in listOf(0f, .5f, 1f)) for (q in listOf(0f, .5f, 1f)) {
                assertEquals(source.width * p, r.sourceX(r.width * p, source), .01f)
                assertEquals(source.height * q, r.sourceY(r.height * q, source), .01f)
            }
        }
    }

    @Test fun fitDragZoomResetAndSnap() {
        val v = Viewport(source, area, 156)
        val start = v.frame
        assertEquals(1080, start.width)
        assertEquals(540, start.height)
        v.move(0f, 48f)
        assertEquals(start.top + 48, v.frame.top)
        v.scale(1.025f, 540f, 820f, true)
        assertEquals(1f, v.zoom, .001f)
        v.scale(2f, 540f, 820f)
        v.move(-5000f, -5000f)
        assertTrue(v.frame.right in 1..area.width)
        assertTrue(v.frame.bottom <= area.bottom)
        v.move(5000f, 5000f)
        assertTrue(v.frame.left in 0 until area.width)
        assertTrue(v.frame.top in area.top until area.bottom)
        v.reset()
        assertEquals(start, v.frame)
    }

    @Test fun ultraWideAndPortrait() {
        val v = Viewport(RenderSize(1920, 720, 192), area, 156)
        assertEquals(1080, v.frame.width)
        v.scale(1f / v.fit, 540f, 900f, true)
        assertEquals(1920, v.frame.width)
        val tall = Viewport(RenderSize(720, 1920, 192), area, 156)
        tall.scale(2.5f, 540f, 900f)
        tall.move(0f, -10000f)
        assertEquals(area.bottom, tall.frame.bottom)
        tall.move(0f, 10000f)
        assertTrue(tall.frame.top >= area.top + 156)
    }

    @Test fun homeFollowsVisibleFrameWithoutChangingPhoneScale() {
        val v = Viewport(source, area, 156, homeSize = 144, homeGap = 30)
        val initial = v.frame
        assertEquals(RectPx(0, 690, 1080, 540), initial)
        assertEquals(RectPx(468, 1260, 144, 144), v.homeBounds(initial))
        v.move(-320f, 120f)
        assertEquals(RectPx(308, 1380, 144, 144), v.homeBounds(v.frame))
        v.scale(1.6f, 540f, 860f)
        for (dx in listOf(-10000f, 20000f)) {
            v.move(dx, 10000f)
            val button = v.homeBounds(v.frame)
            assertTrue(button.left >= area.left && button.right <= area.right)
            assertEquals(v.frame.bottom + 30, button.top)
            assertEquals(area.bottom, button.bottom)
        }
        v.reset()
        assertEquals(initial, v.frame)
    }

    @Test fun tallPreviewFitsHomeAndCanPanToItAfterZoom() {
        val bounds = RectPx(36, 72, 920, 1420)
        val v = Viewport(RenderSize(720, 1920, 192), bounds, 156, 144, 30)
        assertEquals(bounds.top + 156, v.frame.top)
        assertEquals(bounds.bottom, v.homeBounds(v.frame).bottom)
        v.scale(2f, 480f, 650f)
        v.move(0f, -10000f)
        assertEquals(bounds.bottom, v.homeBounds(v.frame).bottom)
        v.move(0f, 10000f)
        assertEquals(bounds.top + 156, v.frame.top)
    }

    @Test fun delayedSurfaceAndFragmentCallbacks() {
        val lease = OutputLease()
        assertTrue(lease.offer(10, 11))
        assertTrue(lease.offer(10, 12))
        assertFalse(lease.detach(10, 11))
        assertFalse(lease.accepts(11))
        assertTrue(lease.accepts(12))
        assertTrue(lease.offer(20, 21))
        assertFalse(lease.offer(10, 22))
        assertFalse(lease.retire(10))
        assertTrue(lease.detach(20, 21))
        assertFalse(lease.accepts(21))
        assertTrue(lease.offer(20, 23))
        assertTrue(lease.retire(20))
        assertFalse(lease.retire(20))
        assertFalse(lease.offer(20, 24))
        assertTrue(lease.offer(30, 31))
    }

    @Test fun monotonicDeadline() {
        assertEquals(0, remainingSeconds(5000, 5001))
        assertEquals(0, remainingSeconds(5000, 5000))
        assertEquals(1, remainingSeconds(5000, 4999))
        assertEquals(1, remainingSeconds(5000, 4000))
        assertEquals(5, remainingSeconds(5000, 0))
    }
}
