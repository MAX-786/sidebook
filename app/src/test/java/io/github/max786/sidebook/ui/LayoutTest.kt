package io.github.max786.sidebook.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.data.formatTenths
import io.github.max786.sidebook.data.formatTime
import io.github.max786.sidebook.ui.clip.lanesOf
import io.github.max786.sidebook.ui.lesson.Grip
import io.github.max786.sidebook.ui.lesson.PageRef
import io.github.max786.sidebook.ui.lesson.columnOf
import io.github.max786.sidebook.ui.lesson.gripOn
import io.github.max786.sidebook.ui.lesson.inWords
import io.github.max786.sidebook.ui.lesson.indexTabs
import io.github.max786.sidebook.ui.lesson.pageInSight
import io.github.max786.sidebook.ui.lesson.spreadsFor
import io.github.max786.sidebook.ui.lesson.topOf
import io.github.max786.sidebook.ui.library.dayOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class LayoutTest {
    private val wide = Size(1280f, 800f)
    private val tall = Size(800f, 1280f)

    /** L is a page that is wider than high, P one that is higher than wide. */
    private fun spreads(pages: String, screen: Size, pairs: Boolean = true): String {
        val refs = pages.mapIndexed { i, c ->
            val landscape = c == 'L'
            PageRef("lesson", Page("$i", if (landscape) Page.A4_LONG else Page.A4_SHORT, if (landscape) Page.A4_SHORT else Page.A4_LONG))
        }
        return spreadsFor(refs, screen, pairs).joinToString(" ") { spread -> spread.pages.joinToString("") { it.ref.id } }
    }

    @Test
    fun `pages lie next to each other when there is room for two`() {
        assertEquals("01 23 4", spreads("PPPPP", wide))
        assertEquals("0 1 2", spreads("LLL", wide))
        assertEquals("01 2", spreads("LLL", tall))
        assertEquals("0 1 2", spreads("PPP", tall))
        assertEquals("0 12 3 4", spreads("LPPLP", wide))
        assertEquals("0 1 2 3", spreads("PPPP", wide, pairs = false))
        assertEquals("", spreads("", wide))
    }

    @Test
    fun `a touch between two pages belongs to the nearer one`() {
        val pages = List(2) { PageRef("lesson", Page("$it", Page.A4_LONG, Page.A4_SHORT)) }
        val spread = spreadsFor(pages, tall, allowPairs = true).single()
        val gap = spread.pages[1].offset.y - Page.A4_SHORT
        assertTrue(gap > 0)
        assertEquals("0", spread.nearestPage(Offset(100f, Page.A4_SHORT + gap * 0.3f)).ref.id)
        assertEquals("1", spread.nearestPage(Offset(100f, Page.A4_SHORT + gap * 0.7f)).ref.id)
        assertEquals("1", spread.nearestPage(Offset(-50f, spread.size.height + 80f)).ref.id)
    }

    @Test
    fun `what is selected is resized at its corner and moved by the rest of it`() {
        val large = Rect(100f, 100f, 500f, 400f)
        assertEquals(Grip.Corner, gripOn(large, Offset(480f, 390f), dp = 1f))
        assertEquals("beside the corner", Grip.Corner, gripOn(large, Offset(520f, 415f), dp = 1f))
        assertEquals(Grip.Inside, gripOn(large, large.center, dp = 1f))
        assertEquals("a little beside the frame", Grip.Inside, gripOn(large, Offset(95f, 200f), dp = 1f))
        assertNull(gripOn(large, Offset(80f, 200f), dp = 1f))
        val small = Rect(100f, 100f, 130f, 124f)
        assertEquals(Grip.Inside, gripOn(small, small.center, dp = 1f))
        assertEquals(Grip.Corner, gripOn(small, Offset(128f, 122f), dp = 1f))
        assertEquals(Grip.Corner, gripOn(small, Offset(145f, 140f), dp = 1f))
    }

    @Test
    fun `something tiny is moved by a touch that lands beside it, unless it lands on the handle`() {
        val dot = Rect(100f, 100f, 104f, 104f)
        for (beside in listOf(dot.center, Offset(105f, 102f), Offset(96f, 108f), Offset(110f, 95f))) {
            assertEquals("$beside", Grip.Inside, gripOn(dot, beside, dp = 1f))
        }
        assertEquals(Grip.Corner, gripOn(dot, Offset(110f, 110f), dp = 1f))
        assertEquals(Grip.Corner, gripOn(dot, Offset(120f, 122f), dp = 1f))
        val word = Rect(100f, 100f, 200f, 120f)
        assertEquals("its last letter", Grip.Inside, gripOn(word, Offset(190f, 112f), dp = 1f))
        assertEquals("below its last letter", Grip.Inside, gripOn(word, Offset(190f, 125f), dp = 1f))
        assertEquals(Grip.Corner, gripOn(word, Offset(206f, 126f), dp = 1f))
    }

    @Test
    fun `a page is read out with its number and what was typed on it`() {
        fun text(y: Float, text: String) = TextBox("$y", Frame(0f, y, 100f, 20f), text, color = 0)
        val page = Page("page", elements = listOf(text(200f, "Second"), text(40f, "First")))
        assertEquals("Page 2 of 5. First. Second", inWords(page, 2, 5, notesHidden = false))
        assertEquals("Page 2 of 5", inWords(page, 2, 5, notesHidden = true))
    }

    @Test
    fun `the tabs of a long lesson always include the open page`() {
        assertEquals(listOf(0, 1, 2), indexTabs(3, 1, 9))
        for (count in listOf(10, 25, 300)) for (room in listOf(2, 3, 9)) for (current in 0 until count) {
            val tabs = indexTabs(count, current, room)
            val name = "$current of $count in $room: $tabs"
            assertTrue(name, current in tabs)
            assertEquals(name, room, tabs.toSet().size)
            assertEquals(name, tabs.sorted(), tabs)
            assertTrue(name, tabs.all { it in 0 until count })
        }
    }

    @Test
    fun `notes on a clip that overlap get rows of their own`() {
        fun mark(id: String, start: Long, end: Long, whole: Boolean = false) = Mark(id, start, end, whole)
        assertEquals(
            mapOf("a" to 0, "b" to 1, "c" to 0),
            lanesOf(listOf(mark("a", 0, 3000), mark("b", 1000, 4000), mark("c", 3000, 6000)), shortestMs = 500, most = 3),
        )
        assertEquals(
            "a note for the whole clip keeps the first row",
            mapOf("w" to 0, "a" to 1, "b" to 1),
            lanesOf(listOf(mark("a", 0, 1000), mark("w", 0, 3000, whole = true), mark("b", 2000, 3000)), shortestMs = 500, most = 3),
        )
        val many = List(8) { mark("$it", 0, 3000) }
        assertEquals("no more rows than fit", 2, lanesOf(many, 500, most = 3).values.max())
    }

    @Test
    fun `days are named the way people say them`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.of(2026, 12, 22)
        fun day(date: LocalDateTime) = dayOf(date.atZone(zone).toInstant().toEpochMilli(), today, zone)
        assertEquals("today", day(LocalDateTime.of(2026, 12, 22, 0, 1)))
        assertEquals("yesterday", day(LocalDateTime.of(2026, 12, 21, 23, 59)))
        assertEquals("Friday", day(LocalDateTime.of(2026, 12, 18, 9, 0)))
        assertEquals("15 Dec", day(LocalDateTime.of(2026, 12, 15, 9, 0)))
        assertEquals("3 Jan 2026", day(LocalDateTime.of(2026, 1, 3, 9, 0)))
        // The clock of the device was changed.
        assertEquals("1 Mar 2027", day(LocalDateTime.of(2027, 3, 1, 9, 0)))
    }

    @Test
    fun `times look like those of a player`() {
        assertEquals("0:00", formatTime(999))
        assertEquals("4:07", formatTime(247_500))
        assertEquals("1:02:03", formatTime(3_723_000))
        assertEquals("0:09.4", formatTenths(9_430))
    }

    @Test
    fun `all pages lie one below the other, as wide as the widest`() {
        assertNull(columnOf(emptyList()))
        val pages = listOf(
            PageRef("lesson", Page("0", Page.A4_LONG, Page.A4_SHORT)),
            PageRef("lesson", Page("1", Page.A4_SHORT, Page.A4_LONG)),
            PageRef("lesson", Page("2", Page.A4_LONG, Page.A4_SHORT)),
        )
        val column = columnOf(pages)!!
        assertEquals(Page.A4_LONG, column.size.width, 0f)
        assertEquals("the narrow one is in the middle", (Page.A4_LONG - Page.A4_SHORT) / 2, column.pages[1].offset.x, 0.01f)
        val gap = column.topOf("1") - Page.A4_SHORT
        assertTrue("only a line between them", gap in 1f..4f)
        assertEquals(column.pages[2].bounds.bottom, column.size.height, 0.01f)
        assertEquals("a page that is gone", 0f, column.topOf("9"), 0f)
    }

    @Test
    fun `the page one looks at is the one that takes most of the screen`() {
        val column = columnOf(List(4) { PageRef("lesson", Page("$it", 800f, 600f)) })!!
        fun inSight(top: Float, bottom: Float, current: String? = null, isAtStart: Boolean = false, isAtEnd: Boolean = false) =
            column.pageInSight(top, bottom, current, isAtStart, isAtEnd).ref.id
        assertEquals("1", inSight(500f, 1_200f))
        assertEquals("0", inSight(100f, 800f))
        // Both can be seen as a whole. Then it is the one that was touched last.
        assertEquals("0", inSight(0f, 1_300f))
        assertEquals("1", inSight(0f, 1_300f, current = "1"))
        assertEquals("not one that is out of sight", "0", inSight(0f, 1_300f, current = "3"))
        assertEquals("0", inSight(0f, 1_900f, current = "1", isAtStart = true))
        assertEquals("3", inSight(600f, 2_500f, current = "1", isAtEnd = true))
        assertEquals("all of them fit", "1", inSight(0f, 2_500f, current = "1", isAtStart = true, isAtEnd = true))
    }
}
