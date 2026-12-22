package io.github.max786.sidebook.ui

import io.github.max786.sidebook.data.Loop
import io.github.max786.sidebook.ui.clip.placeToPlayFrom
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipTimesTest {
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
}
