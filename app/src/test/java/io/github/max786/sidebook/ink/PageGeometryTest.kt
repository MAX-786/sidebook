package io.github.max786.sidebook.ink

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.max786.sidebook.data.CaptureLayout
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageGeometryTest {
    private fun page(vararg frames: Frame, landscape: Boolean = true) = Page(
        "p",
        width = if (landscape) Page.A4_LONG else Page.A4_SHORT,
        height = if (landscape) Page.A4_SHORT else Page.A4_LONG,
        elements = frames.mapIndexed { i, frame -> Picture("$i", frame, "$i.jpg") },
    )

    @Test
    fun `a capture keeps its shape and stays inside the margins, for every layout and screen`() {
        for (layout in CaptureLayout.entries) for ((width, height) in listOf(2560 to 1600, 1600 to 2560, 2400 to 1080, 500 to 480, 3000 to 90, 48 to 48)) {
            val (pageWidth, pageHeight, frame) = PageGeometry.captureLayout(layout, width, height)
            val name = "$layout $width x $height: $frame"
            assertEquals(name, width.toFloat() / height, frame.width / frame.height, 0.01f * width / height)
            assertTrue(name, frame.x >= PageGeometry.MARGIN - 0.01f && frame.y >= PageGeometry.MARGIN - 0.01f)
            assertTrue(name, frame.right <= pageWidth - PageGeometry.MARGIN + 0.01f && frame.bottom <= pageHeight - PageGeometry.MARGIN + 0.01f)
        }
    }

    @Test
    fun `there is room to write next to a capture`() {
        val (width, _, beside) = PageGeometry.captureLayout(CaptureLayout.NotesBeside, 2560, 1600)
        assertTrue("$beside", width - PageGeometry.MARGIN - beside.right > 200f)
        val (_, height, below) = PageGeometry.captureLayout(CaptureLayout.NotesBelow, 2560, 1600)
        assertTrue("$below", height - PageGeometry.MARGIN - below.bottom > 300f)
    }

    @Test
    fun `lines make room for pictures`() {
        val page = page(Frame(28f, 28f, 500f, 300f))
        val whole = listOf(PageGeometry.MARGIN..page.width - PageGeometry.MARGIN)
        assertEquals(listOf(544f..page.width - PageGeometry.MARGIN), PageGeometry.ruleSpans(page, 100f))
        assertEquals(whole, PageGeometry.ruleSpans(page, 400f))
        assertEquals("a picture in the middle", 2, PageGeometry.ruleSpans(page(Frame(300f, 100f, 200f, 100f)), 150f).size)
        assertEquals("a picture that fills the page", 0, PageGeometry.ruleSpans(page(Frame(28f, 28f, 780f, 500f)), 150f).size)
    }

    @Test
    fun `another picture goes below the first one, or on top when there is no room`() {
        val first = Frame(28f, 28f, 400f, 250f)
        val second = PageGeometry.place(page(first), 1600, 1000)
        assertTrue("$second", second.y > first.bottom && second.bottom <= Page.A4_SHORT - PageGeometry.MARGIN + 0.01f)
        val full = page(Frame(28f, 28f, 780f, 500f))
        val onTop = PageGeometry.place(full, 1600, 1000)
        assertEquals(full.width / 2, onTop.x + onTop.width / 2, 0.01f)
        assertEquals(full.height / 2, onTop.y + onTop.height / 2, 0.01f)
    }

    @Test
    fun `typed text stands on the lines`() {
        for (size in listOf(12f, 18f, 26f, 40f)) {
            val height = PageGeometry.lineHeight(ruled = true, size)
            assertEquals("line height of $size", 0f, height % PageGeometry.RULE, 0.001f)
            val top = PageGeometry.snapToRules(200f, height, page())
            // The foot of the letters is a little above the end of the line.
            val foot = top + height - 7f
            assertEquals("text of size $size", 0f, (foot - PageGeometry.FIRST_RULE) % PageGeometry.RULE, 0.001f)
        }
    }

    @Test
    fun `below the last line, typed text goes on that line`() {
        for ((landscape, last) in listOf(true to 540f, false to 810f)) {
            val page = page(landscape = landscape)
            assertEquals(last, PageGeometry.rules(page).last())
            for (y in listOf(last - 1f, last + 1f, page.height, page.height + 40f)) {
                assertEquals("$y of ${page.height}", last - 30f + 7f, PageGeometry.snapToRules(y, 30f, page), 0.001f)
            }
        }
        assertEquals("above the first one", PageGeometry.FIRST_RULE - 30f + 7f, PageGeometry.snapToRules(-20f, 30f, page()), 0.001f)
    }

    @Test
    fun `nothing can be moved off the page`() {
        val page = page()
        fun back(left: Float, top: Float, width: Float, height: Float) =
            PageGeometry.backOnPage(Rect(left, top, left + width, top + height), page)
        assertEquals("inside", Offset.Zero, back(100f, 100f, 200f, 40f))
        assertEquals("partly outside", Offset.Zero, back(-150f, page.height - 35f, 200f, 40f))
        assertEquals("left and above", Offset(132f, 92f), back(-300f, -100f, 200f, 40f))
        assertEquals("right and below", Offset(-132f, -52f), back(page.width + 100f, page.height + 20f, 200f, 40f))
        assertEquals("a thin line", Offset(0f, -6f), back(100f, page.height + 4f, 200f, 2f))
    }
}
