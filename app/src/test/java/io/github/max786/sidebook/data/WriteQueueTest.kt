package io.github.max786.sidebook.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

class WriteQueueTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = WriteQueue(scope).apply { start {} }
    private val done = CopyOnWriteArrayList<String>()

    @After
    fun end() = scope.cancel()

    @Test
    fun `only the newest version of a page is written, in the order of the last changes`() = runBlocking {
        queue.put("page 1") { done += "page 1, old" }
        queue.put("page 2") { done += "page 2" }
        queue.put("page 1") { done += "page 1, new" }
        queue.flush()
        assertEquals(listOf("page 2", "page 1, new"), done)
    }

    @Test
    fun `nothing is written before the start`() = runBlocking {
        val early = WriteQueue(scope)
        early.put("page") { done += "page" }
        early.start { done += "start" }
        early.flush()
        assertEquals(listOf("start", "page"), done)
    }

    @Test
    fun `everything is written without anybody asking for it`() = runBlocking {
        val written = kotlinx.coroutines.CompletableDeferred<Unit>()
        queue.put("page") { written.complete(Unit) }
        withTimeout(5_000) { written.await() }
    }

    @Test
    fun `what could not be written is kept and tried again`() = runBlocking {
        var isFull = true
        queue.put("page 1") { if (isFull) throw IOException("No space left on device") else done += "page 1" }
        queue.put("page 2") { done += "page 2" }
        assertFalse(queue.flush())
        assertEquals(listOf("page 2"), done)
        assertTrue(queue.failing.value)
        isFull = false
        assertTrue(queue.flush())
        assertEquals(listOf("page 2", "page 1"), done)
        assertFalse(queue.failing.first())
    }

    @Test
    fun `a newer version wins over one that failed`() = runBlocking {
        queue.put("page") {
            // Written on while the old version was failing.
            queue.put("page") { done += "new" }
            throw IOException("No space left on device")
        }
        queue.flush()
        queue.flush()
        assertEquals(listOf("new"), done)
    }

    @Test
    fun `alone means after everything before it, and failures are told`() {
        queue.put("page") { done += "page" }
        runBlocking { queue.exclusively { done += "alone" } }
        assertEquals(listOf("page", "alone"), done)
        assertThrows(IOException::class.java) { runBlocking { queue.exclusively { throw IOException("full") } } }
    }

    @Test
    fun `nothing is done alone while something before it cannot be written`() {
        queue.put("page") { throw IOException("No space left on device") }
        assertThrows(IOException::class.java) { runBlocking { queue.exclusively { done += "alone" } } }
        assertEquals(emptyList<String>(), done)
    }
}
