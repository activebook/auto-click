package com.activebook.autoclick.app.service

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.activebook.autoclick.app.AppContainer
import com.activebook.autoclick.app.AutoClickApplication
import com.activebook.autoclick.app.R
import com.activebook.autoclick.app.domain.model.ClickerAction
import com.activebook.autoclick.app.domain.model.ClickerState
import com.activebook.autoclick.app.domain.model.FailureReason
import com.activebook.autoclick.app.platform.Permissions
import com.activebook.autoclick.app.service.overlay.OverlayController
import com.activebook.autoclick.app.ui.MainActivity
import com.activebook.autoclick.app.ui.failureMessage
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the floating bubble and the tap timer alive while the user is
 * in other apps. Owns the windows, the notification, and the screen-state policy; all tapping
 * logic still lives in the coordinator.
 *
 * Screen policy: tapping pauses when the display turns off and resumes on unlock. Tapping a
 * black, locked screen would be pointless and would drain battery, so AutoClick never tries.
 */
class OverlayService : Service() {

    private lateinit var scope: CoroutineScope
    private var overlay: OverlayController? = null
    private var overlayHostContext: Context? = null
    private var screenReceiverRegistered = false
    private var overlayOpListener: AppOpsManager.OnOpChangedListener? = null

    /** Whether this run has a bubble window; false when the overlay permission is missing. */
    private var bubbleAvailable = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> container().coordinator.pause()
                Intent.ACTION_SCREEN_ON -> {
                    val keyguard = getSystemService(KeyguardManager::class.java)
                    if (keyguard?.isKeyguardLocked == false) {
                        container().coordinator.resume()
                    }
                }
                Intent.ACTION_USER_PRESENT -> container().coordinator.resume()
                else -> Unit
            }
        }
    }

    private val configurationCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            overlay?.onConfigurationChanged()
        }

        // ComponentCallbacks still declares onLowMemory() (deprecated in favour of onTrimMemory);
        // the interface forces an override, so it stays a no-op and the override warning is muted.
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onLowMemory() = Unit
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = WeakReference(this)
        serviceRunning.set(true)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        createNotificationChannel()
        // Must happen before any other work: a foreground service has ~5s to post its
        // notification, otherwise the system kills the process.
        startForegroundCompat(buildNotification(container().coordinator.state.value))

        attachBubble()
        registerScreenReceiver()
        registerOverlayRevokeWatcher()
        registerComponentCallbacks(configurationCallbacks)
        observeState()
    }

    /**
     * Puts the hand on screen if the overlay permission is held, accessibility is active, *and*
     * the user allows the hand (ADR-021 amends ADR-016: visibility is permissions AND preference).
     * [force] bypasses the preference for an explicit Start/Show, which must never leave a silent
     * headless run.
     *
     * Callable at runtime, not just once in [onCreate], so granting a permission immediately shows
     * the floating hand without returning to the app.
     *
     * @return whether a bubble is on screen afterwards.
     */
    private fun attachBubble(force: Boolean = false): Boolean {
        val accessibilityHost = container().accessibilityHost
        val desiredHost: Context = accessibilityHost ?: this
        val desiredType = if (accessibilityHost != null) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }

        if (overlay != null) {
            if (overlayHostContext === desiredHost) return true
            detachOverlayViewsOnly()
        }
        if (!force && container().handVisible.value != true) return false
        if (!Permissions.hasOverlayPermission(this)) return false
        if (!Permissions.hasAccessibilityService(this) && !container().hasAccessibilitySink) return false

        var actualHost = desiredHost
        val controller = try {
            createAndShowOverlay(desiredHost, desiredType)
        } catch (primaryError: RuntimeException) {
            if (desiredHost === this) {
                container().coordinator.reportFailure(FailureReason.NO_OVERLAY_PERMISSION, primaryError.message)
                return false
            }
            actualHost = this
            try {
                createAndShowOverlay(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            } catch (fallbackError: RuntimeException) {
                container().coordinator.reportFailure(FailureReason.NO_OVERLAY_PERMISSION, fallbackError.message)
                return false
            }
        }

        overlay = controller
        overlayHostContext = actualHost
        bubbleAvailable = true
        container().coordinator.setGuard(controller)
        overlayVisible.value = true
        publishNotification(container().coordinator.state.value)
        return true
    }

    private fun createAndShowOverlay(hostContext: Context, windowType: Int): OverlayController {
        val controller = OverlayController(
            context = hostContext,
            windowType = windowType,
            coordinator = container().coordinator,
            configFlow = container().config,
            repository = container().repository,
            displayProvider = container().displayProvider,
            scope = scope,
            onStartTapping = {
                overlay?.updateBoundsNow()
                container().coordinator.start()
            },
            onStopTapping = { container().coordinator.stop() },
            onOpenApp = { openApp() },
            onHideHand = { hideHand() },
            onEditConfig = { transform -> container().editConfig(transform) },
            onSaveBubblePosition = { x, y -> container().saveBubblePosition(x, y) },
        )
        try {
            controller.show()
            if (!controller.isShowing) {
                throw IllegalStateException("The bubble window was not created")
            }
        } catch (error: RuntimeException) {
            controller.hide()
            throw error
        }
        return controller
    }

    /**
     * Brings the app's own window to the front.
     *
     * A service starting an activity is a background activity launch, which Android 10+ throttles —
     * but a holder of `SYSTEM_ALERT_WINDOW` is on the explicit exemption list, and the tap that got
     * us here was a real user interaction with our window, so this is allowed. The intent is
     * identical to the notification's tap target, so the app reuses its existing task instead of
     * piling up new ones.
     */
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { startActivity(intent) }
            .onFailure { error ->
                // Nothing else to try: say so rather than letting the button look dead.
                runCatching {
                    Toast.makeText(
                        this,
                        getString(R.string.toast_open_app_failed, error.message.orEmpty()),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
    }

    /** Removes the overlay windows without stopping a running session (used when swapping window hosts). */
    private fun detachOverlayViewsOnly() {
        overlay?.hide()
        overlay = null
        overlayHostContext = null
        bubbleAvailable = false
        container().coordinator.setGuard(null)
        overlayVisible.value = false
    }

    /**
     * Takes the hand away. The system strips our windows when the permission is revoked, and the
     * guard cannot protect a target it can no longer see, so a running session is stopped too.
     */
    private fun releaseBubble() {
        detachOverlayViewsOnly()
        container().coordinator.stop()
    }

    /**
     * User asked to hide the hand: remember the choice, take the hand away and stop the run it
     * can no longer guard (no silent headless tapping), then let the service wind down so the
     * notification goes with it. The hand comes back from the settings page (or a fresh Start).
     */
    private fun hideHand() {
        releaseBubble()
        container().setHandVisible(false)
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> container().coordinator.stop()
            ACTION_HIDE -> hideHand()
            ACTION_DETACH -> {
                releaseBubble()
                stopSelf(startId)
            }
            ACTION_START -> {
                // Starting implies the hand should be visible (you need it to stop): clear a
                // previous "hide", attach first, refresh the guard bounds, then start.
                container().setHandVisible(true)
                attachBubble(force = true)
                overlay?.updateBoundsNow()
                container().coordinator.start()
            }
            ACTION_SHOW -> {
                // No bubble and no permission: do not sit here pretending to be useful.
                if (!attachBubble(force = true)) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
            null -> {
                scope.launch {
                    if (!container().repository.handVisible.first() || !attachBubble(force = true)) {
                        stopSelf(startId)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (activeInstance?.get() === this) activeInstance = null
        serviceRunning.set(false)
        unregisterOverlayRevokeWatcher()
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            screenReceiverRegistered = false
        }
        runCatching { unregisterComponentCallbacks(configurationCallbacks) }

        container().coordinator.stop()
        container().coordinator.setGuard(null)
        overlay?.hide()
        overlay = null
        overlayHostContext = null
        bubbleAvailable = false
        overlayVisible.value = false
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- notification

    private fun observeState() {
        scope.launch {
            combine(container().coordinator.state, container().config) { state, _ -> state }
                .collect { state -> publishNotification(state) }
        }
    }

    private fun publishNotification(state: ClickerState) {
        val notification = buildNotification(state)
        try {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        } catch (error: SecurityException) {
            // POST_NOTIFICATIONS was denied: the service keeps working, the ongoing
            // notification simply stays hidden.
        }
    }

    private fun buildNotification(state: ClickerState): Notification {
        val config = container().config.value
        val action = when (state) {
            is ClickerState.Running -> state.action
            is ClickerState.Finished -> state.action
            else -> config.action
        }
        val title = when (state) {
            ClickerState.Idle -> getString(R.string.notification_title_idle)
            is ClickerState.Running -> getString(
                if (action == ClickerAction.SCROLL) {
                    R.string.notification_title_scrolling
                } else {
                    R.string.notification_title_running
                },
            )
            is ClickerState.Finished -> getString(R.string.notification_title_finished)
            is ClickerState.Error -> getString(R.string.notification_title_error)
        }
        val text = when (state) {
            ClickerState.Idle ->
                if (bubbleAvailable) {
                    getString(R.string.notification_text_idle_hand, config.intervalSeconds)
                } else {
                    getString(R.string.notification_text_idle_ready, config.intervalSeconds)
                }

            is ClickerState.Running ->
                if (state.paused) {
                    getString(R.string.notification_text_paused, actionLabel(action, state.tapCount))
                } else {
                    getString(
                        R.string.notification_text_running,
                        actionLabel(action, state.tapCount),
                        config.intervalSeconds,
                    )
                }

            is ClickerState.Finished ->
                getString(R.string.notification_text_finished, actionLabel(action, state.tapCount))

            is ClickerState.Error -> failureMessage(this, state.reason)
        }

        val running = state is ClickerState.Running
        val actionIntent = PendingIntent.getService(
            this,
            REQUEST_TOGGLE,
            Intent(this, OverlayService::class.java)
                .setAction(if (running) ACTION_STOP else ACTION_START),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // While the service is alive the hand can be hidden straight from the shade; once hidden
        // the service stops, so bringing it back lives in the app's settings page.
        val hideIntent = PendingIntent.getService(
            this,
            REQUEST_HIDE,
            Intent(this, OverlayService::class.java).setAction(ACTION_HIDE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_autoclick)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent())
            .setOngoing(state !is ClickerState.Error)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(
                0,
                getString(if (running) R.string.notification_action_stop else R.string.notification_action_start),
                actionIntent,
            )
            .addAction(0, getString(R.string.notification_action_hide), hideIntent)
            .build()
    }

    /** "1 tap" / "n taps" or "1 scroll" / "n scrolls" — the noun follows the action. */
    private fun actionLabel(action: ClickerAction, count: Long): String {
        val pluralRes = when (action) {
            ClickerAction.TAP -> R.plurals.action_count_taps
            ClickerAction.SCROLL -> R.plurals.action_count_scrolls
        }
        return resources.getQuantityString(pluralRes, count.toInt(), count.toInt())
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        REQUEST_OPEN,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
            enableVibration(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ---------------------------------------------------------------- plumbing

    private fun registerScreenReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiverRegistered = true
    }

    private fun registerOverlayRevokeWatcher() {
        val appOps = getSystemService(AppOpsManager::class.java) ?: return
        val listener = AppOpsManager.OnOpChangedListener { _, packageName ->
            if ((packageName == null || packageName == this.packageName) &&
                !Permissions.hasOverlayPermission(this)
            ) {
                scope.launch(Dispatchers.Main) {
                    releaseBubble()
                    container().watchForOverlayGrant(withFallbackPoll = false)
                    stopSelf()
                }
            }
        }
        if (runCatching {
                appOps.startWatchingMode(
                    AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                    packageName,
                    listener,
                )
            }.isSuccess
        ) {
            overlayOpListener = listener
        }
    }

    private fun unregisterOverlayRevokeWatcher() {
        val listener = overlayOpListener ?: return
        overlayOpListener = null
        val appOps = getSystemService(AppOpsManager::class.java) ?: return
        runCatching { appOps.stopWatchingMode(listener) }
    }

    private fun container(): AppContainer = (application as AutoClickApplication).container

    companion object {
        @Volatile
        private var activeInstance: WeakReference<OverlayService>? = null
        private val serviceRunning = AtomicBoolean(false)
        const val ACTION_START = "com.activebook.autoclick.app.action.START"
        const val ACTION_SHOW = "com.activebook.autoclick.app.action.SHOW"
        const val ACTION_STOP = "com.activebook.autoclick.app.action.STOP"
        const val ACTION_HIDE = "com.activebook.autoclick.app.action.HIDE"
        const val ACTION_DETACH = "com.activebook.autoclick.app.action.DETACH"

        private const val CHANNEL_ID = "autoclick_status"
        private const val NOTIFICATION_ID = 4711
        private const val REQUEST_TOGGLE = 10
        private const val REQUEST_OPEN = 11
        private const val REQUEST_HIDE = 12

        private val overlayVisible = MutableStateFlow(false)

        /** Whether the floating bubble is currently on screen; observed by the settings UI. */
        val isOverlayVisible: StateFlow<Boolean> = overlayVisible.asStateFlow()

        /** Shows the bubble and immediately starts tapping. */
        fun requestStart(context: Context) {
            val intent = Intent(context, OverlayService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Removes the bubble and stops a running session, persisting the hidden preference. */
        fun requestHide(context: Context) {
            val intent = Intent(context, OverlayService::class.java).setAction(ACTION_HIDE)
            runCatching { context.startService(intent) }
        }

        /** Detaches the bubble and stops the service without altering the user's hand preference. */
        fun requestDetach(context: Context) {
            if (!serviceRunning.get()) return
            val intent = Intent(context, OverlayService::class.java).setAction(ACTION_DETACH)
            runCatching { context.startService(intent) }
        }

        /**
         * Synchronously detaches overlay windows attached to [host]'s window token before the
         * system invalidates that token during `AccessibilityService.onUnbind`/`onDestroy`
         * (preventing `WindowLeaked`), and stops the service when the departing host was active.
         * Must be called on the main thread.
         */
        fun detachHost(host: Context, stopService: Boolean) {
            val instance = activeInstance?.get()
            if (instance != null) {
                when {
                    stopService -> {
                        instance.releaseBubble()
                        instance.stopSelf()
                    }
                    instance.overlayHostContext === host -> instance.detachOverlayViewsOnly()
                }
            } else if (stopService) {
                requestDetach(host)
            }
        }

        /** Shows the bubble without starting a session. */
        fun requestShow(context: Context) {
            val intent = Intent(context, OverlayService::class.java).setAction(ACTION_SHOW)
            ContextCompat.startForegroundService(context, intent)
        }

    }
}
