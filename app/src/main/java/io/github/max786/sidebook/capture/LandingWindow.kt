package io.github.max786.sidebook.capture

import android.graphics.Bitmap
import android.view.View
import android.view.WindowManager.LayoutParams
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.toRect
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.SettingsStore
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ui.overlay.Landing
import io.github.max786.sidebook.ui.overlay.LandingPicture
import io.github.max786.sidebook.ui.theme.DarkColors
import io.github.max786.sidebook.ui.theme.LightColors
import io.github.max786.sidebook.ui.theme.isDark
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The picture of the screen in front of everything, from the tap until it lies on the new page. Behind it a paused
 * player shows its controls, and Android an empty window while it brings this app to the front.
 */
internal class LandingWindow(
    private val windows: OverlayWindows,
    private val control: CaptureControl,
    private val settings: SettingsStore,
) {
    private var view: View? = null
    private var landing by mutableStateOf<Landing?>(null)
    private var hasLanded = CompletableDeferred<Unit>()
    private var part: IntRect? = null
    private var frame: Frame? = null

    val isShown: Boolean get() = view != null

    /** Shows [seen] of the screen, and nothing else any more. */
    fun begin(still: Bitmap, seen: IntRect) {
        end()
        val landed = CompletableDeferred<Unit>()
        hasLanded = landed
        // It takes the touches of this half second. Android makes windows that let them through a little transparent.
        val params = windows.params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        view = windows.add(params) {
            val chosen by settings.state.collectAsState()
            val desk = if (chosen.theme.isDark()) DarkColors.desk else LightColors.desk
            LandingPicture(
                still.asImageBitmap(), seen.toRect(), desk, landing,
                onArrived = { control.awaitPicture(null) },
                onLanded = { landed.complete(Unit) },
            )
            LaunchedEffect(Unit) {
                delay(LONGEST_MS)
                if (landing == null) end()
            }
        }
    }

    /** Returns when the picture is on the screen, so that what was there before can go. */
    suspend fun isUp() {
        val view = view ?: return
        withTimeoutOrNull(UP_MS) {
            suspendCancellableCoroutine { waiting ->
                view.viewTreeObserver.registerFrameCommitCallback { view.post { if (waiting.isActive) waiting.resume(Unit) } }
                view.invalidate()
            }
        }
    }

    /** Only [part] of the screen was kept. */
    fun keep(part: IntRect) {
        this.part = part
    }

    /** Has the screens tell where they show the picture on [page]. To be called before they show the page. */
    fun headFor(page: Page) {
        if (view == null) return
        frame = (page.elements.firstOrNull() as? Picture)?.frame
        if (frame != null) control.awaitPicture(page.id)
    }

    /** Returns when the picture lies on the page, or when there is none to wait for. */
    suspend fun land() {
        val part = part
        val frame = frame
        if (view != null && part != null && frame != null) {
            val place = withTimeoutOrNull(SHOWN_MS) { control.placeOfPicture() }
            if (place != null) {
                landing = Landing(part.toRect(), place, PageGeometry.PICTURE_CORNER * place.width / frame.width)
                withTimeoutOrNull(LANDED_MS) { hasLanded.await() }
            }
        }
        end()
    }

    fun end() {
        view?.let(windows::remove)
        view = null
        landing = null
        part = null
        frame = null
        control.awaitPicture(null)
    }

    private companion object {
        const val UP_MS = 150L

        /** Whatever takes longer than this goes on without the picture, so that it does not stand in the way. */
        const val LONGEST_MS = 4_000L

        /** Slow devices need their time to show the app, but nobody should wait in front of a picture for long. */
        const val SHOWN_MS = 1_500L
        const val LANDED_MS = 1_000L
    }
}
