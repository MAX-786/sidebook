package io.github.max786.sidebook.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.max786.sidebook.capture.Access
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.Notices
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.overlay.tryToOpen
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.update.NewVersion
import io.github.max786.sidebook.update.Origin

/** The places on the web that the app leads to. */
object Links {
    private const val AUTHOR = "https://github.com/MAX-786"
    private const val REPOSITORY = "$AUTHOR/sidebook"

    /** Ways to help that cost nothing. The app from Google Play opens it, so there must be no link to give money on it. */
    private const val HELP = "$REPOSITORY/blob/main/SUPPORT.md"

    /** Google Play lets no app lead to a payment that is not its own. */
    val SUPPORT = if (Origin.IS_PLAY) HELP else "https://github.com/sponsors/MAX-786"

    /** Who made this. The profile has a button to sponsor, so the app from Google Play opens the other page. */
    val MAKER = if (Origin.IS_PLAY) HELP else AUTHOR

    const val PRIVACY = "$REPOSITORY/blob/main/PRIVACY.md"

    /** Explains the full version and how to install it. */
    const val FULL_VERSION = "$REPOSITORY#the-full-version"
    const val DOWNLOAD = "$REPOSITORY/releases/latest/download/sidebook.apk"
    const val PLAY = "https://play.google.com/store/apps/details?id=io.github.max786.sidebook"
}

/** Opens a page in the browser, or shows its address when there is none. */
fun Context.openLink(link: String, notices: Notices) {
    if (!tryToOpen(Intent(Intent.ACTION_VIEW, link.toUri()))) notices.show(link)
}

@Composable
fun NewVersionDialog(version: NewVersion, onDone: () -> Unit) {
    val context = LocalContext.current
    val notices = LocalNotices.current
    fun open(link: String) {
        onDone()
        context.openLink(link, notices)
    }
    val isFull = Access.hasVideoSwitch(context)
    SbDialog(
        title = "A new version is ready",
        onDismiss = onDone,
        actions = {
            SbButton("Later", onDone, kind = ButtonKind.Quiet)
            if (Origin.IS_PLAY) SbButton("Update", { open(Links.PLAY) })
            else {
                if (version.isOnPlay) SbButton("Google Play", { open(Links.PLAY) }, kind = ButtonKind.Quiet)
                SbButton("GitHub", { open(if (isFull) Links.FULL_VERSION else Links.DOWNLOAD) })
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (version.versionName != null) Text("Sidebook ${version.versionName}", style = Type.label)
            for (sentence in version.news) Text(sentence, style = Type.body, color = Theme.colors.inkSoft)
            Text("It is installed over this one, and your notes stay where they are.", style = Type.body, color = Theme.colors.inkSoft)
            if (!Origin.IS_PLAY && version.isOnPlay && isFull) {
                Text("The one from Google Play cannot find your place in the video.", style = Type.body, color = Theme.colors.inkSoft)
            }
        }
    }
}
