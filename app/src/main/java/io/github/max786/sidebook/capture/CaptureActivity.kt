package io.github.max786.sidebook.capture

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.data.VideoSource
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.overlay.AccessDialog
import io.github.max786.sidebook.ui.overlay.AccessSwitch
import io.github.max786.sidebook.ui.overlay.tryToOpen
import io.github.max786.sidebook.ui.theme.SidebookTheme
import io.github.max786.sidebook.ui.theme.colors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json

/**
 * Asks for what capturing needs, one thing after the other, and starts it. It is transparent, so
 * whatever was open before stays in sight.
 */
class CaptureActivity : ComponentActivity() {
    private val target by lazy {
        val asked = intent.getStringExtra(EXTRA_TARGET)?.let { Json.decodeFromString(CaptureTarget.serializer(), it) }
        if (asked != null && intent.getBooleanExtra(EXTRA_GOES_ON, false)) graph.capture.goOnFrom(asked) else asked
    }
    private val wasRefused by lazy { intent.getBooleanExtra(EXTRA_TAB, false) }
    private var asksForTab by mutableStateOf(false)

    /** The user has been to the settings, but the switch is still off. */
    private var cameBackWithout by mutableStateOf(false)
    private var isInSettings = false
    private var soundAnswer: CompletableDeferred<SoundAnswer>? = null
    private var tabWatch: AppOpsManager.OnOpChangedListener? = null

    private val askForNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { next() }
    private val askForSound = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        soundAnswer?.complete(if (granted) SoundAnswer.Allowed else SoundAnswer.Refused)
        finish()
    }
    private val askForScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val consent = result.data
        val target = target
        if (result.resultCode == Activity.RESULT_OK && consent != null && target != null) {
            graph.capture.aimAt(target)
            CaptureService.begin(this, consent)
            leave(target)
        } else {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (intent.action == FIND_TAB) {
            graph.capture.running?.findTab()
            return finish()
        }
        setContent {
            val settings by graph.settings.state.collectAsStateWithLifecycle()
            SidebookTheme(settings.theme.colors()) {
                if (asksForTab) {
                    AccessDialog(AccessSwitch.Tab, cameBackWithout, onOpenSettings = ::openTabSettings, onOpenApp = ::openAppSettings, onCancel = ::finish)
                }
            }
        }
        if (asksForSound) soundAnswer = graph.capture.soundAnswer
        if (savedInstanceState != null) {
            asksForTab = savedInstanceState.getBoolean(EXTRA_TAB)
            return
        }
        when {
            !asksForSound -> next()
            // Nobody waits for the answer any more: the clip has begun without sound.
            soundAnswer == null -> finish()
            else -> askForSound.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private val asksForSound get() = intent.action == SOUND

    override fun onStart() {
        super.onStart()
        graph.capture.questionIsSeen()
    }

    override fun onStop() {
        super.onStop()
        // Android's own question lies above this without stopping it. So the user has left, and would not find the way back.
        if (asksForSound && !isChangingConfigurations) finishAndRemoveTask()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(EXTRA_TAB, asksForTab)
    }

    override fun onResume() {
        super.onResume()
        if (!asksForTab) return
        if (Access.canShowTab(this)) next() else if (isInSettings) cameBackWithout = true
        isInSettings = false
    }

    private fun next() {
        val target = target
        when {
            target == null -> finish()
            if (wasRefused) !Access.canShowTab(this) else Access.mustAskForTab(this) -> asksForTab = true
            shouldAskForNotifications() -> {
                asksForTab = false
                graph.settings.update { it.copy(hintsSeen = it.hintsSeen + NOTIFICATIONS) }
                askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            graph.capture.isSharing.value -> {
                graph.capture.aimAt(target)
                leave(target)
            }
            else -> {
                asksForTab = false
                askForScreen.launch(screenRequest())
            }
        }
    }

    /** The notification has "Stop" and brings back a lost tab. Capturing works without it, so this is asked once. */
    private fun shouldAskForNotifications() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        NOTIFICATIONS !in graph.settings.value.hintsSeen &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    private fun screenRequest(): Intent {
        val manager = getSystemService(MediaProjectionManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Sharing a single app would not work: the tab and the page are never part of it.
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
    }

    private fun openTabSettings() {
        isInSettings = true
        comeBackWhenAllowed()
        tryToOpen(Access.tabSettings(this))
    }

    private fun openAppSettings() {
        isInSettings = true
        tryToOpen(Access.appSettings(this))
    }

    /** The settings do not close by themselves when the switch is turned on. */
    private fun comeBackWhenAllowed() {
        if (tabWatch != null) return
        val listener = AppOpsManager.OnOpChangedListener { _, _ ->
            runOnUiThread {
                if (Access.canShowTab(this) && !isFinishing) {
                    startActivity(Intent(this, CaptureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            }
        }
        tabWatch = listener
        getSystemService(AppOpsManager::class.java).startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, listener)
    }

    override fun onDestroy() {
        tabWatch?.let { getSystemService(AppOpsManager::class.java).stopWatchingMode(it) }
        // Does nothing when there was an answer.
        if (isFinishing) soundAnswer?.complete(SoundAnswer.Left)
        super.onDestroy()
    }

    /** Makes room for the video, and opens it if it is known. On a divided screen it is there already. */
    private fun leave(target: CaptureTarget) {
        if (intent.getBooleanExtra(EXTRA_FROM_APP, false) && !isInMultiWindowMode) {
            if (!openVideo(target)) moveTaskToBack(true)
            // The tab does not wait until Android has put the app away.
            graph.capture.appIs(AppPlace.Hidden)
        }
        finish()
    }

    /** Only with a link. Without one, the video is most likely the app that was open before. */
    private fun openVideo(target: CaptureTarget): Boolean {
        val into = target as? CaptureTarget.Into ?: return false
        val lesson = graph.notes.lesson(into.lessonId) ?: return false
        val last = lesson.pages.lastOrNull { it.moment?.positionMs != null || it.moment?.url != null }?.moment
        if (lesson.source?.url == null && last?.url == null) return false
        // When the lesson has notes and takes those on every video, nobody knows which one is next.
        if (!graph.settings.value.lessonPerVideo && lesson.pages.any { !it.isUntouched }) return false
        if (!VideoLinks.open(this, lesson.source, last)) return false
        // What is captured now is about the video that was opened here.
        if (last?.url != null) graph.capture.aimAt(into.copy(video = VideoSource(last.url, last.video)))
        return true
    }

    companion object {
        private const val SOUND = "sound"
        private const val FIND_TAB = "find the tab"
        private const val EXTRA_TARGET = "target"
        private const val EXTRA_FROM_APP = "from app"
        private const val EXTRA_TAB = "asks for tab"
        private const val EXTRA_GOES_ON = "goes on"
        private const val NOTIFICATIONS = "notifications"

        /** Without what may still lie there from the last time. */
        private const val ON_ITS_OWN = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK

        /** [fromApp]: started from a screen of the app, which then has to make room for the video. */
        fun start(context: Context, target: CaptureTarget, fromApp: Boolean = false): Intent =
            Intent(context, CaptureActivity::class.java)
                .putExtra(EXTRA_TARGET, Json.encodeToString(CaptureTarget.serializer(), target))
                .putExtra(EXTRA_FROM_APP, fromApp)
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

        /** The same from the tab or a notification, while another app is in front. */
        internal fun startFromOutside(context: Context, target: CaptureTarget): Intent = start(context, target).addFlags(ON_ITS_OWN)

        /** For the notification that takes the place of the tab: goes on where the last capture went. */
        internal fun goOn(context: Context, target: CaptureTarget): Intent = startFromOutside(context, target).putExtra(EXTRA_GOES_ON, true)

        /** When Android did not let the tab appear, although the screen was shared. */
        internal fun askForTab(context: Context, target: CaptureTarget): Intent = startFromOutside(context, target).putExtra(EXTRA_TAB, true)

        internal fun askForSound(context: Context): Intent = unseen(context, SOUND)

        /** The tab lies behind the open notifications, and Android only closes those for an activity. */
        internal fun findTab(context: Context): Intent = unseen(context, FIND_TAB)

        private fun unseen(context: Context, action: String): Intent =
            Intent(context, CaptureActivity::class.java)
                .setAction(action)
                .addFlags(ON_ITS_OWN or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}
