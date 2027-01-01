package com.activebook.autoclick.app.service.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.activebook.autoclick.app.core.ClickerCoordinator
import com.activebook.autoclick.app.core.DisplayProvider
import com.activebook.autoclick.app.core.OverlayGuard
import com.activebook.autoclick.app.data.ClickerConfigRepository
import com.activebook.autoclick.app.domain.geometry.ScreenPoint
import com.activebook.autoclick.app.domain.geometry.ScreenRect
import com.activebook.autoclick.app.domain.model.ClickerAction
import com.activebook.autoclick.app.domain.model.ClickerConfig
import com.activebook.autoclick.app.domain.model.ClickerState
import com.activebook.autoclick.app.domain.model.TargetMode
import com.activebook.autoclick.app.ui.overlay.PanelMode
import com.activebook.autoclick.app.ui.theme.AutoClickTheme
import com.activebook.autoclick.app.ui.failureMessage
import com.activebook.autoclick.app.ui.overlay.BubbleContent
import com.activebook.autoclick.app.ui.overlay.HidePopover
import com.activebook.autoclick.app.ui.overlay.PanelContent
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Owns the three overlay windows (bubble, panel, crosshair) and implements [OverlayGuard], the
 * engine's view of "does my own bubble sit on top of the target?".
 *
 * Window discipline
 * - Uses `TYPE_ACCESSIBILITY_OVERLAY` when hosted by the connected
 *   `AutoClickAccessibilityService` (so overlays appear immediately even over Settings screens that
 *   force-hide non-system overlays), falling back to `TYPE_APPLICATION_OVERLAY` otherwise.
 * - bubble: 40dp, `FLAG_NOT_FOCUSABLE` (never steals IME or back), draggable, snaps to an edge.
 * - panel: separate window, created only while expanded, `WRAP_CONTENT` both ways
 *   (controls ≈ 136 dp wide with no tray, settings 200 dp), kept alive briefly for the
 *   collapse animation.
 * - crosshair: `FLAG_NOT_TOUCHABLE`, invisible until a tap lands.
 *
 * Every WindowManager call happens on the main thread. The guard reads cached screen bounds
 * (updated on a frame callback) so the engine can ask from its ticker thread safely.
 */
class OverlayController(
    private val context: Context,
    private val windowType: Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    private val coordinator: ClickerCoordinator,
    private val configFlow: StateFlow<ClickerConfig>,
    private val repository: ClickerConfigRepository,
    private val displayProvider: DisplayProvider,
    private val scope: CoroutineScope,
    private val onStartTapping: () -> Unit,
    private val onStopTapping: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onHideHand: () -> Unit,
    private val onEditConfig: ((ClickerConfig) -> ClickerConfig) -> Unit,
    private val onSaveBubblePosition: (Int, Int) -> Unit,
) : OverlayGuard {

    private val windowManager: WindowManager =
        requireNotNull(context.getSystemService(WindowManager::class.java)) {
            "WindowManager unavailable"
        }

    private val density = context.resources.displayMetrics.density
    private val bubbleSizePx = (40 * density).toInt()
    private val controlsEstimateWidthPx = (136 * density).toInt()
    private val controlsEstimateHeightPx = (40 * density).toInt()
    private val settingsWidthPx = (200 * density).toInt()
    private val settingsEstimateHeightPx = (300 * density).toInt()
    private val crosshairSizePx = (30 * density).toInt()
    private val hidePopoverSizePx = (44 * density).toInt()
    private val edgeMarginPx = (4 * density).toInt()
    private val gapPx = (8 * density).toInt()

    private var bubbleView: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleOwner: OverlayLifecycleOwner? = null

    private var panelView: ComposeView? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelOwner: OverlayLifecycleOwner? = null
    private var panelExpanded = false

    private var crosshairView: CrosshairView? = null
    private var crosshairParams: WindowManager.LayoutParams? = null

    // Long-press hide popover: a full-screen transparent scrim catches "tap anywhere else",
    // with a small eye-off card above it. While open the guard skips every tick (the scrim would
    // otherwise swallow dispatched taps), so an open menu never taps into itself.
    private var hideScrimView: View? = null
    private var hidePopoverView: ComposeView? = null
    private var hidePopoverOwner: OverlayLifecycleOwner? = null

    @Volatile
    private var hideMenuOpen = false

    @Volatile
    private var bubbleBounds: ScreenRect? = null

    @Volatile
    private var panelBounds: ScreenRect? = null

    /** Window origin and pointer position at ACTION_DOWN, both in screen px. */
    private var dragAnchorWindowX = 0
    private var dragAnchorWindowY = 0
    private var dragDownScreenX = 0f
    private var dragDownScreenY = 0f

    private val panelModeState = mutableStateOf<PanelMode>(PanelMode.CONTROLS)
    private val panelClosingState = mutableStateOf(false)

    /** True between a layout-driven reposition and the next traversal; skips drawing the stale frame. */
    private var panelRepositionPending = false

    private val panelPreDrawListener = ViewTreeObserver.OnPreDrawListener {
        if (!panelRepositionPending) return@OnPreDrawListener true
        panelRepositionPending = false
        false
    }

    /**
     * Re-centres (and re-anchors horizontally) whenever the open panel's measured size changes,
     * e.g. on initial attach or when switching Tap/Scroll or showing an error line. The window stays
     * `WRAP_CONTENT` both ways so dynamic resizes are never clipped; when `(x, y)` shifts,
     * [panelPreDrawListener] skips drawing the stale frame until the reposition traversal settles.
     */
    private val panelLayoutListener = View.OnLayoutChangeListener { view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
        if (!panelExpanded || panelView !== view || panelClosingState.value) return@OnLayoutChangeListener
        if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
            val params = panelParams ?: return@OnLayoutChangeListener
            val width = (right - left).takeIf { it > 0 } ?: return@OnLayoutChangeListener
            val height = (bottom - top).takeIf { it > 0 } ?: return@OnLayoutChangeListener
            val (x, y) = panelPosition(width, height)
            if (params.x != x || params.y != y) {
                params.x = x
                params.y = y
                panelRepositionPending = true
                runCatching { windowManager.updateViewLayout(view, params) }
                view.post { if (panelView === view) updateBoundsNow() }
            }
            updateBoundsNow()
        }
    }

    private val configState = mutableStateOf<ClickerConfig>(ClickerConfig.Default)

    /** Throttles panel relayout during a drag; see [dragBubbleTo]. */
    private var lastPanelRefreshAt = 0L

    private var observing = false
    private var boundsUpdateScheduled = false
    private var snapAnimator: ValueAnimator? = null
    private var observeJobs: List<Job> = emptyList()
    private var restorePositionJob: Job? = null
    private var userMovedBubble = false

    private val runningState = mutableStateOf(false)
    private val activeActionState = mutableStateOf(ClickerAction.TAP)
    private val pausedState = mutableStateOf(false)
    private val finishedState = mutableStateOf(false)
    private val errorLineState = mutableStateOf<String?>(null)

    /** Increments on every delivered tap; the bubble's countdown ring restarts on each change. */
    private val tapCountState = mutableLongStateOf(0L)

    val isShowing: Boolean get() = bubbleView != null

    // ---------------------------------------------------------------- lifecycle

    fun show() {
        if (bubbleView != null) return
        val area = displayProvider.overlayArea()
        if (area.isEmpty) return

        userMovedBubble = false
        val defaultX = (area.right - bubbleSizePx - edgeMarginPx).toInt()
        val defaultY = (area.top + area.height * 0.35f).toInt()
        createBubble(defaultX, defaultY)
        observe()
        restoreSavedPosition()
    }

    fun hide() {
        snapAnimator?.cancel()
        snapAnimator = null
        restorePositionJob?.cancel()
        restorePositionJob = null
        observeJobs.forEach { it.cancel() }
        observeJobs = emptyList()
        observing = false
        dismissHidePopover()
        removePanelNow()
        removeCrosshair()
        bubbleView?.let { view -> runCatching { windowManager.removeView(view) } }
        bubbleView = null
        bubbleParams = null
        bubbleBounds = null
        panelBounds = null
        bubbleOwner?.onDestroy()
        bubbleOwner = null
    }

    fun onConfigurationChanged() {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val area = displayProvider.overlayArea()
        if (area.isEmpty) return

        snapAnimator?.cancel()
        snapAnimator = null
        dismissHidePopover()

        params.x = params.x.coerceIn(area.left.toInt(), max(area.left.toInt(), (area.right - bubbleSizePx).toInt()))
        params.y = params.y.coerceIn(area.top.toInt(), max(area.top.toInt(), (area.bottom - bubbleSizePx).toInt()))
        runCatching { windowManager.updateViewLayout(view, params) }
        if (panelExpanded) refreshPanelPlacement()
        if (coordinator.state.value is ClickerState.Running &&
            activeActionState.value == ClickerAction.TAP
        ) {
            val usable = displayProvider.usableArea()
            if (!usable.isEmpty) ensureCrosshair(configState.value.target.resolveIn(usable))
        }
        updateBoundsNow()
    }

    // ---------------------------------------------------------------- guard

    override fun overlaps(point: ScreenPoint): Boolean {
        // An open hide menu owns the whole screen via its scrim; never dispatch into it.
        if (hideMenuOpen) return true
        bubbleBounds?.let { if (it.contains(point)) return true }
        panelBounds?.let { if (it.contains(point)) return true }
        return false
    }

    fun updateBoundsNow() {
        bubbleBounds = bubbleView?.let { view ->
            screenBoundsOf(view) ?: bubbleParams?.let {
                ScreenRect(
                    left = it.x.toFloat(),
                    top = it.y.toFloat(),
                    right = (it.x + bubbleSizePx).toFloat(),
                    bottom = (it.y + bubbleSizePx).toFloat(),
                )
            }
        }
        panelBounds = panelView?.let { screenBoundsOf(it) }
    }

    // ---------------------------------------------------------------- bubble

    private fun createBubble(x: Int, y: Int) {
        val owner = OverlayLifecycleOwner().also { it.onCreate() }
        val view = composeView(owner) {
            AutoClickTheme {
                BubbleContent(
                    running = runningState.value,
                    paused = pausedState.value,
                    finished = finishedState.value,
                    scrolling = activeActionState.value == ClickerAction.SCROLL,
                    intervalMs = configState.value.intervalMs,
                    tapCount = tapCountState.longValue,
                    onDragStart = { screenX, screenY ->
                        // A fresh touch on the hand dismisses an open hide menu (the scrim would
                        // catch it anyway once the finger lifts, but a drag should clear it now).
                        dismissHidePopover()
                        snapAnimator?.cancel()
                        snapAnimator = null
                        dragDownScreenX = screenX
                        dragDownScreenY = screenY
                        dragAnchorWindowX = bubbleParams?.x ?: 0
                        dragAnchorWindowY = bubbleParams?.y ?: 0
                    },
                    onDrag = { screenX, screenY -> dragBubbleTo(screenX, screenY) },
                    onDragEnd = { endDragBubble() },
                    onTap = { onBubbleTap() },
                    onLongPress = { showHidePopover() },
                )
            }
        }

        val params = WindowManager.LayoutParams(
            bubbleSizePx,
            bubbleSizePx,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }

        windowManager.addView(view, params)
        bubbleView = view
        bubbleParams = params
        bubbleOwner = owner
        view.post { updateBoundsNow() }
    }

    /**
     * Moves the bubble by the pointer's displacement since ACTION_DOWN.
     *
     * [screenX]/[screenY] are absolute screen coordinates (MotionEvent.rawX/rawY). The window
     * origin captured at DOWN is the anchor, so the position never depends on where the window
     * happens to be at the moment of a move — no feedback loop, exactly 1:1 with the finger.
     */
    private fun dragBubbleTo(screenX: Float, screenY: Float) {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val area = displayProvider.overlayArea()
        if (area.isEmpty) return

        userMovedBubble = true

        val minX = area.left.toInt()
        val maxX = max(minX, (area.right - bubbleSizePx).toInt())
        val minY = area.top.toInt()
        val maxY = max(minY, (area.bottom - bubbleSizePx).toInt())

        val desiredX = (dragAnchorWindowX + (screenX - dragDownScreenX)).toInt()
        val desiredY = (dragAnchorWindowY + (screenY - dragDownScreenY)).toInt()

        params.x = desiredX.coerceIn(minX, maxX)
        params.y = desiredY.coerceIn(minY, maxY)
        runCatching { windowManager.updateViewLayout(view, params) }

        // Relayouting the panel on every pointer sample saturates the main thread and starves
        // the event stream (measured: a 516 px drag only reached 361 px). Follow the bubble at
        // a lower cadence while the finger is down; the final position is committed on touch up.
        if (panelExpanded) {
            val now = SystemClock.uptimeMillis()
            if (now - lastPanelRefreshAt >= PANEL_FOLLOW_INTERVAL_MS) {
                lastPanelRefreshAt = now
                refreshPanelPlacement()
            }
        }
        scheduleBoundsUpdate()
    }

    private fun endDragBubble() {
        if (panelExpanded) refreshPanelPlacement()
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val area = displayProvider.overlayArea()
        if (area.isEmpty) return

        val snapX = if (params.x + bubbleSizePx / 2f < area.center.x) {
            (area.left + edgeMarginPx).toInt()
        } else {
            (area.right - bubbleSizePx - edgeMarginPx).toInt()
        }

        snapAnimator?.cancel()
        snapAnimator = null

        val startX = params.x
        if (startX != snapX) {
            snapAnimator = ValueAnimator.ofInt(startX, snapX).apply {
                duration = 140L
                var cancelled = false
                addUpdateListener { animation ->
                    if (bubbleView !== view) return@addUpdateListener
                    params.x = animation.animatedValue as Int
                    runCatching { windowManager.updateViewLayout(view, params) }
                    if (panelExpanded) refreshPanelPlacement()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        if (snapAnimator === animation) snapAnimator = null
                        if (cancelled || bubbleView !== view) return
                        persistBubblePosition(params.x, params.y)
                        if (panelExpanded) refreshPanelPlacement()
                        updateBoundsNow()
                    }
                })
                start()
            }
        } else {
            persistBubblePosition(params.x, params.y)
            updateBoundsNow()
        }
    }

    private fun persistBubblePosition(x: Int, y: Int) {
        onSaveBubblePosition(x, y)
    }

    /**
     * Switches the panel between controls and the in-overlay settings sheet. Both layouts are
     * wrap-content windows, so the panel has to be re-anchored once the new height is measured.
     */
    private fun toggleSettingsPanel() {
        if (!panelExpanded || panelClosingState.value) return
        val next = if (panelModeState.value == PanelMode.SETTINGS) {
            PanelMode.CONTROLS
        } else {
            PanelMode.SETTINGS
        }
        showPanel(next)
    }

    private fun updateConfig(transform: (ClickerConfig) -> ClickerConfig) {
        onEditConfig(transform)
    }

    private fun onBubbleTap() {
        if (panelExpanded) collapsePanel() else expandPanel()
    }

    // ---------------------------------------------------------------- panel

    private fun expandPanel() {
        if (panelView != null) return
        showPanel(PanelMode.CONTROLS)
    }

    /**
     * Shows the panel window for [targetMode] using a `WRAP_CONTENT` window anchored with the
     * mode's estimated size before attach.
     *
     * `AbstractComposeView` defers composition until attached, so pre-attach `measure()` always
     * returns 0×0. Instead, the window stays `WRAP_CONTENT` both ways and starts at the estimated
     * `(x, y)` for [targetMode]; once Compose measures the real size, [panelLayoutListener]
     * updates `(x, y)` and [panelPreDrawListener] skips drawing the stale pre-reposition frame.
     */
    private fun showPanel(targetMode: PanelMode) {
        if (bubbleParams == null || bubbleView == null) return
        val area = displayProvider.overlayArea()
        if (area.isEmpty) return

        // Swap pages by replacing the window outright (no fold-out/in animation between pages).
        removePanelNow()
        panelModeState.value = targetMode
        panelClosingState.value = false

        val owner = OverlayLifecycleOwner().also { it.onCreate() }
        val view = composeView(owner) {
            AutoClickTheme {
                PanelContent(
                    mode = targetMode,
                    config = configState.value,
                    running = runningState.value,
                    activeAction = activeActionState.value,
                    errorText = errorLineState.value,
                    closing = panelClosingState.value,
                    onStartStop = {
                        if (runningState.value) {
                            onStopTapping()
                            // Stop means "I'm done" — fold the panel back to the hand exactly like
                            // Start does, instead of leaving an open window over the app. Stop
                            // always succeeds, so no grace period is needed.
                            collapsePanel()
                        } else {
                            onStartTapping()
                            // Get out of the way the moment tapping begins. The check runs one
                            // frame later so a refused start (bubble over the target, missing
                            // permission) keeps the panel open with its explanation visible.
                            val startedPanel = panelView
                            startedPanel?.postDelayed(
                                {
                                    // Fold only the panel this Start was pressed on. If the user
                                    // already closed it and opened a fresh one within the grace
                                    // period, that new panel must stay open.
                                    if (runningState.value && panelView === startedPanel) {
                                        collapsePanel()
                                    }
                                },
                                PANEL_AUTOMINIMIZE_DELAY_MS,
                            )
                        }
                    },
                    onToggleSettings = { toggleSettingsPanel() },
                    onCollapse = { collapsePanel() },
                    // Collapse first: the app is about to cover the screen, so leaving a panel
                    // floating on top of it (and of the app's own scroll view) helps nobody.
                    onOpenApp = {
                        collapsePanel()
                        onOpenApp()
                    },
                    // Any cell tap switches back to coarse aiming; switch back to Tap only when
                    // idle so a live scroll session cannot drift out of sync with persisted config.
                    onSelectCell = { index ->
                        updateConfig {
                            val running = coordinator.state.value is ClickerState.Running
                            it.copy(
                                cellIndex = index,
                                targetMode = TargetMode.CELL,
                                action = if (running) it.action else ClickerAction.TAP,
                            )
                        }
                    },
                    // The action is chosen while idle; a live run keeps the one it started with.
                    onActionSelected = { action ->
                        updateConfig {
                            if (coordinator.state.value is ClickerState.Running) it else it.copy(action = action)
                        }
                    },
                    onScrollDirection = { direction ->
                        updateConfig {
                            val running = coordinator.state.value is ClickerState.Running
                            it.copy(
                                scrollDirection = direction,
                                action = if (running) it.action else ClickerAction.SCROLL,
                            )
                        }
                    },
                    onIntervalChange = { deltaSeconds ->
                        updateConfig { config ->
                            ClickerConfig.ofSeconds(
                                cellIndex = config.cellIndex,
                                intervalSeconds = (config.intervalSeconds + deltaSeconds)
                                    .coerceIn(
                                        ClickerConfig.MIN_INTERVAL_SECONDS,
                                        ClickerConfig.MAX_INTERVAL_SECONDS,
                                    ),
                                stopAfterTaps = config.stopAfterTaps,
                                hapticOnTap = config.hapticOnTap,
                                flashOnTap = config.flashOnTap,
                                // The panel only edits the interval here; dropping the mode would
                                // silently reset an exact target back to the cell centre.
                                targetMode = config.targetMode,
                                point = config.point,
                                // Nor may it silently reset the action or its direction.
                                action = config.action,
                                scrollDirection = config.scrollDirection,
                            )
                        }
                    },
                )
            }
        }

        val (estW, estH) = estimatedPanelSize(targetMode)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val (x, y) = panelPosition(estW, estH)
            this.x = x
            this.y = y
        }

        try {
            windowManager.addView(view, params)
        } catch (error: RuntimeException) {
            // Window token rejected (service tearing down, permission revoked): stay collapsed
            // instead of crashing the whole service.
            owner.onDestroy()
            panelModeState.value = PanelMode.CONTROLS
            panelExpanded = false
            return
        }

        panelExpanded = true
        panelView = view
        panelParams = params
        panelOwner = owner
        panelRepositionPending = false
        view.addOnLayoutChangeListener(panelLayoutListener)
        view.viewTreeObserver.addOnPreDrawListener(panelPreDrawListener)
        updateBoundsNow()
    }

    /**
     * Animated dismiss: flips the panel into its closing state so the buttons (or the settings
     * card) fold back, then removes the window once the exit animation has finished. While
     * closing, further collapse requests are ignored and expandPanel stays blocked because
     * panelView is still set; the identity check keeps a stale callback from removing a newer
     * panel after an immediate remove (hide()).
     */
    private fun collapsePanel() {
        val view = panelView ?: return
        if (panelClosingState.value) return
        panelClosingState.value = true
        view.postDelayed({
            if (panelView === view) removePanelNow()
        }, PANEL_COLLAPSE_ANIM_MS)
    }

    /** Immediate teardown (hide(), page swap, or after the collapse animation). */
    private fun removePanelNow() {
        val view = panelView
        val owner = panelOwner
        panelView = null
        panelParams = null
        panelOwner = null
        panelExpanded = false
        panelBounds = null
        panelRepositionPending = false
        panelClosingState.value = false
        panelModeState.value = PanelMode.CONTROLS
        if (view != null) {
            view.removeOnLayoutChangeListener(panelLayoutListener)
            val vto = view.viewTreeObserver
            if (vto.isAlive) vto.removeOnPreDrawListener(panelPreDrawListener)
            view.animate().cancel()
            runCatching { windowManager.removeView(view) }
        }
        owner?.onDestroy()
    }

    private fun estimatedPanelSize(mode: PanelMode): Pair<Int, Int> = when (mode) {
        PanelMode.CONTROLS -> controlsEstimateWidthPx to controlsEstimateHeightPx
        PanelMode.SETTINGS -> settingsWidthPx to settingsEstimateHeightPx
    }

    /**
     * The single placement rule for the panel relative to the hand (see [PanelPlacement.position]).
     * Used with mode-estimated size before attach and with real measured size on layout changes
     * and drags.
     */
    private fun panelPosition(panelWidth: Int, panelHeight: Int): Pair<Int, Int> {
        val bubble = bubbleParams ?: return 0 to 0
        val bubbleRect = ScreenRect(
            left = bubble.x.toFloat(),
            top = bubble.y.toFloat(),
            right = (bubble.x + bubbleSizePx).toFloat(),
            bottom = (bubble.y + bubbleSizePx).toFloat(),
        )
        return PanelPlacement.position(
            bubble = bubbleRect,
            area = displayProvider.overlayArea(),
            panelWidth = panelWidth,
            panelHeight = panelHeight,
            gap = gapPx,
        )
    }

    private fun refreshPanelPlacement() {
        val view = panelView ?: return
        val params = panelParams ?: return
        if (panelClosingState.value) return
        val w = view.width.takeIf { it > 0 } ?: return
        val h = view.height.takeIf { it > 0 } ?: return
        val (x, y) = panelPosition(w, h)
        if (params.x != x || params.y != y) {
            params.x = x
            params.y = y
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    // ---------------------------------------------------------------- hide popover

    /**
     * Long-press on the hand raises a one-button popover (eye-off) over a full-screen scrim.
     * The eye hides the hand and stops the run; tapping anywhere else (the scrim) just dismisses.
     */
    private fun showHidePopover() {
        if (hidePopoverView != null) {
            dismissHidePopover()
            return
        }
        if (bubbleView == null) return
        collapsePanel()

        val scrim = View(context).apply {
            setBackgroundColor(0x00000000)
            setOnClickListener { dismissHidePopover() }
        }
        val scrimParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }

        val owner = OverlayLifecycleOwner().also { it.onCreate() }
        val popover = composeView(owner) {
            AutoClickTheme {
                HidePopover(
                    onHide = {
                        dismissHidePopover()
                        onHideHand()
                    },
                )
            }
        }
        val popoverParams = WindowManager.LayoutParams(
            hidePopoverSizePx,
            hidePopoverSizePx,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        computeHidePopoverPosition(popoverParams)

        // Scrim first, popover above it: outside taps land on the scrim, the eye stays clickable.
        val added = runCatching {
            windowManager.addView(scrim, scrimParams)
            windowManager.addView(popover, popoverParams)
        }.isSuccess
        if (!added) {
            runCatching { windowManager.removeView(scrim) }
            runCatching { windowManager.removeView(popover) }
            owner.onDestroy()
            return
        }
        hideScrimView = scrim
        hidePopoverView = popover
        hidePopoverOwner = owner
        hideMenuOpen = true
        popover.alpha = 0f
        popover.animate().alpha(1f).setDuration(120L).start()
    }

    private fun dismissHidePopover() {
        val popover = hidePopoverView
        val scrim = hideScrimView
        val owner = hidePopoverOwner
        hidePopoverView = null
        hideScrimView = null
        hidePopoverOwner = null
        hideMenuOpen = false
        popover?.animate()?.cancel()
        if (popover != null) runCatching { windowManager.removeView(popover) }
        if (scrim != null) runCatching { windowManager.removeView(scrim) }
        owner?.onDestroy()
    }

    private fun computeHidePopoverPosition(params: WindowManager.LayoutParams) {
        val bubble = bubbleParams ?: return
        val area = displayProvider.overlayArea()
        if (area.isEmpty) return
        val bubbleCenterX = bubble.x + bubbleSizePx / 2f
        val preferredX = if (bubbleCenterX < area.center.x) {
            bubble.x + bubbleSizePx + gapPx
        } else {
            bubble.x - hidePopoverSizePx - gapPx
        }
        params.x = preferredX.coerceIn(
            area.left.toInt(),
            max(area.left.toInt(), (area.right - hidePopoverSizePx).toInt()),
        )
        params.y = (bubble.y + bubbleSizePx / 2f - hidePopoverSizePx / 2f).toInt().coerceIn(
            area.top.toInt(),
            max(area.top.toInt(), (area.bottom - hidePopoverSizePx).toInt()),
        )
    }

    // ---------------------------------------------------------------- crosshair

    private fun ensureCrosshair(point: ScreenPoint): CrosshairView? {
        val existing = crosshairView
        if (existing != null) {
            moveCrosshair(point)
            return existing
        }

        val area = displayProvider.usableArea()
        if (area.isEmpty) return null

        val view = CrosshairView(context)
        view.alpha = 0f
        val params = WindowManager.LayoutParams(
            crosshairSizePx,
            crosshairSizePx,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        params.x = (point.x - crosshairSizePx / 2f).toInt()
        params.y = (point.y - crosshairSizePx / 2f).toInt()

        runCatching { windowManager.addView(view, params) }.onFailure { return null }
        crosshairView = view
        crosshairParams = params
        return view
    }

    private fun moveCrosshair(point: ScreenPoint) {
        val view = crosshairView ?: return
        val params = crosshairParams ?: return
        val x = (point.x - crosshairSizePx / 2f).toInt()
        val y = (point.y - crosshairSizePx / 2f).toInt()
        if (params.x != x || params.y != y) {
            params.x = x
            params.y = y
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun removeCrosshair() {
        val view = crosshairView ?: return
        crosshairView = null
        crosshairParams = null
        view.animate().cancel()
        runCatching { windowManager.removeView(view) }
    }

    // ---------------------------------------------------------------- state -> UI

    private fun observe() {
        if (observing) return
        observing = true

        val stateJob = scope.launch {
            combine(coordinator.state, configFlow) { state, config -> state to config }
                .collect { (state, config) -> render(state, config) }
        }

        val tapJob = scope.launch {
            coordinator.tapEvents.collect { point ->
                // Drive the countdown ring off the same delivered-tap signal as the crosshair
                // flash, so the ring resets exactly when a tap lands — independent of whether
                // the flash itself is switched on.
                tapCountState.longValue += 1
                flashTap(point)
            }
        }

        observeJobs = listOf(stateJob, tapJob)
    }

    private fun render(state: ClickerState, config: ClickerConfig) {
        if (!isShowing) return
        val activeAction = when (state) {
            is ClickerState.Running -> state.action
            is ClickerState.Finished -> state.action
            else -> config.action
        }
        runningState.value = state is ClickerState.Running
        activeActionState.value = activeAction
        pausedState.value = (state as? ClickerState.Running)?.paused == true
        finishedState.value = state is ClickerState.Finished
        errorLineState.value = (state as? ClickerState.Error)?.let { failureMessage(context, it.reason) }
        configState.value = config

        if (state is ClickerState.Running && activeAction == ClickerAction.TAP) {
            // The marker must show what the engine is aiming at *now*: an exact point is not a
            // cell centre, and showing the cell's centre would be a lie the user has no way to
            // disprove — it is their only evidence of where the tap went.
            val area = displayProvider.usableArea()
            if (!area.isEmpty) ensureCrosshair(config.target.resolveIn(area))
        } else if (state !is ClickerState.Running) {
            // Scroll mode has no persistent marker: the ring only flashes at the swipe's start.
            removeCrosshair()
        }
    }

    private fun flashTap(point: ScreenPoint) {
        if (!isShowing) return
        val config = configFlow.value
        if (config.flashOnTap) {
            // [point] is where the tap actually landed, so the marker goes straight there —
            // ensureCrosshair creates or moves the window and already guards an empty area.
            val view = ensureCrosshair(point)
            if (view != null) {
                view.animate().cancel()
                view.alpha = 1f
                view.animate().alpha(0f).setDuration(260L).start()
            }
        }
        if (config.hapticOnTap) vibrate()
    }

    private fun vibrate() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        } ?: return
        if (!vibrator.hasVibrator()) return
        runCatching {
            vibrator.vibrate(VibrationEffect.createOneShot(30L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun composeView(owner: OverlayLifecycleOwner, content: @Composable () -> Unit): ComposeView {
        val view = ComposeView(context)
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeViewModelStoreOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        view.setContent(content)
        return view
    }

    private fun screenBoundsOf(view: View): ScreenRect? {
        if (view.width <= 0 || view.height <= 0) return null
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return ScreenRect(
            left = location[0].toFloat(),
            top = location[1].toFloat(),
            right = (location[0] + view.width).toFloat(),
            bottom = (location[1] + view.height).toFloat(),
        )
    }

    private fun scheduleBoundsUpdate() {
        if (boundsUpdateScheduled) return
        val view = bubbleView
        if (view == null) {
            bubbleBounds = null
            return
        }
        boundsUpdateScheduled = true
        view.postOnAnimation {
            boundsUpdateScheduled = false
            updateBoundsNow()
        }
    }

    private fun restoreSavedPosition() {
        restorePositionJob?.cancel()
        restorePositionJob = scope.launch {
            val saved = repository.bubblePosition.first() ?: return@launch
            if (userMovedBubble) return@launch
            val params = bubbleParams ?: return@launch
            val view = bubbleView ?: return@launch
            val area = displayProvider.overlayArea()
            if (area.isEmpty) return@launch

            params.x = saved.x.coerceIn(
                area.left.toInt(),
                max(area.left.toInt(), (area.right - bubbleSizePx).toInt()),
            )
            params.y = saved.y.coerceIn(
                area.top.toInt(),
                max(area.top.toInt(), (area.bottom - bubbleSizePx).toInt()),
            )

            runCatching { windowManager.updateViewLayout(view, params) }
            if (panelExpanded) refreshPanelPlacement()
            updateBoundsNow()
        }
    }
}

/** How often the expanded panel may follow the bubble while a drag is in progress. */
private const val PANEL_FOLLOW_INTERVAL_MS = 48L

/** Grace period after Start before the panel folds itself away. */
private const val PANEL_AUTOMINIMIZE_DELAY_MS = 160L

/** How long the panel window outlives the collapse animation (longest fold-back is 125 ms). */
private const val PANEL_COLLAPSE_ANIM_MS = 140L
