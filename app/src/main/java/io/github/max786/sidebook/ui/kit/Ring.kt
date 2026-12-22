package io.github.max786.sidebook.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.ui.theme.Theme

/**
 * A ring around something chosen. It leaves a gap and lies outside, because paper is light in both
 * themes: an edge on the paper itself would not be seen in the dark one.
 */
@Composable
fun Modifier.ring(visible: Boolean, corner: Dp, gap: Dp = 3.dp, width: Dp = 2.5.dp): Modifier {
    if (!visible) return this
    val color = Theme.colors.ink
    return drawBehind {
        val out = (gap + width / 2).toPx()
        drawRoundRect(
            color,
            topLeft = Offset(-out, -out),
            size = Size(size.width + 2 * out, size.height + 2 * out),
            cornerRadius = CornerRadius(corner.toPx() + out),
            style = Stroke(width.toPx()),
        )
    }
}
