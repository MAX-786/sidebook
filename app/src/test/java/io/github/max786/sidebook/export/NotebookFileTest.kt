package io.github.max786.sidebook.export

import io.github.max786.sidebook.Device
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.export.NotebookFile.Change
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class NotebookFileTest {
    @get:Rule
    val folder = TemporaryFolder()

    // One clock for both, as two real devices roughly have.
    private val clock = AtomicLong(1_760_000_000_000)
    private val tablet by lazy { Device(folder.newFolder("tablet"), clock) }
    private val phone by lazy { Device(folder.newFolder("phone"), clock) }

    private fun Device.file() = NotebookFile(notes, File(root, "incoming"))

    private fun Device.send(vararg lessons: Lesson, notebooks: Set<String> = emptySet()): ByteArray = runBlocking {
        ByteArrayOutputStream().also { file().write(lessons.map { it.id }, it, notebooks) }.toByteArray()
    }

    private fun Device.receive(bytes: ByteArray): List<Change> = runBlocking {
        val file = file()
        val incoming = file.open(bytes.inputStream())
        file.add(incoming)
        notes.flush()
        incoming.items.map { it.change }
    }

    private fun Device.contents(notebookId: String) =
        notes.library.value.groupsIn(notebookId).map { group -> group.section?.name to group.lessons.map { it.title } }

    @Test
    fun `a notebook arrives complete on another device`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val unit = tablet.notes.addSection(piano.id, "Unit 1")
        val a = tablet.lesson(piano.id, "A")
        val b = tablet.lesson(piano.id, "B", unit.id)
        assertEquals(listOf(Change.New, Change.New), phone.receive(tablet.send(a, b)))

        assertEquals(tablet.contents(piano.id), phone.contents(piano.id))
        for (sent in listOf(a, b)) {
            val got = phone.notes.lesson(sent.id)!!
            assertEquals(sent.pages, got.pages)
            for (name in sent.mediaNames()) assertEquals(tablet.text(sent, name), phone.text(got, name))
            for (owner in sent.inkOwners()) assertEquals("ink of $owner", phone.notes.inkFile(sent.id, owner).readText())
        }
        val restarted = phone.restarted().notes.library.value
        assertEquals(phone.notes.library.value.notebooks, restarted.notebooks)
        assertEquals(phone.notes.library.value.lessons.toSet(), restarted.lessons.toSet())
    }

    @Test
    fun `deleted pages are not sent`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        val page = lesson.pages.single()
        tablet.notes.deletePage(lesson.id, page.id)
        val bytes = tablet.send(lesson)
        val names = ZipInputStream(bytes.inputStream()).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        assertEquals(listOf("sidebook.json", "lessons/${lesson.id}/lesson.json"), names)
        phone.receive(bytes)
        assertTrue(phone.notes.lesson(lesson.id)!!.removed.isEmpty())
        assertEquals("They can still be put back here", 1, tablet.notes.lesson(lesson.id)!!.removed.size)
    }

    @Test
    fun `what was deleted here can still be put back after a newer version came in`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        val page = lesson.pages.single()
        val before = lesson.mediaNames().associateWith { tablet.text(lesson, it) }
        tablet.notes.deletePage(lesson.id, page.id)
        phone.receive(tablet.send(lesson))
        phone.notes.updateLesson(lesson.id, Touch.Details) { it.copy(title = "A, corrected") }
        assertEquals(listOf(Change.Newer), tablet.receive(phone.send(lesson)))

        val got = tablet.notes.lesson(lesson.id)!!
        assertEquals("A, corrected", got.title)
        assertEquals(listOf(page), got.removed.map { it.page })
        assertEquals(before, lesson.mediaNames().associateWith { tablet.text(got, it) })
        for (owner in lesson.inkOwners()) assertEquals("ink of $owner", tablet.notes.inkFile(lesson.id, owner).readText())
    }

    @Test
    fun `opening the same file twice changes nothing`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val bytes = tablet.send(tablet.lesson(piano.id, "A"))
        phone.receive(bytes)
        val before = phone.notes.library.value
        assertEquals(listOf(Change.Same), phone.receive(bytes))
        assertEquals(before, phone.notes.library.value)
    }

    @Test
    fun `lessons go into the notebook and section with the same name`() {
        val theirs = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(theirs.id, "A", tablet.notes.addSection(theirs.id, "Unit 1").id)
        val other = tablet.lesson(theirs.id, "B", tablet.notes.addSection(theirs.id, "Unit 2").id)
        val mine = phone.notes.addNotebook("piano", Cover.Brick)
        phone.notes.addSection(mine.id, "unit 1")
        phone.receive(tablet.send(lesson, other))
        assertEquals(listOf("piano"), phone.notes.library.value.notebooks.map { it.name })
        assertEquals(listOf(null to emptyList(), "unit 1" to listOf("A"), "Unit 2" to listOf("B")), phone.contents(mine.id))
    }

    @Test
    fun `a newer version replaces the old one, and the old one is kept in the trash`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        phone.receive(tablet.send(lesson))
        val songs = phone.notes.addNotebook("Songs", Cover.Teal)
        phone.notes.fileLessons(listOf(lesson.id), songs.id, null)
        tablet.notes.updateLesson(lesson.id, Touch.Details) { it.copy(title = "A, corrected") }

        assertEquals(listOf(Change.Newer), phone.receive(tablet.send(lesson)))
        val got = phone.notes.lesson(lesson.id)!!
        assertEquals("A, corrected", got.title)
        assertEquals("The notebook was chosen on this device", songs.id, got.notebookId)
        assertEquals(1, File(phone.root, "notes/trash").listFiles()?.size)
        // And back again, there is nothing new for the tablet.
        assertEquals(listOf(Change.Same), tablet.receive(phone.send(got)))
    }

    @Test
    fun `an older version changes nothing`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        val old = tablet.send(lesson)
        phone.receive(old)
        phone.notes.updateLesson(lesson.id, Touch.Details) { it.copy(title = "Mine") }
        assertEquals(listOf(Change.Older), phone.receive(old))
        assertEquals("Mine", phone.notes.lesson(lesson.id)?.title)
    }

    @Test
    fun `a lesson changed on both devices is kept twice`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val unit = tablet.notes.addSection(piano.id, "Unit 1")
        val lesson = tablet.lesson(piano.id, "A", unit.id)
        phone.receive(tablet.send(lesson))
        phone.notes.updateLesson(lesson.id) { it.copy(title = "Phone") }
        tablet.notes.updateLesson(lesson.id) { it.copy(title = "Tablet") }
        val bytes = tablet.send(lesson)
        assertEquals(listOf(Change.Both), phone.receive(bytes))
        assertEquals(listOf(null to emptyList(), "Unit 1" to listOf("Phone", "Tablet (other device)")), phone.contents(piano.id))
        val (mine, theirs) = phone.notes.library.value.lessonsIn(piano.id)
        assertTrue("Ids of pages and clips must not occur twice", mine.inkOwners().intersect(theirs.inkOwners()).isEmpty())
        assertEquals(2, theirs.inkOwners().count { phone.notes.inkFile(theirs.id, it).exists() })
        for (name in theirs.mediaNames()) assertTrue(phone.notes.mediaFile(theirs.id, name).exists())
        // The same file once more must not add a third version.
        assertEquals(listOf(Change.Same), phone.receive(bytes))
        assertEquals(2, phone.notes.library.value.lessons.size)
    }

    @Test
    fun `sorting lessons on one device sorts them on the other`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lessons = (1..4).map { tablet.lesson(piano.id, "$it") }.toTypedArray()
        phone.receive(tablet.send(*lessons))
        val unit = tablet.notes.addSection(piano.id, "Unit 1")
        tablet.notes.fileLessons(listOf(lessons[2].id, lessons[0].id), piano.id, unit.id)
        assertEquals(listOf(Change.Moved, Change.Same, Change.Moved, Change.Same), phone.receive(tablet.send(*lessons)))
        assertEquals(tablet.contents(piano.id), phone.contents(piano.id))
        // What was sorted on the phone after that stays.
        phone.notes.fileLessons(listOf(lessons[0].id), piano.id, null)
        assertEquals(List(4) { Change.Same }, phone.receive(tablet.send(*lessons)))
        assertEquals(listOf(null to listOf("2", "4", "1"), "Unit 1" to listOf("3")), phone.contents(piano.id))
    }

    @Test
    fun `an old file does not bring back a notebook that was sorted into another`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A", tablet.notes.addSection(piano.id, "Unit 1").id)
        val bytes = tablet.send(lesson)
        phone.receive(bytes)
        val songs = phone.notes.addNotebook("Songs", Cover.Teal)
        phone.notes.fileLessons(listOf(lesson.id), songs.id, null)
        phone.notes.deleteNotebook(piano.id)
        assertEquals(listOf(Change.Same), phone.receive(bytes))
        assertEquals(listOf("Songs"), phone.notes.library.value.notebooks.map { it.name })
    }

    @Test
    fun `a backup brings back empty notebooks and sections too`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        tablet.notes.addSection(piano.id, "Unit 1")
        val lesson = tablet.lesson(piano.id, "A")
        tablet.notes.addSection(piano.id, "Unit 2")
        val math = tablet.notes.addNotebook("Math", Cover.Brick)
        tablet.notes.addSection(math.id, "Algebra")
        phone.receive(tablet.send(lesson, notebooks = setOf(piano.id, math.id)))
        assertEquals(tablet.contents(piano.id), phone.contents(piano.id))
        assertEquals(tablet.contents(math.id), phone.contents(math.id))
    }

    @Test
    fun `other files are refused with a reason`() {
        fun reason(bytes: ByteArray) =
            assertThrows(NotebookFile.UnreadableFile::class.java) { runBlocking { phone.file().open(bytes.inputStream()) } }.message
        assertEquals("This is not a Sidebook file.", reason("hello".toByteArray()))
        assertEquals("This is not a Sidebook file.", reason(zip("readme.txt" to "hello")))
        assertEquals("This is not a Sidebook file.", reason(ByteArray(0)))
        assertEquals("This file is damaged and cannot be opened.", reason(zip("sidebook.json" to "{\"notebooks\": 5}")))
        assertTrue(reason(zip("sidebook.json" to "{\"version\": 99}")).startsWith("This file was made by a newer version"))
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val whole = tablet.send(tablet.lesson(piano.id, "A"))
        assertEquals("This file is incomplete. Send it again.", reason(whole.copyOf(whole.size / 2)))
        assertTrue("Nothing may be left over", File(phone.root, "incoming").listFiles().isNullOrEmpty())
        assertTrue(phone.notes.library.value.notebooks.isEmpty())
    }

    @Test
    fun `names that point outside are ignored`() {
        val bytes = zip(
            "sidebook.json" to "{}",
            "../outside.txt" to "x",
            "lessons/../../outside.txt" to "x",
            "lessons/a/media/../../../../outside.jpg" to "x",
            "lessons/a/media/ok.jpg" to "x",
            "lessons/a/lesson.json" to """{"id":"a","notebookId":"n","title":"t","pages":[{"id":"../../p"}]}""",
        )
        val incoming = runBlocking { phone.file().open(bytes.inputStream()) }
        assertTrue(incoming.items.isEmpty())
        assertNotNull(File(phone.root, "incoming/lessons/a/media/ok.jpg").takeIf { it.exists() })
        assertFalse(folder.root.walk().any { it.name.startsWith("outside") })
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { output ->
        ZipOutputStream(output).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()
}
