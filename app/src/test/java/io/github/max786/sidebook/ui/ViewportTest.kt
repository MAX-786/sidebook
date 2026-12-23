package io.github.max786.sidebook.ui

import androidx.compose.animation.core.exponentialDecay
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.ui.canvas.Filling
import io.github.max786.sidebook.ui.canvas.Viewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** Pages with a height of 2500 altogether, at twice their size: 5000 pixels, of which 1000 can be seen. */
    private fun column() = Viewport(Filling.Column).apply {
        area = Rect(0f, 100f, 800f, 1100f)
        foot = 300f
        open("column", Size(400f, 2500f))
    }

    @Test
    fun `at its normal size a page is as wide as the screen`() {
        val page = Viewport(Filling.Width).apply {
            area = Rect(0f, 100f, 1200f, 900f)
            open("page", Size(400f, 300f))
        }
        assertEquals(3f, page.placement.scale, 0f)
        assertEquals(Offset(0f, 100f), page.placement.origin)
        assertTrue("it is higher than the screen", page.goesOn)
        page.pan(Offset(-50f, -5_000f))
        assertEquals("up to its end, and not to the side", Offset(0f, 0f), page.placement.origin)
        assertTrue(page.isAtEnd)

        page.open("low", Size(400f, 200f))
        assertEquals("a low one is in the middle", Offset(0f, 200f), page.placement.origin)
        assertFalse(page.goesOn)
    }

    @Test
    fun `a page keeps its place while the next one is turned to`() {
        val high = Size(400f, 300f)
        val pages = Viewport(Filling.Width).apply {
            area = Rect(0f, 100f, 1200f, 900f)
            open("one", high)
        }
        pages.pan(Offset(0f, -60f))
        pages.open("two", high)
        assertEquals("it begins at its top", 100f, pages.placement.origin.y, 0f)
        assertEquals("the other one is still on its way out", 40f, pages.leftAt("one")?.origin?.y)
        assertEquals(null, pages.leftAt("two"))
        pages.open("one", high)
        assertEquals("the finger turned back", 40f, pages.placement.origin.y, 0f)
        pages.open("two", high)
        pages.forgetLeft()
        pages.open("one", high)
        assertEquals(100f, pages.placement.origin.y, 0f)
    }

    @Test
    fun `a part can be seen when most of it is there, or when it fills much of the screen`() {
        val column = column()
        column.pan(Offset(0f, -1_000f))
        assertEquals(500f, column.sight.top, 0.1f)
        fun sees(top: Float, bottom: Float) = column.sees(Rect(0f, top, 100f, bottom))
        assertTrue(sees(600f, 610f))
        assertFalse(sees(480f, 505f))
        assertFalse(sees(990f, 1_020f))
        assertTrue(sees(100f, 800f))
        assertFalse(sees(100f, 600f))
    }

    @Test
    fun `pages one below the other go on until there is room after the last one`() {
        val column = column()
        assertEquals(Offset(0f, 100f), column.placement.origin)
        assertTrue(column.isAtStart && !column.isAtEnd)
        column.pan(Offset(0f, 80f))
        assertEquals("no further down", Offset(0f, 100f), column.placement.origin)
        column.pan(Offset(0f, -9_000f))
        assertTrue(column.isAtEnd)
        val end = column.placement.toScreen(Offset(0f, 2500f)).y
        assertEquals(1100f - 300f, end, 0.1f)
        assertEquals(4_300f, column.length, 0.1f)

        column.open("short", Size(400f, 100f))
        assertEquals("a single low page is at the top", Offset(0f, 100f), column.placement.origin)
        assertTrue(column.isAtStart && column.isAtEnd)
    }

    @Test
    fun `only the end can be pulled further, and it comes back`() = runTest(Frames()) {
        val column = column()
        column.pan(Offset(0f, -9_000f))
        assertEquals("not while practising", 0f, column.pull, 0f)
        column.canPull = true
        val rest = column.placement.origin.y
        column.pan(Offset(0f, -100f))
        assertEquals(100f, column.pull, 0.1f)
        assertTrue("it follows, but less and less", column.placement.origin.y in rest - 100f..rest - 50f)
        // First the pull is taken back, then the pages move.
        column.pan(Offset(0f, 60f))
        assertEquals(40f, column.pull, 0.1f)
        assertTrue(column.isAtEnd)
        column.pan(Offset(0f, 100f))
        assertEquals(0f, column.pull, 0f)
        assertEquals(rest + 60f, column.placement.origin.y, 0.1f)

        column.pan(Offset(0f, -200f))
        assertEquals(140f, column.pull, 0.1f)
        column.settle()
        assertEquals(0f, column.pull, 0f)
        assertEquals(rest, column.placement.origin.y, 0.1f)
        // A wheel is never let go of.
        column.pan(Offset(0f, -100f), pulls = false)
        assertEquals(0f, column.pull, 0f)
        // Two fingers that only come closer to each other pull nothing.
        column.transform(center = Offset(400f, 600f), pan = Offset.Zero, change = 0.8f)
        assertEquals(0f, column.pull, 0f)
        column.transform(center = Offset(400f, 600f), pan = Offset(0f, -90f), change = 1f)
        assertTrue(column.pull > 0f)
    }

    @Test
    fun `pages one below the other stay at the size they were given`() = runTest(Frames()) {
        val column = column()
        column.pan(Offset(0f, -1_000f))
        val middle = Offset(400f, 600f)
        val point = column.placement.toPoints(middle)
        column.transform(middle, Offset.Zero, change = 0.7f)
        column.settle()
        assertEquals("smaller than the screen", 0.7f, column.zoom, 0.001f)
        assertEquals("in the middle", 120f, column.placement.origin.x, 0.5f)
        assertEquals(point.y, column.placement.toPoints(middle).y, 0.5f)
        assertEquals(0.7f, column.sharpZoom, 0.001f)
        // Close to the full width, that is what was meant.
        column.transform(middle, Offset.Zero, change = 1.4f)
        column.settle()
        assertEquals(1f, column.zoom, 0f)
        assertEquals(point.y, column.placement.toPoints(middle).y, 0.5f)
        // Under a pen that comes down nothing jumps.
        column.transform(middle, Offset.Zero, change = 0.97f)
        column.settleNow()
        assertEquals(0.97f, column.zoom, 0.001f)
        column.toggleZoom(middle)
        assertEquals(1f, column.zoom, 0f)
        column.toggleZoom(middle)
        assertEquals(1.8f, column.zoom, 0f)
        assertEquals(point.y, column.placement.toPoints(middle).y, 0.5f)
    }

    @Test
    fun `what one looks at stays where it is when pages come and go`() {
        val column = column()
        column.pan(Offset(0f, -2_000f))
        val before = column.placement.toScreen(Offset(0f, 1_200f))
        // A page with a height of 300 was put in above.
        column.rearrange(Size(400f, 2_800f), from = Offset(0f, 1_200f), to = Offset(0f, 1_500f))
        assertEquals(before, column.placement.toScreen(Offset(0f, 1_500f)))
        // Much was taken away. It does not stop after the end.
        column.rearrange(Size(400f, 900f), from = Offset(0f, 1_500f), to = Offset.Zero)
        assertTrue(column.placement.toScreen(Offset(0f, 900f)).y >= 800f - 0.1f)
    }

    @Test
    fun `the same line is at the top of a turned screen`() {
        val column = column()
        column.pan(Offset(0f, -2_000f))
        assertEquals(1_000f, column.sight.top, 0.1f)
        column.area = Rect(0f, 100f, 1_600f, 700f)
        assertEquals(4f, column.placement.scale, 0f)
        assertEquals(1_000f, column.sight.top, 0.1f)
        // With whole pages again, one starts from the beginning.
        column.arrange(Filling.Whole, Rect(0f, 100f, 800f, 1100f))
        assertEquals(Offset(320f, 100f), column.placement.origin)
    }

    @Test
    fun `pages glide on after a finger, up to the end, until another one stops them`() = runTest(Frames()) {
        val column = column()
        var steps = 0
        val gliding = launch { column.fling(Offset(0f, -3_000f), exponentialDecay()) { steps++ } }
        advanceTimeBy(200)
        val underway = column.passed
        assertTrue("$underway", underway > 100f)
        column.settleNow()
        gliding.join()
        assertEquals("stopped at once", underway, column.passed, 0.1f)
        assertTrue(steps > 5)

        column.fling(Offset(0f, -90_000f), exponentialDecay()) { }
        assertTrue(column.isAtEnd)
        assertEquals("the end is not pulled by itself", 0f, column.pull, 0f)
        column.scrollTo(700f)
        assertEquals(700f, column.sight.top, 0.1f)
        column.jumpTo(0f)
        assertTrue(column.isAtStart)
    }
}
