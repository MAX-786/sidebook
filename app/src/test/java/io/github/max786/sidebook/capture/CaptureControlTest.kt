package io.github.max786.sidebook.capture

import androidx.compose.ui.unit.IntRect
import io.github.max786.sidebook.data.SettingsStore
import io.github.max786.sidebook.data.VideoSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CaptureControlTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val deleted = HashSet<String>()
    private val settings by lazy { SettingsStore(File(folder.root, "settings.json"), CoroutineScope(Dispatchers.Default)) }
    private val control by lazy { CaptureControl(settings) { it !in deleted } }
    private val window = object : OwnWindow {
        override fun place() = IntRect(0, 0, 1267, 1600)
        override suspend fun putKeyboardAway() {}
    }

    @Test
    fun `an activity that is put away late does not hide the new one`() {
        control.appIs(AppPlace.InFront, by = "old")
        control.appIs(AppPlace.BesideOthers, by = "new", window = window)
        control.appIs(AppPlace.Hidden, by = "old")
        assertEquals(AppPlace.BesideOthers, control.place.value)
        assertEquals(window, control.window)
        control.appIs(AppPlace.Hidden, by = "new")
        assertEquals(AppPlace.Hidden, control.place.value)
        assertNull(control.window)
    }

    @Test
    fun `what waits for its turn can be stopped, too`() {
        control.aimAt(CaptureTarget.Into("lesson"))
        control.stop()
        assertNull(control.target.value)
    }

    @Test
    fun `captures follow the pages of a lesson into another one`() {
        control.aimAt(CaptureTarget.Into("one", isChosen = true))
        control.follow(listOf("two"), "three")
        assertEquals("one", control.lastLessonId)
        control.follow(listOf("two", "one"), "three")
        assertEquals(CaptureTarget.Into("three", isChosen = true), control.target.value)
        control.stop()
        assertEquals("three", control.lastLessonId)
        // Also while nothing is being captured, because one can go on with it later.
        control.follow(listOf("three"), "four")
        assertEquals("four", control.lastLessonId)
        assertNull(control.target.value)
    }

    @Test
    fun `everything goes into one lesson until every video is to have its own again`() {
        control.aimAt(CaptureTarget.Into("one"))
        control.keepTo(CaptureTarget.Into("two", isChosen = true))
        assertEquals(CaptureTarget.Into("two", isChosen = true), control.target.value)
        assertEquals("two" to false, settings.value.captureLessonId to settings.value.lessonPerVideo)
        // Another lesson is chosen while watching, and later it goes on there.
        control.aimAt(CaptureTarget.Into("three", isChosen = true))
        control.stop()
        assertEquals("three" to false, settings.value.captureLessonId to settings.value.lessonPerVideo)
        control.aimAt(CaptureTarget.Into("three", isChosen = true))
        control.goByVideo()
        assertEquals(CaptureTarget.Into("three"), control.target.value)
        assertEquals(true, settings.value.lessonPerVideo)
        // While nothing is being captured, it is only a setting.
        control.stop()
        control.keepTo(CaptureTarget.Into("two", isChosen = true))
        assertNull(control.target.value)
        assertEquals("two", control.lastLessonId)
    }

    @Test
    fun `the one lesson for everything can be made with the next capture`() {
        control.aimAt(CaptureTarget.Into("one"))
        val new = CaptureTarget.NewLesson("piano", isChosen = true)
        control.keepTo(new)
        assertEquals(new, control.target.value)
        assertNull(settings.value.captureLessonId)
        control.aimAt(CaptureTarget.Into("made"))
        assertEquals("made" to false, settings.value.captureLessonId to settings.value.lessonPerVideo)
    }

    @Test
    fun `a new lesson takes the place of the one for everything before it is made`() {
        val new = CaptureTarget.NewLesson("piano", isChosen = true)
        control.keepTo(CaptureTarget.Into("one"))
        control.aimAt(CaptureTarget.Into("one", isChosen = true))
        control.aimAt(new)
        assertNull(settings.value.captureLessonId)
        assertEquals(false, settings.value.lessonPerVideo)
        // The user thinks better of it.
        control.aimAt(CaptureTarget.Into("one", isChosen = true))
        assertEquals("one", settings.value.captureLessonId)
        // When every video has its own, one can still go on with the last one later.
        control.goByVideo()
        control.aimAt(new)
        assertEquals("one" to true, settings.value.captureLessonId to settings.value.lessonPerVideo)
    }

    @Test
    fun `everything cannot go into a lesson that was deleted meanwhile`() {
        deleted += "one"
        control.keepTo(CaptureTarget.Into("one", isChosen = true))
        assertNull(settings.value.captureLessonId)
        assertEquals(false, settings.value.lessonPerVideo)
    }

    @Test
    fun `the link of the video stays when the same lesson is chosen again`() {
        fun link() = (control.target.value as CaptureTarget.Into).video?.url
        control.aimAt(CaptureTarget.Into("one", isChosen = true, video = VideoSource("second")))
        control.aimAt(CaptureTarget.Into("one"))
        assertEquals("second", link())
        control.keepTo(CaptureTarget.Into("one", isChosen = true))
        assertEquals("second", link())
        control.aimAt(CaptureTarget.Into("one", isChosen = true, video = VideoSource("third")))
        assertEquals("third", link())
        control.aimAt(CaptureTarget.Into("two"))
        assertNull(link())
        // Its pages are in a lesson now that began with another video.
        control.follow(listOf("two"), "one", VideoSource("of two"))
        assertEquals("of two", link())
        control.follow(listOf("one"), "all", VideoSource("of one"))
        assertEquals("of two", link())
    }

    @Test
    fun `going on after a break follows what was chosen since`() {
        val old = CaptureTarget.Into("old", video = VideoSource("second"))
        val new = CaptureTarget.NewLesson("piano", isChosen = true)
        assertEquals(old, control.goOnFrom(old))
        // Its pages were put into another lesson.
        control.aimAt(CaptureTarget.Into("joined"))
        control.stop()
        assertEquals(old.copy(lessonId = "joined"), control.goOnFrom(old))
        assertEquals(new, control.goOnFrom(new))
        // Everything is to go into one lesson now.
        control.keepTo(CaptureTarget.Into("all", isChosen = true))
        assertEquals("all", (control.goOnFrom(old) as CaptureTarget.Into).lessonId)
        assertEquals(CaptureTarget.Into("all", isChosen = true), control.goOnFrom(new))
        // That is to be a new one.
        control.keepTo(CaptureTarget.NewLesson("theory", isChosen = true))
        assertEquals(CaptureTarget.NewLesson("", isChosen = true), control.goOnFrom(old))
        assertEquals(new, control.goOnFrom(new))
    }

    @Test
    fun `without the one lesson, every video gets its own again`() {
        for (next in listOf(CaptureTarget.Into("two"), CaptureTarget.NewLesson("piano"))) {
            deleted.clear()
            control.keepTo(CaptureTarget.Into("one"))
            // Its pages are in another one now, and the old one is gone.
            deleted += "one"
            control.follow(listOf("one"), "joined")
            control.aimAt(CaptureTarget.Into("joined"))
            assertEquals("joined" to false, settings.value.captureLessonId to settings.value.lessonPerVideo)
            deleted += "joined"
            control.aimAt(next)
            assertEquals(true, settings.value.lessonPerVideo)
        }
    }

    @Test
    fun `whoever makes room for the video hides the app at once`() {
        control.appIs(AppPlace.InFront, by = "app")
        control.appIs(AppPlace.Hidden)
        assertEquals(AppPlace.Hidden, control.place.value)
        // It was wanted again before Android had put it away.
        control.appIs(AppPlace.InFront, by = "app")
        assertEquals(AppPlace.InFront, control.place.value)
        control.appIs(AppPlace.Hidden, by = "app")
        assertEquals(AppPlace.Hidden, control.place.value)
    }
}
