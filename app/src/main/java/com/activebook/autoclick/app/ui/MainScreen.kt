package com.activebook.autoclick.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.activebook.autoclick.app.R
import com.activebook.autoclick.app.domain.geometry.GridGeometry
import com.activebook.autoclick.app.domain.model.ClickerAction
import com.activebook.autoclick.app.domain.model.ClickerConfig
import com.activebook.autoclick.app.domain.model.ClickerState
import com.activebook.autoclick.app.domain.model.ScrollDirection
import com.activebook.autoclick.app.domain.model.TargetMode
import com.activebook.autoclick.app.ui.components.ActionSwitch
import com.activebook.autoclick.app.ui.components.ChevronDownGlyph
import com.activebook.autoclick.app.ui.components.DirectionRow
import com.activebook.autoclick.app.ui.components.HandGlyph
import com.activebook.autoclick.app.ui.components.NineGrid
import kotlin.math.roundToInt
import com.activebook.autoclick.app.domain.model.FailureReason

private val SuccessGreen = Color(0xFF15803D)
private val EnableOrange = Color(0xFFC2410C)

private val WarningAmber = Color(0xFFB45309)

/** The neutral grey Android's own settings switches use for "off". */
private val SystemTrack = Color(0xFFD9D9D9)

private val INTERVAL_PRESETS = listOf(1, 5, 10, 15, 30, 60)

/** Never, then a short ladder of common budgets. Anything else goes in the custom field. */
private val TAP_BUDGET_PRESETS = listOf(0, 1, 3, 5, 10, 100)

@Composable
fun MainScreen(
    config: ClickerConfig,
    state: ClickerState,
    permissions: PermissionSnapshot,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCellSelected: (Int) -> Unit,
    onActionSelected: (ClickerAction) -> Unit,
    onScrollDirection: (ScrollDirection) -> Unit,
    onIntervalSeconds: (Int) -> Unit,
    onStopAfterTaps: (Int) -> Unit,
    onHaptics: (Boolean) -> Unit,
    onFlash: (Boolean) -> Unit,
    handVisible: Boolean,
    onToggleHand: (Boolean) -> Unit,
    onOpenAccessibility: () -> Unit,
    onEnableOverlay: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onToggleAccessibility: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleBattery: (Boolean) -> Unit,
    onPickTarget: (TargetMode) -> Unit,
) {
    val running = state is ClickerState.Running
    val activeAction = (state as? ClickerState.Running)?.action ?: config.action
    val scrolling = activeAction == ClickerAction.SCROLL
    // Two switches actually gate AutoClick: Access for the gesture itself, and Display over other
    // apps for the floating hand. Notifications and the battery exemption are comfort only.
    val canStart = permissions.accessibility && permissions.overlay
    val allPermissions = permissions.overlay && permissions.accessibility &&
        permissions.notifications && permissions.batteryUnrestricted

    val scrollState = rememberScrollState()
    var permissionsExpanded by remember(allPermissions) { mutableStateOf(!allPermissions) }

    // One composable, two places: while something is still off it belongs directly under Control,
    // because that is the first thing worth acting on. Once all four are on there is nothing left
    // to do, so it drops to the bottom of the page.
    val permissionsSection: @Composable () -> Unit = {
        PermissionsCard(
            permissions = permissions,
            expanded = permissionsExpanded,
            onToggle = { permissionsExpanded = !permissionsExpanded },
            onToggleOverlay = onToggleOverlay,
            onToggleAccessibility = onToggleAccessibility,
            onToggleNotifications = onToggleNotifications,
            onToggleBattery = onToggleBattery,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // Edge-to-edge: the scroll viewport is the whole window, and the system-bar
                // insets are padding *inside* the scroll content. At rest the first card still
                // clears the status bar, but while scrolling the cards pass behind the
                // transparent bars instead of being clipped at an invisible boundary. safeDrawing
                // includes the IME inset, so a focused field can scroll above the keyboard.
                .verticalScroll(scrollState)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Header()

            ControlCard(
                config = config,
                state = state,
                activeAction = activeAction,
                running = running,
                canStart = canStart,
                accessibilityGranted = permissions.accessibility,
                overlayGranted = permissions.overlay,
                onStart = onStart,
                onStop = onStop,
                onActionSelected = onActionSelected,
                onOpenAccessibility = onOpenAccessibility,
                onOpenOverlay = onEnableOverlay,
            )

            if (!allPermissions) permissionsSection()

            // Always visible (not folded into Advanced) so the hand can be brought back from here
            // after it was hidden. Hiding stops the run; this switch is the way back (ADR-021).
            val canShowHand = permissions.overlay && permissions.accessibility
            SectionCard(
                title = stringResource(R.string.section_floating_hand_title),
                subtitle = null,
            ) {
                SwitchRow(
                    label = stringResource(R.string.switch_show_floating_hand),
                    hint = stringResource(
                        when {
                            !permissions.overlay && !permissions.accessibility ->
                                R.string.hint_needs_both_permissions
                            !permissions.overlay -> R.string.hint_needs_overlay_permission
                            !permissions.accessibility -> R.string.hint_needs_accessibility_permission
                            handVisible -> R.string.hint_hand_shown
                            else -> R.string.hint_hand_hidden
                        },
                    ),
                    checked = handVisible && canShowHand,
                    onCheckedChange = onToggleHand,
                    enabled = canShowHand,
                )
            }

            // Only the card for the current action is shown; the other is hidden, not dimmed.
            if (scrolling) {
                SectionCard(
                    title = stringResource(R.string.section_scroll_title),
                    subtitle = stringResource(R.string.section_scroll_subtitle),
                ) {
                    DirectionRow(
                        selected = config.scrollDirection,
                        onSelect = onScrollDirection,
                    )
                }
            } else {
                SectionCard(
                    title = stringResource(R.string.section_tap_title),
                    subtitle = stringResource(R.string.section_tap_subtitle),
                ) {
                    // Compact on purpose: this is an indicator of *where* the tap lands, not a control
                    // surface the size of the screen. A small square next to the description reads faster.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NineGrid(
                            selectedIndex = config.cellIndex,
                            onSelect = onCellSelected,
                            pointMarker = if (config.isExactPoint) config.point else null,
                            modifier = Modifier.size(120.dp),
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (config.isExactPoint) {
                                    stringResource(R.string.target_exact_spot)
                                } else {
                                    cellLabel(config.cellIndex)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (config.isExactPoint) {
                                    stringResource(
                                        R.string.target_exact_spot_coords,
                                        percentOf(config.point.x),
                                        percentOf(config.point.y),
                                    )
                                } else {
                                    stringResource(R.string.target_cell_center_hint)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Two entries instead of one generic "pick on screen": the mode is decided *before*
                    // the screen is covered, so the picker never has to ask a question while it is in the
                    // way of the very thing being picked. The filled one is the live mode.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TargetPickButton(
                            text = stringResource(R.string.button_pick_cell),
                            active = !config.isExactPoint,
                            onClick = { onPickTarget(TargetMode.CELL) },
                            modifier = Modifier.weight(1f),
                        )
                        TargetPickButton(
                            text = stringResource(R.string.button_pick_exact_spot),
                            active = config.isExactPoint,
                            onClick = { onPickTarget(TargetMode.POINT) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            IntervalCard(
                config = config,
                activeAction = activeAction,
                onIntervalSeconds = onIntervalSeconds,
                onStopAfterTaps = onStopAfterTaps,
            )

            AdvancedCard(
                config = config,
                onHaptics = onHaptics,
                onFlash = onFlash,
            )

            // Folded and last only once everything is on — see the note where `permissionsSection` is
            // defined: while a switch is off this card sits right below Control instead.
            if (allPermissions) permissionsSection()

            Text(
                text = stringResource(R.string.privacy_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(8.dp))
        }

        // Soft scrim behind the transparent status bar: dark icons must stay legible when a
        // saturated button scrolls underneath. At rest it blends into the page background; while
        // scrolling it veils the bar and fades out just below it, so content still visibly passes
        // behind the system bar rather than being clipped at its edge.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.background.copy(alpha = 0.9f),
                                MaterialTheme.colorScheme.background.copy(alpha = 0f),
                            ),
                        ),
                    ),
            )
        }
    }
}

@Composable
private fun Header() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            HandGlyph(color = MaterialTheme.colorScheme.onPrimary)
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(
                text = stringResource(R.string.app_tagline),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ControlCard(
    config: ClickerConfig,
    state: ClickerState,
    activeAction: ClickerAction,
    running: Boolean,
    canStart: Boolean,
    accessibilityGranted: Boolean,
    overlayGranted: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onActionSelected: (ClickerAction) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
) {
    val scrolling = activeAction == ClickerAction.SCROLL
    SectionCard(title = stringResource(R.string.section_control_title), subtitle = null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (dotColor, headline) = when (state) {
                is ClickerState.Running -> if (state.paused) {
                    WarningAmber to stringResource(R.string.status_paused)
                } else {
                    SuccessGreen to stringResource(
                        if (scrolling) R.string.status_scrolling else R.string.status_tapping,
                    )
                }
                is ClickerState.Finished -> SuccessGreen to stringResource(R.string.status_finished)
                is ClickerState.Error -> MaterialTheme.colorScheme.error to stringResource(R.string.status_needs_attention)
                ClickerState.Idle -> MaterialTheme.colorScheme.onSurfaceVariant to stringResource(R.string.status_idle)
            }
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(headline, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = stringResource(R.string.interval_every_format, config.intervalSeconds),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // No status paragraph: the dot and its word already say Idle / Tapping / Finished, and the
        // button already says what it will do. The line survives only for an error, where it is the
        // one thing the user cannot infer and cannot act on without reading it.
        if (state is ClickerState.Error) {
            Text(
                text = stringResource(failureMessageRes(state.reason)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (state is ClickerState.Error && state.reason == FailureReason.TARGET_COVERED_BY_BUBBLE) {
            Text(
                text = stringResource(R.string.tip_drag_hand_away),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // The action is chosen right above the button it changes; locked while running.
        ActionSwitch(
            selected = activeAction,
            onSelect = onActionSelected,
            enabled = !running,
        )

        Button(
            onClick = if (running) onStop else onStart,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            enabled = running || canStart,
            colors = if (running) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            } else {
                ButtonDefaults.buttonColors()
            },
        ) {
            Text(
                stringResource(
                    when {
                        running && scrolling -> R.string.button_stop_scrolling
                        running -> R.string.button_stop_tapping
                        scrolling -> R.string.button_start_scrolling
                        else -> R.string.button_start_tapping
                    },
                ),
            )
        }

        // One button per missing requirement, each naming the system screen it opens. Two can be
        // missing at once on a fresh install, so two buttons is the honest state, not clutter.
        if (!accessibilityGranted || !overlayGranted) {
            Text(
                text = stringResource(R.string.permissions_required_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!accessibilityGranted) {
            EnableButton(stringResource(R.string.button_enable_accessibility), onOpenAccessibility)
        }
        if (!overlayGranted) {
            EnableButton(stringResource(R.string.button_enable_overlay), onOpenOverlay)
        }
    }
}

@Composable
private fun PermissionsCard(
    permissions: PermissionSnapshot,
    expanded: Boolean,
    onToggle: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onToggleAccessibility: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleBattery: (Boolean) -> Unit,
) {
    val granted = listOf(
        permissions.overlay,
        permissions.accessibility,
        permissions.notifications,
        permissions.batteryUnrestricted,
    ).count { it }

    CollapsibleSectionCard(
        title = stringResource(R.string.section_permissions_title),
        subtitle = stringResource(R.string.section_permissions_subtitle),
        badge = if (granted == 4) {
            stringResource(R.string.badge_all_set)
        } else {
            stringResource(R.string.badge_count_of_four, granted)
        },
        expanded = expanded,
        onToggle = onToggle,
    ) {
        PermissionSwitchRow(
            label = stringResource(R.string.permission_overlay_label),
            hint = stringResource(R.string.permission_overlay_hint),
            granted = permissions.overlay,
            onToggle = onToggleOverlay,
        )
        PermissionSwitchRow(
            label = stringResource(R.string.permission_accessibility_label),
            hint = stringResource(R.string.permission_accessibility_hint),
            granted = permissions.accessibility,
            onToggle = onToggleAccessibility,
        )

        Text(
            text = stringResource(R.string.label_optional),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        PermissionSwitchRow(
            label = stringResource(R.string.permission_notifications_label),
            hint = stringResource(R.string.permission_notifications_hint),
            granted = permissions.notifications,
            onToggle = onToggleNotifications,
        )
        PermissionSwitchRow(
            label = stringResource(R.string.permission_battery_label),
            hint = stringResource(R.string.permission_battery_hint),
            granted = permissions.batteryUnrestricted,
            onToggle = onToggleBattery,
        )

        if (!permissions.accessibility) {
            Text(
                text = stringResource(R.string.hint_restricted_settings),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The orange "can't start yet" button. One per missing requirement, so the label always says
 * exactly which system screen it opens.
 */
@Composable
private fun EnableButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(
            containerColor = EnableOrange,
            contentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A permission as a switch the user can actually operate.
 *
 * Android will not let an app grant or revoke any of these four itself, so the honest behaviour of a
 * tap is: open the system screen that owns the switch, let the user flip it there, then come back.
 * The row reads the real state every second, so it never shows a value the system disagrees with.
 * On and off open different screens — the runtime-permission dialog vs the settings page.
 */
@Composable
private fun PermissionSwitchRow(
    label: String,
    hint: String,
    granted: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!granted) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = granted,
            onCheckedChange = { onToggle(!granted) },
            colors = systemSwitchColors(),
        )
    }
}

/** The stock Material switch, not a tinted one: grey track with a white thumb when off. */
@Composable
private fun systemSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = SystemTrack,
    uncheckedBorderColor = SystemTrack,
)

/** Section that folds: header row is the toggle, the chevron shows the state. */
@Composable
private fun CollapsibleSectionCard(
    title: String,
    subtitle: String?,
    badge: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (badge != null) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                ChevronDownGlyph(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(20.dp)
                        .rotate(if (expanded) 180f else 0f),
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
            }
        }
    }
}

@Composable
private fun AdvancedCard(
    config: ClickerConfig,
    onHaptics: (Boolean) -> Unit,
    onFlash: (Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    CollapsibleSectionCard(
        title = stringResource(R.string.section_advanced_title),
        subtitle = stringResource(R.string.section_advanced_subtitle),
        badge = stringResource(
            if (config.hapticOnTap && config.flashOnTap) R.string.badge_all_on else R.string.badge_some_off,
        ),
        expanded = expanded,
        onToggle = { expanded = !expanded },
    ) {
        SwitchRow(
            label = stringResource(R.string.switch_vibrate),
            hint = stringResource(R.string.hint_vibrate),
            checked = config.hapticOnTap,
            onCheckedChange = onHaptics,
        )
        SwitchRow(
            label = stringResource(R.string.switch_flash_marker),
            hint = stringResource(R.string.hint_flash_marker),
            checked = config.flashOnTap,
            onCheckedChange = onFlash,
        )
    }
}

@Composable
private fun IntervalCard(
    config: ClickerConfig,
    activeAction: ClickerAction,
    onIntervalSeconds: (Int) -> Unit,
    onStopAfterTaps: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var text by remember(config.intervalSeconds) { mutableStateOf(config.intervalSeconds.toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null &&
        parsed in ClickerConfig.MIN_INTERVAL_SECONDS..ClickerConfig.MAX_INTERVAL_SECONDS

    // The budget gets the same chips-plus-custom treatment as the interval: 0 means "never".
    var budgetText by remember(config.stopAfterTaps) { mutableStateOf(config.stopAfterTaps.toString()) }
    val budgetParsed = budgetText.toIntOrNull()
    val budgetValid = budgetParsed != null &&
        budgetParsed in ClickerConfig.NO_TAP_BUDGET..ClickerConfig.MAX_STOP_AFTER_TAPS

    val scrolling = activeAction == ClickerAction.SCROLL
    val noun = stringResource(if (scrolling) R.string.noun_scrolls else R.string.noun_taps)
    val nounOne = stringResource(if (scrolling) R.string.noun_scroll else R.string.noun_tap)
    SectionCard(
        title = stringResource(R.string.section_interval_title),
        subtitle = stringResource(R.string.section_interval_subtitle),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            INTERVAL_PRESETS.forEach { preset ->
                PresetChip(
                    text = stringResource(R.string.seconds_short_format, preset),
                    selected = preset == config.intervalSeconds,
                    onClick = { onIntervalSeconds(preset) },
                )
            }
        }

        CompactNumberRow(
            label = stringResource(R.string.label_seconds),
            value = text,
            onValueChange = { value -> text = value.filter(Char::isDigit).take(4) },
            isError = text.isNotEmpty() && !valid,
            onDone = {
                if (valid && parsed != config.intervalSeconds) {
                    parsed?.let(onIntervalSeconds)
                }
                focusManager.clearFocus()
            },
        )

        Text(
            text = stringResource(
                R.string.range_seconds_format,
                ClickerConfig.MIN_INTERVAL_SECONDS,
                ClickerConfig.MAX_INTERVAL_SECONDS,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Text(
            text = stringResource(R.string.label_stop_after),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TAP_BUDGET_PRESETS.forEach { preset ->
                PresetChip(
                    text = when (preset) {
                        0 -> stringResource(R.string.preset_never)
                        else -> "$preset"
                    },
                    selected = preset == config.stopAfterTaps,
                    onClick = { onStopAfterTaps(preset) },
                )
            }
        }

        CompactNumberRow(
            label = stringResource(if (scrolling) R.string.label_scrolls else R.string.label_taps),
            value = budgetText,
            onValueChange = { value -> budgetText = value.filter(Char::isDigit).take(6) },
            isError = budgetText.isNotEmpty() && !budgetValid,
            onDone = {
                if (budgetValid && budgetParsed != config.stopAfterTaps) {
                    budgetParsed?.let(onStopAfterTaps)
                }
                focusManager.clearFocus()
            },
        )

        Text(
            text = stringResource(
                R.string.range_budget_format,
                ClickerConfig.MAX_STOP_AFTER_TAPS,
                noun,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text(
            text = when (config.stopAfterTaps) {
                ClickerConfig.NO_TAP_BUDGET -> stringResource(R.string.budget_runs_until_stopped)
                1 -> stringResource(R.string.budget_stops_after_one, nounOne)
                else -> stringResource(R.string.budget_stops_after_many, config.stopAfterTaps, noun)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A slim preset chip: 30 dp tall, 12 sp label, filled `primary` when selected like the switch. */
@Composable
private fun PresetChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val container = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(shape)
            .background(container)
            .border(1.dp, borderColor, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = MaterialTheme.typography.labelMedium, color = content)
    }
}

/** A label and a compact 36 dp numeric field on one line; the keyboard's Done key commits. */
@Composable
private fun CompactNumberRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    isError: Boolean,
    onDone: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val borderColor = if (isError) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier
                .width(84.dp)
                .height(36.dp)
                .semantics { contentDescription = label },
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .border(1.dp, borderColor, shape)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    innerTextField()
                }
            },
        )
    }
}

@Composable
private fun SwitchRow(
    label: String,
    hint: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = systemSwitchColors(),
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun TargetPickButton(
    text: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(36.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = if (active) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        ),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun cellLabel(cellIndex: Int): String {
    val row = GridGeometry.rowOf(cellIndex) + 1
    val column = GridGeometry.columnOf(cellIndex) + 1
    return stringResource(
        if (cellIndex == GridGeometry.CENTER_CELL_INDEX) {
            R.string.grid_cell_name_center
        } else {
            R.string.grid_cell_name
        },
        row,
        column,
    )
}

/** "52%" — two digits are enough to tell two spots apart and never look like a precision claim. */
private fun percentOf(fraction: Float): String = (fraction * 100f).roundToInt().toString() + "%"
