package io.github.max786.sidebook.capture

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import io.github.max786.sidebook.data.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** Where this app is on the screen. */
enum class AppPlace {
    Hidden,

    /** In one half of a split screen, or in a small window. */
    BesideOthers,

    /** Fills the screen, so there is no video to capture. */
    InFront,
}

/** The window of this app beside a video. */
internal interface OwnWindow {
    /** Where it is on the screen. Asked when it matters, because it can be moved. */
    fun place(): IntRect

    /** Returns once the keyboard is gone. It reaches across the whole screen, so it can lie over the video. */
    suspend fun putKeyboardAway()
}

/** What became of the question whether the sound of a clip may be recorded. */
internal enum class SoundAnswer {
    Allowed,
    Refused,

    /** The user went somewhere else and left the question open. */
    Left,

    /** The device did not let the question appear. */
    NotAsked,
}

/** What the screens of the app and [CaptureService] know about each other. Only for the main thread. */
class CaptureControl(private val settings: SettingsStore) {
    private val aim = MutableStateFlow<CaptureTarget?>(null)
    private val sharing = MutableStateFlow(false)
    private var questionSeen = CompletableDeferred<Unit>()
    private val awaiting = MutableStateFlow<String?>(null)
    private var pictureOnPage = CompletableDeferred<Rect>()

    internal val place = MutableStateFlow(AppPlace.Hidden)

    internal var window: OwnWindow? = null
        private set

    /** Set by the service while the tab is on the screen. */
    internal var running: Capturing? = null

    /** The tab is only allowed until the sharing of the screen ends. */
    var isTabLent = false
        internal set

    /** Where captures go. Null while nothing is being captured. */
    val target: StateFlow<CaptureTarget?> = aim.asStateFlow()

    /** Android lets the app see the screen at the moment. */
    val isSharing: StateFlow<Boolean> = sharing.asStateFlow()

    /** The activity that is on the screen. */
    private var shown: Any? = null

    /**
     * [by] is the activity that says so. When the app is closed and opened again at once, the old one can be
     * put away after the new one has appeared. That does not hide the new one.
     */
    internal fun appIs(where: AppPlace, by: Any? = null, window: OwnWindow? = null) {
        if (where != AppPlace.Hidden) {
            shown = by
        } else if (by != null) {
            if (by !== shown) return
            shown = null
        }
        this.window = window
        place.value = where
    }

    /** The page that a picture is on its way to. It was just captured and is still in front of everything. */
    val awaitingPicture: StateFlow<String?> = awaiting.asStateFlow()

    /** Tells where on the screen the page will show it. */
    fun pictureGoesTo(pageId: String, place: Rect) {
        if (awaiting.value == pageId) pictureOnPage.complete(place)
    }

    internal fun awaitPicture(pageId: String?) {
        if (pageId != null) pictureOnPage = CompletableDeferred()
        awaiting.value = pageId
    }

    internal suspend fun placeOfPicture(): Rect = pictureOnPage.await()

    fun aimAt(target: CaptureTarget) {
        aim.value = target
        if (target is CaptureTarget.Into) settings.update { it.copy(captureLessonId = target.lessonId) }
    }

    /** The same as a tap on the tab. False when the screen is not shared, which only the user can change. */
    fun captureNow(target: CaptureTarget): Boolean {
        val capturing = running?.takeIf { isSharing.value } ?: return false
        aimAt(target)
        capturing.onTap()
        return true
    }

    /** Lets the video go on that was paused for a capture, as soon as this app has made room for it. */
    fun resumeVideo() {
        running?.resumeVideo()
    }

    fun stop() {
        val capturing = running
        // Without one, the next stretch is still waiting for the end of the last.
        if (capturing != null) capturing.stop() else ended()
    }

    internal fun sharingIs(on: Boolean) {
        sharing.value = on
    }

    internal fun ended() {
        running = null
        sharing.value = false
        aim.value = null
    }

    /**
     * Opens a [question] of [CaptureActivity] from the background. False when it does not appear: some
     * makers, Xiaomi for example, silently refuse that.
     */
    internal suspend fun ask(context: Context, question: Intent): Boolean {
        val seen = CompletableDeferred<Unit>()
        questionSeen = seen
        context.startActivity(question)
        return withTimeoutOrNull(SEEN_MS) { seen.await() } != null
    }

    internal fun questionIsSeen() {
        questionSeen.complete(Unit)
    }

    /** Set while somebody waits for it. */
    internal var soundAnswer: CompletableDeferred<SoundAnswer>? = null
        private set

    /** Android asks the user the first time. */
    internal suspend fun askForSound(context: Context): SoundAnswer {
        if (canRecordSound(context)) return SoundAnswer.Allowed
        val answer = CompletableDeferred<SoundAnswer>()
        soundAnswer = answer
        try {
            if (!ask(context, CaptureActivity.askForSound(context))) return SoundAnswer.NotAsked
            return answer.await().also {
                if (it == SoundAnswer.Refused) settings.update { all -> all.copy(hintsSeen = all.hintsSeen + SOUND_REFUSED) }
                // The question took the player out of its full screen. It needs a moment to get back.
                if (it != SoundAnswer.Left) delay(700)
            }
        } finally {
            soundAnswer = null
        }
    }

    private fun canRecordSound(context: Context) =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** The user did not want it. That is over when it gets allowed in Android's settings. */
    fun isSoundRefused(context: Context): Boolean = SOUND_REFUSED in settings.value.hintsSeen && !canRecordSound(context)

    /** With the next clip. Android shows no question after the second refusal. */
    fun askAgainForSound() = settings.update { it.copy(hintsSeen = it.hintsSeen - SOUND_REFUSED) }

    private companion object {
        const val SEEN_MS = 3_000L
        const val SOUND_REFUSED = "no sound"
    }
}
