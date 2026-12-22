package io.github.max786.sidebook.ui.canvas

import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.ink.brush.Brush
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.InkTool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What the surfaces that can be written on and zoomed have in common: pages and clips. */
@Stable
open class SurfaceTouch(val viewport: Viewport, view: View, private val scope: CoroutineScope) {
    val wet = WetInk(view, viewport, scope)

    /** Pixels for each dp. */
    var dp = 1f
    val eraserRadius: Float get() = 11f * dp

    /**
     * The event that is being handled. Compose leaves out some of what a pen reports: its buttons,
     * and the pressure between two frames. Android uses the object again later, so it must not be kept.
     */
    lateinit var event: MotionEvent
        private set
    private var penButton = false
    private var penSeenAt = Long.MIN_VALUE / 2
    private var motion: Job? = null

    /** Has to see every event before anything else does. */
    fun see(event: MotionEvent) {
        this.event = event
        val buttons = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_SECONDARY
        penButton = event.buttonState and buttons != 0
        val type = event.getToolType(event.actionIndex)
        val isHovering = event.actionMasked in MotionEvent.ACTION_HOVER_MOVE..MotionEvent.ACTION_HOVER_EXIT
        if (!isHovering && (type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER)) penSeenAt = event.eventTime
    }

    /**
     * True for a hand that rests on the screen between two strokes. Where the pen and the hand are
     * reported as two devices, that hand seems to come down again whenever the pen has lifted.
     */
    fun isRestingHand(first: PointerInputChange): Boolean {
        if (first.type != PointerType.Touch) return false
        val comesDown = event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN
        return !comesDown || event.eventTime - penSeenAt < 200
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

    /** Whatever is still moving comes to rest at once, because the pen is already writing. */
    open fun holdStill() {
        stopMotion()
        viewport.settleNow()
    }

    open fun onFingersTapped(count: Int) = Unit

    /** Two fingers moved sideways without zooming, while everything fits the screen. */
    open fun onSwiped(dx: Float) = Unit
}

val PointerInputChange.isPen: Boolean
    get() = type == PointerType.Stylus || type == PointerType.Eraser

/**
 * True when the system takes a touch back, for example because it was the palm after all. Such
 * changes arrive consumed, and nothing else consumes a change before the code here sees it.
 */
val PointerEvent.isCancelled: Boolean
    get() = changes.any { it.isConsumed }

private fun PointerEvent.consume() = changes.forEach { it.consume() }

/** The pen, when it comes down with this event. */
fun PointerEvent.landingPen(): PointerInputChange? = changes.firstOrNull { it.isPen && it.changedToDownIgnoreConsumed() }

/**
 * Writes with one pointer on a [sheet] until it is lifted. When a hand touched first and the pen
 * follows, the pen is returned and takes over. So is a pen that lands again without having left.
 */
suspend fun AwaitPointerEventScope.write(
    touch: SurfaceTouch,
    first: PointerInputChange,
    sheet: Rect,
    tool: InkTool,
    brush: Brush,
    onWritten: (InkStroke) -> Unit,
): PointerInputChange? {
    val wet = touch.wet
    first.consume()
    wet.start(touch.event, first.position, sheet, tool, brush)
    try {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.isCancelled) return null
            val pen = event.landingPen()
            event.consume()
            if (!first.isPen) {
                if (pen != null) return pen
                if (event.changes.count { it.pressed } > 1) {
                    wet.cancel()
                    return pinch(touch)
                }
            }
            if (!wet.follow(touch.event)) {
                wet.finish()?.let(onWritten)
                return pen
            }
        }
    } finally {
        wet.cancel()
    }
}

/** Waits for the pen while a hand rests on the screen. Null when nothing touches it any more. */
suspend fun AwaitPointerEventScope.awaitPen(): PointerInputChange? {
    while (currentEvent.changes.any { it.pressed }) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val pen = event.landingPen()
        event.consume()
        if (pen != null) return pen
    }
    return null
}

/** How it ended when a pointer was followed. */
class Followed(
    /** False when it was not lifted: a second finger made it a pinch, the pen took over, or the system took the touch back. */
    val completed: Boolean,
    /** The pen, when it came down while a finger was at work. */
    val pen: PointerInputChange? = null,
)

/** Hands every movement of one pointer to [onMove] until it is lifted. */
suspend fun AwaitPointerEventScope.follow(
    touch: SurfaceTouch,
    first: PointerInputChange,
    onMove: (PointerInputChange) -> Unit,
): Followed {
    val device = touch.event.deviceId
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.isCancelled) return Followed(completed = false)
        val pen = event.landingPen()
        event.consume()
        if (first.isPen) {
            // The hand that holds the pen, on tablets that report it as another device.
            if (touch.event.deviceId != device) continue
        } else {
            if (pen != null) return Followed(completed = false, pen)
            if (event.changes.count { it.pressed } > 1) return Followed(completed = false, pinch(touch))
        }
        // Compose gives the pen a new number when another device was heard in between.
        val change = event.changes.firstOrNull { if (first.isPen) it.isPen else it.id == first.id }
        if (change == null || !change.pressed) return Followed(completed = true)
        onMove(change)
    }
}

/** Two fingers zoom and move. Returns the pen when it takes over. */
suspend fun AwaitPointerEventScope.pinch(touch: SurfaceTouch): PointerInputChange? {
    touch.stopMotion()
    var swipe = 0f
    var zoomed = 1f
    var travelled = 0f
    var fingers = currentEvent.changes.count { it.pressed }
    val start = currentEvent.changes.first().uptimeMillis
    val fits = !touch.viewport.isZoomed
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        // Two spots of the hand that holds the pen look like two fingers.
        val pen = event.landingPen()
        if (event.isCancelled || pen != null) {
            event.consume()
            touch.settle()
            return pen
        }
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
        event.consume()
        if (event.changes.none { it.pressed }) break
    }
    touch.settle()
    val lasted = currentEvent.changes.first().uptimeMillis - start
    when {
        travelled < viewConfiguration.touchSlop * 1.5f && lasted < 260 -> touch.onFingersTapped(fingers)
        fits && zoomed in 0.9f..1.12f && abs(swipe) > 70 * touch.dp -> touch.onSwiped(swipe)
    }
    return null
}
