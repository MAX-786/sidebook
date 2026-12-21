package io.github.max786.sidebook.capture

import androidx.compose.ui.unit.IntRect
import io.github.max786.sidebook.data.Area
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StillsTest {
    private val black = 0xFF000000.toInt()
    private val grey = 0xFF808080.toInt()

    private fun screen(width: Int, height: Int, video: IntRect) = Pixels(width, height) { x, y ->
        if (x in video.left until video.right && y in video.top until video.bottom) grey else black
    }

    @Test
    fun `the bars around a video are cut off`() {
        val wide = IntRect(0, 80, 2560, 1520)
        assertEquals(wide, screen(2560, 1600, wide).withoutBars())
        val narrow = IntRect(214, 0, 2346, 1600)
        assertEquals(narrow, screen(2560, 1600, narrow).withoutBars())
    }

    @Test
    fun `a video that fills the screen stays whole`() {
        val all = IntRect(0, 0, 1920, 1200)
        assertEquals(all, screen(1920, 1200, all).withoutBars())
    }

    @Test
    fun `a dark part on one side belongs to the video`() {
        // Falling notes over a keyboard: black above, bright below.
        assertEquals(IntRect(0, 0, 1920, 1200), screen(1920, 1200, IntRect(0, 700, 1920, 1200)).withoutBars())
    }

    @Test
    fun `only a picture without anything on it counts as black`() {
        assertTrue(Pixels(2560, 1600) { _, _ -> black }.isBlack())
        // A dark slide with one line of text.
        val slide = screen(2560, 1600, IntRect(900, 780, 1600, 820))
        assertFalse(slide.isBlack())
        assertTrue(slide.isBlack(share = 0.97f))
    }

    @Test
    fun `an area fits every screen`() {
        assertEquals(IntRect(256, 160, 1280, 800), Area(0.1f, 0.1f, 0.5f, 0.5f).on(2560, 1600))
        assertEquals(IntRect(160, 256, 800, 1280), Area(0.1f, 0.1f, 0.5f, 0.5f).on(1600, 2560))
        // Never empty, and never over the edge.
        val dot = Area(0.999f, 0.999f, 1f, 1f).on(1000, 1000)
        assertTrue("$dot", dot.width >= 48 && dot.height >= 48 && dot.right <= 1000 && dot.bottom <= 1000)
    }
}
