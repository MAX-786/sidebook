package io.github.max786.sidebook.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.ui.overlay.Landing
import io.github.max786.sidebook.ui.overlay.flight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArrivalsTest {
    private val page = Arrival.captured("lesson", "page", null, null)

    @Test
    fun `what comes before the screens waits for them, and is shown once`() {
        val arrivals = Arrivals()
        val shown = mutableListOf<Arrival>()
        arrivals.send(page)
        val screens = { arrival: Arrival -> shown += arrival }
        arrivals.receive(screens)
        assertEquals(listOf<Arrival>(page), shown)

        // The screens are made anew, for example after another font size was chosen.
        arrivals.stopReceiving(screens)
        arrivals.receive { shown += it }
        assertEquals(listOf<Arrival>(page), shown)
    }

    @Test
    fun `screens that go away late leave the new ones alone`() {
        val arrivals = Arrivals()
        val shown = mutableListOf<String>()
        val closed = { _: Arrival -> shown += "closed" }
        arrivals.receive(closed)
        arrivals.receive { shown += "new" }
        arrivals.stopReceiving(closed)
        arrivals.sendAhead(page)
        assertEquals(listOf("new"), shown)
    }

    @Test
    fun `without screens there is nothing to prepare`() {
        val arrivals = Arrivals()
        val shown = mutableListOf<Arrival>()
        arrivals.sendAhead(page)
        arrivals.receive { shown += it }
        assertEquals(emptyList<Arrival>(), shown)
        arrivals.sendAhead(page)
        assertEquals(listOf<Arrival>(page), shown)
    }

    @Test
    fun `a clip opens on top of its page`() {
        val places = Arrival.captured("lesson", "page", "clip", "words")
        assertEquals("words", places.words)
        assertEquals(LessonDestination("lesson", "page", write = true, fromCapture = true), places.destinations.first())
        assertEquals(ClipDestination("lesson", "page", "clip", fromCapture = true), places.destinations.last())
        assertNull(page.words)
        assertEquals(1, page.destinations.size)
    }
}

class LandingTest {
    private val screen = Size(2560f, 1600f)
    private val whole = Rect(Offset.Zero, screen)

    private fun assertClose(expected: Rect, actual: Rect) {
        for ((a, b) in listOf(expected.left to actual.left, expected.top to actual.top, expected.right to actual.right, expected.bottom to actual.bottom)) {
            assertEquals(a, b, 0.5f)
        }
    }

    @Test
    fun `the picture starts as the whole screen and comes off it in the middle`() {
        assertClose(whole, flight(screen, whole, lift = 0f, landing = null, way = 0f).frame)
        val lifted = flight(screen, whole, lift = 1f, landing = null, way = 0f)
        assertEquals(screen.width / 2, lifted.frame.center.x, 0.5f)
        assertEquals(screen.height / 2, lifted.frame.center.y, 0.5f)
        assertEquals(screen.width * lifted.scale, lifted.frame.width, 0.5f)
    }

    @Test
    fun `it leaves from where it was, and ends exactly on the page`() {
        val landing = Landing(part = Rect(0f, 80f, 2560f, 1520f), place = Rect(413f, 249f, 1564f, 896.4f), corners = 9f)
        val before = flight(screen, whole, lift = 1f, landing = null, way = 0f)
        val start = flight(screen, whole, lift = 1f, landing, way = 0f)
        assertClose(before.frame, start.frame)
        assertEquals(before.scale, start.scale, 0.0001f)

        val end = flight(screen, whole, lift = 1f, landing, way = 1f)
        assertClose(landing.place, end.frame)
        assertEquals(9f, end.corners, 0f)
        // Every point of the kept part lies where the page shows it, not only the outline.
        val corner = end.offset + landing.part.bottomRight * end.scale
        assertEquals(landing.place.right, corner.x, 0.5f)
        assertEquals(landing.place.bottom, corner.y, 0.5f)
    }

    @Test
    fun `a chosen area lands without the rest of the screen`() {
        val area = Rect(1000f, 400f, 1800f, 900f)
        val landing = Landing(part = area, place = Rect(500f, 300f, 900f, 550f), corners = 8f)
        assertClose(area, flight(screen, area, lift = 0f, landing = null, way = 0f).frame)
        val half = flight(screen, area, lift = 1f, landing, way = 0.5f)
        assertEquals(area.width * half.scale, half.frame.width, 0.5f)
        assertClose(landing.place, flight(screen, area, lift = 1f, landing, way = 1f).frame)
    }
}
