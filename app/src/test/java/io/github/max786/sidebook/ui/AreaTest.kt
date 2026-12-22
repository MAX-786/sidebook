package io.github.max786.sidebook.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.ui.overlay.Grip
import io.github.max786.sidebook.ui.overlay.atLeast
import io.github.max786.sidebook.ui.overlay.gripAt
import io.github.max786.sidebook.ui.overlay.pulled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AreaTest {
    private val screen = Size(1280f, 800f)
    private val sides = listOf(
        Grip(left = true, top = false, right = false, bottom = false),
        Grip(left = false, top = true, right = false, bottom = false),
        Grip(left = false, top = false, right = true, bottom = false),
        Grip(left = false, top = false, right = false, bottom = true),
        Grip(left = true, top = true, right = true, bottom = true),
    )

    @Test
    fun `an area from a tablet held upright can be held again`() {
        val strip = Rect(0f, 750f, 1280f, 800f)
        assertEquals(Rect(0f, 736f, 1280f, 800f), strip.atLeast(64f, screen))
        assertEquals(Rect(0f, 0f, 64f, 64f), Rect(0f, 0f, 10f, 10f).atLeast(64f, screen))
        val large = Rect(100f, 100f, 500f, 400f)
        assertEquals(large, large.atLeast(64f, screen))
    }

    @Test
    fun `no frame is too small or too close to the edge to be pulled`() {
        val frames = listOf(
            Rect(0f, 750f, 1280f, 800f), Rect(1216.0001f, 0f, 1280f, 800f), Rect(0f, 0f, 63.999996f, 800f), Rect(0f, 0f, 1280f, 63.999996f),
        )
        for (frame in frames) for (side in sides) for (by in listOf(-3000f, -1f, 0f, 1f, 3000f)) {
            val pulled = frame.pulled(side, Offset(by, by), screen, 64f)
            assertTrue("$frame $side $by gives $pulled", pulled.right <= 1280f && pulled.bottom <= 800f && pulled.width > 49f && pulled.height > 49f)
        }
        val moved = Rect(100f, 100f, 300f, 200f).pulled(sides.last(), Offset(5000f, -5000f), screen, 64f)
        assertEquals(Rect(1080f, 0f, 1280f, 100f), moved)
    }

    @Test
    fun `a side that lies under a bar of the system is held beside it`() {
        val frame = Rect(200f, 100f, 900f, 800f)
        val free = frame.intersect(Rect(0f, 24f, 1280f, 752f))
        fun at(x: Float, y: Float) = gripAt(frame, free, Offset(x, y), reach = 30f)
        assertEquals("just above the bar", sides[3], at(550f, 740f))
        assertEquals("while a player hides the bar", sides[3], at(550f, 795f))
        assertEquals("a side in sight", sides[0], at(190f, 400f))
        assertEquals("the middle", sides[4], at(550f, 400f))
        assertNull("beside the frame", at(100f, 400f))
    }
}
