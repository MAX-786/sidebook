package io.github.max786.sidebook.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.max786.sidebook.ui.library.Drop
import io.github.max786.sidebook.ui.library.LessonDrag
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

    private companion object {
        val next = Drop.Into("piano", "next")
    }
}
