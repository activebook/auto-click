package com.activebook.autoclick.app.domain.model

import com.activebook.autoclick.app.domain.geometry.GridGeometry
import com.activebook.autoclick.app.domain.geometry.RelativePoint

/**
 * Everything the user can configure. Immutable snapshot: a running session keeps its own copy,
 * so mid-run edits never mutate the schedule underneath the ticker.
 *
 * Instances are always created through [of], which clamps every field into its valid range.
 * [com.activebook.autoclick.app.data.ClickerConfigRepository] funnels stored values through the
 * same factory, so a corrupted preference file can never produce a zero interval.
 */
data class ClickerConfig(
    val cellIndex: Int,
    val intervalMs: Long,
    /** Stop by itself after this many delivered actions (taps or scrolls). 0 means "until stopped". */
    val stopAfterTaps: Int,
    val hapticOnTap: Boolean,
    val flashOnTap: Boolean,
    /** Cell centre (coarse) or exact point (precise). Defaults to the behaviour 1.3.0 shipped. */
    val targetMode: TargetMode = TargetMode.CELL,
    /** Only meaningful when [targetMode] is POINT. Stored as a fraction so it survives rotation. */
    val point: RelativePoint = RelativePoint.Center,
    /** One repeat of the loop: a tap at the target, or a swipe scroll in [scrollDirection]. */
    val action: ClickerAction = ClickerAction.TAP,
    /** Only meaningful when [action] is SCROLL: the direction the page moves. */
    val scrollDirection: ScrollDirection = ScrollDirection.DOWN,
) {
    val intervalSeconds: Int get() = (intervalMs / MS_PER_SECOND).toInt()

    val isExactPoint: Boolean get() = targetMode == TargetMode.POINT

    val isScrolling: Boolean get() = action == ClickerAction.SCROLL

    /** The target this config describes, in the form the engine resolves per tick. */
    val target: TapTarget get() = TapTarget(targetMode, cellIndex, point)

    companion object {
        const val MS_PER_SECOND = 1000L

        const val MIN_INTERVAL_SECONDS = 1
        const val MAX_INTERVAL_SECONDS = 3600
        const val DEFAULT_INTERVAL_SECONDS = 1

        const val MIN_INTERVAL_MS = MIN_INTERVAL_SECONDS * MS_PER_SECOND
        const val MAX_INTERVAL_MS = MAX_INTERVAL_SECONDS * MS_PER_SECOND
        const val DEFAULT_INTERVAL_MS = DEFAULT_INTERVAL_SECONDS * MS_PER_SECOND

        const val DEFAULT_CELL_INDEX = GridGeometry.CENTER_CELL_INDEX

        /** 0 = no budget. The upper bound only exists to keep the number sane in a text field. */
        const val NO_TAP_BUDGET = 0
        const val MAX_STOP_AFTER_TAPS = 100_000
        const val DEFAULT_STOP_AFTER_TAPS = NO_TAP_BUDGET

        val DEFAULT_SCROLL_DIRECTION = ScrollDirection.DOWN

        val Default = ClickerConfig(
            cellIndex = DEFAULT_CELL_INDEX,
            intervalMs = DEFAULT_INTERVAL_MS,
            stopAfterTaps = DEFAULT_STOP_AFTER_TAPS,
            hapticOnTap = true,
            flashOnTap = true,
            targetMode = TargetMode.CELL,
            point = RelativePoint.Center,
            action = ClickerAction.TAP,
            scrollDirection = DEFAULT_SCROLL_DIRECTION,
        )

        /** Clamps every field, so no caller can create a config the engine cannot honour. */
        fun of(
            cellIndex: Int,
            intervalMs: Long,
            stopAfterTaps: Int,
            hapticOnTap: Boolean,
            flashOnTap: Boolean,
            targetMode: TargetMode = TargetMode.CELL,
            point: RelativePoint = RelativePoint.Center,
            action: ClickerAction = ClickerAction.TAP,
            scrollDirection: ScrollDirection = DEFAULT_SCROLL_DIRECTION,
        ): ClickerConfig = ClickerConfig(
            cellIndex = cellIndex.coerceIn(0, GridGeometry.CELL_COUNT - 1),
            intervalMs = intervalMs.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS),
            stopAfterTaps = stopAfterTaps.coerceIn(NO_TAP_BUDGET, MAX_STOP_AFTER_TAPS),
            hapticOnTap = hapticOnTap,
            flashOnTap = flashOnTap,
            targetMode = targetMode,
            // Clamped in RelativePoint's factory, so a stale or hand-written fraction cannot aim
            // at a pixel outside the screen.
            point = RelativePoint.of(point.x, point.y),
            action = action,
            scrollDirection = scrollDirection,
        )

        fun ofSeconds(
            cellIndex: Int,
            intervalSeconds: Int,
            stopAfterTaps: Int,
            hapticOnTap: Boolean,
            flashOnTap: Boolean,
            targetMode: TargetMode = TargetMode.CELL,
            point: RelativePoint = RelativePoint.Center,
            action: ClickerAction = ClickerAction.TAP,
            scrollDirection: ScrollDirection = DEFAULT_SCROLL_DIRECTION,
        ): ClickerConfig = of(
            cellIndex = cellIndex,
            intervalMs = intervalSeconds.toLong() * MS_PER_SECOND,
            stopAfterTaps = stopAfterTaps,
            hapticOnTap = hapticOnTap,
            flashOnTap = flashOnTap,
            targetMode = targetMode,
            point = point,
            action = action,
            scrollDirection = scrollDirection,
        )
    }
}
