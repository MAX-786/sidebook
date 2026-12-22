package io.github.max786.sidebook.ui.canvas

import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.InkTool
import io.github.max786.sidebook.ink.brush
import io.github.max786.sidebook.ui.kit.ignoreHandWhilePenWrites
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Writes the way it is done on a page: through Compose, below the filter for the resting hand. */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(AndroidJUnit4::class)
class WritingTest {
    @get:Rule
    val activity = ActivityScenarioRule(ComponentActivity::class.java)

    /** As large as any screen, with points as large as a pixel. */
    private val sheet = Rect(0f, 0f, 4000f, 4000f)
    private val written = ArrayList<InkStroke>()
    private var isOpen by mutableStateOf(true)
    private var isShown = false
    private var began = 0L

    @Composable
    private fun Sheet() {
        val view = LocalView.current
        val scope = rememberCoroutineScope()
        val viewport = remember { Viewport().also { it.area = sheet }.also { it.open("sheet", sheet.size) } }
        val touch = remember { SurfaceTouch(viewport, view, scope) }
        if (!isOpen) return
        Box(Modifier.fillMaxSize().ignoreHandWhilePenWrites()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { isShown = true }
                    .motionEventSpy { touch.see(it) }
                    .pointerInput(touch) {
                        awaitEachGesture {
                            var next: PointerInputChange? = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            while (next != null) {
                                next = write(touch, next, sheet, InkTool.Pen, InkTool.Pen.brush(Color.RED, 3f)) { written += it }
                            }
                        }
                    },
            )
        }
    }

    @Before
    fun show() {
        activity.scenario.onActivity { it.setContent { Sheet() } }
        waitUntil { isShown }
        began = SystemClock.uptimeMillis()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        var isMet = false
        while (!isMet && SystemClock.uptimeMillis() < end) {
            activity.scenario.onActivity { isMet = condition() }
            if (!isMet) SystemClock.sleep(20)
        }
        assertTrue(isMet)
    }

    private class Pointer(val id: Int, val type: Int, val x: Float, val y: Float)

    private fun pen(x: Float) = Pointer(0, MotionEvent.TOOL_TYPE_STYLUS, x, 600f)

    private fun hand(x: Float) = Pointer(1, MotionEvent.TOOL_TYPE_FINGER, x, 700f)

    private fun send(time: Long, action: Int, vararg pointers: Pointer) {
        val properties = Array(pointers.size) { i -> PointerProperties().apply { id = pointers[i].id; toolType = pointers[i].type } }
        val coords = Array(pointers.size) { i -> PointerCoords().apply { x = pointers[i].x; y = pointers[i].y; pressure = 0.5f } }
        val source = if (pointers[0].type == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN
        val event = MotionEvent.obtain(began, began + time, action, pointers.size, properties, coords, 0, 0, 1f, 1f, 7, 0, source, 0)
        activity.scenario.onActivity { it.window.decorView.dispatchTouchEvent(event) }
        event.recycle()
    }

    private fun secondPointer(action: Int) = action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private val InkStroke.length get() = stroke.inputs[stroke.inputs.size - 1].x - stroke.inputs[0].x

    @Test
    fun a_hand_that_rests_beside_the_pen_does_not_end_the_stroke() {
        send(0, MotionEvent.ACTION_DOWN, pen(200f))
        send(8, MotionEvent.ACTION_MOVE, pen(240f))
        send(12, secondPointer(MotionEvent.ACTION_POINTER_DOWN), pen(240f), hand(500f))
        send(20, MotionEvent.ACTION_MOVE, pen(280f), hand(501f))
        send(28, secondPointer(MotionEvent.ACTION_POINTER_UP), pen(280f), hand(501f))
        send(36, MotionEvent.ACTION_MOVE, pen(320f))
        send(44, MotionEvent.ACTION_UP, pen(320f))
        assertEquals(listOf(120f), written.map { it.length })
    }

    @Test
    fun a_finger_that_comes_soon_after_the_pen_is_followed_to_its_end() {
        send(0, MotionEvent.ACTION_DOWN, pen(200f))
        send(8, MotionEvent.ACTION_UP, pen(200f))
        send(250, MotionEvent.ACTION_DOWN, hand(300f))
        send(258, MotionEvent.ACTION_MOVE, hand(340f))
        send(266, MotionEvent.ACTION_MOVE, hand(380f))
        send(274, MotionEvent.ACTION_UP, hand(380f))
        assertEquals(listOf(0f, 80f), written.map { it.length })
    }

    @Test
    fun only_the_stroke_the_system_takes_back_is_gone() {
        send(0, MotionEvent.ACTION_DOWN, pen(200f))
        send(8, MotionEvent.ACTION_MOVE, pen(240f))
        send(16, MotionEvent.ACTION_CANCEL, pen(240f))
        assertEquals(0, written.size)
        send(500, MotionEvent.ACTION_DOWN, pen(300f))
        send(508, MotionEvent.ACTION_MOVE, pen(360f))
        send(516, MotionEvent.ACTION_UP, pen(360f))
        assertEquals(listOf(60f), written.map { it.length })
    }

    @Test
    fun what_was_written_stays_when_the_screen_closes_meanwhile() {
        send(0, MotionEvent.ACTION_DOWN, pen(200f))
        send(8, MotionEvent.ACTION_MOVE, pen(240f))
        activity.scenario.onActivity { isOpen = false }
        waitUntil { written.isNotEmpty() }
        assertEquals(listOf(40f), written.map { it.length })
    }
}
