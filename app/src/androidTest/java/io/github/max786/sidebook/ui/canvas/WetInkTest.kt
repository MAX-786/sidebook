package io.github.max786.sidebook.ui.canvas

import android.graphics.Color
import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.InkTool
import io.github.max786.sidebook.ink.brush
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WetInkTest {
    @get:Rule
    val activity = ActivityScenarioRule(ComponentActivity::class.java)

    /** A page of 400 by 300 points at twice its size, 100 pixels from the left and 40 from the top. */
    private fun write(work: (WetInk) -> InkStroke?): InkStroke? {
        var result: InkStroke? = null
        activity.scenario.onActivity {
            val viewport = Viewport().apply {
                area = Rect(100f, 40f, 900f, 640f)
                open("page", Size(400f, 300f))
            }
            result = work(WetInk(it.window.decorView, viewport, CoroutineScope(AndroidUiDispatcher.Main)))
        }
        return result
    }

    private class Point(val time: Long, val x: Float, val y: Float, val pressure: Float = 0.5f)

    /** The canvas lies 10 pixels from the left and 5 from the top of the view that gets the events. */
    private fun event(action: Int, vararg points: Point, device: Int = 7, flags: Int = 0): MotionEvent {
        val properties = arrayOf(PointerProperties().apply { id = 3; toolType = MotionEvent.TOOL_TYPE_STYLUS })
        fun coords(point: Point) = arrayOf(PointerCoords().apply { x = point.x + 10; y = point.y + 5; pressure = point.pressure })
        val first = points.first()
        val event = MotionEvent.obtain(1_000, 1_000 + first.time, action, 1, properties, coords(first), 0, 0, 1f, 1f, device, 0, InputDevice.SOURCE_STYLUS, flags)
        points.drop(1).forEach { event.addBatch(1_000 + it.time, coords(it), 0) }
        return event
    }

    private fun WetInk.down(point: Point, sheet: Rect = Rect(0f, 0f, 400f, 300f)) =
        start(event(MotionEvent.ACTION_DOWN, point), Offset(point.x, point.y), sheet, InkTool.Pen, InkTool.Pen.brush(Color.RED, 3f))

    private val InkStroke.points get() = (0 until stroke.inputs.size).map { stroke.inputs[it] }

    @Test
    fun a_stroke_is_kept_in_points_of_its_sheet() {
        val written = write { wet ->
            // The right one of two pages, which begins 200 points from the left.
            wet.down(Point(0, 700f, 240f, pressure = 0.2f), sheet = Rect(200f, 0f, 400f, 300f))
            assertTrue(wet.follow(event(MotionEvent.ACTION_MOVE, Point(4, 720f, 240f), Point(8, 740f, 250f), Point(12, 760f, 260f, pressure = 0.9f))))
            assertFalse(wet.follow(event(MotionEvent.ACTION_UP, Point(20, 760f, 260f, pressure = 0f))))
            wet.finish()
        }!!
        assertEquals(listOf(0L, 4L, 8L, 12L, 20L), written.points.map { it.elapsedTimeMillis })
        assertEquals(100f, written.points[0].x, 0.01f)
        assertEquals(100f, written.points[0].y, 0.01f)
        assertEquals(130f, written.points[3].x, 0.01f)
        assertEquals(110f, written.points[3].y, 0.01f)
        assertEquals(0.2f, written.points[0].pressure, 0.01f)
        assertEquals(0.9f, written.points[3].pressure, 0.01f)
        assertEquals(InkTool.Pen, written.tool)
        assertEquals(Color.RED, written.color)
    }

    @Test
    fun repeated_and_late_points_do_no_harm() {
        val written = write { wet ->
            wet.down(Point(0, 200f, 200f))
            wet.follow(event(MotionEvent.ACTION_MOVE, Point(0, 200f, 200f), Point(8, 220f, 200f), Point(8, 220f, 200f)))
            wet.follow(event(MotionEvent.ACTION_MOVE, Point(4, 210f, 200f), Point(16, Float.NaN, 200f), Point(16, 240f, 200f)))
            wet.follow(event(MotionEvent.ACTION_UP, Point(16, 240f, 200f)))
            wet.finish()
        }!!
        assertEquals(listOf(0L, 8L, 16L), written.points.map { it.elapsedTimeMillis })
    }

    @Test
    fun a_hand_reported_by_another_device_changes_nothing() {
        val written = write { wet ->
            wet.down(Point(0, 200f, 200f))
            assertTrue(wet.follow(event(MotionEvent.ACTION_DOWN, Point(4, 600f, 500f), device = 2)))
            assertTrue(wet.follow(event(MotionEvent.ACTION_MOVE, Point(8, 220f, 200f))))
            assertTrue(wet.follow(event(MotionEvent.ACTION_UP, Point(10, 600f, 500f), device = 2)))
            assertFalse(wet.follow(event(MotionEvent.ACTION_UP, Point(16, 240f, 200f))))
            wet.finish()
        }!!
        assertEquals(listOf(50f, 60f, 70f), written.points.map { it.x })
    }

    @Test
    fun a_pen_in_the_air_ends_a_stroke_whose_lift_was_not_reported() {
        val written = write { wet ->
            wet.down(Point(0, 200f, 200f))
            assertTrue(wet.follow(event(MotionEvent.ACTION_MOVE, Point(8, 220f, 200f))))
            assertFalse(wet.follow(event(MotionEvent.ACTION_HOVER_MOVE, Point(400, 600f, 500f))))
            wet.finish()
        }!!
        assertEquals(listOf(50f, 60f), written.points.map { it.x })
    }

    @Test
    fun a_stroke_the_system_takes_back_is_gone() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        assertNull(
            write { wet ->
                wet.down(Point(0, 200f, 200f))
                wet.follow(event(MotionEvent.ACTION_MOVE, Point(8, 220f, 200f)))
                assertFalse(wet.follow(event(MotionEvent.ACTION_UP, Point(16, 240f, 200f), flags = MotionEvent.FLAG_CANCELED)))
                wet.finish()
            },
        )
    }

    @Test
    fun a_stroke_beside_its_sheet_is_not_kept() {
        assertNull(
            write { wet ->
                // Below the page, which ends 640 pixels from the top.
                wet.down(Point(0, 200f, 700f))
                wet.follow(event(MotionEvent.ACTION_MOVE, Point(8, 260f, 700f)))
                wet.follow(event(MotionEvent.ACTION_UP, Point(16, 300f, 690f)))
                wet.finish()
            },
        )
        val written = write { wet ->
            wet.down(Point(0, 200f, 700f))
            wet.follow(event(MotionEvent.ACTION_MOVE, Point(8, 200f, 630f)))
            wet.follow(event(MotionEvent.ACTION_UP, Point(16, 200f, 600f)))
            wet.finish()
        }
        assertNotNull(written)
    }

    @Test
    fun a_dot_is_a_stroke_and_the_next_one_starts_anew() {
        val second = write { wet ->
            wet.down(Point(0, 200f, 200f))
            wet.follow(event(MotionEvent.ACTION_UP, Point(30, 200f, 200f)))
            assertNotNull(wet.finish())
            wet.cancel()
            wet.down(Point(60, 300f, 300f))
            wet.follow(event(MotionEvent.ACTION_UP, Point(90, 300f, 300f)))
            wet.finish()
        }!!
        assertEquals(listOf(100f, 100f), second.points.map { it.x })
        assertEquals(0L, second.points[0].elapsedTimeMillis)
        assertTrue("${second.stroke.shape.computeBoundingBox()}", second.stroke.shape.computeBoundingBox()!!.width > 1f)
    }
}
