package com.activebook.autoclick.app.core

import com.activebook.autoclick.app.domain.geometry.ScreenPoint
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGuardTest {

    /** A guard that only covers one small box; everything else is clear. */
    private class BoxGuard(private val left: Float, private val top: Float, private val right: Float, private val bottom: Float) : OverlayGuard {
        override fun overlaps(point: ScreenPoint): Boolean =
            point.x >= left && point.x <= right && point.y >= top && point.y <= bottom
    }

    private val from = ScreenPoint(540f, 1440f)
    private val to = ScreenPoint(540f, 480f)

    @Test
    fun `a clear path does not overlap`() {
        val guard = BoxGuard(900f, 0f, 1080f, 400f)
        assertFalse(guard.overlapsSwipe(from, to))
    }

    @Test
    fun `a bubble on an interior point of the path is caught`() {
        // The midpoint of the vertical swipe is (540, 960).
        val guard = BoxGuard(520f, 940f, 560f, 980f)
        assertTrue(guard.overlapsSwipe(from, to))
    }

    @Test
    fun `a bubble covering either end is caught`() {
        assertTrue(BoxGuard(530f, 1400f, 550f, 1500f).overlapsSwipe(from, to))
        assertTrue(BoxGuard(530f, 400f, 550f, 500f).overlapsSwipe(from, to))
    }

    @Test
    fun `a bubble that misses the sample points is not reported`() {
        // The default guard samples 5 points: 0 %, 25 %, 50 %, 75 %, 100 %. A tiny box between
        // two samples is deliberately not seen — the sampling is the documented precision.
        val guard = BoxGuard(530f, 1081f, 550f, 1090f)
        assertFalse(guard.overlapsSwipe(from, to))
    }

    @Test
    fun `the default guard samples exactly five points`() {
        var calls = 0
        val guard = object : OverlayGuard {
            override fun overlaps(point: ScreenPoint): Boolean {
                calls += 1
                return false
            }
        }
        assertFalse(guard.overlapsSwipe(from, to))
        assertTrue(calls == OverlayGuard.SWIPE_GUARD_SAMPLES)
    }
}