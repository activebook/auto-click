package com.activebook.autoclick.app.core

import com.activebook.autoclick.app.domain.geometry.ScreenPoint
import com.activebook.autoclick.app.domain.geometry.ScreenRect
import com.activebook.autoclick.app.domain.model.TapResult

/** Repeating timer. One instance per run session; [stop] must be idempotent. */
interface Ticker {
    fun start()
    fun stop()
}

/** The single capability AutoClick needs from the accessibility service. */
interface ClickSink {
    val isConnected: Boolean

    /**
     * Requests one tap. Implementations must never block the caller: the result is
     * delivered through [onResult] exactly once, on the main thread.
     *
     * @return false when the request could not even be queued.
     */
    fun tap(x: Float, y: Float, durationMs: Long, onResult: (TapResult) -> Unit): Boolean

    /**
     * Requests one straight swipe from ([fromX], [fromY]) to ([toX], [toY]) over [durationMs].
     * Same contract as [tap]: never blocks the caller, reports the result through [onResult]
     * exactly once on the main thread, and returns false when the request could not be queued.
     */
    fun swipe(
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        durationMs: Long,
        onResult: (TapResult) -> Unit,
    ): Boolean
}

/** Supplies the current usable screen area (display minus system bars), in screen pixels. */
interface DisplayProvider {
    fun usableArea(): ScreenRect

    /**
     * Area for placing the floating controls: same vertical insets as [usableArea] (status /
     * navigation bars) but the *full* display width, ignoring left/right cutout or bar insets.
     * Tap targets stay inside [usableArea]; the hand/panel may hug the physical edge so they
     * don't waste space on curved-edge or gesture-bar insets. Defaults to [usableArea].
     */
    fun overlayArea(): ScreenRect = usableArea()
}

/**
 * Lets the engine know whether its own floating bubble sits on top of the tap target.
 *
 * Tap mode only: a tap is aimed at a point, and injecting a touch into our own touchable bubble
 * would consume it silently. A scroll is a swipe through the centre of the screen and is never
 * checked against the hand — the hand's position does not matter for scrolling.
 */
interface OverlayGuard {
    fun overlaps(point: ScreenPoint): Boolean
}
