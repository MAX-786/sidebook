package io.github.max786.sidebook.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentsPageTest {
    private fun lines(sections: Int, lessons: Int) = List(sections) { s ->
        listOf(ContentsLine("Unit ${s + 1}", null)) + List(lessons) { ContentsLine("Lesson ${it + 1}", s * lessons + it + 1) }
    }.flatten()

    @Test
    fun `a short list fits on one page`() {
        val lines = lines(2, 5)
        assertEquals(listOf(lines), ContentsPage.split(lines))
    }

    @Test
    fun `a long list goes on, with nothing lost and nothing below the edge`() {
        val lines = lines(6, 20)
        val pages = ContentsPage.split(lines)
        assertTrue("${pages.size} pages", pages.size >= 4)
        assertEquals(lines, pages.flatten())
        pages.forEachIndexed { i, page ->
            val (last, top) = ContentsPage.places(page, hasTitle = i == 0).last()
            assertTrue("$last at $top", top + ContentsPage.LESSON <= ContentsPage.HEIGHT - ContentsPage.MARGIN + 0.01f)
            assertTrue("a heading alone at the end: $last", last.number != null)
        }
    }

    @Test
    fun `an empty list is still a page`() = assertEquals(listOf(emptyList<ContentsLine>()), ContentsPage.split(emptyList()))
}
