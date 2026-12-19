package com.activebook.autoclick.app.core

import com.activebook.autoclick.app.domain.geometry.ScrollGeometry
import com.activebook.autoclick.app.domain.geometry.ScreenPoint
import com.activebook.autoclick.app.domain.geometry.Swipe
import com.activebook.autoclick.app.domain.model.ClickerAction
import com.activebook.autoclick.app.domain.model.ClickerConfig
import com.activebook.autoclick.app.domain.model.ClickerState
import com.activebook.autoclick.app.domain.model.FailureReason
import com.activebook.autoclick.app.domain.model.ScrollDirection
import com.activebook.autoclick.app.domain.model.TapTarget
import com.activebook.autoclick.app.domain.model.TapOutcome
import com.activebook.autoclick.app.domain.model.TapResult
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns the action loop: who is running, what each repeat does (a tap at a target, or a swipe
 * scroll in a direction), at what interval, and what happened last.
 *
 * Concurrency model
 * - Start/stop/pause/resume/apply-config are called from the main thread (UI, notification,
 *   service callbacks) and serialise on [lock].
 * - Ticks arrive on the ticker's own thread; they take [lock] only to read the session and to
 *   publish a state change, never while calling into the accessibility layer.
 * - Every session gets a monotonically increasing [sessionGeneration], and every ticker instance
 *   gets its own [tickerGeneration]. Late gesture callbacks check only [sessionGeneration], so
 *   rebuilding the ticker on a mid-run interval change never drops an in-flight gesture, while a
 *   callback arriving after Stop/Pause/Finish can never resurrect a Running state.
 */
class ClickerCoordinator(
    private val configProvider: () -> ClickerConfig,
    private val displayProvider: DisplayProvider,
    private val sinkProvider: () -> ClickSink?,
    private val tickerFactory: (intervalMs: Long, onTick: () -> Unit) -> Ticker,
    private val clock: () -> Long,
) {

    private val lock = Any()

    private val _state = MutableStateFlow<ClickerState>(ClickerState.Idle)
    val state: StateFlow<ClickerState> = _state.asStateFlow()

    private val _tapEvents = MutableSharedFlow<ScreenPoint>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /**
     * Emitted once per delivered action: the exact point that was tapped, or — in scroll mode —
     * where the swipe started. Drives the bubble's countdown ring and the flash marker.
     */
    val tapEvents: SharedFlow<ScreenPoint> = _tapEvents.asSharedFlow()

    private var ticker: Ticker? = null
    private var sessionGeneration = 0L
    private var tickerGeneration = 0L
    /**
     * Frozen at Start, re-resolved against the live screen area on every tick. Cells and exact
     * points therefore travel through the identical resolver, guard checks included.
     */
    private var sessionTarget: TapTarget = TapTarget.CenterCell
    /** Frozen at Start: a live run never switches between tapping and scrolling. */
    private var sessionAction: ClickerAction = ClickerAction.TAP
    /** Re-resolved on every tick; [applyConfig] may change it mid-run, taking effect next tick. */
    private var sessionDirection: ScrollDirection = ClickerConfig.DEFAULT_SCROLL_DIRECTION
    private var sessionIntervalMs = ClickerConfig.DEFAULT_INTERVAL_MS
    private var sessionBudget = ClickerConfig.DEFAULT_STOP_AFTER_TAPS
    private var startedAtUptime = 0L
    private var paused = false
    private var lastOutcome = TapOutcome.NONE
    private var lastTapAtUptime: Long? = null

    private val inFlight = AtomicBoolean(false)
    private val tapCount = AtomicLong(0)
    private val skippedTicks = AtomicLong(0)

    @Volatile
    private var guard: OverlayGuard? = null

    fun setGuard(overlayGuard: OverlayGuard?) {
        guard = overlayGuard
    }

    /**
     * Starts a run. Preconditions are validated up front so that a refusal always carries a
     * reason the UI can explain, instead of failing silently on the first tick.
     */
    fun start() {
        synchronized(lock) {
            if (ticker != null || paused) return

            val sink = sinkProvider()
            if (sink == null || !sink.isConnected) {
                failLocked(FailureReason.NO_ACCESSIBILITY)
                return
            }

            val config = configProvider()
            val area = displayProvider.usableArea()
            if (area.isEmpty) {
                failLocked(FailureReason.DISPLAY_UNAVAILABLE)
                return
            }

            // Only a tap can be swallowed by our own bubble. A scroll is a swipe through the
            // centre of the screen, so where the floating hand sits does not matter.
            if (!config.isScrolling) {
                val target = config.target.resolveIn(area)
                val overlay = guard
                if (overlay != null && overlay.overlaps(target)) {
                    failLocked(FailureReason.TARGET_COVERED_BY_BUBBLE)
                    return
                }
            }

            sessionGeneration += 1
            tickerGeneration += 1
            val activeSession = sessionGeneration
            val activeTicker = tickerGeneration
            sessionTarget = config.target
            sessionAction = config.action
            sessionDirection = config.scrollDirection
            sessionIntervalMs = config.intervalMs
            sessionBudget = config.stopAfterTaps
            startedAtUptime = clock()
            paused = false
            lastOutcome = TapOutcome.NONE
            lastTapAtUptime = null
            tapCount.set(0)
            skippedTicks.set(0)
            inFlight.set(false)

            val newTicker = tickerFactory(sessionIntervalMs) { onTick(activeTicker, activeSession) }
            ticker = newTicker
            _state.value = ClickerState.Running(
                action = sessionAction,
                startedAtUptime = startedAtUptime,
                tapCount = 0,
                skippedTicks = 0,
                lastOutcome = TapOutcome.NONE,
                lastTapAtUptime = null,
                paused = false,
            )
            newTicker.start()
        }
    }

    /** Stops immediately. No tap can be delivered afterwards. */
    fun stop() {
        synchronized(lock) {
            val oldTicker = ticker
            ticker = null
            sessionGeneration += 1
            tickerGeneration += 1
            paused = false
            inFlight.set(false)
            oldTicker?.stop()
            _state.value = ClickerState.Idle
        }
    }

    /** Pauses a running session without losing its counters (used when the screen turns off). */
    fun pause() {
        synchronized(lock) {
            val oldTicker = ticker ?: return
            ticker = null
            sessionGeneration += 1
            tickerGeneration += 1
            inFlight.set(false)
            paused = true
            oldTicker.stop()
            publishRunningLocked()
        }
    }

    /** Resumes a paused session, re-validating the sink so a revoked permission stops cleanly. */
    fun resume() {
        synchronized(lock) {
            if (!paused) return
            val sink = sinkProvider()
            if (sink == null || !sink.isConnected) {
                failLocked(FailureReason.NO_ACCESSIBILITY)
                return
            }
            paused = false
            sessionGeneration += 1
            tickerGeneration += 1
            val activeSession = sessionGeneration
            val activeTicker = tickerGeneration
            inFlight.set(false)
            val newTicker = tickerFactory(sessionIntervalMs) { onTick(activeTicker, activeSession) }
            ticker = newTicker
            publishRunningLocked()
            newTicker.start()
        }
    }

    /**
     * Applies new settings to a live session. Changing the interval rebuilds the ticker (which
     * re-anchors, so the new period takes effect on the next tick); changing the target — a cell,
     * an exact point, or the scroll direction — is picked up by the next tick automatically.
     * [ClickerConfig.action] is **never** changed under a running session: the action is chosen
     * while idle and frozen at Start. Counters are preserved.
     */
    fun applyConfig(config: ClickerConfig) {
        synchronized(lock) {
            val newTarget = config.target
            if (ticker == null) {
                // Not running (or paused): the next start() uses the latest config anyway.
                sessionTarget = newTarget
                sessionAction = config.action
                sessionDirection = config.scrollDirection
                sessionIntervalMs = config.intervalMs
                sessionBudget = config.stopAfterTaps
                if (paused && sessionBudget > 0 && tapCount.get() >= sessionBudget.toLong()) {
                    finishLocked()
                }
                return
            }
            sessionBudget = config.stopAfterTaps
            // Lowering the budget under a session that already spent it ends the session now,
            // rather than delivering one more action the user just said they did not want.
            if (sessionBudget > 0 && tapCount.get() >= sessionBudget.toLong()) {
                finishLocked()
                return
            }

            // Retargeting needs no new ticker: the next tick resolves the new target itself,
            // whether it moved a cell, moved to an exact pixel, or turned to a new direction.
            // The action itself stays frozen: a live run cannot turn from tapping to scrolling.
            sessionTarget = newTarget
            sessionDirection = config.scrollDirection
            if (config.intervalMs == sessionIntervalMs) {
                return
            }

            sessionIntervalMs = config.intervalMs

            val previousTicker = ticker
            // Bump only tickerGeneration: an already-dispatched gesture belongs to the same
            // sessionGeneration and must finish counting against the budget without overlap.
            tickerGeneration += 1
            val activeSession = sessionGeneration
            val activeTicker = tickerGeneration
            val newTicker = tickerFactory(sessionIntervalMs) { onTick(activeTicker, activeSession) }
            ticker = newTicker
            previousTicker?.stop()
            publishRunningLocked()
            newTicker.start()
        }
    }

    /** Called when the accessibility service attaches or detaches. */
    fun onSinkChanged() {
        synchronized(lock) {
            val sink = sinkProvider()
            if (sink != null && sink.isConnected) {
                // A service that has just attached proves the earlier "disconnected" is over. The
                // error is deliberately sticky while the sink is gone, but it must not outlive the
                // condition it describes: a stale banner on top of a working permission is the
                // worst of both worlds.
                val current = _state.value
                if (current is ClickerState.Error && current.reason == FailureReason.SERVICE_DISCONNECTED) {
                    _state.value = ClickerState.Idle
                }
                return
            }
            if (ticker != null || paused) failLocked(FailureReason.SERVICE_DISCONNECTED)
        }
    }

    /**
     * Reports an external precondition failure (for example the overlay window could not be
     * created) so the UI shows the same error channel as engine failures.
     */
    fun reportFailure(reason: FailureReason, detail: String? = null) {
        synchronized(lock) {
            failLocked(reason, detail)
        }
    }

    /** Dismisses a terminal error so the UI returns to Idle after the user fixes the cause. */
    fun acknowledgeError() {
        synchronized(lock) {
            if (_state.value is ClickerState.Error) {
                _state.value = ClickerState.Idle
            }
        }
    }

    private fun onTick(expectedTicker: Long, expectedSession: Long) {
        val sink = sinkProvider()
        if (sink == null || !sink.isConnected) {
            synchronized(lock) {
                if (expectedTicker == tickerGeneration && expectedSession == sessionGeneration) {
                    failLocked(FailureReason.SERVICE_DISCONNECTED)
                }
            }
            return
        }

        var plan: GesturePlan? = null
        synchronized(lock) {
            if (expectedTicker != tickerGeneration || expectedSession != sessionGeneration) return

            val area = displayProvider.usableArea()
            if (area.isEmpty) {
                failLocked(FailureReason.DISPLAY_UNAVAILABLE)
                return
            }

            // The bubble guard applies to taps only: a scroll ignores the floating hand.
            val gesture = if (sessionAction == ClickerAction.SCROLL) {
                GesturePlan.Slide(ScrollGeometry.swipeFor(sessionDirection, area))
            } else {
                val point = sessionTarget.resolveIn(area)
                val overlay = guard
                if (overlay != null && overlay.overlaps(point)) {
                    skippedTicks.incrementAndGet()
                    lastOutcome = TapOutcome.SKIPPED_BY_BUBBLE
                    publishRunningLocked()
                    return
                }
                GesturePlan.Press(point)
            }

            if (!inFlight.compareAndSet(false, true)) {
                skippedTicks.incrementAndGet()
                lastOutcome = TapOutcome.SKIPPED_IN_FLIGHT
                publishRunningLocked()
                return
            }
            plan = gesture
        }

        val gesture = plan ?: return
        val accepted = try {
            when (gesture) {
                is GesturePlan.Press -> sink.tap(gesture.point.x, gesture.point.y, TAP_DURATION_MS) { result ->
                    onTapResult(expectedSession, gesture.point, result)
                }
                is GesturePlan.Slide -> sink.swipe(
                    gesture.swipe.from.x,
                    gesture.swipe.from.y,
                    gesture.swipe.to.x,
                    gesture.swipe.to.y,
                    ScrollGeometry.SWIPE_DURATION_MS,
                ) { result ->
                    // The flash ring marks where the swipe began (DESIGN §8.3).
                    onTapResult(expectedSession, gesture.swipe.from, result)
                }
            }
        } catch (error: RuntimeException) {
            false
        }

        if (!accepted) {
            synchronized(lock) {
                if (expectedSession == sessionGeneration) {
                    inFlight.set(false)
                    skippedTicks.incrementAndGet()
                    lastOutcome = TapOutcome.SKIPPED_IN_FLIGHT
                    publishRunningLocked()
                }
            }
        }
    }

    /**
     * Arrives on the main thread from the accessibility gesture callback. [point] is the tap point,
     * or the swipe's start point in scroll mode.
     */
    private fun onTapResult(expectedSession: Long, point: ScreenPoint, result: TapResult) {
        synchronized(lock) {
            // A stale callback must not clear the in-flight flag of the *new* session.
            if (expectedSession != sessionGeneration) return
            inFlight.set(false)

            when (result) {
                TapResult.DELIVERED -> {
                    tapCount.incrementAndGet()
                    lastOutcome = TapOutcome.DELIVERED
                    lastTapAtUptime = clock()
                    _tapEvents.tryEmit(point)
                    // The budget counts *delivered* actions (taps or scrolls), not ticks: a skipped
                    // tick must not push the finish line, or the run would end short of the ask.
                    if (sessionBudget > 0 && tapCount.get() >= sessionBudget.toLong()) {
                        finishLocked()
                    } else {
                        publishRunningLocked()
                    }
                }

                TapResult.CANCELLED -> {
                    skippedTicks.incrementAndGet()
                    lastOutcome = TapOutcome.CANCELLED
                    publishRunningLocked()
                }
            }
        }
    }

    /** Ends a session because it reached its action budget. The counters survive in [ClickerState.Finished]. */
    private fun finishLocked() {
        val oldTicker = ticker
        ticker = null
        sessionGeneration += 1
        tickerGeneration += 1
        paused = false
        inFlight.set(false)
        oldTicker?.stop()
        _state.value = ClickerState.Finished(
            action = sessionAction,
            tapCount = tapCount.get(),
            skippedTicks = skippedTicks.get(),
        )
    }

    private fun failLocked(reason: FailureReason, detail: String? = null) {
        val oldTicker = ticker
        ticker = null
        sessionGeneration += 1
        tickerGeneration += 1
        paused = false
        inFlight.set(false)
        oldTicker?.stop()
        _state.value = ClickerState.Error(reason = reason, detail = detail)
    }

    /** Publishes counters onto the existing Running state; never revives a stopped session. */
    private fun publishRunningLocked() {
        val current = _state.value
        if (current !is ClickerState.Running) return
        _state.value = current.copy(
            tapCount = tapCount.get(),
            skippedTicks = skippedTicks.get(),
            lastOutcome = lastOutcome,
            lastTapAtUptime = lastTapAtUptime,
            paused = paused,
        )
    }

    /** What one tick resolved to: a tap point, or a swipe segment. */
    private sealed interface GesturePlan {
        data class Press(val point: ScreenPoint) : GesturePlan
        data class Slide(val swipe: Swipe) : GesturePlan
    }

    companion object {
        /** Long enough to be a real tap, short enough not to be read as a long press. */
        const val TAP_DURATION_MS = 55L
    }
}
