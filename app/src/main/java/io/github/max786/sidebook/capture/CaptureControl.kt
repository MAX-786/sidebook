package io.github.max786.sidebook.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import io.github.max786.sidebook.data.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where this app is on the screen. */
enum class AppPlace {
    Hidden,

    /** In one half of a split screen, or in a small window. */
    BesideOthers,

    /** Fills the screen, so there is no video to capture. */
    InFront,
}

/** What the screens of the app and [CaptureService] know about each other. Only for the main thread. */
class CaptureControl(private val settings: SettingsStore) {
    private val aim = MutableStateFlow<CaptureTarget?>(null)
    private val sharing = MutableStateFlow(false)
    private var soundAnswer: CompletableDeferred<Boolean>? = null

    internal val place = MutableStateFlow(AppPlace.Hidden)

    /** Set by the service while the tab is on the screen. */
    internal var running: Capturing? = null

    /** The tab is only allowed until the sharing of the screen ends. */
    var isTabLent = false
        internal set

    /** Where captures go. Null while nothing is being captured. */
    val target: StateFlow<CaptureTarget?> = aim.asStateFlow()

    /** Android lets the app see the screen at the moment. */
    val isSharing: StateFlow<Boolean> = sharing.asStateFlow()

    fun appIs(where: AppPlace) {
        place.value = where
    }

    fun aimAt(target: CaptureTarget) {
        aim.value = target
        if (target is CaptureTarget.Into) settings.update { it.copy(captureLessonId = target.lessonId) }
    }

    /** Lets the video go on that was paused for a capture, as soon as this app has made room for it. */
    fun resumeVideo() {
        running?.resumeVideo()
    }

    fun stop() {
        running?.stop()
    }

    internal fun sharingIs(on: Boolean) {
        sharing.value = on
    }

    internal fun ended() {
        running = null
        sharing.value = false
        aim.value = null
    }

    /** True when the sound of a clip may be recorded. Android asks the user the first time. */
    internal suspend fun askForSound(context: Context): Boolean {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true
        val answer = CompletableDeferred<Boolean>()
        soundAnswer = answer
        context.startActivity(CaptureActivity.askForSound(context))
        val isGranted = answer.await()
        // The question took the player out of its full screen. It needs a moment to get back.
        delay(700)
        return isGranted
    }

    internal fun answerSound(granted: Boolean) {
        soundAnswer?.complete(granted)
        soundAnswer = null
    }
}
