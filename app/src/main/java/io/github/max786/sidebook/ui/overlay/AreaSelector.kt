package io.github.max786.sidebook.ui.overlay

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.toRect
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How far from a side of the frame a finger may be to pull at it. */
private val REACH = 30.dp

/** Choosing a part of the screen, on a picture of it that holds still. */
@Composable
fun AreaSelector(
    still: ImageBitmap,
    /** The part that was chosen the last time. */
    last: IntRect?,
    /** All of the screen, or the side of it with the video. */
    place: IntRect,
    /** The part of the screen that the bars of the system leave free. A touch on them goes to them. */
    safeArea: IntRect,
    onCancel: () -> Unit,
    onChosen: (IntRect, record: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val screen = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        // On Android 10, this window ends at the bar with the buttons, and the still is drawn smaller in it.
        val across = still.width / screen.width
        val down = still.height / screen.height
        fun IntRect.here() = Rect(left / across, top / down, right / across, bottom / down)
        val fromTop = with(density) { max(34.dp, safeArea.top.toDp() + 12.dp) }
        val fromBottom = with(density) { max(34.dp, maxHeight - safeArea.bottom.toDp() + 12.dp) }
        var buttonsHeight by remember { mutableIntStateOf(with(density) { 60.dp.roundToPx() }) }
        // The buttons stay clear of the frame and its corners, on whichever side has room.
        val gap = with(density) { 14.dp.toPx() }
        val roomAbove = with(density) { fromTop.toPx() } + buttonsHeight + gap
        val roomBelow = with(density) { fromBottom.toPx() } + buttonsHeight + gap
        val smallest = with(density) { 64.dp.toPx() }
        var frame by remember(screen) {
            val side = place.here()
            val start = last?.here() ?: Rect(
                left = side.left + 0.2f * side.width,
                top = side.top + 0.16f * side.height,
                right = side.left + 0.8f * side.width,
                bottom = min(side.top + 0.8f * side.height, screen.height - roomBelow),
            )
            mutableStateOf(start.atLeast(smallest, screen))
        }
        var isMoving by remember { mutableStateOf(false) }
        KeepBackAway(frame)
        Canvas(
            Modifier.fillMaxSize().pointerInput(screen) {
                val reach = REACH.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val before = frame
                    val grip = gripAt(before, before.intersect(safeArea.toRect()), down.position, reach)
                    try {
                        drag(down.id) { change ->
                            val by = change.position - down.position
                            // A tap beside the frame must not throw it away.
                            if (!isMoving && by.getDistance() < viewConfiguration.touchSlop) return@drag
                            isMoving = true
                            frame = if (grip == null) drawn(down.position, change.position, screen, smallest) else before.pulled(grip, by, screen, smallest)
                            change.consume()
                        }
                    } finally {
                        isMoving = false
                    }
                }
            },
        ) {
            drawImage(still, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            around(frame)
        }
        val area = Rect(frame.left * across, frame.top * down, frame.right * across, frame.bottom * down).roundToIntRect()
        val atTop = frame.bottom > screen.height - roomBelow && frame.top > roomAbove
        val alpha by animateFloatAsState(if (isMoving) 0f else 1f, tween(if (isMoving) 90 else 160))
        // On a phone held upright they do not fit beside each other.
        FlowRow(
            Modifier
                .align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter)
                .padding(start = 12.dp, top = fromTop, end = 12.dp, bottom = fromBottom)
                .onSizeChanged { buttonsHeight = it.height }
                .graphicsLayer { this.alpha = alpha }
                .background(Theme.colors.sheet, RoundedCornerShape(18.dp))
                .border(1.dp, Theme.colors.line, RoundedCornerShape(18.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PillButton("Cancel", onClick = onCancel)
            PillButton("Record clip", Icons.Clip) { onChosen(area, true) }
            PillButton("Screenshot", Icons.Capture, isMain = true) { onChosen(area, false) }
        }
    }
}

/**
 * A side of the frame that lies at the edge of the screen could not be pulled there: Android would take
 * that for the Back gesture. It grants an app 200 dp at each edge, enough for the corners and the middle.
 */
@Composable
private fun KeepBackAway(frame: Rect) {
    for (x in listOf(frame.left, frame.right)) {
        for (y in listOf(frame.top, frame.center.y, frame.bottom)) {
            Box(
                Modifier
                    .offset { IntOffset((x - REACH.toPx()).roundToInt(), (y - REACH.toPx()).roundToInt()) }
                    .size(REACH * 2)
                    .systemGestureExclusion(),
            )
        }
    }
}

@Composable
private fun PillButton(text: String, icon: ImageVector? = null, isMain: Boolean = false, onClick: () -> Unit) {
    val colors = Theme.colors
    val shape = RoundedCornerShape(13.dp)
    val content = if (isMain) colors.onSignal else colors.ink
    Row(
        Modifier
            .pressable(shape, onClick = onClick)
            .background(if (isMain) colors.signal else Color.Transparent, shape)
            .height(48.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
        Text(text, style = Type.label, color = content, maxLines = 1)
    }
}

/** Which sides of the frame follow the finger. All of them when it is moved as a whole. */
internal data class Grip(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean)

/** [free] is the part of the frame beside the bars of the system. There, the sides that lie under a bar can be held. */
internal fun gripAt(frame: Rect, free: Rect, at: Offset, reach: Float): Grip? {
    if (!frame.inflate(reach).contains(at)) return null
    // Inside a small frame the sides must leave some room in the middle to move it.
    val inner = min(reach, min(free.width, free.height) / 3)
    val left = at.x < free.left + inner
    val right = !left && at.x > free.right - inner
    val top = at.y < free.top + inner
    val bottom = !top && at.y > free.bottom - inner
    return if (left || right || top || bottom) Grip(left, top, right, bottom) else Grip(true, true, true, true)
}

/** Never fails, unlike coerceIn: rounding can move [from] past [to]. */
private fun Float.within(from: Float, to: Float) = min(max(this, from), to)

/** Large enough to be held. An area chosen on a tablet held upright can be very flat on its side. */
internal fun Rect.atLeast(smallest: Float, screen: Size): Rect {
    fun span(from: Float, to: Float, end: Float): Pair<Float, Float> {
        val size = min(max(to - from, smallest), end)
        val start = ((from + to - size) / 2).within(0f, end - size)
        return start to start + size
    }
    val (left, right) = span(left, right, screen.width)
    val (top, bottom) = span(top, bottom, screen.height)
    return Rect(left, top, right, bottom)
}

internal fun Rect.pulled(grip: Grip, by: Offset, screen: Size, smallest: Float): Rect {
    if (grip.left && grip.right) return translate(by.x.within(-left, screen.width - right), by.y.within(-top, screen.height - bottom))
    return Rect(
        left = if (grip.left) (left + by.x).within(0f, right - smallest) else left,
        top = if (grip.top) (top + by.y).within(0f, bottom - smallest) else top,
        right = if (grip.right) max(right + by.x, left + smallest).within(0f, screen.width) else right,
        bottom = if (grip.bottom) max(bottom + by.y, top + smallest).within(0f, screen.height) else bottom,
    )
}

/** A new frame between two points. */
private fun drawn(from: Offset, to: Offset, screen: Size, smallest: Float): Rect {
    fun span(a: Float, b: Float, end: Float): Pair<Float, Float> {
        val size = max(abs(b - a), smallest)
        val start = (if (b < a) a - size else a).within(0f, end - size)
        return start to start + size
    }
    val (left, right) = span(from.x, to.x.within(0f, screen.width), screen.width)
    val (top, bottom) = span(from.y, to.y.within(0f, screen.height), screen.height)
    return Rect(left, top, right, bottom)
}

private fun DrawScope.around(frame: Rect) {
    val dim = Color(0xFF090A0C).copy(alpha = 0.62f)
    drawRect(dim, size = Size(size.width, frame.top))
    drawRect(dim, Offset(0f, frame.bottom), Size(size.width, size.height - frame.bottom))
    drawRect(dim, Offset(0f, frame.top), Size(frame.left, frame.height))
    drawRect(dim, Offset(frame.right, frame.top), Size(size.width - frame.right, frame.height))
    // On white piano keys the white frame would be lost without a dark edge.
    val edge = Color.Black.copy(alpha = 0.45f)
    val line = 2.dp.toPx()
    val hair = 1.dp.toPx()
    drawRect(edge, frame.topLeft, frame.size, style = Stroke(line + 2 * hair))
    drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(line))
    corners(frame, edge, hair)
    corners(frame, Color.White, 0f)
}

/** The corners to pull at, drawn [wider] on every side. */
private fun DrawScope.corners(frame: Rect, color: Color, wider: Float) {
    val thick = 5.dp.toPx()
    val long = 26.dp.toPx()
    // The corners stay inside the screen, where a finger can get at them.
    val inner = thick / 2
    for ((x, wayX) in listOf(frame.left to 1f, frame.right to -1f)) {
        for ((y, wayY) in listOf(frame.top to 1f, frame.bottom to -1f)) {
            val corner = Offset(x + inner * wayX, y + inner * wayY)
            drawLine(color, corner - Offset((inner + wider) * wayX, 0f), corner + Offset((long + wider) * wayX, 0f), thick + 2 * wider)
            drawLine(color, corner - Offset(0f, (inner + wider) * wayY), corner + Offset(0f, (long + wider) * wayY), thick + 2 * wider)
        }
    }
}

/** A frame around the area that is being recorded, just outside of it so that it is not in the clip. */
@Composable
fun RecordedArea(area: Rect) {
    val color = Theme.colors.signal
    Canvas(Modifier.fillMaxSize()) {
        val stroke = 2.5.dp.toPx()
        val outside = area.inflate(stroke / 2 + 1f)
        drawRect(color, outside.topLeft, outside.size, style = Stroke(stroke))
    }
}
