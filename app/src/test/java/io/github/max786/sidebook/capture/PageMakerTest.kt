package io.github.max786.sidebook.capture

import io.github.max786.sidebook.Device
import io.github.max786.sidebook.data.CaptureLayout
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.VideoSource
import io.github.max786.sidebook.data.sectionForNew
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PageMakerTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val device by lazy { Device(folder.root) }
    private val notes get() = device.notes
    private var settings = Settings()
    private val pages by lazy { PageMaker(notes, { settings }) }
    private val piano by lazy { notes.addNotebook("Piano", Cover.Navy) }
    private val player = "com.google.android.youtube"

    private fun at(title: String?, positionMs: Long? = 60_000) = Moment(positionMs, title, app = player)

    private fun add(target: CaptureTarget, moment: Moment?) = runBlocking { pages.addEmpty(target, moment) }

    private fun titles() = notes.library.value.lessonsIn(piano.id).map { it.title to it.pages.size }

    @Test
    fun `a new lesson is named after the video and goes to the chosen section`() {
        val unit = notes.addSection(piano.id, "Unit 1")
        val made = add(CaptureTarget.NewLesson(piano.id, unit.id), at("Lesson 1"))
        assertTrue(made.isNewLesson)
        val lesson = notes.lesson(made.lesson.id)!!
        assertEquals("Lesson 1", lesson.title)
        assertEquals(unit.id, lesson.sectionId)
        assertEquals(VideoSource(title = "Lesson 1", app = player), lesson.source)
        assertEquals(60_000L, lesson.pages.single().moment?.positionMs)
    }

    @Test
    fun `an advertisement does not get a lesson`() {
        val first = add(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).lesson
        add(CaptureTarget.Into(first.id), at("Buy a new car", positionMs = null))
        assertEquals(listOf("Lesson 1" to 2), titles())
    }

    @Test
    fun `a lesson gets the name of its video as soon as that is known`() {
        val unnamed = add(CaptureTarget.NewLesson(piano.id), at(null)).lesson
        assertEquals("Lesson 1", unnamed.title)
        add(CaptureTarget.Into(unnamed.id), at("Scales in C"))
        assertEquals(listOf("Scales in C" to 2), titles())
        // A name that the user gave stays.
        val own = notes.addLesson(piano.id, "Lesson 2")
        add(CaptureTarget.Into(own.id), at("Chords in G"))
        assertEquals("Lesson 2", notes.lesson(own.id)!!.title)
        assertEquals("Chords in G", notes.lesson(own.id)!!.source!!.title)
    }

    @Test
    fun `the next video of a playlist gets its own lesson in the same section`() {
        val unit = notes.addSection(piano.id, "Unit 1")
        val one = add(CaptureTarget.NewLesson(piano.id, unit.id), at("Lesson 1")).lesson
        val two = add(CaptureTarget.Into(one.id), at("Lesson 2"))
        assertTrue(two.isNewLesson)
        assertEquals(unit.id, notes.lesson(two.lesson.id)!!.sectionId)
        // Going back to the first video goes back to its lesson.
        val back = add(CaptureTarget.Into(two.lesson.id), at("lesson 1 "))
        assertFalse(back.isNewLesson)
        assertEquals(listOf("Lesson 1" to 2, "Lesson 2" to 1), titles())
    }

    @Test
    fun `a capture takes the place of the empty first page, but not of one that was used`() {
        fun pagesAfterCapture(first: Page): List<String> {
            val lesson = notes.addLesson(piano.id, "Lesson")
            notes.addPage(lesson.id, first)
            add(CaptureTarget.Into(lesson.id), at(null))
            return notes.lesson(lesson.id)!!.pages.map { if (it.id == first.id) "first" else "capture" }
        }
        assertEquals(listOf("capture"), pagesAfterCapture(Page("a", createdAt = 5, editedAt = 5)))
        assertEquals(listOf("first", "capture"), pagesAfterCapture(Page("b", createdAt = 5, editedAt = 6)))
        assertEquals(listOf("first", "capture"), pagesAfterCapture(Page("c", createdAt = 5, editedAt = 5, moment = at("Lesson 1"))))
    }

    @Test
    fun `starting again with the same video goes on in its lesson`() {
        val unit = notes.addSection(piano.id, "Unit 1")
        val first = add(CaptureTarget.NewLesson(piano.id, unit.id), at("Lesson 1")).lesson
        val again = add(CaptureTarget.NewLesson(piano.id), at("Lesson 1", positionMs = 90_000))
        assertFalse(again.isNewLesson)
        assertEquals(first.id, again.lesson.id)
        // In another notebook the video can have notes of its own.
        val theory = notes.addNotebook("Theory", Cover.Green)
        assertTrue(add(CaptureTarget.NewLesson(theory.id), at("Lesson 1")).isNewLesson)
        // And so it can when a lesson is not for one video only.
        settings = settings.copy(lessonPerVideo = false)
        assertTrue(add(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).isNewLesson)
    }

    @Test
    fun `one lesson can take the notes on several videos`() {
        settings = settings.copy(lessonPerVideo = false)
        val one = add(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).lesson
        add(CaptureTarget.Into(one.id), at("Lesson 2"))
        assertEquals(listOf("Lesson 1" to 2), titles())
        assertEquals("Lesson 1", notes.lesson(one.id)!!.source!!.title)
    }

    @Test
    fun `a page knows the way back to its video when the lesson began with another one`() {
        settings = settings.copy(lessonPerVideo = false)
        val lesson = notes.addLesson(piano.id, "Chords", VideoSource(url = "https://youtu.be/one", title = "Chords in G"))
        var target = CaptureTarget.Into(lesson.id, isChosen = true, video = VideoSource("https://youtu.be/two", "Chords in D"))
        fun link(moment: Moment?) = VideoLinks.linkTo(notes.lesson(lesson.id)!!.source, add(target, moment).page.moment)
        assertEquals("https://youtu.be/two", link(null))
        assertEquals("https://youtu.be/two", link(at("chords in D")))
        // By then the user has gone on to another video.
        assertNull(link(at("The next one")))
        // The link can come without a name, and another video can have the same.
        target = target.copy(video = VideoSource("https://youtu.be/two"))
        assertEquals("https://youtu.be/two", link(at("Chords in G")))
    }

    @Test
    fun `a lesson for several videos still learns about the one it began with`() {
        fun source(lesson: Lesson) = notes.lesson(lesson.id)!!.source
        fun link(made: NewPage) = VideoLinks.linkTo(source(made.lesson), made.page.moment)
        for (name in listOf("Lesson 1", null)) {
            settings = settings.copy(lessonPerVideo = false)
            val one = notes.addLesson(piano.id, "Scales", VideoSource(url = "https://youtu.be/one", title = name))
            assertEquals("https://youtu.be/one", link(add(CaptureTarget.Into(one.id), at("Lesson 1", positionMs = 0))))
            assertNull(link(add(CaptureTarget.Into(one.id), at("Lesson 2"))))
            assertEquals(VideoSource("https://youtu.be/one", "Lesson 1", player), source(one))
            // Every video gets its own again.
            settings = settings.copy(lessonPerVideo = true)
            val next = add(CaptureTarget.Into(one.id), at("Lesson 3 after $name"))
            assertTrue(next.isNewLesson)
            assertEquals(VideoSource("https://youtu.be/one", "Lesson 1", player), source(one))
        }
        // Nobody knew the name of the video when the first page was made.
        settings = settings.copy(lessonPerVideo = false)
        val late = notes.addLesson(piano.id, "Chords", VideoSource(url = "https://youtu.be/one"))
        assertEquals("https://youtu.be/one", link(add(CaptureTarget.Into(late.id), at(null))))
        assertEquals("https://youtu.be/one", link(add(CaptureTarget.Into(late.id), at("Lesson 1"))))
        assertNull(link(add(CaptureTarget.Into(late.id), at("Lesson 2"))))
    }

    @Test
    fun `another video that was shared leaves the lesson its own`() {
        settings = settings.copy(lessonPerVideo = false)
        val own = VideoSource(url = "https://youtu.be/one", title = "Lesson 1")
        val one = notes.addLesson(piano.id, "Scales", own)
        val second = CaptureTarget.Into(one.id, isChosen = true, video = VideoSource("https://youtu.be/two"))
        assertEquals("https://youtu.be/two", VideoLinks.linkTo(own, add(second, at("Lesson 2")).page.moment))
        assertEquals("https://youtu.be/two", VideoLinks.linkTo(own, add(second, null).page.moment))
        assertEquals(own, notes.lesson(one.id)!!.source)
        settings = settings.copy(lessonPerVideo = true)
        assertTrue(add(CaptureTarget.Into(one.id), at("Lesson 3")).isNewLesson)
        assertEquals(own, notes.lesson(one.id)!!.source)
        assertFalse(add(CaptureTarget.Into(one.id), at("Lesson 1")).isNewLesson)
        assertEquals(own.copy(app = player), notes.lesson(one.id)!!.source)
    }

    @Test
    fun `an emptied lesson does not keep the link when it is used for another video`() {
        val one = notes.addLesson(piano.id, "Scales", VideoSource(url = "https://youtu.be/one"))
        val page = add(CaptureTarget.Into(one.id), at("Lesson 1")).page
        assertEquals(VideoSource("https://youtu.be/one", "Lesson 1", player), notes.lesson(one.id)!!.source)
        notes.deletePage(one.id, page.id)
        add(CaptureTarget.Into(one.id), at("Lesson 2"))
        assertEquals(VideoSource(null, "Lesson 2", player), notes.lesson(one.id)!!.source)
    }

    @Test
    fun `without the one lesson for everything, a video goes on in its own`() {
        val first = add(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).lesson
        settings = settings.copy(lessonPerVideo = false, captureLessonId = "deleted", lastNotebookId = piano.id)
        assertEquals(first.id, add(CaptureTarget.Into("deleted"), at("Lesson 1")).lesson.id)
        assertEquals(listOf("Lesson 1" to 2), titles())
    }

    @Test
    fun `a new lesson without a place goes where new ones go`() {
        val unit = notes.addSection(piano.id, "Unit 1")
        add(CaptureTarget.NewLesson(piano.id, unit.id), at("Lesson 1"))
        settings = settings.copy(lastNotebookId = piano.id)
        val new = add(CaptureTarget.NewLesson("", isChosen = true), null).lesson
        assertEquals(piano.id to notes.library.value.notebook(piano.id)!!.sectionForNew()?.id, new.notebookId to new.sectionId)
        assertEquals(unit.id, new.sectionId)
    }

    @Test
    fun `a lesson that was chosen takes the notes on the video that plays, until the next one starts`() {
        val one = add(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).lesson
        // A second video on the same thing.
        add(CaptureTarget.Into(one.id, isChosen = true), at("Another view"))
        // From now on, the lesson has notes on both.
        add(CaptureTarget.Into(one.id), at(" another  view"))
        add(CaptureTarget.Into(one.id), at("Lesson 1"))
        assertEquals(listOf("Lesson 1" to 4), titles())
        assertEquals("Lesson 1", notes.lesson(one.id)!!.source!!.title)
        assertEquals(one.id, add(CaptureTarget.NewLesson(piano.id), at("Another view")).lesson.id)
        assertTrue(add(CaptureTarget.Into(one.id), at("Lesson 2")).isNewLesson)
        assertEquals(listOf("Lesson 1" to 5, "Lesson 2" to 1), titles())
    }

    @Test
    fun `a lesson that was chosen keeps the video when its first page is deleted`() {
        val one = add(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).lesson
        val failed = add(CaptureTarget.Into(one.id, isChosen = true), at("Another view")).page
        notes.deletePage(one.id, failed.id)
        add(CaptureTarget.Into(one.id), at("Another view"))
        assertEquals(listOf("Lesson 1" to 2), titles())
    }

    @Test
    fun `a new lesson that was chosen is made even when the video has notes already`() {
        val first = add(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).lesson
        val second = add(CaptureTarget.NewLesson(piano.id, isChosen = true), at("Lesson 1"))
        assertTrue(second.isNewLesson)
        add(CaptureTarget.Into(second.lesson.id), at("Lesson 1"))
        assertEquals(1, notes.lesson(first.id)!!.pages.size)
        assertEquals(2, notes.lesson(second.lesson.id)!!.pages.size)
    }

    @Test
    fun `empty pages lie the same way as the pages with captures`() {
        val beside = add(CaptureTarget.NewLesson(piano.id), null).page
        assertTrue(beside.isLandscape)
        settings = settings.copy(layout = CaptureLayout.NotesBelow)
        val below = add(CaptureTarget.NewLesson(piano.id), null).page
        assertFalse(below.isLandscape)
        assertEquals(beside.width to beside.height, below.height to below.width)
    }

    @Test
    fun `a player that names the video differently than the link did changes nothing for the user`() {
        val shared = notes.addLesson(piano.id, "Course, week 3", VideoSource(url = "https://example.com/course/3", title = "Course, week 3"))
        add(CaptureTarget.Into(shared.id), at("03 Triads"))
        add(CaptureTarget.Into(shared.id), at("03 Triads"))
        assertEquals(listOf("Course, week 3" to 2), titles())
        assertEquals(VideoSource("https://example.com/course/3", "03 Triads", player), notes.lesson(shared.id)!!.source)
    }

    @Test
    fun `a lesson made by hand keeps its name`() {
        val own = notes.addLesson(piano.id, "My scales")
        add(CaptureTarget.Into(own.id), at("Major scales explained"))
        assertEquals(listOf("My scales" to 1), titles())
        assertEquals("Major scales explained", notes.lesson(own.id)!!.source!!.title)
    }

    @Test
    fun `a long name does not end in half an emoji`() {
        val start = "a".repeat(89)
        add(CaptureTarget.NewLesson(piano.id), at("$start🎹 and so on"))
        assertEquals(listOf(start to 1), titles())
        val unnamed = add(CaptureTarget.NewLesson(piano.id), at(null)).lesson
        add(CaptureTarget.Into(unnamed.id), at("$start🎻 and so on"))
        assertEquals(start, notes.lesson(unnamed.id)!!.title)
    }

    @Test
    fun `without a name the lessons are numbered`() {
        add(CaptureTarget.NewLesson(piano.id), null)
        add(CaptureTarget.NewLesson(piano.id), at(null))
        assertEquals(listOf("Lesson 1" to 1, "Lesson 2" to 1), titles())
    }

    @Test
    fun `a capture right after the start finds its lesson, although that is still being read`() = runBlocking {
        val lesson = notes.addLesson(piano.id, "Lesson 1")
        notes.flush()
        val early = NotesRepository(File(folder.root, "notes"), device.scope)
        val made = PageMaker(early, { settings }).addEmpty(CaptureTarget.Into(lesson.id), null)
        assertEquals(lesson.id, made.lesson.id)
        assertEquals(listOf("Piano"), early.library.value.notebooks.map { it.name })
    }

    @Test
    fun `a capture is never lost, even when its lesson and notebook are gone`() {
        val made = add(CaptureTarget.Into("deleted"), at("Lesson 1"))
        assertEquals("Lesson 1", notes.lesson(made.lesson.id)!!.title)
        assertEquals(1, notes.library.value.notebooks.size)
    }
}
