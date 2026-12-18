package com.activebook.autoclick.app.service.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import com.activebook.autoclick.app.core.ClickSink
import com.activebook.autoclick.app.domain.model.TapResult
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin adapter between [com.activebook.autoclick.app.core.ClickerCoordinator] and the
 * accessibility gesture API. It does exactly one thing: inject one gesture (a tap or a swipe),
 * report one result.
 *
 * All work happens on the main thread, because [AccessibilityService.dispatchGesture] and its
 * callback are main-thread APIs.
 */
class AccessibilityClickSink(service: AccessibilityService) : ClickSink {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var serviceReference: AccessibilityService? = service

    override val isConnected: Boolean
        get() = serviceReference != null

    fun disconnect() {
        serviceReference = null
    }

    override fun tap(
        x: Float,
        y: Float,
        durationMs: Long,
        onResult: (TapResult) -> Unit,
    ): Boolean {
        val service = serviceReference ?: return false
        mainHandler.post {
            if (!isValidPoint(x, y)) {
                onResult(TapResult.CANCELLED)
                return@post
            }
            // A stationary path is a press-and-hold for `durationMs`: a tap, not a long press.
            val path = Path().apply { moveTo(x, y) }
            dispatch(service, path, durationMs, onResult)
        }
        return true
    }

    override fun swipe(
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        durationMs: Long,
        onResult: (TapResult) -> Unit,
    ): Boolean {
        val service = serviceReference ?: return false
        mainHandler.post {
            if (!isValidPoint(fromX, fromY) || !isValidPoint(toX, toY)) {
                onResult(TapResult.CANCELLED)
                return@post
            }
            // A moving path with one stroke is a linear swipe: the system interpolates the
            // pointer along it over `durationMs`, exactly like a finger drag.
            val path = Path().apply {
                moveTo(fromX, fromY)
                lineTo(toX, toY)
            }
            dispatch(service, path, durationMs, onResult)
        }
        return true
    }

    private fun dispatch(
        service: AccessibilityService,
        path: Path,
        durationMs: Long,
        onResult: (TapResult) -> Unit,
    ) {
        if (serviceReference !== service) {
            onResult(TapResult.CANCELLED)
            return
        }

        val reported = AtomicBoolean(false)
        fun report(result: TapResult) {
            if (reported.compareAndSet(false, true)) onResult(result)
        }

        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                report(TapResult.DELIVERED)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                report(TapResult.CANCELLED)
            }
        }

        val accepted = try {
            val stroke = GestureDescription.StrokeDescription(
                path,
                0L,
                durationMs.coerceIn(MIN_STROKE_MS, MAX_STROKE_MS),
            )
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            service.dispatchGesture(gesture, callback, mainHandler)
        } catch (error: RuntimeException) {
            false
        }

        // dispatchGesture returns false when another gesture is still in progress.
        if (!accepted) report(TapResult.CANCELLED)
    }

    private fun isValidPoint(x: Float, y: Float): Boolean =
        x.isFinite() && y.isFinite() && x >= 0f && y >= 0f

    private companion object {
        const val MIN_STROKE_MS = 20L
        const val MAX_STROKE_MS = 60_000L
    }
}