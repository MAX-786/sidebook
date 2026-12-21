package io.github.max786.sidebook.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.formatTenths
import io.github.max786.sidebook.data.formatTime
import io.github.max786.sidebook.ui.clip.lanesOf
import io.github.max786.sidebook.ui.lesson.PageRef
import io.github.max786.sidebook.ui.lesson.indexTabs
import io.github.max786.sidebook.ui.lesson.spreadsFor
import io.github.max786.sidebook.ui.library.relativeDay
import org.junit.Assert.assertEquals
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
        fun day(date: LocalDateTime) = relativeDay(date.atZone(zone).toInstant().toEpochMilli(), today, zone)
        assertEquals("edited today", day(LocalDateTime.of(2026, 12, 22, 0, 1)))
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
}
