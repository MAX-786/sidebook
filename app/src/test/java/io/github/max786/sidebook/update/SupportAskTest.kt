package io.github.max786.sidebook.update

import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.SettingsStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SupportAskTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val day = 24L * 60 * 60 * 1000
    private var time = 1_800_000_000_000
    private var captures = 50

    private fun TestScope.settings() = SettingsStore(File(folder.root, "settings.json"), backgroundScope)

    private fun TestScope.ask(settings: SettingsStore = settings()) = SupportAsk(settings, backgroundScope, { time }) { captures }

    private fun TestScope.isAsked(ask: SupportAsk, afterDays: Int): Boolean {
        time += afterDays * day
        ask.look()
        runCurrent()
        return ask.isDue.value
    }

    @Test
    fun `nobody is asked in the first two weeks`() = runTest {
        val ask = ask()
        assertFalse(isAsked(ask, 0))
        assertFalse(isAsked(ask, 13))
        assertTrue(isAsked(ask, 1))
    }

    @Test
    fun `nor before the app was of use`() = runTest {
        captures = 9
        val ask = ask()
        assertFalse(isAsked(ask, 0))
        assertFalse(isAsked(ask, 100))
        captures = 10
        assertTrue(isAsked(ask, 0))
    }

    @Test
    fun `Later is three months, and a year when the page was opened`() = runTest {
        val ask = ask()
        isAsked(ask, 0)
        assertTrue(isAsked(ask, 14))
        ask.later()
        assertFalse(isAsked(ask, 89))
        assertTrue(isAsked(ask, 1))
        ask.opened()
        assertFalse(isAsked(ask, 364))
        assertTrue(isAsked(ask, 1))
    }

    @Test
    fun `never is never`() = runTest {
        val ask = ask()
        isAsked(ask, 0)
        assertTrue(isAsked(ask, 14))
        ask.never()
        assertFalse(isAsked(ask, 5000))
    }

    @Test
    fun `not on the same day as the question about a new version`() = runTest {
        val settings = settings()
        val ask = ask(settings)
        isAsked(ask, 0)
        assertTrue(isAsked(ask, 14))
        settings.update { it.copy(versionDeclinedAt = time) }
        ask.putOff()
        assertFalse(isAsked(ask, 0))
        assertTrue(isAsked(ask, 1))
    }

    @Test
    fun `only pages with something from a video count`() {
        val picture = Picture("p", Frame(0f, 0f, 1f, 1f), "p.webp")
        val lesson = Lesson("l", "n", "One", pages = listOf(Page("a", elements = listOf(picture, picture)), Page("b")))
        assertEquals(2, SupportAsk.capturesIn(Library(lessons = listOf(lesson, lesson.copy(id = "m")))))
    }
}
