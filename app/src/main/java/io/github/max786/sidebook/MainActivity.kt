package io.github.max786.sidebook

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.unit.IntRect
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import io.github.max786.sidebook.capture.AppPlace
import io.github.max786.sidebook.capture.CaptureActivity
import io.github.max786.sidebook.capture.CaptureService
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.capture.OwnWindow
import io.github.max786.sidebook.ui.AppHost
import io.github.max786.sidebook.ui.Arrival
import io.github.max786.sidebook.ui.SidebookRoot
import io.github.max786.sidebook.ui.kit.EdgeBesidePen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity(), AppHost, OwnWindow {
    private val edge by lazy { EdgeBesidePen(window.decorView) }

    /** The questions before capturing are on their way. A second tap would ask them twice. */
    private var isStarting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !graph.notes.library.value.loaded }
        // From the list of recent apps, Android repeats what the app was opened for a long time ago.
        val isRepeated = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !isRepeated) handle(intent)
        setContent { SidebookRoot(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        val lessonId = intent.getStringExtra(EXTRA_LESSON)
        val file = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        when {
            lessonId != null -> {
                graph.arrivals.send(
                    Arrival.captured(lessonId, intent.getStringExtra(EXTRA_PAGE), intent.getStringExtra(EXTRA_CLIP), intent.getStringExtra(EXTRA_WORDS)),
                )
                CaptureService.clearOffer(this)
            }
            file != null -> graph.arrivals.send(Arrival.Document(file))
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        edge.see(event)
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onStart() {
        super.onStart()
        tellPlace()
    }

    /** Comes without [onStart] when the app is wanted again before Android has put it away. */
    override fun onResume() {
        super.onResume()
        isStarting = false
        tellPlace()
    }

    override fun onStop() {
        graph.capture.appIs(AppPlace.Hidden, by = this)
        super.onStop()
        // An app that is swiped away ends right after this, a second later at most. So there is no use in waiting longer.
        val written = graph.scope.launch(Dispatchers.IO) { graph.notes.flush() }
        runBlocking { withTimeoutOrNull(1_000) { written.join() } }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) tellPlace()
    }

    private fun tellPlace() = graph.capture.appIs(if (isInMultiWindowMode) AppPlace.BesideOthers else AppPlace.InFront, by = this, window = this)

    override fun place(): IntRect {
        val view = window.decorView
        val (x, y) = IntArray(2).also(view::getLocationOnScreen)
        return IntRect(x, y, x + view.width, y + view.height)
    }

    override suspend fun putKeyboardAway() {
        val view = window.decorView
        val keyboard = WindowInsetsCompat.Type.ime()
        if (ViewCompat.getRootWindowInsets(view)?.isVisible(keyboard) != true) return
        WindowCompat.getInsetsController(window, view).hide(keyboard)
        // It slides out.
        delay(KEYBOARD_MS)
    }

    override fun startCapture(target: CaptureTarget) {
        // Beside the video there is no need to make room for it first.
        if (isInMultiWindowMode && graph.capture.captureNow(target)) return
        if (isStarting) return
        isStarting = true
        startActivity(CaptureActivity.start(this, target, fromApp = true))
    }

    override fun stopCapture() = graph.capture.stop()

    override fun returnToVideo(): Boolean {
        val leaves = !isInMultiWindowMode && moveTaskToBack(true)
        // Android calls onStop() when the video app has come to rest, which can take seconds. The tab is wanted now.
        if (leaves) graph.capture.appIs(AppPlace.Hidden)
        graph.capture.resumeVideo()
        return leaves
    }

    companion object {
        private const val KEYBOARD_MS = 400L

        private const val EXTRA_LESSON = "lesson"
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_CLIP = "clip"
        private const val EXTRA_WORDS = "words"

        /** Opens a page that was just captured, ready to write on. [words] are shown to the user there. */
        fun openPage(context: Context, lessonId: String, pageId: String, clipId: String? = null, words: String? = null): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_LESSON, lessonId)
                .putExtra(EXTRA_PAGE, pageId)
                .putExtra(EXTRA_CLIP, clipId)
                .putExtra(EXTRA_WORDS, words)
                .addFlags(
                    // The last one tells the video app that the user did not leave it, so it stays full size.
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION,
                )
    }
}
