package com.activebook.autoclick.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.activebook.autoclick.app.AppContainer
import com.activebook.autoclick.app.AutoClickApplication
import com.activebook.autoclick.app.R
import com.activebook.autoclick.app.domain.model.ClickerAction
import com.activebook.autoclick.app.domain.model.ClickerConfig
import com.activebook.autoclick.app.domain.model.ScrollDirection
import com.activebook.autoclick.app.domain.model.TargetMode
import com.activebook.autoclick.app.domain.model.ClickerState
import com.activebook.autoclick.app.domain.model.FailureReason
import com.activebook.autoclick.app.platform.Permissions
import com.activebook.autoclick.app.service.OverlayService
import com.activebook.autoclick.app.ui.grid.GridPickerActivity
import com.activebook.autoclick.app.ui.theme.AutoClickTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val handoffHandler = Handler(Looper.getMainLooper())
    private var handoffActive = false

    /** Set when the accessibility deep link is about to open; consumed in [onStop]. */
    private var pendingHint: String? = null
    private var pendingHintDeadline = 0L

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                launchSafely(Permissions.notificationSettingsIntent(this), checked = true)
            }
        }

    private val container: AppContainer
        get() = (application as AutoClickApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val config by container.config.collectAsStateWithLifecycle()
            val clickerState by container.coordinator.state.collectAsStateWithLifecycle()
            val handVisible by container.handVisible.collectAsStateWithLifecycle()

            val permissions by produceState(
                initialValue = PermissionSnapshot.current(this@MainActivity),
            ) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        value = PermissionSnapshot.current(this@MainActivity)
                        delay(1_000)
                    }
                }
            }

            // Fixing a permission should dismiss the error it caused, so the app never shows a
            // stale "accessibility is off" banner after the user has just switched it on.
            val error = clickerState as? ClickerState.Error
            LaunchedEffect(error?.reason, permissions.overlay, permissions.accessibility) {
                val fixed = when (error?.reason) {
                    FailureReason.NO_ACCESSIBILITY -> permissions.accessibility
                    FailureReason.NO_OVERLAY_PERMISSION -> permissions.overlay
                    // A disconnect is a live-connection problem, not a settings problem: the
                    // setting can read "on" while the system has already unbound the service,
                    // so this must stay visible instead of silently clearing.
                    FailureReason.SERVICE_DISCONNECTED -> false
                    else -> false
                }
                if (fixed) container.coordinator.acknowledgeError()
            }

            LaunchedEffect(permissions.overlay, permissions.accessibility) {
                if (!permissions.overlay && permissions.accessibility) {
                    container.watchForOverlayGrant(withFallbackPoll = false)
                } else if (permissions.overlay) {
                    container.stopWatchingForOverlayGrant()
                }
            }

            // The hand follows the overlay permission AND the user's visibility preference
            // (ADR-021 amends ADR-016). Wait for DataStore to emit before acting so cold-start
            // never clobbers a stored `false`. Whenever a required permission transitions to
            // granted, force the hand back on so the user sees immediate confirmation it works.
            var lastOverlayGranted by rememberSaveable { mutableStateOf(permissions.overlay) }
            var lastAccessibilityGranted by rememberSaveable { mutableStateOf(permissions.accessibility) }

            LaunchedEffect(permissions.overlay, permissions.accessibility, handVisible) {
                val visible = handVisible ?: return@LaunchedEffect
                val decision = reconcileHandVisibility(
                    overlayGranted = permissions.overlay,
                    wasOverlayGranted = lastOverlayGranted,
                    accessibilityGranted = permissions.accessibility,
                    wasAccessibilityGranted = lastAccessibilityGranted,
                    handVisible = visible,
                    overlayCurrentlyShown = OverlayService.isOverlayVisible.value,
                )
                lastOverlayGranted = permissions.overlay
                lastAccessibilityGranted = permissions.accessibility

                if (decision.persistHandVisibleTrue) container.setHandVisible(true)
                if (decision.showOverlay) {
                    OverlayService.requestShow(this@MainActivity)
                } else if (decision.detachOverlay) {
                    OverlayService.requestDetach(this@MainActivity)
                }
            }

            AutoClickTheme {
                MainScreen(
                    config = config,
                    state = clickerState,
                    permissions = permissions,
                    onStart = {
                        // Start requires both Accessibility (to inject taps) and Display over
                        // other apps (so a visible floating hand is always available to stop it).
                        if (permissions.accessibility && permissions.overlay) {
                            OverlayService.requestStart(this@MainActivity)
                        }
                    },
                    onStop = { container.coordinator.stop() },
                    // Tapping any cell goes back to coarse aiming; switch to Tap only when idle so
                    // a live scroll session stays aligned with persisted config.
                    onCellSelected = { index ->
                        applyConfig(cell = index, targetMode = TargetMode.CELL, action = ClickerAction.TAP)
                    },
                    onActionSelected = { action -> applyConfig(action = action) },
                    onScrollDirection = { direction ->
                        applyConfig(action = ClickerAction.SCROLL, scrollDirection = direction)
                    },
                    onIntervalSeconds = { seconds -> applyConfig(seconds = seconds) },
                    onStopAfterTaps = { taps -> applyConfig(stopAfterTaps = taps) },
                    onHaptics = { enabled -> applyConfig(haptic = enabled) },
                    onFlash = { enabled -> applyConfig(flash = enabled) },
                    handVisible = handVisible ?: true,
                    onToggleHand = { enabled -> container.setHandVisible(enabled) },
                    onOpenAccessibility = ::openAccessibility,
                    onEnableOverlay = ::openOverlay,
                    // A switch cannot grant anything itself, so it opens the screen that owns the
                    // grant: the same page in both directions, where the toggle lives.
                    onToggleOverlay = { openOverlay() },
                    onToggleAccessibility = { openAccessibility() },
                    onToggleNotifications = { enabled ->
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(
                                Manifest.permission.POST_NOTIFICATIONS,
                            )
                        } else {
                            launchSafely(
                                Permissions.notificationSettingsIntent(this@MainActivity),
                                checked = enabled,
                            )
                        }
                    },
                    onToggleBattery = { enabled ->
                        launchSafely(
                            if (enabled) {
                                Permissions.batteryOptimizationIntent(this@MainActivity)
                            } else {
                                Permissions.batteryOptimizationListIntent()
                            },
                            checked = enabled,
                        )
                    },
                    onPickTarget = { mode ->
                        // The pickers belong to Where to tap: switch to Tap only when idle so a
                        // live scroll run never drifts out of sync with persisted config.
                        applyConfig(action = ClickerAction.TAP)
                        startActivity(GridPickerActivity.intent(this@MainActivity, mode))
                    },
                )
            }
        }
    }

    private fun applyConfig(
        cell: Int? = null,
        seconds: Int? = null,
        stopAfterTaps: Int? = null,
        haptic: Boolean? = null,
        flash: Boolean? = null,
        targetMode: TargetMode? = null,
        action: ClickerAction? = null,
        scrollDirection: ScrollDirection? = null,
    ) {
        container.editConfig { current ->
            val running = container.coordinator.state.value is ClickerState.Running
            ClickerConfig.ofSeconds(
                cellIndex = cell ?: current.cellIndex,
                intervalSeconds = seconds ?: current.intervalSeconds,
                stopAfterTaps = stopAfterTaps ?: current.stopAfterTaps,
                hapticOnTap = haptic ?: current.hapticOnTap,
                flashOnTap = flash ?: current.flashOnTap,
                // Every write carries the mode, point, action and direction forward, so changing
                // the interval can never silently drop an exact target or reset the action.
                targetMode = targetMode ?: current.targetMode,
                point = current.point,
                action = if (running) current.action else (action ?: current.action),
                scrollDirection = scrollDirection ?: current.scrollDirection,
            )
        }
    }

    /**
     * Starts an intent, and if this ROM has no such screen says so instead of dropping the tap.
     */
    private fun launchSafely(intent: Intent, checked: Boolean) {
        try {
            startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            Toast.makeText(
                this,
                getString(
                    if (checked) R.string.toast_rom_no_permission_screen else R.string.toast_rom_no_revoke_screen,
                ),
                Toast.LENGTH_LONG,
            ).show()
        } catch (error: SecurityException) {
            Toast.makeText(this, getString(R.string.toast_rom_disallowed_screen), Toast.LENGTH_LONG).show()
        }
    }

    /** Opens the floating-window screen, where the overlay permission is granted. */
    private fun openOverlay() {
        if (!Permissions.hasOverlayPermission(this)) {
            container.watchForOverlayGrant(withFallbackPoll = true)
        }
        if (!Permissions.openOverlaySettings(this)) {
            container.stopWatchingForOverlayGrant()
            Toast.makeText(
                this,
                getString(R.string.toast_rom_no_overlay_screen),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    /**
     * Opens Settings. When the deep link works the list scrolls *itself* to our row — but Settings
     * waits ~1.5s first, so for a moment the page just sits at the top and looks like the tap did
     * nothing.
     *
     * The notice is therefore not shown here: it goes up in [onStop], i.e. the moment Settings has
     * actually taken the screen. Requesting it at this point meant most of its life was spent
     * behind the launch animation, which is exactly the "I could not even see it" report.
     */
    private fun openAccessibility() {
        val route = Permissions.openAccessibilitySettings(this)
        if (route == Permissions.AccessibilityRoute.HIGHLIGHTED) {
            pendingHint = getString(R.string.toast_finding_accessibility)
            pendingHintDeadline = SystemClock.elapsedRealtime() + 4_000L
            return
        }

        // Fallback route: there is no auto-scroll to announce, so one short instruction is enough.
        showTopToast(getString(R.string.toast_scroll_to_downloaded))
    }

    /**
     * The accessibility screen force-hides every non-system overlay window
     * (`mForceHideNonSystemOverlayWindow=true`, measured), so an `APPLICATION_OVERLAY` pill is
     * invisible there — the hand is hidden too. A text Toast is drawn by the system, not by us, so
     * it survives; and this app holds `SYSTEM_ALERT_WINDOW`, which exempts it from the
     * background-toast restriction.
     */
    private fun showTopToast(message: String) {
        val offset = resources.displayMetrics.density * 64f
        Toast.makeText(this, message, Toast.LENGTH_LONG).apply {
            setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, offset.toInt())
        }.show()
    }

    override fun onResume() {
        super.onResume()
        // The user is back in the app: stop the second hand-off line from popping over our screen.
        handoffActive = false
        handoffHandler.removeCallbacksAndMessages(null)
        if (!Permissions.hasOverlayPermission(this)) {
            container.watchForOverlayGrant(withFallbackPoll = false)
        } else {
            container.stopWatchingForOverlayGrant()
        }
    }

    override fun onStop() {
        super.onStop()
        val hint = pendingHint ?: return
        pendingHint = null
        // If Settings took ages to come up, or the user went somewhere else entirely, a notice
        // about a scroll they can no longer see would be noise.
        if (SystemClock.elapsedRealtime() > pendingHintDeadline) return

        handoffActive = true
        showTopToast(hint)
        // One Toast lives ~3.5s and Settings' own highlight lands right at the end of that, so a
        // second, shorter line covers the scroll itself instead of repeating the first.
        handoffHandler.postDelayed({
            if (handoffActive) showTopToast(getString(R.string.toast_click_highlighted_row))
        }, HANDOFF_SECOND_LINE_DELAY_MS)
    }

    override fun onDestroy() {
        // The second hand-off line is scheduled on a raw Handler, not a lifecycle scope: drop it
        // so a destroyed activity is never held alive (or toasted through) by a pending message.
        handoffHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

}

/** Gap between the "please wait" line and the "watch for the row" line (~one Toast later). */
private const val HANDOFF_SECOND_LINE_DELAY_MS = 2400L
