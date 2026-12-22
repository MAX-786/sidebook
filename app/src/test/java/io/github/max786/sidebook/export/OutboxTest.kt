package io.github.max786.sidebook.export

import org.junit.Assert.assertEquals
import org.junit.Test

class OutboxTest {
    @Test
    fun `every app and every storage can use the names of files`() {
        assertEquals("Scales C major 1 2", Outbox.fileName(" Scales: C major\n1/2. "))
        assertEquals("Notes", Outbox.fileName("???"))
        assertEquals("Étude 🎹", Outbox.fileName("Étude 🎹"))
        assertEquals("a".repeat(80), Outbox.fileName("a".repeat(200)))
        assertEquals("a".repeat(78) + "🎹", Outbox.fileName("a".repeat(78) + "🎹 and so on"))
        assertEquals("Half of the picture would be left", "a".repeat(79), Outbox.fileName("a".repeat(79) + "🎹 and so on"))
    }
}
