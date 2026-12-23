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
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity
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
open class SurfaceTouch(val viewport: Viewport, protected val view: View, protected val scope: CoroutineScope) {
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
    private var penNearAt = Long.MIN_VALUE / 2
    private var motion: Job? = null

    /** Has to see every event before anything else does. */
    fun see(event: MotionEvent) {
        this.event = event
        val buttons = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_SECONDARY
        penButton = event.buttonState and buttons != 0
        val type = event.getToolType(event.actionIndex)
        if (type != MotionEvent.TOOL_TYPE_STYLUS && type != MotionEvent.TOOL_TYPE_ERASER) return
        penNearAt = event.eventTime
        if (!event.isHovering) penSeenAt = event.eventTime
    }

    /** True while somebody has the pen in the hand, and may put that hand down on the screen. */
    val isPenNear: Boolean get() = event.eventTime - penNearAt < 1_500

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

    open fun settle() = move { viewport.settle() }

    /** Two fingers move the content by [pan], and zoom it around [center]. */
    open fun pinch(center: Offset, pan: Offset, change: Float) = viewport.transform(center, pan, change)

    /** One finger moves the content. */
    open fun pan(by: Offset) = viewport.pan(by)

    /** The fingers that moved the content let go of it. */
    open fun release(velocity: Velocity) = settle()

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

/** Hands every movement of one pointer to [onMove] until it is lifted. A finger can be the first of two: then [onPinch] is called. */
suspend fun AwaitPointerEventScope.follow(
    touch: SurfaceTouch,
    first: PointerInputChange,
    onPinch: () -> Unit = {},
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
            if (!first.isPen && event.changes.count { it.pressed } > 1) {
                onPinch()
                return Followed(completed = false, pinch(touch))
            }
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
    var swipe = Offset.Zero
    var zoomed = 1f
    var travelled = 0f
    var fingers = currentEvent.changes.count { it.pressed }
    val start = currentEvent.changes.first().uptimeMillis
    val fits = !touch.viewport.isZoomed
    val isWhole = touch.viewport.filling == Filling.Whole
    // Two fingers never stay quite as far apart. What is as wide as the screen stays so until they clearly mean to zoom.
    var zooms = isWhole
    // The hand that holds the pen often touches the screen in two spots, just before the pen does.
    var rests = !isWhole && touch.isPenNear
    val velocity = VelocityTracker()
    var way = Offset.Zero
    var movedAt = start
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
            swipe += pan
            way += pan
            zoomed *= zoom
            if (zoomed !in LEVEL) zooms = true
            if (zooms || way.getDistance() > 3 * viewConfiguration.touchSlop) rests = false
            if (!rests) touch.pinch(event.calculateCentroid(useCurrent = false), pan, if (zooms) zoom else 1f)
        } else if (held.size == 1 && (!isWhole || touch.viewport.isZoomed)) {
            // One finger may stay a moment longer than the other, and goes on moving the content.
            val step = held[0].positionChangeIgnoreConsumed()
            way += step
            if (!rests) touch.pan(step)
        }
        if (held.isNotEmpty()) {
            movedAt = held[0].uptimeMillis
            velocity.addPosition(movedAt, way)
        }
        event.consume()
        if (event.changes.none { it.pressed }) break
    }
    val end = currentEvent.changes.first().uptimeMillis
    val isLevel = zoomed in LEVEL
    when {
        travelled < viewConfiguration.touchSlop * 1.5f && end - start < 260 -> {
            touch.settle()
            touch.onFingersTapped(fingers)
        }
        fits && isLevel && abs(swipe.x) > 70 * touch.dp && abs(swipe.x) > 1.5f * abs(swipe.y) -> {
            touch.settle()
            touch.onSwiped(swipe.x)
        }
        // Content that was zoomed stays where it was put. So does what the fingers held still at the end.
        else -> touch.release(if (isLevel && !rests && end - movedAt < 40) velocity.calculateVelocity() else Velocity.Zero)
    }
    return null
}

/** How much closer or further apart two fingers can come while they only move something. */
private val LEVEL = 0.9f..1.12f
