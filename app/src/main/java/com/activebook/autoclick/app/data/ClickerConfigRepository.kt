package com.activebook.autoclick.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.activebook.autoclick.app.domain.geometry.RelativePoint
import com.activebook.autoclick.app.domain.model.ClickerAction
import com.activebook.autoclick.app.domain.model.ClickerConfig
import com.activebook.autoclick.app.domain.model.ScrollDirection
import com.activebook.autoclick.app.domain.model.TargetMode
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.clickerDataStore: DataStore<Preferences> by preferencesDataStore(name = "clicker_config")

/** Persisted bubble position, in screen pixels. */
data class OverlayPosition(val x: Int, val y: Int)

/**
 * Persists the user's action (tap or scroll), target (a cell, an exact point as a fraction of the
 * screen, or a scroll direction), the interval and preferences, plus the floating bubble position.
 *
 * Every read goes through [ClickerConfig.of], so a malformed or partially written store can
 * never produce an invalid interval or an out-of-range cell.
 */
class ClickerConfigRepository(context: Context) {

    private val dataStore = context.applicationContext.clickerDataStore

    private val safeData: Flow<Preferences> = dataStore.data
        .catch { throwable ->
            if (throwable is IOException) emit(emptyPreferences()) else throw throwable
        }

    val config: Flow<ClickerConfig> = safeData
        .map { preferences -> preferences.toConfig() }

    val bubblePosition: Flow<OverlayPosition?> = safeData
        .map { preferences ->
            val x = preferences[Keys.BUBBLE_X]
            val y = preferences[Keys.BUBBLE_Y]
            if (x != null && y != null && x >= 0 && y >= 0) OverlayPosition(x, y) else null
        }

    /**
     * Whether the floating hand is allowed on screen. A user preference on top of the overlay
     * permission (ADR-021): hiding the hand also stops the run, so this is never a silent
     * "headless" mode. Defaults to shown; an older store without the key behaves as before.
     */
    val handVisible: Flow<Boolean> = safeData
        .map { preferences -> preferences[Keys.HAND_VISIBLE] ?: true }

    suspend fun setHandVisible(visible: Boolean) {
        dataStore.edit { preferences -> preferences[Keys.HAND_VISIBLE] = visible }
    }

    suspend fun updateConfig(config: ClickerConfig) {
        editConfig { config }
    }

    /**
     * Atomically reads the latest persisted config, applies [transform], and writes the clamped
     * result inside one DataStore transaction so concurrent edits never clobber each other.
     */
    suspend fun editConfig(transform: (ClickerConfig) -> ClickerConfig) {
        dataStore.edit { preferences ->
            val current = preferences.toConfig()
            val candidate = transform(current)
            val next = ClickerConfig.of(
                cellIndex = candidate.cellIndex,
                intervalMs = candidate.intervalMs,
                stopAfterTaps = candidate.stopAfterTaps,
                hapticOnTap = candidate.hapticOnTap,
                flashOnTap = candidate.flashOnTap,
                targetMode = candidate.targetMode,
                point = candidate.point,
                action = candidate.action,
                scrollDirection = candidate.scrollDirection,
            )
            if (next == current) return@edit
            preferences[Keys.CELL_INDEX] = next.cellIndex
            preferences[Keys.TARGET_MODE] = next.targetMode.name
            preferences[Keys.TARGET_X] = next.point.x
            preferences[Keys.TARGET_Y] = next.point.y
            preferences[Keys.INTERVAL_MS] = next.intervalMs
            preferences[Keys.STOP_AFTER_TAPS] = next.stopAfterTaps
            preferences[Keys.HAPTIC] = next.hapticOnTap
            preferences[Keys.FLASH] = next.flashOnTap
            preferences[Keys.ACTION] = next.action.name
            preferences[Keys.SCROLL_DIRECTION] = next.scrollDirection.name
        }
    }

    suspend fun saveBubblePosition(x: Int, y: Int) {
        dataStore.edit { preferences ->
            preferences[Keys.BUBBLE_X] = x
            preferences[Keys.BUBBLE_Y] = y
        }
    }

    private fun Preferences.toConfig(): ClickerConfig = ClickerConfig.of(
        cellIndex = this[Keys.CELL_INDEX] ?: ClickerConfig.DEFAULT_CELL_INDEX,
        // Any unknown or missing mode falls back to cells: an older store (no keys at all) must
        // behave exactly like it did before precise points existed.
        targetMode = this[Keys.TARGET_MODE]?.let { stored ->
            TargetMode.entries.firstOrNull { it.name == stored }
        } ?: TargetMode.CELL,
        point = RelativePoint.of(
            x = this[Keys.TARGET_X] ?: RelativePoint.Center.x,
            y = this[Keys.TARGET_Y] ?: RelativePoint.Center.y,
        ),
        intervalMs = this[Keys.INTERVAL_MS] ?: ClickerConfig.DEFAULT_INTERVAL_MS,
        stopAfterTaps = this[Keys.STOP_AFTER_TAPS] ?: ClickerConfig.DEFAULT_STOP_AFTER_TAPS,
        hapticOnTap = this[Keys.HAPTIC] ?: true,
        flashOnTap = this[Keys.FLASH] ?: true,
        // Unknown or missing falls back to the 1.6.x behaviour: tap, and scroll down if switched.
        action = this[Keys.ACTION]?.let { stored ->
            ClickerAction.entries.firstOrNull { it.name == stored }
        } ?: ClickerAction.TAP,
        scrollDirection = this[Keys.SCROLL_DIRECTION]?.let { stored ->
            ScrollDirection.entries.firstOrNull { it.name == stored }
        } ?: ClickerConfig.DEFAULT_SCROLL_DIRECTION,
    )

    private object Keys {
        val CELL_INDEX = intPreferencesKey("cell_index")
        val TARGET_MODE = stringPreferencesKey("target_mode")
        val TARGET_X = floatPreferencesKey("target_x")
        val TARGET_Y = floatPreferencesKey("target_y")
        val INTERVAL_MS = longPreferencesKey("interval_ms")
        val STOP_AFTER_TAPS = intPreferencesKey("stop_after_taps")
        val HAPTIC = booleanPreferencesKey("haptic_on_tap")
        val FLASH = booleanPreferencesKey("flash_on_tap")
        val BUBBLE_X = intPreferencesKey("bubble_x")
        val BUBBLE_Y = intPreferencesKey("bubble_y")
        val HAND_VISIBLE = booleanPreferencesKey("hand_visible")
        val ACTION = stringPreferencesKey("action")
        val SCROLL_DIRECTION = stringPreferencesKey("scroll_direction")
    }
}
