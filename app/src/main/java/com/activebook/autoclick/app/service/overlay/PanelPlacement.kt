package com.activebook.autoclick.app.service.overlay

import com.activebook.autoclick.app.domain.geometry.ScreenRect

/** Pure geometry for anchoring the overlay panel next to the floating hand. */
internal object PanelPlacement {

    /**
     * - Hand on the left half -> panel sits to its right (`bubble.right + gap`).
     * - Hand on the right half (or right edge) -> panel sits to its left (`bubble.left - gap - panelWidth`).
     * - Vertically centred on the hand (`bubble.centerY - panelHeight / 2`), clamped to [area].
     */
    fun position(
        bubble: ScreenRect,
        area: ScreenRect,
        panelWidth: Int,
        panelHeight: Int,
        gap: Int,
    ): Pair<Int, Int> {
        if (area.isEmpty || bubble.isEmpty) return Pair(bubble.left.toInt(), bubble.top.toInt())
        val onLeftHalf = bubble.center.x < area.center.x
        val preferredX = if (onLeftHalf) {
            (bubble.right + gap).toInt()
        } else {
            (bubble.left - gap - panelWidth).toInt()
        }
        val minX = area.left.toInt()
        val maxX = maxOf(minX, (area.right - panelWidth).toInt())
        val minY = area.top.toInt()
        val maxY = maxOf(minY, (area.bottom - panelHeight).toInt())
        val x = preferredX.coerceIn(minX, maxX)
        val y = (bubble.center.y - panelHeight / 2f).toInt().coerceIn(minY, maxY)
        return x to y
    }
}
