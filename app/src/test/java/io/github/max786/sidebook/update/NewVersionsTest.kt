package io.github.max786.sidebook.update

import io.github.max786.sidebook.data.SettingsStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class NewVersionsTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val hour = 60L * 60 * 1000
    private var time = 1_800_000_000_000
    private var asked = 0
    private var answer: () -> NewVersion = { NewVersion(4) }

    private fun TestScope.versions() = NewVersions(settings(), backgroundScope, 3, now = { time }) { asked++; answer() }
    private fun TestScope.settings() = SettingsStore(File(folder.root, "settings.json"), backgroundScope)

    private fun TestScope.look(versions: NewVersions) = versions.look().also { runCurrent() }

    @Test
    fun `a newer version is offered, and after Later not again for a week`() = runTest {
        val versions = versions()
        look(versions)
        assertEquals(4, versions.offer.value?.versionCode)
        versions.answered()
        assertNull(versions.offer.value)
        repeat(6) { time += 25 * hour; look(versions) }
        assertNull(versions.offer.value)
        time += 25 * hour
        look(versions)
        assertEquals(4, versions.offer.value?.versionCode)
    }

    @Test
    fun `an even newer one does not wait for the week to end`() = runTest {
        val versions = versions()
        look(versions)
        versions.answered()
        answer = { NewVersion(5) }
        time += 25 * hour
        look(versions)
        assertEquals(5, versions.offer.value?.versionCode)
    }

    @Test
    fun `it asks once a day, and again soon when that failed`() = runTest {
        answer = { throw IOException("no connection") }
        val versions = versions()
        look(versions)
        look(versions)
        assertEquals(2, asked)
        answer = { NewVersion(3) }
        repeat(3) { look(versions) }
        assertEquals(3, asked)
        assertNull("the same version", versions.offer.value)
        time -= 48 * hour
        look(versions)
        assertEquals("the clock was set back", 4, asked)
    }

    @Test
    fun `the app from Google Play waits until the version is there`() = runTest {
        val versions = NewVersions(settings(), backgroundScope, 3, fromPlay = true, now = { time }) { answer() }
        answer = { NewVersion(4, playVersionCode = 3) }
        look(versions)
        assertNull(versions.offer.value)
        answer = { NewVersion(4, playVersionCode = 4) }
        time += 25 * hour
        look(versions)
        assertEquals(4, versions.offer.value?.versionCode)
    }

    @Test
    fun `nothing is asked when it is switched off`() = runTest {
        val settings = settings()
        settings.update { it.copy(tellsNewVersions = false) }
        look(NewVersions(settings, backgroundScope, 3, now = { time }) { asked++; answer() })
        assertEquals(0, asked)
    }

    @Test
    fun `the file in the repository can be read, also with things that come later`() {
        // Tests run in the folder of the module.
        val now = NewVersion.read(File("../latest.json").readText())
        assertTrue(now.versionCode >= 3)
        assertTrue(now.news.isNotEmpty())
        val later = NewVersion.read("""{"versionCode": 9, "playVersionCode": 8, "somethingNew": [1]}""")
        assertFalse(later.isOnPlay)
        assertTrue(later.copy(playVersionCode = 9).isOnPlay)
    }
}
