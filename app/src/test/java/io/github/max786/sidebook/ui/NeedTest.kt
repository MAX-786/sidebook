package io.github.max786.sidebook.ui

import io.github.max786.sidebook.ui.kit.Need
import org.junit.Assert.assertEquals
import org.junit.Test

class NeedTest {
    private class Window

    @Test
    fun `what two screens need lasts until the second one is gone`() {
        val log = mutableListOf<String>()
        val need = Need<Window>(begin = { log += "begin" }, end = { log += "end" })
        val window = Window()
        need.add(window)
        need.add(window)
        need.remove(window)
        assertEquals(listOf("begin"), log)
        need.remove(window)
        assertEquals(listOf("begin", "end"), log)
        // It can begin again, and nobody can end what has not begun.
        need.remove(window)
        need.add(window)
        assertEquals(listOf("begin", "end", "begin"), log)
        // Another window is counted for itself.
        need.add(Window())
        assertEquals(4, log.size)
    }
}
