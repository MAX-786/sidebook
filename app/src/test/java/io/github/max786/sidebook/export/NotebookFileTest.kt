package io.github.max786.sidebook.export

import io.github.max786.sidebook.Device
import io.github.max786.sidebook.block
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.sectionForNew
import io.github.max786.sidebook.export.NotebookFile.Change
import io.github.max786.sidebook.inkCalled
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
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

    private fun Device.titles() = notes.library.value.lessons.map { it.title }

    private fun Device.media(lesson: Lesson) = lesson.mediaNames().map { text(lesson, it) }

    /** Why a file cannot be opened. */
    private fun reason(file: ByteArray) =
        assertThrows(NotebookFile.UnreadableFile::class.java) { runBlocking { phone.file().open(file.inputStream()) } }.message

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
        assertTrue("Nobody has deleted it", runBlocking { phone.notes.deletedLessons() }.isEmpty())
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
    fun `the next version from the other device takes the place of the one before it`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        fun titles() = phone.contents(piano.id).single().second
        phone.receive(tablet.send(lesson))
        phone.notes.updateLesson(lesson.id) { it.copy(title = "Phone") }
        fun next(title: String): ByteArray {
            tablet.notes.updateLesson(lesson.id) { it.copy(title = title) }
            return tablet.send(lesson)
        }
        phone.receive(next("Tablet 1"))
        val bytes = next("Tablet 2")
        assertEquals(listOf(Change.Newer), phone.receive(bytes))
        assertEquals(listOf(Change.Same), phone.receive(bytes))
        assertEquals(listOf("Phone", "Tablet 2 (other device)"), titles())
        val copy = phone.notes.library.value.lessonsIn(piano.id).last()
        assertEquals(tablet.media(lesson), phone.media(copy))
        assertEquals(2, copy.inkOwners().count { phone.notes.inkFile(copy.id, it).exists() })

        // From now on it is a lesson of the phone.
        phone.notes.updateLesson(copy.id) { it.copy(title = "Phone, too") }
        assertEquals(listOf(Change.Both), phone.receive(next("Tablet 3")))
        assertEquals(listOf("Phone", "Tablet 3 (other device)", "Phone, too"), titles())
    }

    @Test
    fun `what was written since the file was opened stays`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        phone.receive(tablet.send(lesson))
        tablet.notes.updateLesson(lesson.id) { it.copy(title = "Tablet") }
        val file = phone.file()
        val incoming = file.open(tablet.send(lesson).inputStream())
        assertEquals(Change.Newer, incoming.items.single().change)
        phone.notes.updateLesson(lesson.id) { it.copy(title = "Phone") }
        file.add(incoming)
        assertEquals(listOf("Phone", "Tablet (other device)"), phone.contents(piano.id).single().second)
    }

    @Test
    fun `a deleted version can be put back after an older one came in`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        val media = tablet.media(lesson)
        val lastWeek = tablet.send(lesson)
        tablet.notes.updateLesson(lesson.id) { it.copy(title = "A, this week") }
        suspend fun deleted() = tablet.notes.deletedLessons().map { it.lesson.title }
        tablet.notes.deleteLessons(listOf(lesson.id))
        assertEquals(listOf(Change.New), tablet.receive(lastWeek))
        assertEquals(listOf("A, this week"), deleted())
        // It stays there when the older version is deleted, too. Nobody would miss that one.
        tablet.notes.deleteLessons(listOf(lesson.id))
        assertEquals(listOf("A, this week"), deleted())

        tablet.receive(lastWeek)
        tablet.notes.restore(tablet.notes.deletedLessons().single())
        assertEquals(listOf("A, this week"), tablet.titles())
        assertEquals(emptyList<String>(), deleted())
        val again = tablet.restarted()
        assertEquals(listOf("A, this week"), again.titles())
        assertEquals(media, again.media(lesson))
        for (owner in lesson.inkOwners()) assertEquals("ink of $owner", again.notes.inkFile(lesson.id, owner).readText())
    }

    @Test
    fun `a deleted version comes back beside one that was changed since`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        val media = tablet.media(lesson)
        val lastWeek = tablet.send(lesson)
        tablet.notes.updateLesson(lesson.id) { it.copy(title = "A, this week") }
        tablet.notes.deleteLessons(listOf(lesson.id))
        tablet.receive(lastWeek)
        tablet.notes.updateLesson(lesson.id) { it.copy(title = "A, again") }
        val back = tablet.notes.restore(tablet.notes.deletedLessons().single())

        val again = tablet.restarted()
        assertEquals(setOf("A, again", "A, this week (put back)"), again.titles().toSet())
        assertTrue("Ids of pages and clips must not occur twice", back.inkOwners().intersect(lesson.inkOwners()).isEmpty())
        for (one in listOf(lesson, back)) {
            assertEquals(media, again.media(one))
            assertTrue(one.inkOwners().all { again.notes.inkFile(one.id, it).exists() })
        }
        assertTrue(again.notes.deletedLessons().isEmpty())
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
        // New lessons go on in the same unit.
        for (id in listOf(piano.id, math.id)) {
            val next = tablet.notes.notebook(id)!!.sectionForNew()!!.name
            assertEquals(next, phone.notes.notebook(id)!!.sectionForNew()?.name)
        }
    }

    @Test
    fun `empty places are news as long as they are not here`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        suspend fun hasNews() = phone.file().open(tablet.send(notebooks = setOf(piano.id)).inputStream()).hasNews
        assertTrue(hasNews())
        phone.receive(tablet.send(notebooks = setOf(piano.id)))
        assertFalse(hasNews())
        tablet.notes.addSection(piano.id, "Unit 1")
        assertTrue(hasNews())
        phone.receive(tablet.send(notebooks = setOf(piano.id)))
        assertFalse(hasNews())
        assertEquals(tablet.contents(piano.id), phone.contents(piano.id))
    }

    @Test
    fun `places with the same name stay apart and in their order`() {
        val notebooks = listOf("Songs", "Piano", "Piano").map { tablet.notes.addNotebook(it, Cover.Navy) }
        val (songs, piano, other) = notebooks
        val sections = listOf("Unit 1", "Exercises", "Unit 2", "Exercises").map { tablet.notes.addSection(piano.id, it) }
        // The oldest lessons are in the last places.
        val lessons = listOf(
            tablet.lesson(other.id, "D"),
            tablet.lesson(piano.id, "C", sections[3].id),
            tablet.lesson(piano.id, "B", sections[1].id),
            tablet.lesson(songs.id, "A"),
        )
        phone.receive(tablet.send(*lessons.toTypedArray(), notebooks = notebooks.mapTo(HashSet()) { it.id }))
        assertEquals(notebooks.map { it.id }, phone.notes.library.value.notebooks.map { it.id })
        for (notebook in notebooks) assertEquals(tablet.contents(notebook.id), phone.contents(notebook.id))
    }

    @Test
    fun `a notebook that is here with the same name takes only one of those in a file`() {
        val mine = phone.notes.addNotebook("Piano", Cover.Brick)
        val (one, two) = List(2) { tablet.notes.addNotebook("Piano", Cover.Navy) }
        val a = tablet.lesson(one.id, "A")
        val b = tablet.lesson(two.id, "B")
        phone.receive(tablet.send(b, a))
        assertEquals(listOf(mine.id, two.id), phone.notes.library.value.notebooks.map { it.id })
        assertEquals(listOf(null to listOf("A")), phone.contents(mine.id))
        assertEquals(listOf(null to listOf("B")), phone.contents(two.id))
    }

    @Test
    fun `ink that could not be saved yet is in the file all the same`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val lesson = tablet.lesson(piano.id, "A")
        val page = lesson.pages.single().id
        tablet.notes.flush()
        tablet.notes.inkFile(lesson.id, page).block()
        tablet.notes.saveInk(lesson.id, page, inkCalled("newest"))
        phone.receive(tablet.send(lesson))
        assertEquals(setOf("newest"), phone.notes.ink(lesson.id, page).keys)
    }

    @Test
    fun `a lesson that is deleted during a backup is in it with all its files`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val a = tablet.lesson(piano.id, "A")
        val b = tablet.lesson(piano.id, "B")
        val media = tablet.media(b)
        val output = ByteArrayOutputStream()
        tablet.file().write(listOf(a.id, b.id), output) {
            if (tablet.notes.lesson(b.id) != null) {
                tablet.notes.deleteLessons(listOf(b.id))
                runBlocking { tablet.notes.flush() }
            }
        }
        phone.receive(output.toByteArray())
        assertEquals(media, phone.media(b))
        for (owner in b.inkOwners()) assertEquals("ink of $owner", phone.notes.inkFile(b.id, owner).readText())
    }

    @Test
    fun `a file made while its lesson is written on has nothing new for the same device`() = runBlocking {
        val lesson = tablet.lesson(tablet.notes.addNotebook("Piano", Cover.Navy).id, "A")
        val writing = tablet.scope.launch {
            repeat(100) {
                tablet.notes.updateLesson(lesson.id) { it }
                delay(1)
            }
        }
        val files = List(10) { tablet.send(lesson) }
        writing.join()
        // Now all of them have an older version than the one that is here.
        tablet.notes.updateLesson(lesson.id) { it }
        for (file in files) assertFalse(tablet.file().open(file.inputStream()).hasNews)
    }

    @Test
    fun `two files can be open at the same time`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val a = tablet.lesson(piano.id, "A")
        val b = tablet.lesson(piano.id, "B")
        val file = phone.file()
        val (first, second, third) = listOf(a, b, a).map { file.open(tablet.send(it).inputStream()) }
        file.discard(third)
        file.add(first)
        file.add(second)
        for (lesson in listOf(a, b)) assertEquals(tablet.media(lesson), phone.media(lesson))
        assertTrue("Nothing may be left over", File(phone.root, "incoming").listFiles().isNullOrEmpty())
    }

    @Test
    fun `nothing is added when the unpacked files are gone`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val file = phone.file()
        val incoming = file.open(tablet.send(tablet.lesson(piano.id, "A")).inputStream())
        File(phone.root, "incoming").deleteRecursively()
        assertThrows(IOException::class.java) { runBlocking { file.add(incoming) } }
        assertEquals(emptyList<String>(), phone.titles())
    }

    @Test
    fun `other files are refused with a reason`() {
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
    fun `a file that ends between two lessons is incomplete`() {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val a = tablet.lesson(piano.id, "A")
        val b = tablet.lesson(piano.id, "B")
        val whole = entries(tablet.send(a, b))
        val cut = whole.filterNot { (name) -> name.startsWith("lessons/${b.id}/") }
        assertEquals("This file is incomplete. Send it again.", reason(zip(cut)))
        assertEquals("This file is incomplete. Send it again.", reason(zip(whole.dropLast(1))))
        // Older versions of the app did not write down what has to be there.
        val old = cut.map { (name, content) ->
            name to if (name == "sidebook.json") content.replace(Regex(""","lessons":\[.*?]"""), "") else content
        }
        assertFalse(old == cut)
        assertEquals(listOf(Change.New), phone.receive(zip(old)))
    }

    @Test
    fun `a damaged lesson does not keep the others out`() = runBlocking {
        val piano = tablet.notes.addNotebook("Piano", Cover.Navy)
        val a = tablet.lesson(piano.id, "A")
        val whole = entries(tablet.send(a, tablet.lesson(piano.id, "B")))
        val file = phone.file()
        val incoming = file.open(zip(whole.map { (name, content) -> name to if (name == "lessons/${a.id}/lesson.json") "x" else content }).inputStream())
        assertEquals(1, incoming.damaged)
        file.add(incoming)
        assertEquals(listOf("B"), phone.titles())
    }

    @Test
    fun `lessons with impossible numbers are damaged`() = runBlocking {
        fun file(page: String) = zip("sidebook.json" to "{}", "lessons/a/lesson.json" to """{"id":"a","notebookId":"n","title":"t","pages":[$page]}""")
        fun frame(width: Any = 100) = """"frame":{"x":0,"y":-5,"width":$width,"height":60}"""
        fun clip(values: String) = """{"id":"p","elements":[{"kind":"clip","id":"c",${frame()},"file":"c.mp4","poster":"c.jpg",$values}]}"""
        val size = """"durationMs":5000,"videoWidth":1280,"videoHeight":720"""
        val good = listOf("""{"id":"p"}""", """{"id":"p"},{"id":"q"}""", clip(size), clip("""$size,"speed":0.5,"loop":{"startMs":0,"endMs":5000}"""))
        for (page in good) assertEquals(page, 1, phone.file().open(file(page).inputStream()).items.size)
        val bad = listOf(
            """{"id":"p","width":0}""",
            """{"id":"p","height":1e9}""",
            """{"id":"p"},{"id":"p"}""",
            """{"id":"p","elements":[{"kind":"text","id":"t",${frame(width = 1e9)},"text":"x","color":0}]}""",
            """{"id":"p","elements":[{"kind":"picture","id":"i",${frame(width = 0)},"file":"i.jpg"}]}""",
            clip(""""durationMs":5000,"videoWidth":0,"videoHeight":0"""),
            clip("""$size,"speed":0"""),
            clip("""$size,"loop":{"startMs":3000,"endMs":1000}"""),
            clip("""$size,"marks":[{"id":"m","startMs":-5,"endMs":1000}]"""),
        )
        for (page in bad) assertEquals(page, "This file is damaged and cannot be opened.", reason(file(page)))
    }

    @Test
    fun `names that point outside are ignored`() = runBlocking {
        // The newer versions of Android refuse to read such a file at all.
        val bytes = zip(
            "sidebook.json" to "{}",
            "../outside.txt" to "x",
            "lessons/../../outside.txt" to "x",
            "lessons/a/media/../../../../outside.jpg" to "x",
            "lessons/a/media/ok.jpg" to "x",
            "lessons/a/lesson.json" to """{"id":"a","notebookId":"n","title":"t"}""",
            "lessons/b/lesson.json" to """{"id":"b","notebookId":"n","title":"t","pages":[{"id":"../../p"}]}""",
        )
        val incoming = phone.file().open(bytes.inputStream())
        assertEquals(listOf("a"), incoming.items.map { it.lesson.id })
        assertEquals(1, incoming.damaged)
        assertEquals(listOf("ok.jpg"), File(phone.root, "incoming").walk().filter { it.isFile }.map { it.name }.toList())
        assertFalse(folder.root.walk().any { it.name.startsWith("outside") })
    }

    private fun entries(file: ByteArray): List<Pair<String, String>> = ZipInputStream(file.inputStream()).use { zip ->
        generateSequence { zip.nextEntry }.map { it.name to zip.readBytes().decodeToString() }.toList()
    }

    private fun zip(vararg entries: Pair<String, String>) = zip(entries.asList())

    private fun zip(entries: List<Pair<String, String>>): ByteArray = ByteArrayOutputStream().also { output ->
        ZipOutputStream(output).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()
}
