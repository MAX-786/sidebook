package io.github.max786.sidebook.data

import io.github.max786.sidebook.Device
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class NotesRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val device by lazy { Device(folder.root) }
    private val notes get() = device.notes

    private fun titles(notebookId: String, notes: NotesRepository = this.notes) =
        notes.library.value.groupsIn(notebookId).map { group -> group.section?.name to group.lessons.map { it.title } }

    @Test
    fun `everything is there after a restart`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val unit = notes.addSection(piano.id, "Unit 1")
        val lesson = device.lesson(piano.id, "Scales", unit.id)
        val again = device.restarted().notes
        assertEquals(notes.library.value, again.library.value)
        assertEquals(lesson, again.lesson(lesson.id))
        assertEquals(listOf(null to emptyList(), "Unit 1" to listOf("Scales")), titles(piano.id, again))
    }

    @Test
    fun `lessons move between sections and keep the order they were put in`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val lessons = (1..5).map { notes.addLesson(piano.id, "Lesson $it") }
        val one = notes.addSection(piano.id, "Unit 1")
        val two = notes.addSection(piano.id, "Unit 2")
        notes.fileLessons(lessons.take(3).map { it.id }, piano.id, one.id)
        notes.fileLessons(listOf(lessons[4].id), piano.id, two.id)
        assertEquals(listOf(null to listOf("Lesson 4"), "Unit 1" to listOf("Lesson 1", "Lesson 2", "Lesson 3"), "Unit 2" to listOf("Lesson 5")), titles(piano.id))

        notes.fileLessons(listOf(lessons[2].id), piano.id, one.id, before = lessons[0].id)
        notes.fileLessons(listOf(lessons[3].id), piano.id, one.id, before = lessons[1].id)
        assertEquals("Unit 1" to listOf("Lesson 3", "Lesson 1", "Lesson 4", "Lesson 2"), titles(piano.id)[1])

        // A lesson made afterwards still comes last.
        notes.addLesson(piano.id, "Lesson 6", sectionId = one.id)
        assertEquals("Lesson 6", titles(piano.id)[1].second.last())
        assertEquals(titles(piano.id), titles(piano.id, device.restarted().notes))
    }

    @Test
    fun `a move can be undone, and edits made since then stay`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val math = notes.addNotebook("Math", Cover.Brick)
        val unit = notes.addSection(piano.id, "Unit 1")
        val a = notes.addLesson(piano.id, "A", sectionId = unit.id)
        val b = notes.addLesson(piano.id, "B", sectionId = unit.id)
        val before = titles(piano.id)
        val undo = notes.fileLessons(listOf(b.id, a.id), math.id, null)
        assertEquals(listOf(null to listOf("B", "A")), titles(math.id))
        notes.updateLesson(a.id, NotesRepository.Touch.Details) { it.copy(title = "A2") }
        undo()
        assertEquals(before.map { it.first }, titles(piano.id).map { it.first })
        assertEquals(listOf("A2", "B"), titles(piano.id)[1].second)
        assertEquals(listOf(null to emptyList<String>()), titles(math.id))
    }

    @Test
    fun `undo of a move puts back the lessons that made room for it, too`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        notes.addLesson(piano.id, "first")
        val last = notes.addLesson(piano.id, "last")
        // They were made a millisecond apart, so from time to time all of them have to move.
        repeat(60) { i ->
            val lesson = notes.addLesson(piano.id, "$i")
            val before = notes.library.value.lessons
            fun move() = notes.fileLessons(listOf(lesson.id), piano.id, null, before = last.id)
            val undo = move()
            undo()
            assertEquals(before, notes.library.value.lessons)
            move()
        }
    }

    @Test
    fun `moving is not a new version of a lesson`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val lesson = notes.addLesson(piano.id, "A")
        notes.fileLessons(listOf(lesson.id), piano.id, notes.addSection(piano.id, "Unit 1").id)
        assertEquals(lesson.changedAt, notes.lesson(lesson.id)?.changedAt)
        assertTrue(notes.lesson(lesson.id)!!.filedAt > 0)
    }

    @Test
    fun `there is always room between two lessons`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val first = notes.addLesson(piano.id, "first")
        val last = notes.addLesson(piano.id, "last")
        val expected = ArrayList<String>()
        // They were made a millisecond apart, so the room is used up quickly.
        repeat(60) { i ->
            val lesson = notes.addLesson(piano.id, "$i")
            notes.fileLessons(listOf(lesson.id), piano.id, null, before = last.id)
            expected += "$i"
        }
        assertEquals(listOf("first") + expected + "last", titles(piano.id).single().second)
        assertEquals("first", notes.library.value.lessonsIn(piano.id).first().title)
        assertEquals(first.id, notes.library.value.lessonsIn(piano.id).first().id)
    }

    @Test
    fun `removing a section keeps its lessons and can be undone`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val sections = (1..3).map { notes.addSection(piano.id, "Unit $it") }
        notes.addLesson(piano.id, "A", sectionId = sections[1].id)
        val before = titles(piano.id)
        val undo = notes.removeSection(piano.id, sections[1].id)
        assertEquals(listOf(null to listOf("A"), "Unit 1" to emptyList(), "Unit 3" to emptyList()), titles(piano.id))
        undo()
        assertEquals(before, titles(piano.id))
    }

    @Test
    fun `undo does not add a section that is here again already`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val sections = (1..3).map { notes.addSection(piano.id, "Unit $it") }
        val undo = notes.removeSection(piano.id, sections[0].id)
        // For example with a backup that was opened in the meantime.
        notes.updateNotebook(piano.id) { it.copy(sections = it.sections + sections[0]) }
        undo()
        assertEquals(sections, notes.notebook(piano.id)?.sections)
    }

    @Test
    fun `new lessons go to the section used last`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        fun next() = notes.notebook(piano.id)!!.sectionForNew()?.name
        assertNull(next())
        val one = notes.addSection(piano.id, "Unit 1")
        val two = notes.addSection(piano.id, "Unit 2")
        notes.addLesson(piano.id, "A", sectionId = two.id)
        assertEquals("Unit 2", next())
        notes.addLesson(piano.id, "B", sectionId = one.id)
        assertEquals("Unit 1", next())
        notes.removeSection(piano.id, one.id)
        assertNull(next())
        assertEquals(two.id, notes.notebook(piano.id)!!.sections.single().id)
    }

    @Test
    fun `units prepared in advance are filled from the first one`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        fun next() = notes.notebook(piano.id)!!.sectionForNew()?.name
        val units = (1..3).map { notes.addSection(piano.id, "Unit $it") }
        assertEquals("Unit 1", next())
        notes.addLesson(piano.id, "A", sectionId = units[0].id)
        // One that is added while the course goes on is the next one.
        notes.addSection(piano.id, "Exam")
        assertEquals("Exam", next())
    }

    @Test
    fun `new lessons go to the unit beside an empty one that is removed`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        fun next() = notes.notebook(piano.id)!!.sectionForNew()?.name
        val units = (1..3).map { notes.addSection(piano.id, "Unit $it") }
        val undo = notes.removeSection(piano.id, units[0].id)
        assertEquals("Unit 2", next())
        undo()
        assertEquals("Unit 1", next())
        notes.addLesson(piano.id, "A", sectionId = units[2].id)
        notes.removeSection(piano.id, notes.addSection(piano.id, "Exam").id)
        assertEquals("Unit 3", next())
    }

    @Test
    fun `deleted lessons come back with their files`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val lesson = device.lesson(piano.id, "A")
        val picture = lesson.mediaNames().first()
        val deleted = notes.deleteNotebook(piano.id)
        notes.flush()
        assertFalse(notes.lessonFolder(lesson.id).exists())
        assertTrue(notes.library.value.notebooks.isEmpty())
        notes.restore(deleted)
        notes.flush()
        assertEquals("picture of A", device.text(lesson, picture))
        assertEquals(lesson, notes.lesson(lesson.id))
    }

    @Test
    fun `deleted lessons can be put back later, with their notebook`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val unit = notes.addSection(piano.id, "Unit 1")
        val a = device.lesson(piano.id, "A", unit.id)
        val b = device.lesson(piano.id, "B", unit.id)
        notes.addLesson(piano.id, "Never used")
        val before = notes.notebook(piano.id)
        notes.deleteLessons(listOf(a.id))
        notes.deleteNotebook(piano.id)

        val again = device.restarted()
        val found = again.notes.deletedLessons()
        assertEquals(listOf("B", "A"), found.map { it.lesson.title })
        assertEquals("picture of A", again.notes.mediaFile(NotesRepository.inTrash(found.last().folder), a.mediaNames().first()).readText())
        found.forEach { again.notes.restore(it) }
        assertEquals(listOf(before), again.notes.library.value.notebooks)
        assertEquals(listOf(null to emptyList(), "Unit 1" to listOf("A", "B")), titles(piano.id, again.notes))
        assertEquals("picture of A", again.text(a, a.mediaNames().first()))
        assertTrue(again.notes.deletedLessons().isEmpty())

        val later = again.restarted().notes
        assertEquals(listOf(a, b), later.library.value.lessonsIn(piano.id))
        assertTrue(later.deletedLessons().isEmpty())
    }

    @Test
    fun `a notebook comes back as it was at last, whichever lesson is put back first`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val early = device.lesson(piano.id, "Early")
        notes.deleteLessons(listOf(early.id))
        val unit = notes.addSection(piano.id, "Unit 1")
        device.lesson(piano.id, "Late", unit.id)
        notes.deleteNotebook(piano.id)
        for (title in listOf("Early", "Late")) notes.restore(notes.deletedLessons().first { it.lesson.title == title })
        assertEquals(listOf(null to listOf("Early"), "Unit 1" to listOf("Late")), titles(piano.id))
    }

    @Test
    fun `deleted pages can be put back, and their files stay as long as that`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val lesson = device.lesson(piano.id, "A")
        val first = lesson.pages.single()
        val second = Page(newId())
        notes.addPage(lesson.id, second)
        notes.deletePage(lesson.id, first.id)
        notes.deletePage(lesson.id, second.id, keep = false)
        // Files that nothing uses are removed after a few days, but these are still used.
        val picture = notes.mediaFile(lesson.id, first.pictureNames().first())
        val stray = notes.newMediaFile(lesson.id, "jpg").apply { writeText("stray") }
        listOf(picture, stray).forEach { it.setLastModified(1_700_000_000_000) }

        val again = device.restarted()
        val now = again.notes.lesson(lesson.id)!!
        assertEquals(emptyList<Page>(), now.pages)
        assertEquals(listOf(first), now.removed.map { it.page })
        // Only then is the cleaning done that comes with every start.
        again.notes.flush()
        assertTrue(picture.exists())
        assertFalse(stray.exists())
        now.removed.forEach { again.notes.restorePage(lesson.id, it.page, it.index) }
        assertEquals(listOf(first), again.notes.lesson(lesson.id)!!.pages)
        assertTrue(again.notes.lesson(lesson.id)!!.removed.isEmpty())
    }

    @Test
    fun `a lesson comes back with the pages that were deleted before it`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val lesson = device.lesson(piano.id, "A")
        notes.addPage(lesson.id, Page(newId()))
        notes.deletePage(lesson.id, lesson.pages.single().id)
        notes.deleteLessons(listOf(lesson.id))
        val again = device.restarted()
        again.notes.restore(again.notes.deletedLessons().single())
        assertEquals(lesson.pages, again.notes.lesson(lesson.id)?.removed?.map { it.page })
        assertEquals("picture of A", again.text(lesson, lesson.mediaNames().first()))
    }

    @Test
    fun `a lesson is not lost when the app is ended while another version takes its place`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val lesson = device.lesson(piano.id, "A")
        notes.flush()
        // The old version has made room, and the new one is not there yet.
        val trash = File(folder.root, "notes/trash").apply { mkdirs() }
        assertTrue(notes.lessonFolder(lesson.id).renameTo(File(trash, "old")))
        val again = Device(folder.root)
        assertNull(again.notes.lesson(lesson.id))
        again.notes.restore(again.notes.deletedLessons().single())
        assertEquals(lesson, again.notes.lesson(lesson.id))
        assertEquals("picture of A", again.text(lesson, lesson.mediaNames().first()))
    }

    @Test
    fun `a lesson is complete at every moment on its way back`() = runBlocking {
        val lesson = device.lesson(notes.addNotebook("Piano", Cover.Navy).id, "A")
        notes.flush()
        // Deleted before this change is written.
        notes.updateLesson(lesson.id) { it.copy(title = "A, corrected") }
        notes.deleteLessons(listOf(lesson.id))
        notes.flush()
        // The app is ended when only its folder is back.
        assertTrue(File(folder.root, "notes/trash").listFiles()!!.single().renameTo(notes.lessonFolder(lesson.id)))
        val again = Device(folder.root)
        assertEquals("A, corrected", again.notes.lesson(lesson.id)?.title)
        assertEquals("picture of A", again.text(lesson, lesson.mediaNames().first()))
    }

    @Test
    fun `what comes in before everything was read is added to it`() = runBlocking {
        device.lesson(notes.addNotebook("Piano", Cover.Navy).id, "A")
        notes.flush()
        val early = NotesRepository(File(folder.root, "notes"), device.scope)
        early.addLesson(early.addNotebook("Notes", Cover.Green).id, "Captured")
        early.ready()
        early.flush()
        for (library in listOf(early.library.value, Device(folder.root).notes.library.value)) {
            assertEquals(listOf("Piano", "Notes"), library.notebooks.map { it.name })
            assertEquals(setOf("A", "Captured"), library.lessons.mapTo(HashSet()) { it.title })
        }
    }

    @Test
    fun `emptying the trash leaves what other pages use`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val gone = device.lesson(piano.id, "Gone")
        val lesson = device.lesson(piano.id, "Stays")
        val page = lesson.pages.single()
        val picture = page.elements.filterIsInstance<Picture>().single()
        notes.addPage(lesson.id, Page(newId(), elements = listOf(picture)))
        notes.deletePage(lesson.id, page.id)
        notes.deleteLessons(listOf(gone.id))
        assertEquals(1, notes.deletedLessons().size)
        notes.emptyTrash()
        assertTrue(notes.deletedLessons().isEmpty())
        assertTrue(notes.lesson(lesson.id)!!.removed.isEmpty())
        assertEquals("picture of Stays", device.text(lesson, picture.file))
        assertFalse(notes.mediaFile(lesson.id, page.elements.filterIsInstance<Clip>().single().file).exists())
        assertFalse(notes.inkFile(lesson.id, page.id).exists())
    }

    @Test
    fun `lessons are not lost with the list of notebooks`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        device.lesson(piano.id, "A")
        runBlocking { notes.flush() }
        File(folder.root, "notes/library.json").writeText("not json")
        val again = Device(folder.root).notes
        assertEquals(listOf("Recovered notes"), again.library.value.notebooks.map { it.name })
        assertEquals(listOf("A"), again.library.value.lessons.map { it.title })
    }

    @Test
    fun `search finds names, sections and typed text`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val unit = notes.addSection(piano.id, "Unit 2")
        notes.addSection(piano.id, "Unit 3")
        device.lesson(piano.id, "Broken chords", unit.id)
        device.lesson(piano.id, "Scales")
        fun find(query: String) = notes.library.value.search(query).map { hit ->
            when (hit) {
                is Hit.OfSection -> "${hit.section.name} in ${hit.notebook.name}"
                is Hit.InTitle -> hit.lesson.title
                is Hit.OnPage -> "${hit.lesson.title}: ${hit.snippet}"
            }
        }
        assertEquals(listOf("Broken chords"), find("CHORD"))
        assertEquals(listOf("Unit 2 in Piano", "Broken chords"), find("unit 2"))
        assertEquals(listOf("Unit 3 in Piano"), find("piano unit 3"))
        assertEquals(listOf("Broken chords"), find("piano chords"))
        assertEquals(emptyList<String>(), find("piano"))
        assertEquals(listOf("Scales: Left hand: Étude in C", "Broken chords: Left hand: Étude in C"), find("etude"))
        assertEquals(2, find("slower").size)
        assertEquals(emptyList<String>(), find("  "))
    }

    @Test
    fun `capturing goes on with the lesson that was changed last, or the one captured into last`() {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val french = notes.addNotebook("French", Cover.Navy)
        val (one, two, three) = listOf("One", "Two", "Three").map { device.lesson(piano.id, it) }
        val other = device.lesson(french.id, "Other")
        val empty = notes.addLesson(piano.id, "Empty")
        fun offered(lastCaptured: String?) = notes.library.value.lessonsToContinue(piano.id, lastCaptured).map { it.title }
        assertEquals(listOf("Three"), offered(null))
        assertEquals(listOf("Three", "One"), offered(one.id))
        assertEquals(listOf("Three"), offered(three.id))
        assertEquals("not from another notebook, and not without pages", listOf("Three"), offered(other.id) + offered(empty.id) - "Three")
        notes.addPage(two.id, Page(newId()))
        assertEquals(listOf("Two", "One"), offered(one.id))
        notes.deleteLessons(listOf(one.id, two.id, three.id))
        assertEquals(emptyList<String>(), offered(one.id))
    }

    @Test
    fun `lessons become one with all their pages, and are apart again when that is undone`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val unit = notes.addSection(piano.id, "Unit 1")
        val lessons = listOf("Lesson 1", "Broken chords", "Lesson 3").map { device.lesson(piano.id, it, unit.id) }
        notes.updateLesson(lessons[2].id) { it.copy(source = VideoSource(title = "Chords for beginners")) }
        val before = notes.library.value.lessons

        val undo = notes.combineLessons(lessons.map { it.id })
        fun check(device: Device) = runBlocking {
            val notes = device.notes
            assertEquals(listOf(null to emptyList(), "Unit 1" to listOf("Broken chords")), titles(piano.id, notes))
            val all = notes.lesson(lessons[0].id)!!
            assertEquals("Chords for beginners", all.source?.title)
            assertEquals(3, all.pages.size)
            for ((page, from) in all.pages.zip(lessons)) {
                assertEquals("picture of ${from.title}", device.text(all, page.pictureNames().first()))
                val old = from.pages.single()
                assertEquals("ink of ${old.id}", notes.inkFile(all.id, page.id).readText())
                val clip = page.elements.filterIsInstance<Clip>().single()
                assertEquals("video of ${from.title}", device.text(all, clip.file))
                assertEquals("ink of ${old.elements.filterIsInstance<Clip>().single().id}", notes.inkFile(all.id, clip.id).readText())
            }
            assertEquals(setOf("Broken chords", "Lesson 3"), notes.deletedLessons().map { it.lesson.title }.toSet())
        }
        check(device)
        check(device.restarted())

        undo()
        val again = device.restarted()
        assertEquals(before.associate { it.title to it.pages }, again.notes.library.value.lessons.associate { it.title to it.pages })
        assertEquals(listOf(null to emptyList(), "Unit 1" to listOf("Lesson 1", "Broken chords", "Lesson 3")), titles(piano.id, again.notes))
        assertNull(again.notes.lesson(lessons[0].id)?.source)
        assertEquals("video of Lesson 3", again.text(lessons[2], lessons[2].mediaNames().first { it.endsWith("mp4") }))
    }

    @Test
    fun `a lesson that was begun with the tab takes the link to the video from the others`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        fun combined(first: VideoSource?, second: VideoSource?): VideoSource? {
            val lessons = listOf(first, second).map { notes.addLesson(piano.id, "Lesson 1", it) }
            runBlocking { notes.combineLessons(lessons.map { it.id }) }
            return notes.lesson(lessons[0].id)!!.source
        }
        val link = VideoSource(url = "https://youtu.be/abc", title = "Chords")
        assertEquals(link, combined(VideoSource(), link))
        assertEquals(link, combined(link, VideoSource()))
        assertEquals(link, combined(null, link))
        assertEquals(link.copy(app = "player"), combined(VideoSource(title = "chords", app = "player"), link).let { it?.copy(title = "Chords") })
        val other = VideoSource(title = "Scales", app = "player")
        assertEquals("the link to another video is of no use", other, combined(other, link))
        val nameless = VideoSource(url = "https://youtu.be/xyz")
        assertEquals("two links are two videos", nameless, combined(nameless, link))
        assertNull(combined(null, null))
    }

    @Test
    fun `pages lead to their own video in another lesson, too`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val (one, two) = listOf("one", "two").map { name ->
            val lesson = notes.addLesson(piano.id, name, VideoSource(url = "https://youtu.be/$name", title = "Lesson $name"))
            notes.addPage(lesson.id, Page(newId(), flagged = true))
            notes.addPage(lesson.id, Page(newId(), moment = Moment(60_000, "Lesson $name", app = "player")))
            // While everything went into one lesson, another video was on.
            notes.addPage(lesson.id, Page(newId(), moment = Moment(60_000, "Another", app = "player")))
            notes.addPage(lesson.id, Page(newId(), moment = Moment(url = "https://youtu.be/other")))
            notes.addPage(lesson.id, Page(newId(), createdAt = 5, editedAt = 5))
            notes.addPage(lesson.id, Page(newId(), flagged = true))
            lesson
        }
        fun links(lessonId: String) = notes.lesson(lessonId)!!.pages.map { it.moment?.url }
        val own = listOf(null, null, null, "https://youtu.be/other", null, null)
        val taken = listOf("https://youtu.be/two", "https://youtu.be/two", null, "https://youtu.be/other", null, "https://youtu.be/two")
        val undo = notes.combineLessons(listOf(one.id, two.id))
        assertEquals(own + taken, links(one.id))
        assertEquals("https://youtu.be/one", notes.lesson(one.id)!!.source?.url)
        val part = notes.splitLesson(one.id, notes.lesson(one.id)!!.pages[1].id)!!
        assertEquals("without a name, a page can be about any video", listOf("https://youtu.be/one") + own.drop(2) + taken, links(part.lesson.id))
        assertEquals("what its first pages are about", VideoSource("https://youtu.be/one", "Lesson one", "player"), part.lesson.source)
        part.undo()
        undo()
        assertEquals(listOf(own, own), listOf(links(one.id), links(two.id)))
    }

    @Test
    fun `what was written since lessons became one is not gone when that is undone`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val (one, two) = listOf("One", "Two").map { device.lesson(piano.id, it) }
        val undo = notes.combineLessons(listOf(one.id, two.id))
        val copy = notes.lesson(one.id)!!.pages.last()
        notes.updatePage(one.id, copy.id) { it.copy(flagged = true) }
        notes.updateLesson(one.id, NotesRepository.Touch.Details) { it.copy(title = "Both") }
        undo()
        assertEquals(two.pages, notes.lesson(two.id)?.pages)
        val now = notes.lesson(one.id)!!
        assertEquals("Both", now.title)
        assertEquals(one.pages, now.pages)
        assertEquals(listOf(copy.id), now.removed.map { it.page.id })
    }

    @Test
    fun `when pages cannot be copied, everything stays as it was`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val (one, two) = listOf("One", "Two").map { device.lesson(piano.id, it) }
        notes.addPage(two.id, Page(newId()))
        notes.flush()
        val before = notes.library.value.lessons.associate { it.title to it.pages }
        val picture = two.pages.single().pictureNames().first()
        // There is no room for it.
        val blocked = notes.mediaFile(one.id, picture).apply { mkdirs() }
        File(blocked, "in the way").writeText("")
        val ink = notes.inkFile(one.id, "any").parentFile!!
        val inkBefore = ink.list()!!.toSet()
        assertTrue(runCatching { notes.combineLessons(listOf(one.id, two.id)) }.exceptionOrNull() is IOException)
        assertEquals(before, notes.library.value.lessons.associate { it.title to it.pages })
        assertEquals(inkBefore, ink.list()!!.toSet())
        assertEquals(before, device.restarted().notes.library.value.lessons.associate { it.title to it.pages })

        blocked.deleteRecursively()
        notes.combineLessons(listOf(one.id, two.id))
        assertEquals(listOf("One" to 3), notes.library.value.lessons.map { it.title to it.pages.size })
    }

    @Test
    fun `a page and those that follow it become a lesson of their own`() = runBlocking {
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val unit = notes.addSection(piano.id, "Unit 1")
        val first = device.lesson(piano.id, "Lesson 1", unit.id)
        device.lesson(piano.id, "Lesson 2", unit.id)
        val second = Page(newId())
        notes.addPage(first.id, second)
        val picture = notes.newMediaFile(first.id, "webp").apply { writeText("of the third page") }.name
        val third = Page(newId(), elements = listOf(Picture(newId(), Frame(0f, 0f, 10f, 10f), picture)))
        notes.addPage(first.id, third)

        assertNull("the first page has nothing before it", notes.splitLesson(first.id, first.pages.single().id))
        assertNull(notes.splitLesson(first.id, "gone"))
        val part = notes.splitLesson(first.id, second.id)!!
        assertEquals(listOf(null to emptyList(), "Unit 1" to listOf("Lesson 1", "Lesson 3", "Lesson 2")), titles(piano.id))
        val again = device.restarted()
        assertEquals(1, again.notes.lesson(first.id)!!.pages.size)
        val own = again.notes.lesson(part.lesson.id)!!
        assertEquals(2, own.pages.size)
        assertEquals("of the third page", again.text(own, own.pages[1].pictureNames().single()))

        part.undo()
        assertEquals(listOf(null to emptyList(), "Unit 1" to listOf("Lesson 1", "Lesson 2")), titles(piano.id))
        assertEquals(first.pages + second + third, notes.lesson(first.id)!!.pages)
    }
}
