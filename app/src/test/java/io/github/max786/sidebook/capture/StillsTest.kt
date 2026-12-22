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
    fun `the sign of a channel does not keep the bars`() {
        // A tablet, with the sign half on the bar below the video. Its size is 40 dp.
        val video = IntRect(0, 80, 2560, 1520)
        val tablet = Pixels(2560, 1600) { x, y -> if (y in 80 until 1520 || (x in 2456..2536 && y in 1504..1568)) grey else black }
        assertEquals(video, tablet.withoutBars())
        // A phone on its side.
        val phone = Pixels(2340, 1080) { x, y -> if (x in 210 until 2130 || (x in 2204..2308 && y in 952..1038)) grey else black }
        assertEquals(IntRect(210, 0, 2130, 1080), phone.withoutBars())
        // An older video, which leaves bars at the sides of a tablet.
        val old = Pixels(2560, 1600) { x, y -> if (x in 214 until 2346 || (x in 2456..2536 && y in 1504..1568)) grey else black }
        assertEquals(1600 * 4f / 3, old.withoutBars().width.toFloat(), 2f)
    }

    @Test
    fun `words on a dark picture are not taken for a sign`() {
        // Two lines of a song in white, the lower one where a bar would be.
        val words = Pixels(2560, 1600) { x, y -> if (x in 900..1660 && (y in 1400..1450 || y in 1530..1580)) grey else black }
        assertTrue(words.withoutBars().bottom > 1580)
    }

    /** Black with something on it. */
    private fun slide(width: Int, height: Int, isLit: (x: Int, y: Int) -> Boolean) = Pixels(width, height) { x, y -> if (isLit(x, y)) grey else black }

    /** The strokes of letters. */
    private fun words(x: Int, y: Int, box: IntRect) = x in box.left until box.right && y in box.top until box.bottom && (x - box.left) % 14 < 5

    @Test
    fun `a black slide stays whole, however little is on it`() {
        val slides = mapOf(
            "a first line" to slide(2560, 1600) { x, y -> words(x, y, IntRect(120, 90, 1000, 140)) },
            "a line that begins with a minus" to slide(2560, 1600) { x, y -> (x in 140..180 && y in 210..216) || words(x, y, IntRect(200, 180, 760, 240)) },
            "a heading" to slide(2560, 1600) { x, y -> words(x, y, IntRect(200, 60, 520, 110)) || words(x, y, IntRect(200, 900, 1700, 950)) },
            "a formula in the middle" to slide(2560, 1600) { x, y -> words(x, y, IntRect(1000, 760, 1560, 840)) },
            "a large title" to slide(2560, 1600) { x, y -> x in 300..2260 && y in 700..900 && (x - 300) % 70 < 30 },
            "a staff" to slide(2560, 1600) { x, y -> x in 200..2360 && y in 700..800 && (y - 700) % 24 < 4 },
            "a line across" to slide(2560, 1600) { x, y -> x in 100..2460 && y in 80..87 },
            "nearly black" to Pixels(2560, 1600) { _, _ -> 0xFF0A0A0A.toInt() },
        )
        for ((name, slide) in slides) for (goesOn in listOf(false, true)) {
            assertEquals("$name, $goesOn", IntRect(0, 0, 2560, 1600), slide.withoutBars(goesOn = goesOn))
        }
    }

    @Test
    fun `the bars around a dark video are cut off`() {
        for (goesOn in listOf(false, true)) {
            // Notes falling on black, and the keys of a piano below. Only the keys show where the video ends.
            val piano = slide(2560, 1600) { x, y -> (y in 1200 until 1520 && x % 49 > 1) || (x in 900..940 && y in 300..520) }
            assertEquals(IntRect(0, 80, 2560, 1520), piano.withoutBars(goesOn = goesOn))
            // The same with keys that are only a narrow strip.
            val low = slide(1920, 1200) { x, y -> y in 1010 until 1140 && x % 37 > 1 }
            assertEquals(IntRect(0, 60, 1920, 1140), low.withoutBars(goesOn = goesOn))
            // A room at night.
            val night = Pixels(2560, 1600) { x, y -> if (y in 80 until 1520) 0xFF080A0C.toInt() + (x / 90 + y / 70) % 4 else black }
            assertEquals(IntRect(0, 80, 2560, 1520), night.withoutBars(goesOn = goesOn))
            // A video across a phone that is held upright.
            assertEquals(IntRect(0, 896, 1080, 1504), screen(1080, 2400, IntRect(0, 896, 1080, 1504)).withoutBars(goesOn = goesOn))
        }
    }

    @Test
    fun `a clip leaves out less than a screenshot`() {
        // The piano on a phone: its keys take a quarter of the edge.
        val piano = slide(2340, 1080) { x, y -> x in 210 until 2130 && y > 810 && x % 37 > 1 }
        assertEquals(IntRect(210, 0, 2130, 1080), piano.withoutBars())
        assertEquals(IntRect(0, 0, 2340, 1080), piano.withoutBars(goesOn = true))
        // A picture on a black slide. More can still appear beside it.
        val slide = screen(2560, 1600, IntRect(640, 400, 1920, 1200))
        assertEquals(IntRect(640, 400, 1920, 1200), slide.withoutBars())
        assertEquals(IntRect(0, 0, 2560, 1600), slide.withoutBars(goesOn = true))
        // Even when it is as wide as a square video would be.
        val square = screen(2560, 1600, IntRect(480, 350, 2080, 1250))
        assertEquals(IntRect(480, 350, 2080, 1250), square.withoutBars())
        assertEquals(IntRect(0, 0, 2560, 1600), square.withoutBars(goesOn = true))
    }

    @Test
    fun `a clip leaves out the bars around a video, too`() {
        val wide = IntRect(0, 80, 2560, 1520)
        assertEquals(wide, screen(2560, 1600, wide).withoutBars(goesOn = true))
        val old = screen(2560, 1600, IntRect(214, 0, 2346, 1600)).withoutBars(goesOn = true)
        assertEquals(1600 * 4f / 3, old.width.toFloat(), 2f)
        // An older video in a wide one.
        assertEquals(IntRect(320, 80, 2240, 1520), screen(2560, 1600, IntRect(320, 80, 2240, 1520)).withoutBars(goesOn = true))
    }

    @Test
    fun `the bars of the system are cut off`() {
        // An app with a clock above it, and below it a strip with the line for gestures.
        val app = IntRect(0, 48, 2560, 1536)
        val inApp = Pixels(2560, 1600) { x, y ->
            when {
                y < 48 -> if (x < 300 && y in 10..38) grey else black
                y < 1536 -> grey
                else -> if (x in 1060..1500 && y in 1564..1572) grey else black
            }
        }
        assertEquals(app, inApp.withoutBars(app))
        // One half of a divided screen has round corners, and only a part of that line.
        val half = Pixels(1267, 1600) { x, y ->
            val fromSide = minOf(x, 1266 - x)
            when {
                y > 1599 - (48 - fromSide) -> 0xFF202126.toInt()
                y in 48 until 1536 || (x > 1060 && y in 1564..1572) -> grey
                else -> black
            }
        }
        assertEquals(IntRect(0, 48, 1267, 1536), half.withoutBars(IntRect(0, 48, 1267, 1536)))
        // An app that goes on behind the line for gestures keeps that part.
        val page = Pixels(2560, 1600) { x, y -> if (y < 48) black else grey + x / 16 }
        assertEquals(IntRect(0, 48, 2560, 1600), page.withoutBars(app))
        // A player that shows the clock on the black bar above the video.
        val video = IntRect(0, 80, 2560, 1520)
        val inPlayer = Pixels(2560, 1600) { x, y -> if (y in 80 until 1520 || (x < 300 && y in 10..38)) grey else black }
        assertEquals(video, inPlayer.withoutBars(IntRect(0, 48, 2560, 1600)))
        assertEquals(video, inPlayer.withoutBars(app))
    }

    @Test
    fun `buttons of the system beside the app are cut off`() {
        val app = IntRect(0, 0, 2268, 1080)
        val screen = Pixels(2400, 1080) { x, y -> if (x < 2268 || (x in 2310..2350 && y % 270 in 110..160)) grey else black }
        assertEquals(app, screen.withoutBars(app))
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
    fun `on a divided screen the other side is captured`() {
        val screen = IntRect(0, 0, 2560, 1600)
        assertEquals(IntRect(0, 0, 1267, 1600), screen.beside(IntRect(1287, 0, 2560, 1600), divider = 20))
        assertEquals(IntRect(1293, 0, 2560, 1600), screen.beside(IntRect(0, 0, 1273, 1600), divider = 20))
        // With a strip of buttons below both.
        assertEquals(IntRect(0, 0, 1267, 1600), screen.beside(IntRect(1287, 48, 2560, 1480), divider = 20))
        val upright = IntRect(0, 0, 1600, 2560)
        assertEquals(IntRect(0, 0, 1600, 1267), upright.beside(IntRect(0, 1287, 1600, 2560), divider = 20))
        assertEquals(IntRect(0, 1293, 1600, 2560), upright.beside(IntRect(0, 0, 1600, 1273), divider = 20))
        // A small window above the video, and one that leaves next to nothing.
        assertEquals(screen, screen.beside(IntRect(1200, 300, 2200, 1300), divider = 20))
        assertEquals(screen, screen.beside(IntRect(40, 0, 2560, 1600), divider = 20))
    }

    @Test
    fun `an area is a part of the place it was chosen in`() {
        val area = Area(0.1f, 0.1f, 0.5f, 0.5f)
        assertEquals(IntRect(256, 160, 1280, 800), area.on(IntRect(0, 0, 2560, 1600)))
        val side = IntRect(1293, 0, 2560, 1600)
        assertEquals(IntRect(1420, 160, 1927, 800), area.on(side))
        // Never empty, and never over the edge.
        val dot = Area(0.999f, 0.999f, 1f, 1f).on(IntRect(100, 200, 1100, 1200))
        assertTrue("$dot", dot.width >= 48 && dot.height >= 48 && dot.right <= 1100 && dot.bottom <= 1200)
    }

    @Test
    fun `what was chosen comes back as the same part`() {
        val side = IntRect(1293, 0, 2560, 1600)
        for (part in listOf(IntRect(1420, 160, 1927, 800), side, IntRect(1293, 1500, 1400, 1600))) assertEquals(part, part.areaOn(side).on(side))
        // The frame can reach over to the own side of the screen, or lie there altogether.
        assertEquals(IntRect(1293, 160, 1927, 800), IntRect(1000, 160, 1927, 800).areaOn(side).on(side))
        assertEquals(side, IntRect(100, 160, 900, 800).areaOn(side).on(side))
    }
}
