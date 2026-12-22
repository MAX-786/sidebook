package io.github.max786.sidebook.ui.kit

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

/**
 * A small panel next to the control that opened it. It grows out of that control, so it is clear
 * where it came from. Put it in the same Box as the control.
 */
@Composable
fun Popover(
    open: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = open
    if (!visible.currentState && !visible.targetState && visible.isIdle) return

    var origin by remember { mutableStateOf(TransformOrigin(0.5f, 0f)) }
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val margin = with(LocalDensity.current) { 12.dp.roundToPx() }
    val position = remember(gap, margin) { BesideAnchor(gap, margin) { origin = it } }

    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val reducedMotion = LocalReducedMotion.current
        val transition = rememberTransition(visible, label = "popover")
        val progress by transition.animateFloat(
            transitionSpec = { tween(if (targetState) 170 else 110, easing = EaseOutStrong) },
            label = "popover progress",
        ) { if (it) 1f else 0f }
        val colors = Theme.colors
        val shape = RoundedCornerShape(18.dp)
        val shade = if (colors.isDark) Color.Black.copy(alpha = 0.8f) else colors.ink.copy(alpha = 0.3f)
        Column(
            modifier
                .then(if (open) Modifier else Modifier.withoutTouch())
                .graphicsLayer {
                    alpha = progress
                    if (!reducedMotion) {
                        scaleX = 0.94f + 0.06f * progress
                        scaleY = scaleX
                    }
                    transformOrigin = origin
                }
                .shadow(14.dp, shape, ambientColor = shade, spotColor = shade)
                .background(colors.sheet, shape)
                .border(1.dp, colors.line, shape)
                .verticalScroll(rememberScrollState())
                .padding(6.dp)
                .width(IntrinsicSize.Max)
                .widthIn(min = 210.dp, max = 340.dp),
            content = content,
        )
    }
}

/** For what is on its way out. A second tap would do the same thing again. */
private fun Modifier.withoutTouch() = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

@Composable
fun MenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    detail: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = Theme.colors
    val tint = if (enabled) colors.ink else colors.inkFaint
    Row(
        modifier
            .fillMaxWidth()
            .pressable(RoundedCornerShape(12.dp), enabled = enabled, pressedScale = 0.985f, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(start = 12.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.padding(end = 13.dp).size(22.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(text, style = Type.label, color = tint)
            if (detail != null) Text(detail, style = Type.meta, color = colors.inkSoft)
        }
        if (checked) Icon(Icons.Check, "Selected", tint = tint, modifier = Modifier.padding(start = 14.dp).size(20.dp))
    }
}

@Composable
fun MenuDivider() {
    androidx.compose.foundation.layout.Box(
        Modifier.padding(horizontal = 10.dp, vertical = 5.dp).fillMaxWidth().height(1.dp).background(Theme.colors.line),
    )
}

/** Below the anchor when there is room, above it otherwise, always inside the window. */
private class BesideAnchor(
    private val gap: Int,
    private val margin: Int,
    private val onPlaced: (TransformOrigin) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val center = anchorBounds.center.x
        val maxX = (windowSize.width - margin - popupContentSize.width).coerceAtLeast(margin)
        // Line up with the side of the anchor that leaves more room.
        val preferred = if (center > windowSize.width / 2) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val x = preferred.coerceIn(margin, maxX)
        val below = anchorBounds.bottom + gap
        val above = anchorBounds.top - gap - popupContentSize.height
        val fitsBelow = below + popupContentSize.height <= windowSize.height - margin
        val y = if (fitsBelow || above < margin) {
            below.coerceAtMost((windowSize.height - margin - popupContentSize.height).coerceAtLeast(margin))
        } else {
            above
        }
        val originX = ((center - x).toFloat() / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
        onPlaced(TransformOrigin(originX, if (y >= anchorBounds.bottom) 0f else 1f))
        return IntOffset(x, y)
    }
}
