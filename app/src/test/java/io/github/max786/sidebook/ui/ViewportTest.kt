package io.github.max786.sidebook.ui

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.ui.canvas.Viewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportTest {
    private val size = Size(400f, 500f)

    /** Shows its content at twice its size, 100 pixels from the top. There is no room left above or below. */
    private val viewport = Viewport().apply {
        area = Rect(0f, 100f, 800f, 1100f)
        open("page", size)
    }
    private val top: Float get() = viewport.placement.origin.y

    /** A frame every 16 milliseconds. */
    private class Frames : MonotonicFrameClock {
        private var time = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(16)
            time += 16_000_000
            return onFrame(time)
        }
    }

    private fun use(isInUse: Boolean) {
        viewport.isInUse = isInUse
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun `content lifted for typed text comes down when typing ends`() = runTest(Frames()) {
        viewport.lift(-300f)
        assertEquals(-200f, top, 0.1f)
        // Something else is touched meanwhile.
        viewport.settleNow()
        viewport.settle()
        assertEquals(-200f, top, 0.1f)
        viewport.lift(120f)
        assertEquals(-80f, top, 0.1f)
        viewport.lift(1_000f)
        assertEquals("no further down than it rests", 100f, top, 0.1f)

        viewport.lift(-300f)
        viewport.letDown()
        assertEquals(-200f, top, 0.1f)
        viewport.settle()
        assertEquals(100f, top, 0.1f)
    }

    @Test
    fun `two fingers move content that is lifted`() {
        viewport.lift(-300f)
        viewport.transform(center = Offset(400f, 500f), pan = Offset(50f, 100f), change = 1f)
        assertEquals(Offset(0f, -100f), viewport.placement.origin)
        viewport.transform(center = Offset(400f, 500f), pan = Offset(0f, -900f), change = 1f)
        assertEquals("no further up than it was lifted", -200f, top, 0.1f)
    }

    @Test
    fun `two fingers bring the foot of the content above the keyboard`() = runTest(Frames()) {
        viewport.makeRoom(400f)
        assertEquals("nothing moves by itself", 100f, top, 0.1f)
        viewport.transform(center = Offset(400f, 500f), pan = Offset(0f, -900f), change = 1f)
        viewport.settle()
        assertEquals(-300f, top, 0.1f)
        viewport.letDown()
        viewport.settle()
        assertEquals(100f, top, 0.1f)
    }

    @Test
    fun `content does not move while something is written on it`() = runTest(Frames()) {
        viewport.lift(-300f)
        use(true)
        viewport.letDown()
        val comingDown = launch { viewport.settle() }
        advanceTimeBy(5_000)
        assertEquals(-200f, top, 0.1f)
        // The next stroke follows soon.
        use(false)
        advanceTimeBy(400)
        use(true)
        viewport.settleNow()
        advanceTimeBy(5_000)
        assertEquals(-200f, top, 0.1f)

        use(false)
        comingDown.join()
        assertEquals(100f, top, 0.1f)
    }

    @Test
    fun `a page that is put beside the open one waits for a pause in the writing`() = runTest(Frames()) {
        val both = Size(800f, 500f)
        use(true)
        val underThePen = launch { viewport.openAfterWriting("page", both) }
        advanceTimeBy(5_000)
        assertEquals(2f, viewport.placement.scale, 0f)
        // The next stroke follows soon.
        use(false)
        advanceTimeBy(400)
        use(true)
        advanceTimeBy(5_000)
        assertEquals(2f, viewport.placement.scale, 0f)
        use(false)
        underThePen.join()
        assertEquals(1f, viewport.placement.scale, 0f)

        use(true)
        use(false)
        val betweenStrokes = launch { viewport.openAfterWriting("page", size) }
        advanceTimeBy(400)
        assertEquals(1f, viewport.placement.scale, 0f)
        betweenStrokes.join()
        assertEquals(2f, viewport.placement.scale, 0f)
    }

    @Test
    fun `another page is there at once, and so is one beside a page that is only read`() = runTest(Frames()) {
        viewport.openAfterWriting("page", Size(800f, 500f))
        assertEquals(1f, viewport.placement.scale, 0f)
        use(true)
        viewport.openAfterWriting("next", size)
        assertEquals("next", viewport.openKey)
        assertEquals(2f, viewport.placement.scale, 0f)
        assertEquals("nothing waited", 0L, testScheduler.currentTime)
    }

    @Test
    fun `a movement on its way ends when fingers take over`() = runTest(Frames()) {
        val zoomingIn = launch { viewport.toggleZoom(Offset(400f, 600f)) }
        advanceTimeBy(60)
        assertTrue(viewport.zoom > 1f)
        viewport.transform(center = Offset(400f, 600f), pan = Offset.Zero, change = 0.5f)
        val zoom = viewport.zoom
        val placement = viewport.placement
        zoomingIn.join()
        assertEquals(zoom, viewport.zoom, 0f)
        assertEquals(placement, viewport.placement)
    }

    @Test
    fun `content that is zoomed in stays in sight on a turned screen`() {
        viewport.transform(center = Offset(800f, 1100f), pan = Offset.Zero, change = 3f)
        viewport.area = Rect(0f, 100f, 1500f, 700f)
        val shown = Rect(viewport.placement.origin, size * viewport.placement.scale)
        assertEquals("in the middle, where there is room beside it", 750f, shown.center.x, 0.1f)
        assertTrue("$shown", shown.top <= 100f && shown.bottom >= 700f)
    }
}
