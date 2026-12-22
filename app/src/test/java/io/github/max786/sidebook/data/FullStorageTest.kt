package io.github.max786.sidebook.data

import io.github.max786.sidebook.Device
import io.github.max786.sidebook.block
import io.github.max786.sidebook.inkCalled
import io.github.max786.sidebook.unblock
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** What becomes of the notes while some of it, or nothing at all, can be written. */
class FullStorageTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val device by lazy { Device(folder.root) }
    private val notes get() = device.notes
    private val piano by lazy { notes.addNotebook("Piano", Cover.Navy) }
    private val lessons by lazy { File(folder.root, "notes/lessons") }

    /** The app after it was ended here and now. */
    private fun restarted(): Device = device.restarted().also { device.scope.cancel() }

    /** A lesson with files for everything on its page, and with ink that can be read. */
    private fun lesson(): Lesson = device.lesson(piano.id, "A").also {
        notes.saveInk(it.id, it.pages.single().id, inkCalled("ink of A"))
    }

    private fun assertComplete(lesson: Lesson, device: Device, ink: String = "ink of A") = runBlocking {
        assertEquals(lesson.pages, device.notes.lesson(lesson.id)?.pages)
        assertEquals(listOf("picture of A", "still of A", "video of A"), lesson.mediaNames().map { device.text(lesson, it) })
        assertEquals(setOf(ink), device.notes.ink(lesson.id, lesson.pages.single().id).keys)
    }

    /** Fills up the memory for ink, which only keeps what was used last. */
    private suspend fun readOtherPages() = repeat(100) { notes.ink("other", "page $it") }

    /** Nothing can get into the library, or back into it, while this file is in the place of its folder. */
    private fun blockLibrary() {
        lessons.delete()
        lessons.parentFile?.mkdirs()
        lessons.writeText("")
    }

    @Test
    fun `undo brings back a lesson with all its files`() = runBlocking {
        val lesson = lesson()
        assertTrue(notes.flush())
        val note = File(notes.lessonFolder(lesson.id), "deleted.json")
        note.block()
        val deleted = notes.deleteLessons(listOf(lesson.id))
        assertFalse(notes.flush())
        notes.restore(deleted)
        notes.flush()
        note.unblock()
        assertTrue(notes.flush())
        val again = restarted()
        assertComplete(lesson, again)
        assertTrue(again.notes.deletedLessons().isEmpty())
    }

    @Test
    fun `lessons can be deleted to make room, and still be put back`() = runBlocking {
        val lesson = lesson()
        assertTrue(notes.flush())
        File(notes.lessonFolder(lesson.id), "deleted.json").block()
        notes.deleteLessons(listOf(lesson.id))
        assertFalse(notes.flush())
        assertFalse(notes.lessonFolder(lesson.id).exists())
        assertEquals(listOf(lesson), notes.deletedLessons().map { it.lesson })

        val again = restarted()
        assertNull(again.notes.lesson(lesson.id))
        again.notes.restore(again.notes.deletedLessons().single())
        assertComplete(lesson, again)
    }

    @Test
    fun `a new lesson is written with its ink as soon as that is possible`() = runBlocking {
        blockLibrary()
        val lesson = notes.addLesson(piano.id, "A")
        val page = Page(newId())
        notes.addPage(lesson.id, page)
        notes.saveInk(lesson.id, page.id, inkCalled("first notes"))
        assertFalse(notes.flush())
        assertTrue(notes.saveFailed.value)
        lessons.delete()
        assertTrue(notes.flush())
        assertFalse(notes.saveFailed.value)
        val again = restarted().notes
        assertEquals(listOf(page), again.lesson(lesson.id)?.pages)
        assertEquals(setOf("first notes"), again.ink(lesson.id, page.id).keys)
    }

    @Test
    fun `a lesson that was deleted before it could be written keeps its ink`() = runBlocking {
        blockLibrary()
        val lesson = notes.addLesson(piano.id, "A")
        val page = Page(newId(), createdAt = 1, editedAt = 2)
        notes.addPage(lesson.id, page)
        notes.saveInk(lesson.id, page.id, inkCalled("first notes"))
        assertFalse(notes.flush())
        notes.deleteLessons(listOf(lesson.id))
        notes.flush()
        assertTrue(notes.flush())
        lessons.delete()
        notes.restore(notes.deletedLessons().single())
        val again = restarted().notes
        assertEquals(listOf(page), again.lesson(lesson.id)?.pages)
        assertEquals(setOf("first notes"), again.ink(lesson.id, page.id).keys)
    }

    @Test
    fun `ink that waits to be written is not forgotten`() = runBlocking {
        val lesson = lesson()
        val page = lesson.pages.single().id
        assertTrue(notes.flush())
        val file = notes.inkFile(lesson.id, page)
        file.block()
        notes.saveInk(lesson.id, page, inkCalled("more ink"))
        assertFalse(notes.flush())
        readOtherPages()
        assertEquals(setOf("more ink"), notes.ink(lesson.id, page).keys)
        file.unblock()
        assertTrue(notes.flush())
        readOtherPages()
        assertEquals(setOf("more ink"), notes.ink(lesson.id, page).keys)
        assertComplete(lesson, restarted(), ink = "more ink")
    }

    @Test
    fun `a lesson on its way back shows its ink, and is not deleted for good`() = runBlocking {
        val lesson = lesson()
        val page = lesson.pages.single().id
        val deleted = notes.deleteLessons(listOf(lesson.id))
        assertTrue(notes.flush())
        blockLibrary()
        readOtherPages()
        notes.restore(deleted)
        assertFalse(notes.flush())
        assertEquals(setOf("ink of A"), notes.ink(lesson.id, page).keys)
        notes.saveInk(lesson.id, page, inkCalled("more ink"))
        notes.emptyTrash()
        assertFalse(notes.flush())
        lessons.delete()
        assertTrue(notes.flush())
        val again = restarted()
        assertComplete(lesson, again, ink = "more ink")
        assertTrue(again.notes.deletedLessons().isEmpty())
    }

    @Test
    fun `a lesson stays as it is when a version from a file cannot take its place`() {
        val lesson = lesson()
        runBlocking { notes.flush() }
        // This folder is gone when the lesson around it has made room.
        val inside = File(notes.lessonFolder(lesson.id), "incoming").apply { mkdirs() }
        assertThrows(IOException::class.java) { runBlocking { notes.adopt(lesson.copy(title = "From a file"), inside) } }
        assertEquals("A", notes.lesson(lesson.id)?.title)
        assertComplete(lesson, device)
        val again = restarted()
        assertEquals("A", again.notes.lesson(lesson.id)?.title)
        assertComplete(lesson, again)
    }

    @Test
    fun `a version from a file comes in completely or not at all`() {
        val lesson = lesson()
        val page = lesson.pages.single().id
        notes.addPage(lesson.id, Page(newId()))
        notes.deletePage(lesson.id, page)
        runBlocking { notes.flush() }
        val mine = notes.lesson(lesson.id)!!
        val theirs = mine.copy(title = "From a file")
        // Deleted pages are never sent. Their files have to be added to those from the file.
        val incoming = File(folder.root, "incoming").apply { mkdirs() }
        val picture = File(incoming, "media/${lesson.mediaNames().first()}")
        picture.block()
        assertThrows(IOException::class.java) { runBlocking { notes.adopt(theirs, incoming) } }
        assertEquals(mine, notes.lesson(lesson.id))
        picture.unblock()
        runBlocking { notes.adopt(theirs, incoming) }
        val again = restarted()
        assertEquals(theirs, again.notes.lesson(lesson.id))
        assertEquals(listOf("picture of A", "still of A", "video of A"), lesson.mediaNames().map { again.text(lesson, it) })
        assertEquals(setOf("ink of A"), runBlocking { again.notes.ink(lesson.id, page) }.keys)
    }

    @Test
    fun `ink that cannot be read is set aside, and goes where its lesson goes`() = runBlocking {
        val lesson = lesson()
        // The clip has words in the place of its ink.
        val clip = (lesson.inkOwners() - lesson.pages.single().id).single()
        val deleted = notes.deleteLessons(listOf(lesson.id))
        assertTrue(notes.flush())
        blockLibrary()
        notes.restore(deleted)
        assertFalse(notes.flush())
        assertTrue(notes.ink(lesson.id, clip).isEmpty())
        notes.saveInk(lesson.id, clip, inkCalled("written since"))
        lessons.delete()
        assertTrue(notes.flush())
        assertEquals("ink of $clip", File(notes.lessonFolder(lesson.id), "ink/$clip.ink.damaged").readText())
        assertEquals(setOf("written since"), restarted().notes.ink(lesson.id, clip).keys)
    }

    @Test
    fun `nothing comes in from a file while the notes here cannot be written`() {
        val lesson = lesson()
        runBlocking { notes.flush() }
        File(notes.lessonFolder(lesson.id), "lesson.json").block()
        notes.updateLesson(lesson.id) { it.copy(title = "A, newer") }
        val incoming = File(folder.root, "incoming").apply { mkdirs() }
        assertThrows(IOException::class.java) { runBlocking { notes.adopt(lesson.copy(title = "From a file"), incoming) } }
        assertEquals("A, newer", notes.lesson(lesson.id)?.title)
        assertComplete(lesson, device)
    }
}
