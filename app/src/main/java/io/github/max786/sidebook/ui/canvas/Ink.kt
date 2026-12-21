package io.github.max786.sidebook.ui.canvas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** From the screen to points, for the ink layer. A new object only when the placement changes. */
@Composable
fun rememberWorldTransform(placement: Placement): Matrix = remember(placement) {
    Matrix().apply {
        scale(1f / placement.scale, 1f / placement.scale)
        translate(-placement.origin.x, -placement.origin.y)
    }
}

/** Ink that is still wet lies above the whole screen. This keeps it on the [sheets]. */
fun inkMask(screen: Size, sheets: List<Rect>, placement: Placement): Path {
    val outside = Path().apply { addRect(Rect(Offset.Zero, screen)) }
    val inside = Path().apply {
        sheets.forEach { addRect(Rect(placement.toScreen(it.topLeft), placement.toScreen(it.bottomRight))) }
    }
    return Path.combine(PathOperation.Difference, outside, inside)
}

/** A dashed line that can be seen on white paper as well as on a dark picture. */
fun DrawScope.drawSelectionLine(path: Path) {
    drawPath(path, Color.White.copy(alpha = 0.85f), style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(
        path,
        Color(0xFF17191C),
        style = Stroke(
            1.6.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
        ),
    )
}

/** The outline of the eraser while it is in use. */
fun DrawScope.drawEraser(center: Offset, radius: Float) {
    drawCircle(Color.White.copy(alpha = 0.55f), radius, center)
    drawCircle(Color(0xFF17191C), radius, center, style = Stroke(1.5.dp.toPx()))
}
