package io.github.max786.sidebook.ui

import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.Device
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.data.PenSettings
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.ui.clip.ClipModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ClipModelTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val device by lazy { Device(folder.root) }
    private val notes get() = device.notes

    /** Five seconds long. Its only note says "slower here", at the top left and for the first three seconds. */
    private val model by lazy {
        val lesson = device.lesson(notes.addNotebook("Piano", Cover.Navy).id, "Scales")
        val page = lesson.pages.single()
        val clip = page.elements.first { it is Clip }
        ClipModel(notes, lesson.id, page.id, clip.id, pen = { PenSettings() }, sizeOf = ::sizeOf).also { model ->
            runBlocking { withTimeout(10_000) { while (model.ink == null) delay(5) } }
        }
    }
    private val marks get() = model.clip()!!.marks

    /** Every letter is half as wide as it is high. */
    private fun sizeOf(box: TextBox) = Size(minOf(box.text.length * box.size / 2, box.frame.width), box.size * 1.4f)

    private val here = Offset(50f, 30f)
    private val elsewhere = Offset(400f, 500f)

    @Before
    fun begin() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun end() = Dispatchers.resetMain()

    private fun type(words: String, at: Offset = elsewhere, atMs: Long = 4_000) {
        model.editTextAt(at, atMs)
        model.editing!!.field.edit { append(words) }
        model.finishText()
    }

    private fun words() = marks.map { mark -> mark.texts.joinToString(", ") { it.text } }

    @Test
    fun `after undo, what is written next goes into the same note`() {
        type("left hand")
        type("right hand", Offset(400f, 300f))
        assertEquals(listOf("slower here", "left hand, right hand"), words())
        model.undo()
        type("both hands", Offset(400f, 100f))
        assertEquals(listOf("slower here", "left hand, both hands"), words())
    }

    @Test
    fun `undo and redo select the note that comes back`() {
        val first = marks.single().id
        type("left hand")
        val second = model.selectedId
        assertNotEquals(first, second)

        // Nothing is left to select when the note itself goes away.
        model.undo()
        assertNull(model.selectedId)
        model.redo()
        assertEquals(second, model.selectedId)

        model.deleteMark(first)
        model.select(null)
        model.undo()
        assertEquals(first, model.selectedId)
        assertEquals(listOf("slower here", "left hand"), words())
    }

    @Test
    fun `words typed into a note come back with it after it was deleted`() {
        model.editTextAt(here, 1_000)
        model.editing!!.field.edit { append(", and softer") }
        model.deleteMark(marks.single().id)
        assertEquals(emptyList<String>(), words())
        assertNull(model.editing)
        assertNull(model.selectedId)
        model.undo()
        assertEquals(listOf("slower here, and softer"), words())
    }

    @Test
    fun `a note with nothing left on it goes away, and is no longer selected`() {
        model.editTextAt(here, 1_000)
        assertEquals(marks.single().id, model.selectedId)
        model.editing!!.field.clearText()
        model.finishText()
        assertEquals(emptyList<Mark>(), marks)
        assertNull(model.selectedId)
    }

    @Test
    fun `a new text ends when the clip is moved, and stays at its moment`() {
        model.editTextAt(elsewhere, 1_000)
        model.editing!!.field.edit { append("left hand") }
        model.select(null)
        assertNull(model.editing)
        assertNull(model.selectedId)
        assertEquals(listOf("slower here", "left hand"), words())
        assertEquals(1_000, marks.last().startMs)
    }

    @Test
    fun `a tap finds the text that lies on top`() {
        fun note(words: String) = Mark(words, 0, 3_000, texts = listOf(TextBox(words, Frame(0f, 0f, 100f, 60f), words, color = 0)))
        model.update { it.copy(marks = listOf(note("below"), note("above"))) }
        assertEquals("above", model.textAt(here, 1_000)!!.second.text)
        assertNull(model.textAt(here, 3_000))
    }

    @Test
    fun `behind the words of a text is room for another one`() {
        type("left hand", Offset(100f, 500f))
        val first = marks.last().texts.single()
        val end = Offset(first.frame.x + sizeOf(first).width, 500f)
        assertTrue("its line goes on", first.frame.right > end.x + 500f)
        assertEquals(first, model.textAt(end + Offset(first.size / 2, 0f), 4_000)?.second)
        type("right hand", end + Offset(300f, 0f))
        assertEquals(listOf("slower here", "left hand, right hand"), words())
    }

    @Test
    fun `typing shows the notes that were hidden`() {
        model.notesHidden = true
        type("left hand")
        assertFalse(model.notesHidden)
    }

    @Test
    fun `what is just being typed is hidden with the other notes, and not lost`() {
        model.editTextAt(elsewhere, 4_000)
        model.editing!!.field.edit { append("left hand") }
        model.toggleNotes()
        assertTrue(model.notesHidden)
        assertNull(model.editing)
        model.toggleNotes()
        assertFalse(model.notesHidden)
        assertEquals(listOf("slower here", "left hand"), words())
    }

    @Test
    fun `text finds a place on a picture of any shape`() {
        val far = 100_000f
        for ((width, height) in listOf(1280 to 720, 2560 to 128, 2560 to 64, 128 to 2560, 64 to 2560)) {
            for (corner in listOf(Offset.Zero, Offset(width.toFloat(), height.toFloat()))) {
                val name = "$corner of $width x $height"
                fun frame() = model.editing!!.box.frame
                model.update { it.copy(videoWidth = width, videoHeight = height, marks = emptyList()) }
                model.editTextAt(corner, 0)
                assertTrue(name, frame().x in 0f..width.toFloat() && frame().y in 0f..height.toFloat() && frame().width > 0)
                for (by in listOf(-far, far)) {
                    model.moveText(Offset(by, by))
                    model.widenText(by)
                    model.widenText(-by)
                    // Enough of it can still be seen to drag it back.
                    assertTrue("$name: ${frame()}", frame().x < width && frame().right > 0 && frame().y < height && frame().bottom > 0)
                }
                model.editing!!.field.edit { append("legato") }
                model.finishText()
                assertEquals(listOf("legato"), words())
            }
        }
    }

    @Test
    fun `a text that is dragged stays on the picture, and goes back with one undo`() {
        val box = marks.single().texts.single()
        fun frame() = marks.single().texts.single().frame
        model.beginGesture()
        for (by in listOf(Offset(10f, 10f), Offset(9_000f, 9_000f))) model.dragText(box, by)
        assertTrue("${frame()}", frame().x > 1_000 && frame().x < 1_280 && frame().y > 600 && frame().y < 720)
        model.dragText(box, Offset(-9_000f, 0f))
        assertTrue("words can still be seen: ${frame()}", frame().x + sizeOf(box).width > 30 && frame().x < 0)
        assertTrue("typing goes on up to the right side: ${frame()}", frame().right > 1_200 && frame().right < 1_280)
        model.endGesture()
        model.undo()
        assertEquals(box, marks.single().texts.single())
        assertFalse(model.canUndo)
    }

    @Test
    fun `a note is moved in time with one step of undo, and keeps its words`() {
        val note = marks.single()
        model.beginGesture()
        for (start in listOf(500L, 1_500L)) model.dragMark(note.copy(startMs = start, endMs = start + 3_000, texts = emptyList()))
        model.endGesture()
        assertEquals(note.copy(startMs = 1_500, endMs = 4_500), marks.single())
        model.undo()
        assertEquals(note, marks.single())
        assertFalse(model.canUndo)
    }

    @Test
    fun `what two hands do at the same time is undone one by one`() {
        val note = marks.single()
        val later = note.copy(startMs = 500, endMs = 3_500)
        fun whileNoteIsMoved(change: () -> Unit) {
            model.beginGesture()
            model.dragMark(later)
            change()
            model.endGesture()
            assertNotEquals(listOf(later), marks)
            model.undo()
            assertEquals(listOf(later), marks)
            model.undo()
            assertEquals(listOf(note), marks)
            assertFalse(model.canUndo)
        }
        whileNoteIsMoved { type("left hand") }
        whileNoteIsMoved {
            model.beginGesture()
            model.dragText(note.texts.single(), Offset(10f, 10f))
            model.endGesture()
        }
    }
}
