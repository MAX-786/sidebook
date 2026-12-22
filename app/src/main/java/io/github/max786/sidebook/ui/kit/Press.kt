package io.github.max786.sidebook.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import kotlinx.coroutines.launch

/** Fast at the start, soft at the end. For everything that answers a touch. */
val EaseOutStrong = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

/**
 * A touch target that gives way a little under the finger. Use it for every button and row, so
 * they all feel the same.
 */
@Composable
fun Modifier.pressable(
    shape: Shape,
    enabled: Boolean = true,
    role: Role = Role.Button,
    label: String? = null,
    pressedScale: Float = 0.97f,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    interactions: MutableInteractionSource = remember { MutableInteractionSource() },
    onClick: () -> Unit,
): Modifier {
    val reducedMotion = LocalReducedMotion.current
    val colors = Theme.colors
    val feedback = remember(reducedMotion, colors, pressedScale, shape) {
        PressFeedback(if (reducedMotion) 1f else pressedScale, colors.ink, colors.sheet, shape)
    }
    return clip(shape).combinedClickable(
        interactionSource = interactions,
        indication = feedback,
        enabled = enabled,
        role = role,
        onClickLabel = label,
        onLongClickLabel = onLongClickLabel,
        onLongClick = onLongClick,
        onClick = onClick,
    )
}

private data class PressFeedback(
    val pressedScale: Float,
    val tint: Color,
    val gap: Color,
    val shape: Shape,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource, this)
}

private class PressNode(
    private val interactions: InteractionSource,
    private val feedback: PressFeedback,
) : Modifier.Node(), DrawModifierNode {
    private val press = Animatable(0f)
    private var hovers = 0
    private var focused = false

    override fun onAttach() {
        coroutineScope.launch {
            interactions.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> launch { press.animateTo(1f, tween(90, easing = EaseOutStrong)) }
                    is PressInteraction.Release, is PressInteraction.Cancel ->
                        launch { press.animateTo(0f, tween(200, easing = EaseOutStrong)) }
                    is HoverInteraction.Enter -> hovers++
                    is HoverInteraction.Exit -> hovers--
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val amount = press.value
        scale(1f - (1f - feedback.pressedScale) * amount) {
            this@draw.drawContent()
        }
        val shade = 0.07f * amount + if (hovers > 0) 0.05f else 0f
        if (shade > 0f) drawRect(feedback.tint, alpha = shade)
        if (focused) {
            // Only with a keyboard. The outer half of each line is cut off, and the inner one is seen on dark buttons too.
            val edge = feedback.shape.createOutline(size, layoutDirection, this)
            drawOutline(edge, feedback.gap, style = Stroke(8.dp.toPx()))
            drawOutline(edge, feedback.tint, style = Stroke(4.dp.toPx()))
        }
    }
}
