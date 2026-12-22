package io.github.max786.sidebook.ui.overlay

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.max786.sidebook.capture.Access
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.library.drawVideo
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

/** The two switches that only the user can turn on, on pages of Android's settings. */
enum class AccessSwitch(val isOn: (Context) -> Boolean, val page: (Context) -> Intent) {
    /** The tab over other apps. Capturing needs it. */
    Tab(Access::canShowTab, Access::tabSettings),

    /** Name and time of the playing video. */
    Video(Access::canFindVideo, Access::videoSettings),
}

/** Explains a switch before Android shows its settings, and helps when it cannot be turned on. */
@Composable
fun AccessDialog(switch: AccessSwitch, cameBackWithout: Boolean, onOpenSettings: () -> Unit, onOpenApp: () -> Unit, onCancel: () -> Unit) {
    val help = cameBackWithout && Access.canBeRestricted
    SbDialog(
        title = when {
            help -> "Is the switch greyed out?"
            switch == AccessSwitch.Tab -> "Let the tab appear over your video"
            else -> "Let Sidebook find your place in the video"
        },
        onDismiss = onCancel,
        actions = {
            if (help) {
                SbButton("Open app info", onOpenApp, kind = ButtonKind.Quiet)
                SbButton("Try again", onOpenSettings)
            } else {
                SbButton("Not now", onCancel, kind = ButtonKind.Quiet)
                SbButton("Open settings", onOpenSettings)
            }
        },
    ) {
        val text: @Composable (String) -> Unit = { Text(it, style = Type.body, color = Theme.colors.inkSoft) }
        when {
            help -> text(
                "Android blocks this switch for apps that do not come from a store. To unlock it once:\n\n" +
                    "1. Tap the grey switch, so that Android says it is restricted.\n" +
                    "2. Open the app info, tap the three dots at the top and choose \"Allow restricted settings\". " +
                    "On some devices it is at the bottom of that page.\n" +
                    "3. Try again and turn on the switch.",
            )
            switch == AccessSwitch.Tab -> {
                Canvas(Modifier.padding(bottom = 18.dp).width(230.dp).height(144.dp)) { drawVideo(tab = true, touched = false) }
                text(
                    "Sidebook puts a small tab at the edge of the screen. One tap on it captures the moment.\n\n" +
                        "In the settings, turn on the switch. If there is a list of apps, find Sidebook in it first. You only do this once.",
                )
            }
            else -> text(
                "Every page then shows the time in the video, and one tap brings you back to the video. To get to the very second later on, too, " +
                    "share a YouTube video with Sidebook once. All notes on a video go to one lesson with its name, and a clip can start 10 seconds back.\n\n" +
                    "Android calls this notification access and warns that Sidebook could read your notifications. It does not. " +
                    "It only asks the player for the name and the time of the video.",
            )
        }
    }
}

/** The whole way for screens of the app: explain, open the settings, and see what came of it. */
@Composable
fun AskForAccess(switch: AccessSwitch, onClose: () -> Unit) {
    val context = LocalContext.current
    val notices = LocalNotices.current
    var isAway by rememberSaveable { mutableStateOf(false) }
    var cameBackWithout by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (switch.isOn(context)) onClose() else if (isAway) cameBackWithout = true
        isAway = false
    }
    fun open(page: Intent) {
        isAway = true
        if (context.tryToOpen(page)) return
        notices.show("Open Android's settings and look for Sidebook under apps")
        onClose()
    }
    AccessDialog(
        switch, cameBackWithout,
        onOpenSettings = { open(switch.page(context)) },
        onOpenApp = { open(Access.appSettings(context)) },
        onCancel = onClose,
    )
}

/** Returns false when nothing can show this. Some makers leave out a page of the settings. */
fun Context.tryToOpen(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}
