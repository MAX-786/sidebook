package io.github.max786.sidebook.ui

import androidx.compose.foundation.text.input.insert
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.Device
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.capture.PageMaker
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ink.rect
import io.github.max786.sidebook.ui.lesson.LessonModel
import io.github.max786.sidebook.ui.lesson.PageSource
import io.github.max786.sidebook.ui.lesson.PlacedPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LessonModelTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val device by lazy { Device(folder.root) }
    private val notes get() = device.notes
    private val piano by lazy { notes.addNotebook("Piano", Cover.Navy) }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** Every letter is half as wide as it is high, and every line as high as the lines of the paper ask for. */
    private fun sizeOf(box: TextBox, ruled: Boolean): Size {
        val lines = box.text.lines()
        return Size(minOf(lines.maxOf { it.length } * box.size / 2, box.frame.width), PageGeometry.lineHeight(ruled, box.size) * lines.size)
    }

    private fun open(lesson: Lesson) =
        LessonModel(notes, { Settings() }, device.scope, ::sizeOf, PageSource.OfLesson(lesson.id), openAt = null, startWriting = true)

    private fun lessonWith(vararg pages: Page): Lesson {
        val lesson = notes.addLesson(piano.id, "Lesson 1")
        pages.forEach { notes.addPage(lesson.id, it) }
        return notes.lesson(lesson.id)!!
    }

    private fun page(id: String): Page = notes.library.value.lessons.flatMap { it.pages }.first { it.id == id }

    private fun pagesOf(lesson: Lesson): List<String> = notes.lesson(lesson.id)!!.pages.map { it.id }

    @Test
    fun `a page added by hand is about the video of the page beside it`() {
        val moments = mapOf(
            "a" to null, "b" to Moment(60_000, "Scales", "https://youtu.be/scales", "player"),
            "c" to Moment(60_000, "Chords", app = "player"), "d" to Moment(title = "Buy a new car", app = "player"),
        )
        val lesson = lessonWith(*moments.map { (id, moment) -> Page(id, moment = moment) }.toTypedArray())
        val model = open(lesson)
        fun added(after: String) = page(model.addPage(after)!!).moment
        assertNull(added("a"))
        assertEquals("not about the same second", Moment(title = "Scales", url = "https://youtu.be/scales", app = "player"), added("b"))
        assertEquals(Moment(title = "Chords", app = "player"), added("c"))
        assertNull(added("d"))
    }

    private fun textsOn(id: String): List<String> = page(id).elements.filterIsInstance<TextBox>().map { it.text }

    private fun clipOn(id: String): Clip = page(id).elements.filterIsInstance<Clip>().single()

    private fun change(lesson: Lesson, pageId: String, change: (Clip) -> Clip) =
        notes.updatePage(lesson.id, pageId) { page -> page.copy(elements = page.elements.map { if (it is Clip) change(it) else it }) }

    private fun LessonModel.placed(id: String) = PlacedPage(pages(notes.library.value).first { it.id == id }, Offset.Zero)

    private fun LessonModel.type(words: String) = editing!!.field.edit { append(words) }

    /** Taps where nothing is yet and types there. */
    private fun LessonModel.write(id: String, at: Offset, words: String) {
        editTextAt(placed(id), at)
        type(words)
        finishText()
    }

    @Test
    fun `a page is drawn again once its ink was read, however fast that was`() = runBlocking {
        val lesson = device.lesson(piano.id, "Lesson 1")
        val model = open(lesson)
        val ref = model.pages(notes.library.value).single()
        val drawn = mutableListOf<List<InkStroke>?>()
        val screen = SnapshotStateObserver { it() }
        fun draw() = screen.observeReads(ref.id, { _: String -> drawn += model.inkOf(ref.id) }) { drawn += model.inkOf(ref.id) }
        screen.start()
        draw()
        model.loadInk(ref)
        Snapshot.sendApplyNotifications()
        screen.stop()
        assertEquals(listOf(null, emptyList<InkStroke>()), drawn)
    }

    @Test
    fun `undo and redo leave the notes on a clip as they are`() {
        val lesson = device.lesson(piano.id, "Lesson 1")
        val id = lesson.pages.single().id
        val model = open(lesson)
        model.setPaper(id, Paper.Grid)
        change(lesson, id) { it.copy(marks = emptyList(), speed = 0.5f) }
        model.undo()
        assertEquals(Paper.Ruled, page(id).paper)
        assertEquals(emptyList<Any>(), clipOn(id).marks)
        assertEquals(0.5f, clipOn(id).speed)
        change(lesson, id) { it.copy(speed = 0.75f) }
        model.redo()
        assertEquals(Paper.Grid, page(id).paper)
        assertEquals(0.75f, clipOn(id).speed)
    }

    @Test
    fun `a clip that comes back has all the notes that were on it`() {
        val lesson = device.lesson(piano.id, "Lesson 1")
        val id = lesson.pages.single().id
        val note = clipOn(id).marks.single()
        val model = open(lesson)
        val around = listOf(Offset(-10f, -10f), Offset(200f, -10f), Offset(200f, 200f), Offset(-10f, 200f))
        fun delete() {
            model.selectInside(model.placed(id), around, Rect(-10f, -10f, 200f, 200f))
            model.deleteSelection()
            assertEquals(emptyList<Any>(), page(id).elements)
        }
        // A note that was added on the clip's own screen, where this Undo knows nothing of it.
        change(lesson, id) { it.copy(marks = it.marks + note.copy(id = "second", startMs = 3000, endMs = 4000)) }
        delete()
        model.undo()
        assertEquals(listOf(note.id, "second"), clipOn(id).marks.map { it.id })
        change(lesson, id) { it.copy(marks = it.marks + note.copy(id = "third")) }
        model.redo()
        assertEquals(emptyList<Any>(), page(id).elements)
        model.undo()
        assertEquals(listOf(note.id, "second", "third"), clipOn(id).marks.map { it.id })
    }

    @Test
    fun `typed text is safe before typing ends, and stays one step for undo`() {
        val lesson = device.lesson(piano.id, "Lesson 1")
        val id = lesson.pages.single().id
        val before = page(id).elements
        val model = open(lesson)
        model.editTextAt(model.placed(id), Offset(300f, 300f))
        model.type("Left")
        model.saveText()
        assertEquals("Left", textsOn(id).last())
        assertEquals("after a restart", "Left", (device.restarted().notes.lesson(lesson.id)!!.pages.single().elements.last() as TextBox).text)
        val field = model.editing!!.field
        field.edit { placeCursorBeforeCharAt(0) }
        field.edit { insert(0, "The ") }
        val cursor = field.selection
        model.saveText()
        assertEquals("The Left", textsOn(id).last())
        assertEquals("the cursor stays", cursor, model.editing!!.field.selection)
        assertFalse(model.canUndo)
        field.edit { append(" hand") }
        model.finishText()
        assertEquals("The Left hand", textsOn(id).last())
        model.undo()
        assertEquals(before, page(id).elements)
        assertFalse(model.canUndo)
        model.redo()
        assertEquals("The Left hand", textsOn(id).last())
    }

    @Test
    fun `a text that is emptied goes away, and undo brings it back to its place`() {
        val lesson = device.lesson(piano.id, "Lesson 1")
        val id = lesson.pages.single().id
        val model = open(lesson)
        model.write(id, Offset(300f, 300f), "second text")
        val before = page(id).elements
        model.editTextAt(model.placed(id), Offset(10f, 10f))
        model.editing!!.field.edit { replace(0, length, "") }
        model.saveText()
        assertEquals(listOf("second text"), textsOn(id))
        model.type("again")
        model.saveText()
        assertEquals(listOf("second text", "again"), textsOn(id))
        model.finishText()
        model.undo()
        assertEquals(before, page(id).elements)
    }

    @Test
    fun `undo while typing only ends typing`() {
        val lesson = lessonWith(Page("a"))
        val model = open(lesson)
        model.write("a", Offset(100f, 100f), "first")
        // The first tap elsewhere would only end typing. It has ended already.
        model.editTextAt(model.placed("a"), Offset(100f, 300f))
        model.type("second")
        model.undo()
        assertNull(model.editing)
        assertEquals(listOf("first", "second"), textsOn("a"))
        model.undo()
        assertEquals(listOf("first"), textsOn("a"))
        model.undo()
        assertEquals(emptyList<String>(), textsOn("a"))
        repeat(2) { model.redo() }
        assertEquals(listOf("first", "second"), textsOn("a"))
    }

    @Test
    fun `a capture does not take the place of a page on which someone types or draws`() {
        val capture = PageMaker(notes, { Settings() })
        fun pagesAfterCapture(start: LessonModel.(PlacedPage) -> Unit): List<String> {
            val lesson = notes.addLesson(piano.id, "Lesson")
            val first = Page("first of ${lesson.id}", createdAt = 5, editedAt = 5)
            notes.addPage(lesson.id, first)
            val model = open(lesson)
            model.start(model.placed(first.id))
            runBlocking { capture.addEmpty(CaptureTarget.Into(lesson.id), null) }
            return notes.lesson(lesson.id)!!.pages.map { if (it.id == first.id) "first" else "capture" }
        }
        assertEquals(listOf("capture"), pagesAfterCapture { })
        assertEquals(listOf("first", "capture"), pagesAfterCapture { editTextAt(it, Offset(100f, 100f)) })
        assertEquals(listOf("first", "capture"), pagesAfterCapture { use(it.ref.id) })
    }

    @Test
    fun `a deleted page comes back with the text that was being typed`() {
        val lesson = lessonWith(Page("a"), Page("b"))
        val model = open(lesson)
        model.editTextAt(model.placed("a"), Offset(100f, 100f))
        model.type("Chords")
        val undo = model.deletePage("a")
        assertEquals("b", model.currentPageId)
        assertEquals("kept with its text", listOf("a"), notes.lesson(lesson.id)!!.removed.map { it.page.id })
        assertNotNull(undo)
        undo!!()
        assertEquals("a", model.currentPageId)
        assertEquals(listOf("Chords"), textsOn("a"))
    }

    @Test
    fun `the paper and the format of a page can be undone`() {
        val lesson = lessonWith(Page("a", paper = Paper.Plain))
        val model = open(lesson)
        model.write("a", Offset(100f, 100f), "Chords")
        val before = page("a")
        model.setPaper("a", Paper.Staff)
        model.turnPage("a")
        assertEquals(Page.A4_SHORT to Page.A4_LONG, page("a").width to page("a").height)
        model.undo()
        assertEquals(Page.A4_LONG to Page.A4_SHORT, page("a").width to page("a").height)
        assertEquals(Paper.Staff, page("a").paper)
        model.undo()
        assertEquals(before, page("a").copy(editedAt = before.editedAt))
        model.redo()
        assertEquals(Paper.Staff, page("a").paper)
        assertEquals(listOf("Chords"), textsOn("a"))
    }

    @Test
    fun `typed text fits the paper it is on`() {
        val box = TextBox("text", Frame(100f, 111f, 300f, 44.8f), "two\nlines", size = 16f, color = 0)
        val lesson = lessonWith(Page("a", paper = Paper.Plain, elements = listOf(box)))
        val model = open(lesson)
        fun frame() = page("a").elements.single().frame
        model.setPaper("a", Paper.Ruled)
        assertEquals(60f, frame().height)
        // The letters stand a little above the end of a line.
        assertEquals("on a line", 0f, (frame().y + 30f - 7f - PageGeometry.FIRST_RULE) % PageGeometry.RULE, 0.001f)
        assertEquals("close to where it was", 111f, frame().y, PageGeometry.RULE)
        val ruled = frame()
        model.setPaper("a", Paper.Grid)
        assertEquals(ruled.y, frame().y)
        assertEquals(44.8f, frame().height, 0.001f)
        repeat(2) { model.undo() }
        assertEquals(box, page("a").elements.single())
    }

    @Test
    fun `changing the paper again and again does not move text down the page`() {
        val box = TextBox("text", Frame(100f, 200f, 300f, 78.4f), "Large", size = 56f, color = 0)
        val lesson = lessonWith(Page("a", paper = Paper.Plain, elements = listOf(box)))
        val model = open(lesson)
        model.setPaper("a", Paper.Ruled)
        val once = page("a").elements.single().frame.y
        repeat(5) {
            model.setPaper("a", Paper.Plain)
            model.setPaper("a", Paper.Ruled)
        }
        assertEquals(once, page("a").elements.single().frame.y)
    }

    @Test
    fun `text typed at the foot of a page stays on it`() {
        for (paper in listOf(Paper.Plain, Paper.Ruled)) for (landscape in listOf(true, false)) {
            val id = "$paper $landscape"
            val (width, height) = if (landscape) Page.A4_LONG to Page.A4_SHORT else Page.A4_SHORT to Page.A4_LONG
            val model = open(lessonWith(Page(id, width, height, paper)))
            model.write(id, Offset(100f, height - 2f), "Chords")
            val frame = page(id).elements.single().frame
            assertTrue("$id: $frame", frame.bottom <= height)
        }
    }

    @Test
    fun `a text is found where its words are, however far its line goes on`() {
        val model = open(lessonWith(Page("a", paper = Paper.Plain)))
        model.write("a", Offset(100f, 100f), "Hi")
        val loop = Rect(90f, 80f, 130f, 120f)
        model.selectInside(model.placed("a"), listOf(loop.topLeft, loop.topRight, loop.bottomRight, loop.bottomLeft), loop)
        assertEquals("Hi", (model.selectedElement() as TextBox).text)
        assertEquals("a frame close around the words", 18f, model.selection!!.bounds.width)
        model.clearSelection()
        assertFalse("nothing is there", model.selectAt(model.placed("a"), Offset(400f, 100f), reach = 8f))
        model.write("a", Offset(130f, 100f), " there")
        assertEquals("right behind the last word", listOf("Hi there"), textsOn("a"))
        model.write("a", Offset(400f, 100f), "Left hand")
        assertEquals("further on in the same line", listOf("Hi there", "Left hand"), textsOn("a"))
    }

    @Test
    fun `a text that is moved keeps its words on the page and goes on up to the margin`() {
        for (paper in listOf(Paper.Plain, Paper.Ruled)) {
            val id = "$paper"
            val model = open(lessonWith(Page(id, paper = paper)))
            fun text() = page(id).elements.single() as TextBox
            fun move(by: Offset) {
                assertTrue(model.selectAt(model.placed(id), text().frame.rect.topLeft + Offset(2f, 5f), reach = 0f))
                model.dragSelection(1f, by)
                model.dropSelection()
            }
            model.write(id, Offset(500f, 300f), "Hi")
            for (by in listOf(-9_000f, 9_000f, -300f)) {
                move(Offset(by, 0f))
                val frame = text().frame
                assertTrue("$paper $by: $frame", frame.x >= 0 && frame.x + 18f <= page(id).width)
                assertEquals("$paper $by", maxOf(80f, page(id).width - PageGeometry.MARGIN - frame.x), frame.width, 0.01f)
            }
            model.turnPage(id)
            assertEquals("$paper, upright", maxOf(80f, page(id).width - PageGeometry.MARGIN - text().frame.x), text().frame.width, 0.01f)
            // Its lines would break in other places.
            model.editTextAt(model.placed(id), text().frame.rect.topLeft + Offset(2f, 5f))
            model.type(" there".repeat(100))
            model.finishText()
            val lines = text().frame.width
            move(Offset(-50f, 20f))
            assertEquals("$paper, full lines", lines, text().frame.width)
        }
    }

    @Test
    fun `undo leaves out what was done on a page that is gone`() {
        val lesson = lessonWith(Page("a", paper = Paper.Plain), Page("b"))
        val model = open(lesson)
        model.setPaper("a", Paper.Grid)
        model.show("b")
        model.turnPage("b")
        val gone = page("b")
        // Not from here. A file that was opened can do this.
        notes.deletePage(lesson.id, "b")
        assertTrue(model.canUndo)
        model.undo()
        assertEquals(Paper.Plain, page("a").paper)
        assertFalse("nothing is left that could be seen", model.canUndo)
        notes.restorePage(lesson.id, gone, 1)
        assertTrue(model.canUndo)
        model.undo()
        assertEquals(Page.A4_LONG, page("b").width)
    }

    @Test
    fun `undo takes away a page that was added`() {
        val lesson = lessonWith(Page("a", paper = Paper.Plain), Page("b"))
        val model = open(lesson)
        model.setPaper("a", Paper.Grid)
        val added = model.addPage(after = "a")!!
        model.write(added, Offset(100f, 100f), "Chords")
        model.undo()
        assertEquals(emptyList<String>(), textsOn(added))
        model.undo()
        assertEquals(listOf("a", "b"), pagesOf(lesson))
        assertEquals("the page that was open before", "a", model.currentPageId)
        assertEquals("what was done earlier stays", Paper.Grid, page("a").paper)
        assertEquals("an empty page is not kept", emptyList<Any>(), notes.lesson(lesson.id)!!.removed)
        model.redo()
        assertEquals(listOf("a", added, "b"), pagesOf(lesson))
        assertEquals(added, model.currentPageId)
        model.redo()
        assertEquals(listOf("Chords"), textsOn(added))
        repeat(3) { model.undo() }
        assertEquals(Paper.Plain, page("a").paper)
        assertFalse(model.canUndo)
    }

    @Test
    fun `undo takes away the copy of a page, not the page`() = runBlocking {
        val lesson = lessonWith(Page("a"), Page("b"))
        val model = open(lesson)
        model.write("a", Offset(100f, 100f), "Chords")
        model.loadInk(model.placed("a").ref)
        model.duplicatePage("a")
        assertEquals(3, pagesOf(lesson).size)
        val copy = model.currentPageId!!
        assertEquals(listOf("Chords"), textsOn(copy))
        model.undo()
        assertEquals(listOf("a", "b"), pagesOf(lesson))
        assertEquals("a", model.currentPageId)
        model.redo()
        assertEquals(listOf("a", copy, "b"), pagesOf(lesson))
        assertEquals(listOf("Chords"), textsOn(copy))
    }

    @Test
    fun `undo brings back a page that was deleted, once`() {
        val lesson = lessonWith(Page("a"), Page("b"), Page("c"))
        val model = open(lesson)
        model.write("b", Offset(100f, 100f), "Chords")
        val back = model.deletePage("b")!!
        assertEquals(listOf("a", "c"), pagesOf(lesson))
        model.undo()
        assertEquals(listOf("a", "b", "c"), pagesOf(lesson))
        assertEquals("b", model.currentPageId)
        assertEquals(listOf("Chords"), textsOn("b"))
        // The message about the deletion may still be there.
        back()
        assertEquals(listOf("a", "b", "c"), pagesOf(lesson))
        model.redo()
        assertEquals(listOf("a", "c"), pagesOf(lesson))
        model.write("c", Offset(100f, 100f), "Slowly")
        back()
        assertEquals(listOf("a", "b", "c"), pagesOf(lesson))
        assertEquals("what came later stays", listOf("Slowly"), textsOn("c"))
        model.undo()
        assertEquals(emptyList<String>(), textsOn("c"))
        model.undo()
        assertEquals("then what came before", emptyList<String>(), textsOn("b"))
        assertFalse(model.canUndo)
    }

    @Test
    fun `undo tells where on the page something changes`() {
        val lesson = lessonWith(Page("a", paper = Paper.Plain), Page("b"))
        val model = open(lesson)
        model.write("a", Offset(100f, 400f), "Left hand")
        val words = page("a").elements.single().frame.rect
        model.undo()
        assertTrue("only when it cannot be seen", model.jumpsToSee)
        assertTrue("${model.partToSee}", words.inflate(1f).run { contains(model.partToSee!!.topLeft) && contains(model.partToSee!!.bottomRight) })
        model.show("b")
        assertNull("a page is seen as a whole", model.partToSee)
        model.redo()
        assertEquals("a", model.currentPageId)
        assertEquals(words.top, model.partToSee!!.top, 1f)
    }

    @Test
    fun `undo turns to the page it changes`() {
        val lesson = lessonWith(Page("a", paper = Paper.Plain), Page("b"))
        val model = open(lesson)
        model.setPaper("a", Paper.Grid)
        model.undo()
        assertEquals("the page is open already", 0, model.jumps)
        assertFalse(model.jumpsToSee)
        model.redo()
        model.show("b")
        val jumps = model.jumps
        model.undo()
        assertEquals("a", model.currentPageId)
        assertEquals("the screen follows", jumps + 1, model.jumps)
        assertTrue("unless it can be seen", model.jumpsToSee)
        // The same page, but the finger went on past the last one.
        model.turnedTo(null)
        model.redo()
        assertFalse(model.behindLast)
        assertEquals(jumps + 2, model.jumps)
    }
}
