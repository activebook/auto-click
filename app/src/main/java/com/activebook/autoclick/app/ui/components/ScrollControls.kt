package com.activebook.autoclick.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.activebook.autoclick.app.domain.model.ClickerAction
import com.activebook.autoclick.app.domain.model.ScrollDirection

/** The two-segment action switch: Tap | Scroll. Shared by the Status card and the panel. */
@Composable
fun ActionSwitch(
    selected: ClickerAction,
    onSelect: (ClickerAction) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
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
            label = "Tap",
            active = selected == ClickerAction.TAP,
            enabled = enabled,
            onClick = { onSelect(ClickerAction.TAP) },
            modifier = Modifier.weight(1f),
        )
        ActionSegment(
            label = "Scroll",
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
    val shape = RoundedCornerShape(12.dp)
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
            style = MaterialTheme.typography.labelLarge,
            color = if (active) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/**
 * The app's direction d-pad: `↑` top-centre, `← ↓ →` on the second row. Each button is 48 dp tall
 * and of equal width; icon only, with a content description naming the direction.
 */
@Composable
fun DirectionPad(
    selected: ScrollDirection,
    onSelect: (ScrollDirection) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(modifier = Modifier.weight(1f))
            DirectionButton(
                direction = ScrollDirection.UP,
                selected = selected == ScrollDirection.UP,
                enabled = enabled,
                onClick = { onSelect(ScrollDirection.UP) },
                modifier = Modifier.weight(1f).height(48.dp),
            )
            Spacer(modifier = Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DirectionButton(
                direction = ScrollDirection.LEFT,
                selected = selected == ScrollDirection.LEFT,
                enabled = enabled,
                onClick = { onSelect(ScrollDirection.LEFT) },
                modifier = Modifier.weight(1f).height(48.dp),
            )
            DirectionButton(
                direction = ScrollDirection.DOWN,
                selected = selected == ScrollDirection.DOWN,
                enabled = enabled,
                onClick = { onSelect(ScrollDirection.DOWN) },
                modifier = Modifier.weight(1f).height(48.dp),
            )
            DirectionButton(
                direction = ScrollDirection.RIGHT,
                selected = selected == ScrollDirection.RIGHT,
                enabled = enabled,
                onClick = { onSelect(ScrollDirection.RIGHT) },
                modifier = Modifier.weight(1f).height(48.dp),
            )
        }
    }
}

/** The panel's direction picker: the same four arrows, 40 dp tall, in one compact row. */
@Composable
fun DirectionRow(
    selected: ScrollDirection,
    onSelect: (ScrollDirection) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Spatially ordered so the row reads like the d-pad: ← ↑ ↓ →.
        ROW_ORDER.forEach { direction ->
            DirectionButton(
                direction = direction,
                selected = selected == direction,
                enabled = enabled,
                onClick = { onSelect(direction) },
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp),
            )
        }
    }
}

@Composable
private fun DirectionButton(
    direction: ScrollDirection,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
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
    Box(
        modifier = modifier
            .clip(shape)
            .background(container)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = directionDescription(direction) },
        contentAlignment = Alignment.Center,
    ) {
        ArrowGlyph(color = content, direction = direction, modifier = Modifier.size(22.dp))
    }
}

private val ROW_ORDER = listOf(
    ScrollDirection.LEFT,
    ScrollDirection.UP,
    ScrollDirection.DOWN,
    ScrollDirection.RIGHT,
)

private fun directionDescription(direction: ScrollDirection): String = when (direction) {
    ScrollDirection.LEFT -> "Scroll left"
    ScrollDirection.RIGHT -> "Scroll right"
    ScrollDirection.UP -> "Scroll up"
    ScrollDirection.DOWN -> "Scroll down"
}