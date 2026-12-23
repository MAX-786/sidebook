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
import kotlinx.coroutines.CancellationException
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
        if (!event.isHovering && (type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER)) penSeenAt = event.eventTime
    }

    /**
     * True for a hand that rests on the screen between two strokes. Where the pen and the hand are
     * reported as two devices, that hand seems to come down again whenever the pen has lifted.
     */
    fun isRestingHand(first: PointerInputChange): Boolean {
        if (!first.isFinger) return false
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

/** Tools that touch the screen in place of the user, such as Voice Access, do not say what they are. */
val PointerInputChange.isFinger: Boolean
    get() = type == PointerType.Touch || type == PointerType.Unknown

/** True for a pen or a mouse near the screen that does not touch it. */
internal val MotionEvent.isHovering: Boolean
    get() = when (actionMasked) {
        MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_EXIT -> true
        else -> false
    }

/**
 * True when the system takes back everything that touches the screen, for example because it was
 * the palm after all. Compose reports this with an event of its own, which has none of Android
 * behind it. A touch that merely arrives consumed is a hand that rests beside the pen.
 */
val PointerEvent.isCancelled: Boolean
    get() = motionEvent == null

private fun PointerEvent.consume() = changes.forEach { it.consume() }

/** The pen, when it comes down with this event. */
fun PointerEvent.landingPen(): PointerInputChange? = changes.firstOrNull { it.isPen && it.changedToDownIgnoreConsumed() }

/**
 * Writes with one pointer on a [sheet] until it is lifted. When a hand touched first and the pen
 * follows, the pen is returned and takes over. So is a pen that lands again without having left.
 * When the screen closes meanwhile, for example for a capture, what was written so far counts.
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
    touch.viewport.isInUse = true
    try {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.isCancelled) {
                // A screen that closes says the same at first, and ends all this right afterwards.
                return withTimeoutOrNull(1) { awaitPointerEvent(PointerEventPass.Initial) }?.landingPen()
            }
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
    } catch (closed: CancellationException) {
        wet.finish()?.let(onWritten)
        throw closed
    } finally {
        wet.cancel()
        touch.viewport.isInUse = false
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
    /** The pen, when it came down meanwhile. */
    val pen: PointerInputChange? = null,
)

/** Hands every movement of one pointer to [onMove] until it is lifted. */
suspend fun AwaitPointerEventScope.follow(
    touch: SurfaceTouch,
    first: PointerInputChange,
    onMove: (PointerInputChange) -> Unit,
): Followed {
    touch.viewport.isInUse = true
    try {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.isCancelled) return Followed(completed = false)
            val pen = event.landingPen()
            event.consume()
            // A pen that lands again has left before, even if nothing told so.
            if (pen != null) return Followed(completed = first.isPen, pen)
            if (!first.isPen && event.changes.count { it.pressed } > 1) return Followed(completed = false, pinch(touch))
            val change = event.changes.firstOrNull { it.id == first.id }
            if (change == null || !change.pressed) return Followed(completed = true)
            onMove(change)
        }
    } finally {
        touch.viewport.isInUse = false
    }
}

/** Two fingers zoom and move. Returns the pen when it takes over. */
suspend fun AwaitPointerEventScope.pinch(touch: SurfaceTouch): PointerInputChange? {
    touch.stopMotion()
    // From here on it is the content that moves.
    touch.viewport.isInUse = false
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
