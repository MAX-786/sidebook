package io.github.max786.sidebook.ui.canvas

import android.view.MotionEvent
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What the surfaces that can be written on and zoomed have in common: pages and clips. */
@Stable
open class SurfaceTouch(val viewport: Viewport, private val scope: CoroutineScope) {
    /** Pixels for each dp. */
    var dp = 1f

    /** The ink layer asks this when a pointer goes down. */
    var mayWrite = false
    val eraserRadius: Float get() = 11f * dp

    private var penButton = false
    private var motion: Job? = null

    /** Compose does not pass on the buttons of a pen, so they are read from the event itself. */
    fun watchButtons(event: MotionEvent) {
        val buttons = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_SECONDARY
        penButton = event.buttonState and buttons != 0
    }

    /** The other end of the pen, or its button. */
    fun penErases(change: PointerInputChange): Boolean = change.type == PointerType.Eraser || (change.isPen && penButton)

    fun toPoints(position: Offset): Offset = viewport.placement.toPoints(position)

    fun stopMotion() {
        motion?.cancel()
        motion = null
    }

    fun move(block: suspend CoroutineScope.() -> Unit) {
        stopMotion()
        motion = scope.launch(block = block)
    }

    fun settle() = move { viewport.settle() }

    open fun onFingersTapped(count: Int) = Unit

    /** Two fingers moved sideways without zooming, while everything fits the screen. */
    open fun onSwiped(dx: Float) = Unit
}

val PointerInputChange.isPen: Boolean
    get() = type == PointerType.Stylus || type == PointerType.Eraser

/**
 * Leaves a pointer to the ink layer but keeps everything else away from it. The ink layer ignores
 * a pointer that was consumed when it went down, and drops a stroke whose pointer is consumed
 * later. When the hand touched first and the pen follows, the pen is returned and takes over.
 */
suspend fun AwaitPointerEventScope.letInkWrite(touch: SurfaceTouch, first: PointerInputChange): PointerInputChange? {
    touch.mayWrite = true
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (first.isPen) {
            event.changes.forEach { if (!it.isPen) it.consume() }
        } else {
            val pen = event.changes.firstOrNull { it.isPen && it.changedToDownIgnoreConsumed() }
            if (pen != null) {
                event.changes.forEach { if (!it.isPen) it.consume() }
                return pen
            }
            if (event.changes.count { it.pressed } > 1) {
                event.changes.forEach { it.consume() }
                pinch(touch)
                return null
            }
        }
        if (event.changes.none { it.pressed }) return null
    }
}

/**
 * Hands every movement of one pointer to [onMove] until it is lifted. Returns false when a second
 * finger turned the gesture into a pinch.
 */
suspend fun AwaitPointerEventScope.follow(
    touch: SurfaceTouch,
    first: PointerInputChange,
    onMove: (PointerInputChange) -> Unit,
): Boolean {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == first.id }
        val fingers = event.changes.count { it.pressed && !it.isPen }
        event.changes.forEach { it.consume() }
        if (!first.isPen && fingers > 1) {
            pinch(touch)
            return false
        }
        if (change == null || !change.pressed) {
            waitForAllUp()
            return true
        }
        onMove(change)
    }
}

/** Two fingers zoom and move. */
suspend fun AwaitPointerEventScope.pinch(touch: SurfaceTouch) {
    touch.mayWrite = false
    touch.stopMotion()
    var swipe = 0f
    var zoomed = 1f
    var travelled = 0f
    var fingers = currentEvent.changes.count { it.pressed }
    val start = currentEvent.changes.first().uptimeMillis
    val fits = !touch.viewport.isZoomed
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        fingers = maxOf(fingers, event.changes.count { it.pressed })
        travelled += event.changes.maxOf { it.positionChangeIgnoreConsumed().getDistance() }
        val held = event.changes.filter { it.pressed && it.previousPressed }
        if (held.size > 1) {
            val zoom = event.calculateZoom()
            val pan = event.calculatePan()
            swipe += pan.x
            zoomed *= zoom
            touch.viewport.transform(event.calculateCentroid(useCurrent = false), pan, zoom)
        } else if (held.size == 1 && touch.viewport.isZoomed) {
            touch.viewport.pan(held[0].positionChangeIgnoreConsumed())
        }
        event.changes.forEach { it.consume() }
        if (event.changes.none { it.pressed }) break
    }
    touch.settle()
    val lasted = currentEvent.changes.first().uptimeMillis - start
    when {
        travelled < viewConfiguration.touchSlop * 1.5f && lasted < 260 -> touch.onFingersTapped(fingers)
        fits && zoomed in 0.9f..1.12f && abs(swipe) > 70 * touch.dp -> touch.onSwiped(swipe)
    }
}

suspend fun AwaitPointerEventScope.waitForAllUp() {
    while (currentEvent.changes.any { it.pressed }) {
        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
