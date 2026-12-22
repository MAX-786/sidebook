package io.github.max786.sidebook.capture

import androidx.compose.ui.unit.IntRect
import io.github.max786.sidebook.data.SettingsStore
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
    private val control by lazy { CaptureControl(SettingsStore(File(folder.root, "settings.json"), CoroutineScope(Dispatchers.Default))) }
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
