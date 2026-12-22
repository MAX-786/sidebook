package io.github.max786.sidebook.ui

import io.github.max786.sidebook.data.Loop
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.ui.clip.endingAt
import io.github.max786.sidebook.ui.clip.placeToPlayFrom
import io.github.max786.sidebook.ui.clip.startingAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipTimesTest {
    /** From a clip that was ended at once to one of a few seconds. */
    private val lengths = listOf(1L, 90L, 399L, 400L, 499L, 501L, 5_000L)

    /** Where a finger can drag something to, also far outside the timeline. */
    private fun places(length: Long) = listOf(-9_000L, 0L, length / 3, length - 1, length, length + 9_000)

    @Test
    fun `playing goes on where the clip is, and starts anew at its end`() {
        assertEquals(2_000, placeToPlayFrom(2_000, durationMs = 5_000, loop = null))
        assertEquals(0, placeToPlayFrom(4_999, durationMs = 5_000, loop = null))
        assertEquals(0, placeToPlayFrom(30, durationMs = 60, loop = null))
    }

    @Test
    fun `with a loop, playing starts inside of it`() {
        val middle = Loop(1_000, 3_000)
        assertEquals(2_000, placeToPlayFrom(2_000, durationMs = 5_000, loop = middle))
        assertEquals(1_000, placeToPlayFrom(400, durationMs = 5_000, loop = middle))
        assertEquals(1_000, placeToPlayFrom(3_000, durationMs = 5_000, loop = middle))
        assertEquals(1_000, placeToPlayFrom(4_999, durationMs = 5_000, loop = middle))
        // The loop goes to the end of the clip, and so does the playhead.
        assertEquals(3_000, placeToPlayFrom(4_999, durationMs = 5_000, loop = Loop(3_000, 5_000)))
    }

    @Test
    fun `a loop stays inside the clip, and long enough to be heard`() {
        for (length in lengths) for (first in places(length)) for (second in places(length)) {
            val loop = Loop(0, length).startingAt(first).endingAt(second, length).startingAt(second).endingAt(first, length)
            val name = "$loop of $length"
            assertTrue(name, loop.startMs >= 0 && loop.endMs <= length)
            assertTrue(name, loop.endMs - loop.startMs >= minOf(400, length))
        }
        assertEquals(Loop(1_200, 5_000), Loop(0, 5_000).startingAt(1_200))
        assertEquals(Loop(0, 1_200), Loop(0, 5_000).endingAt(1_200, durationMs = 5_000))
    }

    @Test
    fun `a note that is moved is shown for as long as before`() {
        for (length in lengths) for (place in places(length)) {
            val shown = minOf(3_000, length)
            val moved = Mark("a", 0, shown).startingAt(place, length)
            assertEquals("to $place of $length", shown, moved.endMs - moved.startMs)
            assertTrue("$moved of $length", moved.startMs >= 0 && moved.endMs <= length)
        }
        assertEquals(Mark("a", 1_700, 2_700), Mark("a", 0, 1_000).startingAt(1_700, durationMs = 5_000))
    }

    @Test
    fun `the end of a note stays behind its start`() {
        for (length in lengths) for (place in places(length)) {
            val note = Mark("a", 0, length).endingAt(place, length)
            assertTrue("$note of $length", note.endMs in minOf(500, length)..length)
        }
        assertEquals(Mark("a", 1_000, 1_500), Mark("a", 1_000, 4_000).endingAt(200, durationMs = 5_000))
        assertEquals(Mark("a", 1_000, 2_300), Mark("a", 1_000, 4_000).endingAt(2_300, durationMs = 5_000))
    }
}
