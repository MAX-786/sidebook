package io.github.max786.sidebook

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.ui.AppHost
import io.github.max786.sidebook.ui.Destination
import io.github.max786.sidebook.ui.LessonDestination
import io.github.max786.sidebook.ui.SidebookRoot
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : ComponentActivity(), AppHost {
    private val opened = Channel<Destination>(Channel.CONFLATED)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !graph.notes.library.value.loaded }
        if (savedInstanceState == null) handle(intent)
        setContent { SidebookRoot(this, opened.receiveAsFlow()) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        val lessonId = intent.getStringExtra(EXTRA_LESSON) ?: return
        opened.trySend(LessonDestination(lessonId, intent.getStringExtra(EXTRA_PAGE), write = true, fromCapture = true))
    }

    override fun startCapture(target: CaptureTarget) = Unit

    override fun stopCapture() = Unit

    override fun returnToVideo() {
        moveTaskToBack(true)
    }

    companion object {
        private const val EXTRA_LESSON = "lesson"
        private const val EXTRA_PAGE = "page"

        /** Opens a page that was just captured, ready to write on. */
        fun openPage(context: Context, lessonId: String, pageId: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_LESSON, lessonId)
                .putExtra(EXTRA_PAGE, pageId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
