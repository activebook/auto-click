package com.activebook.autoclick.app.domain.geometry

import com.activebook.autoclick.app.domain.model.ScrollDirection

/** One straight-line swipe in screen pixels: the finger travels from [from] to [to]. */
data class Swipe(val from: ScreenPoint, val to: ScreenPoint)

/**
 * Turns a [ScrollDirection] into the swipe that makes the page move that way.
 *
 * One scroll = one straight swipe through the centre of the usable area, spanning the central
 * 50 % of the usable dimension (75 % → 25 %). It stays at least 25 % clear of every screen edge,
 * so it can never pull the status-bar shade or trip the gesture-navigation home/back edges, and it
 * is long enough to read as a decisive scroll rather than a drag.
 *
 * Pure math on purpose: independent of android.graphics and re-resolved from live metrics on every
 * tick, so rotation and split-screen behave exactly like a cell target does.
 */
object ScrollGeometry {

    /** One swipe takes 350 ms: long enough to read as a scroll, not a flick. */
    const val SWIPE_DURATION_MS = 350L

    /** The swipe covers the central half of the usable dimension. */
    const val SPAN_FRACTION = 0.5f

    fun swipeFor(direction: ScrollDirection, area: ScreenRect): Swipe {
        val centerX = area.center.x
        val centerY = area.center.y
        val halfWidth = area.width * SPAN_FRACTION / 2f
        val halfHeight = area.height * SPAN_FRACTION / 2f
        return when (direction) {
            // Arrow = the way the page moves; the finger travels the opposite way.
            ScrollDirection.DOWN -> Swipe(
                from = ScreenPoint(centerX, centerY + halfHeight),
                to = ScreenPoint(centerX, centerY - halfHeight),
            )
            ScrollDirection.UP -> Swipe(
                from = ScreenPoint(centerX, centerY - halfHeight),
                to = ScreenPoint(centerX, centerY + halfHeight),
            )
            ScrollDirection.RIGHT -> Swipe(
                from = ScreenPoint(centerX + halfWidth, centerY),
                to = ScreenPoint(centerX - halfWidth, centerY),
            )
            ScrollDirection.LEFT -> Swipe(
                from = ScreenPoint(centerX - halfWidth, centerY),
                to = ScreenPoint(centerX + halfWidth, centerY),
            )
        }
    }
}