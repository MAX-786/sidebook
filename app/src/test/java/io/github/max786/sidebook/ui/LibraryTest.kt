package io.github.max786.sidebook.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.ui.library.Drop
import io.github.max786.sidebook.ui.library.LessonDrag
import io.github.max786.sidebook.ui.library.countAbove
import io.github.max786.sidebook.ui.library.nameOf
import io.github.max786.sidebook.ui.library.placesSaver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    /** Two lessons side by side, and the heading of the next section below them. */
    private val drag = LessonDrag().apply {
        area = Rect(0f, 0f, 600f, 800f)
        putCard("a", "a", Rect(0f, 100f, 280f, 300f))
        putCard("b", "b", Rect(320f, 100f, 600f, 300f))
        putPlace("next", next, Rect(0f, 320f, 600f, 380f))
    }

    @Test
    fun `a lesson that is only held is not on its way`() {
        drag.lift(listOf("a"), "a", Offset(140f, 200f))
        assertEquals(listOf("a"), drag.lessonIds)
        assertFalse(drag.isUnderway)
        drag.moveTo(Offset(160f, 200f))
        assertTrue(drag.isUnderway)
        drag.end()
        assertFalse(drag.isUnderway)
        assertTrue(drag.lessonIds.isEmpty())
    }

    @Test
    fun `a lesson goes next to another one or into a section`() {
        drag.lift(listOf("a"), "a", Offset(140f, 200f))
        drag.moveTo(Offset(400f, 200f))
        assertEquals(Drop.Beside("b", after = false), drag.target)
        drag.moveTo(Offset(500f, 200f))
        assertEquals(Drop.Beside("b", after = true), drag.target)
        assertNotNull(drag.gap)
        drag.moveTo(Offset(500f, 350f))
        assertEquals(next, drag.target)
        assertNull(drag.gap)
        drag.moveTo(Offset(100f, 200f))
        assertNull("its own place", drag.target)
    }

    @Test
    fun `a lesson can be let go on the line between two others`() {
        val drag = LessonDrag().apply {
            stacked = true
            area = Rect(0f, 0f, 320f, 900f)
            putCard("a", "a", Rect(0f, 0f, 320f, 250f))
            putCard("b", "b", Rect(0f, 274f, 320f, 524f))
            putCard("c", "c", Rect(0f, 548f, 320f, 798f))
        }
        drag.lift(listOf("a"), "a", Offset(160f, 100f))
        for (y in 525..547) {
            drag.moveTo(Offset(160f, y.toFloat()))
            assertTrue("$y", drag.target in listOf(Drop.Beside("b", after = true), Drop.Beside("c", after = false)))
        }
    }

    @Test
    fun `what lies under the bar is out of reach`() {
        val underBar = Offset(400f, 280f)
        assertEquals("b", drag.cardAt(underBar))
        drag.cover = Rect(200f, 260f, 500f, 340f)
        assertNull(drag.cardAt(underBar))
        assertEquals("b", drag.cardAt(Offset(400f, 200f)))
        drag.lift(listOf("a"), "a", Offset(140f, 200f))
        for (hidden in listOf(underBar, Offset(400f, 330f))) {
            drag.moveTo(hidden)
            assertNull("$hidden", drag.target)
        }
        drag.moveTo(Offset(100f, 330f))
        assertEquals("beside the bar", next, drag.target)
    }

    @Test
    fun `chosen lessons are shared under the name they have in common`() {
        val piano = Notebook("piano", "Piano", sections = listOf(Section("u1", "Unit 1"), Section("u2", "Unit 2")))
        fun lesson(id: String, title: String, section: String?) = Lesson(id, "piano", title, sectionId = section)
        val library = Library(
            notebooks = listOf(piano),
            lessons = listOf(lesson("a", "Scales", "u1"), lesson("b", "Chords", "u1"), lesson("c", "Rhythm", "u2"), lesson("d", "Warm up", null)),
        )
        assertEquals("Scales", library.nameOf(listOf("a")))
        assertEquals("Piano, Unit 1", library.nameOf(listOf("a", "b")))
        assertEquals("Piano", library.nameOf(listOf("a", "c")))
        assertEquals("Piano", library.nameOf(listOf("a", "d")))
        assertEquals("Piano", library.nameOf(listOf("d", "c")))
    }

    @Test
    fun `only lessons in the list count as above another one`() {
        val sections = listOf(Section("u1", "Unit 1", folded = true), Section("u2", "Unit 2"))
        fun lesson(id: String, section: String?, place: Double) = Lesson(id, "piano", id, sectionId = section, position = place)
        val library = Library(
            notebooks = listOf(Notebook("piano", "Piano", sections = sections)),
            lessons = listOf(lesson("c", "u2", 3.0), lesson("b", "u2", 2.0), lesson("a", "u2", 1.0), lesson("hidden", "u1", 1.0), lesson("loose", null, 9.0)),
        )
        assertEquals(0, library.countAbove("b", listOf("b", "c")))
        assertEquals(1, library.countAbove("b", listOf("a", "b", "c")))
        assertEquals("in no section", 2, library.countAbove("b", listOf("loose", "a")))
        assertEquals("in a folded one", 1, library.countAbove("b", listOf("hidden", "a")))
    }

    @Test
    fun `every notebook is found again where it was left`() {
        val places = hashMapOf("piano" to LazyGridState(12, 40), "chess" to LazyGridState())
        val anything = object : SaverScope {
            override fun canBeSaved(value: Any) = true
        }
        val saved = with(placesSaver) { anything.save(places) }!!
        val restored = placesSaver.restore(saved)!!
        fun shown(grids: Map<String, LazyGridState>) =
            grids.mapValues { (_, grid) -> grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }
        assertEquals(mapOf("piano" to (12 to 40), "chess" to (0 to 0)), shown(restored))
    }

    private companion object {
        val next = Drop.Into("piano", "next")
    }
}
