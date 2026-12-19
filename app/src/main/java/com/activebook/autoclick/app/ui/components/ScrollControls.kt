package com.activebook.autoclick.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.activebook.autoclick.app.R
import com.activebook.autoclick.app.domain.model.ClickerAction
import com.activebook.autoclick.app.domain.model.ScrollDirection

/** The two-segment action switch: Tap | Scroll. Shared by the Control card and the panel. */
@Composable
fun ActionSwitch(
    selected: ClickerAction,
    onSelect: (ClickerAction) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 34.dp,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            // Locked (dimmed, inert) while running: the action is chosen while idle.
            .alpha(if (enabled) 1f else 0.5f),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ActionSegment(
            label = stringResource(R.string.action_tap),
            active = selected == ClickerAction.TAP,
            enabled = enabled,
            onClick = { onSelect(ClickerAction.TAP) },
            modifier = Modifier.weight(1f),
        )
        ActionSegment(
            label = stringResource(R.string.action_scroll),
            active = selected == ClickerAction.SCROLL,
            enabled = enabled,
            onClick = { onSelect(ClickerAction.SCROLL) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ActionSegment(
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(shape)
            .background(
                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            )
            .selectable(selected = active, enabled = enabled, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/**
 * The direction picker: one slim row of four equal-width icon-only buttons, ordered spatially
 * `← ↑ ↓ →`. Selected = filled `primary` with an `onPrimary` arrow; unselected = `surfaceVariant`
 * with an `onSurfaceVariant` arrow. Shared by the app's Where to scroll card and the panel.
 */
@Composable
fun DirectionRow(
    selected: ScrollDirection,
    onSelect: (ScrollDirection) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 32.dp,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ROW_ORDER.forEach { direction ->
            DirectionButton(
                direction = direction,
                selected = selected == direction,
                onClick = { onSelect(direction) },
                modifier = Modifier
                    .weight(1f)
                    .height(height),
            )
        }
    }
}

@Composable
private fun DirectionButton(
    direction: ScrollDirection,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    val container = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val contentDesc = stringResource(directionDescriptionRes(direction))
    Box(
        modifier = modifier
            .clip(shape)
            .background(container)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        ArrowGlyph(color = content, direction = direction, modifier = Modifier.size(16.dp))
    }
}

private val ROW_ORDER = listOf(
    ScrollDirection.LEFT,
    ScrollDirection.UP,
    ScrollDirection.DOWN,
    ScrollDirection.RIGHT,
)

private fun directionDescriptionRes(direction: ScrollDirection): Int = when (direction) {
    ScrollDirection.LEFT -> R.string.direction_left_cd
    ScrollDirection.RIGHT -> R.string.direction_right_cd
    ScrollDirection.UP -> R.string.direction_up_cd
    ScrollDirection.DOWN -> R.string.direction_down_cd
}