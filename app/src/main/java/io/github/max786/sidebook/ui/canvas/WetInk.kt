package io.github.max786.sidebook.ui.canvas

import android.os.Build
import android.util.Log
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import androidx.input.motionprediction.MotionEventPredictor
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.InkTool
import io.github.max786.sidebook.ink.PagePainter
import io.github.max786.sidebook.ink.bounds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The stroke that is being written. It belongs to the sheet the pen came down on, and it is
 * finished the moment the pen lifts.
 *
 * The ink library has a layer of its own for this. That one hands strokes over up to half a second
 * later, and loses them when the page is turned or left before that.
 */
@Stable
class WetInk(private val view: View, private val viewport: Viewport, private val scope: CoroutineScope) {
    private val stroke = InProgressStroke()
    private val inputs = MutableStrokeInputBatch()
    private val predictor by lazy { MotionEventPredictor.newInstance(view) }

    /** Null while there is nothing to draw. */
    private var tool by mutableStateOf<InkTool?>(null)

    /** Changes with every movement, so that only the layer that reads it is drawn again. */
    private var version by mutableIntStateOf(0)
    private var drying: Job? = null

    // The pointer that writes, by the names Android gives it.
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var device = 0
    private var kind = InputToolType.UNKNOWN

    /** From the view to the canvas. */
    private var shift = Offset.Zero
    private var sheet = Rect.Zero
    private var unitLengthCm = 0f
    private var began = 0L
    private var last = Input(0f, 0f, 0L)
    private var needsUpdate = false

    val isWriting: Boolean get() = pointer != MotionEvent.INVALID_POINTER_ID

    /** The pointer that has just come down at [position] on the canvas starts writing on [sheet]. */
    fun start(event: MotionEvent, position: Offset, sheet: Rect, tool: InkTool, brush: Brush) {
        drying?.cancel()
        val index = event.actionIndex
        pointer = event.getPointerId(index)
        device = event.deviceId
        kind = when (event.getToolType(index)) {
            MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> InputToolType.STYLUS
            MotionEvent.TOOL_TYPE_MOUSE -> InputToolType.MOUSE
            else -> InputToolType.TOUCH
        }
        shift = Offset(event.getX(index), event.getY(index)) - position
        this.sheet = sheet
        unitLengthCm = viewport.placement.scale / view.resources.displayMetrics.xdpi * 2.54f
        began = event.eventTime
        last = Input(Float.NaN, Float.NaN, 0L)
        stroke.start(brush)
        // Points arrive as soon as they are measured, not once for each frame.
        view.requestUnbufferedDispatch(event)
        this.tool = tool
        add(event, index)
    }

    /** Adds what the pen did since the last event. Returns false once it has left the screen. */
    fun follow(event: MotionEvent): Boolean {
        if (event.deviceId != device) return true
        val index = event.findPointerIndex(pointer)
        // With a new touch from the same device, or a pen in the air, the end of this one was never reported.
        if (index < 0 || event.actionMasked == MotionEvent.ACTION_DOWN || event.isHovering) return false
        add(event, index)
        val isLifted = event.actionMasked == MotionEvent.ACTION_UP ||
            (event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.actionIndex == index)
        if (isLifted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && event.flags and MotionEvent.FLAG_CANCELED != 0) cancel()
        return !isLifted
    }

    /** The finished stroke, in points from the corner of its sheet. Null when none of it is on the sheet. */
    fun finish(): InkStroke? {
        val tool = tool
        if (tool == null || !isWriting) return null
        pointer = MotionEvent.INVALID_POINTER_ID
        needsUpdate = false
        // Without the part that was only guessed.
        enqueue(guess = ImmutableStrokeInputBatch.EMPTY)
        stroke.finishInput()
        stroke.updateShape()
        val written = InkStroke(tool, stroke.toImmutable())
        if (!written.bounds.overlaps(Rect(Offset.Zero, sheet.size))) {
            this.tool = null
            return null
        }
        if (tool == InkTool.Highlighter) {
            // Twice the same highlight would be darker. A page draws a new stroke in the same frame.
            this.tool = null
        } else {
            // A new note on a clip appears a frame later. Pen strokes can lie on top of each other until then.
            drying = scope.launch {
                repeat(2) { withFrameNanos { } }
                this@WetInk.tool = null
            }
        }
        return written
    }

    /** Leaves nothing behind. Does nothing after [finish]. */
    fun cancel() {
        if (!isWriting) return
        pointer = MotionEvent.INVALID_POINTER_ID
        tool = null
    }

    fun DrawScope.draw(painter: PagePainter) {
        version
        val tool = tool ?: return
        if (needsUpdate) {
            needsUpdate = false
            guessAhead()
            stroke.updateShape()
        }
        val placement = viewport.placement
        val corner = placement.toScreen(sheet.topLeft)
        withTransform({
            translate(corner.x, corner.y)
            scale(placement.scale, placement.scale, Offset.Zero)
        }) {
            clipRect(0f, 0f, sheet.width, sheet.height) {
                with(painter) { drawWetInk(tool, stroke, placement.scale) }
            }
        }
    }

    /** Draws a little further than the pen has been seen, so that the ink keeps up with it. */
    private fun guessAhead() {
        if (!isWriting) return
        val guess = predictor.predict() ?: return
        val index = guess.findPointerIndex(pointer)
        if (index >= 0) {
            val seen = last
            enqueue(guess = collect(guess, index))
            // What follows is measured against the last point that is real.
            last = seen
        }
        guess.recycle()
    }

    private fun add(event: MotionEvent, index: Int) {
        predictor.record(event)
        enqueue(real = collect(event, index))
        needsUpdate = true
        version++
    }

    private fun enqueue(real: StrokeInputBatch = ImmutableStrokeInputBatch.EMPTY, guess: StrokeInputBatch = ImmutableStrokeInputBatch.EMPTY) {
        try {
            stroke.enqueueInputs(real, guess)
        } catch (failure: IllegalArgumentException) {
            // The library refuses points that contradict each other. A gap is better than an end.
            Log.w("Sidebook", "Left out points of a stroke", failure)
        }
    }

    /** All positions in the event, in points of the sheet. */
    private fun collect(event: MotionEvent, index: Int): StrokeInputBatch {
        inputs.clear()
        for (past in 0 until event.historySize) {
            collect(
                event.getHistoricalX(index, past), event.getHistoricalY(index, past), event.getHistoricalEventTime(past),
                event.getHistoricalPressure(index, past),
                event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, index, past), event.getHistoricalOrientation(index, past),
            )
        }
        collect(
            event.getX(index), event.getY(index), event.eventTime,
            event.getPressure(index), event.getAxisValue(MotionEvent.AXIS_TILT, index), event.getOrientation(index),
        )
        return inputs
    }

    private fun collect(x: Float, y: Float, time: Long, pressure: Float, tilt: Float, orientation: Float) {
        val point = viewport.placement.toPoints(Offset(x, y) - shift) - sheet.topLeft
        val input = Input(point.x, point.y, time - began)
        // Some screens report a point twice, or out of order.
        if (!point.isFinite() || input.time < last.time || input == last) return
        last = input
        val isPen = kind == InputToolType.STYLUS
        inputs.add(
            type = kind,
            x = point.x,
            y = point.y,
            elapsedTimeMillis = input.time,
            strokeUnitLengthCm = unitLengthCm,
            pressure = if (isPen) pressure.coerceIn(0f, 1f) else StrokeInput.NO_PRESSURE,
            tiltRadians = if (isPen) tilt.coerceIn(0f, HALF_TURN / 2) else StrokeInput.NO_TILT,
            // Android counts from the top, the ink library from the left.
            orientationRadians = if (isPen) (orientation + HALF_TURN * 2.5f).mod(HALF_TURN * 2) else StrokeInput.NO_ORIENTATION,
        )
    }

    private data class Input(val x: Float, val y: Float, val time: Long)

    private companion object {
        const val HALF_TURN = Math.PI.toFloat()
    }
}

private fun Offset.isFinite(): Boolean = x.isFinite() && y.isFinite()

/** Shows the stroke that is being written, above the ink that is already there. */
@Composable
fun WetInkLayer(wet: WetInk) {
    val painter = LocalContext.current.graph.painter
    Canvas(Modifier.fillMaxSize().graphicsLayer()) { with(wet) { draw(painter) } }
}
