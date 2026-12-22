package io.github.max786.sidebook.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlin.math.abs

val ButtonShape = RoundedCornerShape(14.dp)

enum class ButtonKind {
    /** The one thing to do here. */
    Primary,

    /** Everything else. */
    Quiet,

    /** Captures the screen. Red is kept for this. */
    Capture,
}

@Composable
fun SbButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val colors = Theme.colors
    val background = when (kind) {
        ButtonKind.Primary -> colors.ink
        ButtonKind.Quiet -> Color.Transparent
        ButtonKind.Capture -> colors.signal
    }
    val content = when (kind) {
        ButtonKind.Primary -> colors.sheet
        ButtonKind.Quiet -> colors.ink
        ButtonKind.Capture -> colors.onSignal
    }
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .pressable(ButtonShape, enabled = enabled, onClick = onClick)
            .background(background, ButtonShape)
            .then(if (kind == ButtonKind.Quiet) Modifier.border(1.5.dp, colors.line, ButtonShape) else Modifier)
            .height(48.dp)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        Text(text, style = Type.label, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Two buttons beside each other, as equal as their texts allow, or below each other where there is no room for both. */
@Composable
fun TwoButtons(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { (first, second), constraints ->
    val gap = 9.dp.roundToPx()
    val width = constraints.maxWidth
    val least = first.maxIntrinsicWidth(Constraints.Infinity)
    val most = width - gap - second.maxIntrinsicWidth(Constraints.Infinity)
    val isBeside = least <= most
    val part = if (isBeside) ((width - gap) / 2).coerceIn(least, most) else width
    val one = first.measure(Constraints.fixedWidth(part))
    val other = second.measure(Constraints.fixedWidth(if (isBeside) width - gap - part else width))
    val at = if (isBeside) IntOffset(part + gap, 0) else IntOffset(0, one.height + gap)
    layout(width, at.y + other.height) {
        one.place(0, 0)
        other.place(at)
    }
}

/** A button that is only an icon. [label] is read out by screen readers. */
@Composable
fun SbIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = Theme.colors
    val shape = RoundedCornerShape(size / 3.6f)
    val content = when {
        selected -> colors.sheet
        !enabled -> colors.inkFaint.copy(alpha = 0.55f)
        tint != Color.Unspecified -> tint
        else -> colors.ink
    }
    Box(
        modifier = modifier
            .semantics {
                contentDescription = label
                if (selected) this.selected = true
            }
            .pressable(
                shape = shape,
                enabled = enabled,
                pressedScale = 0.92f,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .background(if (selected) colors.ink else Color.Transparent, shape)
            .size(size),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(iconSize))
    }
}

/** A small button inside a bar of controls, such as the playback speed. */
@Composable
fun SbChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: ImageVector? = null,
) {
    val colors = Theme.colors
    val shape = RoundedCornerShape(12.dp)
    val content = if (selected) colors.sheet else colors.ink
    Row(
        modifier = modifier
            .semantics { this.selected = selected }
            .pressable(shape, onClick = onClick)
            .background(if (selected) colors.ink else Color.Transparent, shape)
            .then(if (selected) Modifier else Modifier.border(1.5.dp, colors.line, shape))
            .height(44.dp)
            .defaultMinSize(minWidth = 52.dp)
            .padding(horizontal = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(text, style = Type.labelSmall, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A colour to pick. The ring around the chosen one leaves a gap, so it works on every colour. */
@Composable
fun ColorDot(
    color: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dot: Dp = 20.dp,
    touch: Dp = 44.dp,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = Theme.colors
    Box(
        modifier = modifier
            .semantics {
                contentDescription = label
                this.selected = selected
            }
            .pressable(
                shape = CircleShape,
                pressedScale = 0.88f,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .size(touch),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(dot + 9.dp).border(2.dp, colors.ink, CircleShape))
        // Black on a dark bar and white on a light one would not be seen without an edge.
        val blendsIn = abs(color.luminance() - colors.sheet.luminance()) < 0.1f
        Box(
            Modifier
                .size(dot)
                .background(color, CircleShape)
                .border(1.dp, colors.ink.copy(alpha = if (blendsIn) 0.5f else 0.18f), CircleShape),
        )
    }
}
