package io.github.max786.sidebook.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsTest {
    private val keys = Area(0f, 0.6f, 1f, 1f)
    private val sheet = Area(0.1f, 0f, 0.9f, 0.4f)

    @Test
    fun `an area counts only for the way the screen was used`() {
        val settings = Settings().withArea(keys, 2560, 1600).withArea(sheet, 1600, 2560)
        assertEquals(keys, settings.areaFor(2560, 1600))
        assertEquals(sheet, settings.areaFor(1600, 2560))
        // One half of a divided screen.
        assertNull(settings.areaFor(1267, 1600))
        val divided = settings.withArea(sheet, 1267, 1600)
        assertEquals(sheet, divided.areaFor(1267, 1600))
        // The line between two apps does not stop at the same place every time.
        assertEquals(sheet, divided.areaFor(1273, 1600))
        assertEquals(keys, divided.areaFor(2560, 1600))
    }

    @Test
    fun `the upper and the lower one of two apps have an area each`() {
        val above = Settings().withArea(keys, 1600, 1270)
        assertNull(above.areaFor(1600, 1270, isBelow = true))
        val both = above.withArea(sheet, 1600, 1270, isBelow = true)
        assertEquals(keys, both.areaFor(1600, 1270))
        assertEquals(sheet, both.areaFor(1600, 1270, isBelow = true))
    }

    @Test
    fun `the area chosen last takes the place of the one before`() {
        val settings = Settings().withArea(keys, 2560, 1600).withArea(sheet, 2560, 1600)
        assertEquals(sheet, settings.areaFor(2560, 1600))
        assertEquals(1, settings.areas.size)
        val many = (1..40).fold(settings) { all, i -> all.withArea(keys, i * 200, 1600) }
        assertEquals(keys, many.areaFor(8000, 1600))
        assertEquals(8, many.areas.size)
    }
}
