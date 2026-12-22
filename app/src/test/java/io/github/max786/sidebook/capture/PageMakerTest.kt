package io.github.max786.sidebook.capture

import io.github.max786.sidebook.Device
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.VideoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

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

    private fun titles() = notes.library.value.lessonsIn(piano.id).map { it.title to it.pages.size }

    @Test
    fun `a new lesson is named after the video and goes to the chosen section`() {
        val unit = notes.addSection(piano.id, "Unit 1")
        val made = pages.addEmpty(CaptureTarget.NewLesson(piano.id, unit.id), at("Lesson 1"))
        assertTrue(made.isNewLesson)
        val lesson = notes.lesson(made.lesson.id)!!
        assertEquals("Lesson 1", lesson.title)
        assertEquals(unit.id, lesson.sectionId)
        assertEquals(VideoSource(title = "Lesson 1", app = player), lesson.source)
        assertEquals(60_000L, lesson.pages.single().moment?.positionMs)
    }

    @Test
    fun `an advertisement does not get a lesson`() {
        val first = pages.addEmpty(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).lesson
        pages.addEmpty(CaptureTarget.Into(first.id), at("Buy a new car", positionMs = null))
        assertEquals(listOf("Lesson 1" to 2), titles())
    }

    @Test
    fun `a lesson gets the name of its video as soon as that is known`() {
        val unnamed = pages.addEmpty(CaptureTarget.NewLesson(piano.id), at(null)).lesson
        assertEquals("Lesson 1", unnamed.title)
        pages.addEmpty(CaptureTarget.Into(unnamed.id), at("Scales in C"))
        assertEquals(listOf("Scales in C" to 2), titles())
        // A name that the user gave stays.
        val own = notes.addLesson(piano.id, "Lesson 2")
        pages.addEmpty(CaptureTarget.Into(own.id), at("Chords in G"))
        assertEquals("Lesson 2", notes.lesson(own.id)!!.title)
        assertEquals("Chords in G", notes.lesson(own.id)!!.source!!.title)
    }

    @Test
    fun `the next video of a playlist gets its own lesson in the same section`() {
        val unit = notes.addSection(piano.id, "Unit 1")
        val one = pages.addEmpty(CaptureTarget.NewLesson(piano.id, unit.id), at("Lesson 1")).lesson
        val two = pages.addEmpty(CaptureTarget.Into(one.id), at("Lesson 2"))
        assertTrue(two.isNewLesson)
        assertEquals(unit.id, notes.lesson(two.lesson.id)!!.sectionId)
        // Going back to the first video goes back to its lesson.
        val back = pages.addEmpty(CaptureTarget.Into(two.lesson.id), at("lesson 1 "))
        assertFalse(back.isNewLesson)
        assertEquals(listOf("Lesson 1" to 2, "Lesson 2" to 1), titles())
    }

    @Test
    fun `a capture takes the place of the empty first page, but not of one that was used`() {
        fun pagesAfterCapture(first: Page): List<String> {
            val lesson = notes.addLesson(piano.id, "Lesson")
            notes.addPage(lesson.id, first)
            pages.addEmpty(CaptureTarget.Into(lesson.id), at(null))
            return notes.lesson(lesson.id)!!.pages.map { if (it.id == first.id) "first" else "capture" }
        }
        assertEquals(listOf("capture"), pagesAfterCapture(Page("a", createdAt = 5, editedAt = 5)))
        assertEquals(listOf("first", "capture"), pagesAfterCapture(Page("b", createdAt = 5, editedAt = 6)))
        assertEquals(listOf("first", "capture"), pagesAfterCapture(Page("c", createdAt = 5, editedAt = 5, moment = at("Lesson 1"))))
    }

    @Test
    fun `starting again with the same video goes on in its lesson`() {
        val unit = notes.addSection(piano.id, "Unit 1")
        val first = pages.addEmpty(CaptureTarget.NewLesson(piano.id, unit.id), at("Lesson 1")).lesson
        val again = pages.addEmpty(CaptureTarget.NewLesson(piano.id), at("Lesson 1", positionMs = 90_000))
        assertFalse(again.isNewLesson)
        assertEquals(first.id, again.lesson.id)
        // In another notebook the video can have notes of its own.
        val theory = notes.addNotebook("Theory", Cover.Green)
        assertTrue(pages.addEmpty(CaptureTarget.NewLesson(theory.id), at("Lesson 1")).isNewLesson)
        // And so it can when a lesson is not for one video only.
        settings = settings.copy(lessonPerVideo = false)
        assertTrue(pages.addEmpty(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).isNewLesson)
    }

    @Test
    fun `one lesson can take the notes on several videos`() {
        settings = settings.copy(lessonPerVideo = false)
        val one = pages.addEmpty(CaptureTarget.NewLesson(piano.id), at("Lesson 1")).lesson
        pages.addEmpty(CaptureTarget.Into(one.id), at("Lesson 2"))
        assertEquals(listOf("Lesson 1" to 2), titles())
        assertEquals("Lesson 1", notes.lesson(one.id)!!.source!!.title)
    }

    @Test
    fun `a player that names the video differently than the link did changes nothing for the user`() {
        val shared = notes.addLesson(piano.id, "Course, week 3", VideoSource(url = "https://example.com/course/3", title = "Course, week 3"))
        pages.addEmpty(CaptureTarget.Into(shared.id), at("03 Triads"))
        pages.addEmpty(CaptureTarget.Into(shared.id), at("03 Triads"))
        assertEquals(listOf("Course, week 3" to 2), titles())
        assertEquals(VideoSource("https://example.com/course/3", "03 Triads", player), notes.lesson(shared.id)!!.source)
    }

    @Test
    fun `a lesson made by hand keeps its name`() {
        val own = notes.addLesson(piano.id, "My scales")
        pages.addEmpty(CaptureTarget.Into(own.id), at("Major scales explained"))
        assertEquals(listOf("My scales" to 1), titles())
        assertEquals("Major scales explained", notes.lesson(own.id)!!.source!!.title)
    }

    @Test
    fun `a long name does not end in half an emoji`() {
        val start = "a".repeat(89)
        pages.addEmpty(CaptureTarget.NewLesson(piano.id), at("$start🎹 and so on"))
        assertEquals(listOf(start to 1), titles())
        val unnamed = pages.addEmpty(CaptureTarget.NewLesson(piano.id), at(null)).lesson
        pages.addEmpty(CaptureTarget.Into(unnamed.id), at("$start🎻 and so on"))
        assertEquals(start, notes.lesson(unnamed.id)!!.title)
    }

    @Test
    fun `without a name the lessons are numbered`() {
        pages.addEmpty(CaptureTarget.NewLesson(piano.id), null)
        pages.addEmpty(CaptureTarget.NewLesson(piano.id), at(null))
        assertEquals(listOf("Lesson 1" to 1, "Lesson 2" to 1), titles())
    }

    @Test
    fun `a capture is never lost, even when its lesson and notebook are gone`() {
        val made = pages.addEmpty(CaptureTarget.Into("deleted"), at("Lesson 1"))
        assertEquals("Lesson 1", notes.lesson(made.lesson.id)!!.title)
        assertEquals(1, notes.library.value.notebooks.size)
    }
}
