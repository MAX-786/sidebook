package io.github.max786.sidebook.ui.settings

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.BuildConfig
import io.github.max786.sidebook.R
import io.github.max786.sidebook.capture.Access
import io.github.max786.sidebook.capture.CaptureTile
import io.github.max786.sidebook.data.AfterCapture
import io.github.max786.sidebook.data.CaptureLayout
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.OneLesson
import io.github.max786.sidebook.data.PageFlow
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.TapAction
import io.github.max786.sidebook.data.ThemeChoice
import io.github.max786.sidebook.data.oneLesson
import io.github.max786.sidebook.data.placeOf
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ui.Links
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.SbSlider
import io.github.max786.sidebook.ui.kit.Segmented
import io.github.max786.sidebook.ui.kit.SwitchRow
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.lesson.PaperPicker
import io.github.max786.sidebook.ui.library.CapturePlaceDialog
import io.github.max786.sidebook.ui.openLink
import io.github.max786.sidebook.ui.overlay.AccessSwitch
import io.github.max786.sidebook.ui.overlay.AskForAccess
import io.github.max786.sidebook.ui.overlay.tabShape
import io.github.max786.sidebook.ui.overlay.tryToOpen
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.update.Origin

@Composable
fun SettingsScreen(onBack: () -> Unit, onLicences: () -> Unit, onDeleted: () -> Unit, onImport: () -> Unit, onBackup: () -> Unit) {
    val context = LocalContext.current
    val store = context.graph.settings
    val settings by store.state.collectAsStateWithLifecycle()
    val library by context.graph.notes.library.collectAsStateWithLifecycle()
    fun set(change: (Settings) -> Settings) = store.update(change)
    val colors = Theme.colors
    var choosesPlace by rememberSaveable { mutableStateOf(false) }
    if (choosesPlace) CapturePlaceDialog(library) { choosesPlace = false }

    Column(
        Modifier.fillMaxSize().background(colors.sheet)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SbIconButton(Icons.Back, "Back", onBack)
            Text("Settings", style = Type.title, modifier = Modifier.padding(start = 6.dp).semantics { heading() })
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 40.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(38.dp),
        ) {
            Section("Capturing") {
                ActionRow("Captures go to", placeInWords(settings.oneLesson(library), library, isOn(AccessSwitch.Video)), "Change", isDone = true) { choosesPlace = true }
                Choice("A tap on the tab takes") {
                    Segmented(TapAction.entries, settings.tap, { tap -> set { it.copy(tap = tap) } }, { if (it == TapAction.Area) "My area" else "The whole screen" })
                }
                Choice("Then") {
                    Segmented(
                        AfterCapture.entries, settings.afterCapture, { after -> set { it.copy(afterCapture = after) } },
                        { if (it == AfterCapture.OpenPage) "Open the page to write" else "Keep watching" },
                    )
                }
                val pairs = if (settings.flow == PageFlow.Sideways) ", and on a tablet held sideways two of them lie side by side" else ""
                Choice("Where the picture goes", "With room below it, pages are upright$pairs.") {
                    LayoutPicker(settings.layout) { layout -> set { it.copy(layout = layout) } }
                }
                Choice("Paper") { PaperPicker(settings.paper, { paper -> set { it.copy(paper = paper) } }) }
                SwitchRow(
                    "Pause the video while I write", settings.pauseVideo, { on -> set { it.copy(pauseVideo = on) } },
                    detail = "It plays on when you tap Done",
                )
                val capture = context.graph.capture
                val isSoundRefused = onResume(settings.hintsSeen) { capture.isSoundRefused(context) }
                SwitchRow(
                    "Record clips with sound", settings.clipSound && !isSoundRefused,
                    { on ->
                        set { it.copy(clipSound = on) }
                        if (on) capture.askAgainForSound()
                    },
                    detail = if (isSoundRefused) "Off, because Sidebook may not use the microphone" else null,
                )
                Choice("Longest clip") {
                    Segmented(listOf(30, 60, 120, 300), settings.clipSeconds, { s -> set { it.copy(clipSeconds = s) } }, { if (it < 60) "$it s" else "${it / 60} min" })
                }
            }
            Section("The tab at the edge", "Tap it to capture. Hold it for a clip, for a part of the screen, or to stop.") {
                Choice("How visible it is") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        SbSlider(settings.tabOpacity, { value -> set { it.copy(tabOpacity = value) } }, 0.12f..1f, "How visible the tab is", Modifier.weight(1f))
                        TabSample(settings.tabOpacity, settings.tabOnRight)
                    }
                }
                Choice("Side") {
                    Segmented(listOf(false, true), settings.tabOnRight, { right -> set { it.copy(tabOnRight = right) } }, { if (it) "Right" else "Left" })
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) QuickButton()
            }
            Section("Writing") {
                Choice("Pages", "Scroll through all of them, or turn them one by one.") {
                    Segmented(
                        PageFlow.entries, settings.flow, { flow -> set { it.copy(flow = flow) } },
                        { if (it == PageFlow.Down) "Scroll down" else "Turn sideways" },
                    )
                }
                SwitchRow(
                    "Draw with a finger", settings.drawWithFinger, { on -> set { it.copy(fingerDraws = on) } },
                    detail = "A pen always writes. When this is off, fingers only move and zoom pages.",
                )
            }
            AccessSection()
            Section("Appearance") {
                Segmented(
                    ThemeChoice.entries, settings.theme, { theme -> set { it.copy(theme = theme) } },
                    { if (it == ThemeChoice.System) "Same as the device" else it.name },
                )
            }
            Section("Your notes") {
                Text(
                    "Everything stays on this device. Sidebook has no account and no server, so a backup is a file that you keep somewhere else.",
                    style = Type.body,
                    color = colors.inkSoft,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SbButton("Save a backup", onBackup, kind = ButtonKind.Quiet, icon = Icons.Share, enabled = library.lessons.isNotEmpty())
                    SbButton("Open a file", onImport, kind = ButtonKind.Quiet, icon = Icons.Import)
                }
                ActionRow(
                    "Recently deleted",
                    "Lessons and pages can be put back for ${NotesRepository.KEEP_DELETED_DAYS} days",
                    "Show",
                    isDone = true,
                    onDeleted,
                )
            }
            Section("New versions") {
                SwitchRow(
                    "Tell me about new versions", settings.tellsNewVersions, { on -> set { it.copy(tellsNewVersions = on) } },
                    detail = "Looks once a day, in a small file on GitHub. Nothing about you or your notes is sent.",
                )
            }
            About(onLicences)
        }
    }
}

@Composable
private fun About(onLicences: () -> Unit) {
    val context = LocalContext.current
    val notices = LocalNotices.current
    val soft = Theme.colors.inkSoft
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SbButton("Support Sidebook", { context.openLink(Links.SUPPORT, notices) }, kind = ButtonKind.Quiet, icon = Icons.Heart)
            SbButton("Privacy", { context.openLink(Links.PRIVACY, notices) }, kind = ButtonKind.Quiet)
            SbButton("Licences", onLicences, kind = ButtonKind.Quiet)
        }
        val credit = buildAnnotatedString {
            append("Made with love by ")
            withStyle(SpanStyle(color = Theme.colors.ink, textDecoration = TextDecoration.Underline)) { append("MAX-786") }
        }
        Box(
            Modifier.pressable(RoundedCornerShape(12.dp), label = "Open on GitHub") { context.openLink(Links.AUTHOR, notices) }
                .heightIn(min = 48.dp).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) { Text(credit, style = Type.body, color = soft) }
        Text("Sidebook ${BuildConfig.VERSION_NAME}, free for personal use", style = Type.meta, color = soft)
    }
}

private fun placeInWords(one: OneLesson?, library: Library, findsVideo: Boolean): String {
    if (one != null) {
        val name = one.lesson?.let { "${it.title}, ${library.placeOf(it)}" } ?: "A new lesson, which begins with the next capture"
        return "$name. Everything goes there, whatever video plays."
    }
    val auto = "Auto: every video gets a lesson of its own."
    return if (findsVideo) auto else "$auto Sidebook asks when you start. For the next video, hold the tab and tap Start a new lesson."
}

@Composable
private fun Section(title: String, detail: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.widthIn(max = 620.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = Type.title, modifier = Modifier.semantics { heading() })
            if (detail != null) Text(detail, style = Type.bodySoft, color = Theme.colors.inkSoft)
        }
        content()
    }
}

@Composable
private fun Choice(title: String, detail: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.label)
            if (detail != null) Text(detail, style = Type.bodySoft, color = Theme.colors.inkSoft)
        }
        content()
    }
}

/** Small drawings of a page with the picture beside, above, or on all of it. */
@Composable
private fun LayoutPicker(selected: CaptureLayout, onPick: (CaptureLayout) -> Unit) {
    val colors = Theme.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (layout in CaptureLayout.entries) {
            val name = when (layout) {
                CaptureLayout.NotesBeside -> "Room beside it"
                CaptureLayout.NotesBelow -> "Room below it"
                CaptureLayout.FullPage -> "Fills the page"
            }
            val shape = RoundedCornerShape(6.dp)
            Column(
                Modifier
                    .semantics { this.selected = layout == selected }
                    .pressable(RoundedCornerShape(12.dp), role = Role.RadioButton) { onPick(layout) }
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(Modifier.height(96.dp), contentAlignment = Alignment.Center) {
                    val (width, height, frame) = PageGeometry.captureLayout(layout, 16, 9)
                    Canvas(
                        Modifier
                            .size((width / 8.2f).dp, (height / 8.8f).dp)
                            .background(colors.paper, shape)
                            .border(if (layout == selected) 2.dp else 1.dp, if (layout == selected) colors.ink else colors.line, shape),
                    ) {
                        val scale = size.width / width
                        val picture = Rect(frame.x * scale, frame.y * scale, frame.right * scale, frame.bottom * scale)
                        drawRect(Color(0xFF55606B), picture.topLeft, picture.size)
                        if (layout == CaptureLayout.FullPage) return@Canvas
                        val step = 9.dp.toPx()
                        var y = step
                        while (y < size.height - 4.dp.toPx()) {
                            val from = if (y < picture.bottom + 3.dp.toPx() && layout == CaptureLayout.NotesBelow) size.width
                            else if (y < picture.bottom + 3.dp.toPx()) picture.right + 4.dp.toPx() else 5.dp.toPx()
                            if (from < size.width) drawLine(Color(0xFFB9C3CE), Offset(from, y), Offset(size.width - 5.dp.toPx(), y), 1.dp.toPx())
                            y += step
                        }
                    }
                }
                Text(name, style = Type.meta, color = if (layout == selected) colors.ink else colors.inkSoft)
            }
        }
    }
}

/** The tab as it will look over a video. */
@Composable
private fun TabSample(opacity: Float, onRight: Boolean) {
    Box(Modifier.size(112.dp, 68.dp).background(Color(0xFF20252A), RoundedCornerShape(10.dp))) {
        Box(
            Modifier
                .align(if (onRight) Alignment.CenterEnd else Alignment.CenterStart)
                .alpha(opacity)
                .size(16.dp, 46.dp)
                .background(Theme.colors.signal, tabShape(onRight)),
        )
    }
}

/** Offers to put the switch for capturing among the ones that are pulled down from the top of the screen. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun QuickButton() {
    val context = LocalContext.current
    val graph = context.graph
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val name = stringResource(R.string.capture_tile)
    ActionRow(
        "Start from the quick settings",
        "Adds \"$name\" to the buttons at the top of the screen, to start and stop without leaving the video",
        if (settings.tileAdded) "Added" else "Add",
        isDone = settings.tileAdded,
    ) {
        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(context, CaptureTile::class.java),
            name,
            Icon.createWithResource(context, R.drawable.ic_notification),
            context.mainExecutor,
        ) { result ->
            val isAdded = result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            graph.settings.update { it.copy(tileAdded = isAdded) }
        }
    }
}

/** The present state of a switch in Android's settings. It may have changed whenever the user comes back. */
@Composable
private fun isOn(switch: AccessSwitch): Boolean {
    val context = LocalContext.current
    return onResume { switch.isOn(context) }
}

/** What Android allows can change while its own settings are in front. */
@Composable
private fun onResume(vararg keys: Any?, look: () -> Boolean): Boolean {
    var answer by remember(*keys) { mutableStateOf(look()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { answer = look() }
    return answer
}

/** What Android has to allow, with its present state. */
@Composable
private fun AccessSection() {
    val context = LocalContext.current
    val capture = context.graph.capture
    val isSharing by capture.isSharing.collectAsStateWithLifecycle()
    // While Android lends the tab, it looks as if it were allowed for good.
    val canShowTab = onResume(isSharing) { AccessSwitch.Tab.isOn(context) }
    val canFindVideo = isOn(AccessSwitch.Video)
    var asksFor by rememberSaveable { mutableStateOf<AccessSwitch?>(null) }
    asksFor?.let { switch -> AskForAccess(switch) { asksFor = null } }
    fun change(switch: AccessSwitch) {
        // What is on already needs no explanation, only the way to turn it off.
        if (switch.isOn(context)) context.tryToOpen(switch.page(context)) else asksFor = switch
    }
    Section("Permissions") {
        if (isSharing && capture.isTabLent) {
            ActionRow(
                "Keep the tab after a break",
                "Android lets the tab appear only for as long as it shares the screen. To allow it for good, stop capturing first.",
                "Stop",
                isDone = true,
            ) { capture.stop() }
        } else {
            // Android 10 has no other way to allow it.
            val isNeeded = Access.mustAskForTab(context) || Build.VERSION.SDK_INT < Build.VERSION_CODES.R
            ActionRow(
                if (isNeeded) "Show the tab over other apps" else "Keep the tab after a break",
                if (isNeeded) "Needed to capture while a video plays"
                else "On newer versions of Android, locking the device ends the sharing of the screen, and the tab goes with it. When this is allowed the tab stays, and one tap goes on.",
                if (canShowTab) "Allowed" else "Allow",
                canShowTab,
            ) { change(AccessSwitch.Tab) }
        }
        val gains = "Notes the time in the video on each page, keeps all notes on a video in one lesson with its name, and lets a clip start 10 seconds back."
        if (remember { Access.hasVideoSwitch(context) }) {
            ActionRow(
                "Find my place in the video",
                "$gains Android calls this notification access. Sidebook does not read notifications.",
                if (canFindVideo) "Allowed" else "Allow",
                canFindVideo,
            ) { change(AccessSwitch.Video) }
        } else if (!Origin.IS_PLAY) {
            val notices = LocalNotices.current
            ActionRow(
                "Find my place in the video",
                "$gains Only the full version of Sidebook can do this. It is installed over this one, and your notes stay.",
                "Get it",
                isDone = true,
            ) { context.openLink(Links.FULL_VERSION, notices) }
        }
    }
}

@Composable
private fun ActionRow(title: String, detail: String, action: String, isDone: Boolean, onClick: () -> Unit) {
    // With large letters the button goes below, or the words would stand in a narrow column.
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).widthIn(min = 160.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.label)
            Text(detail, style = Type.bodySoft, color = Theme.colors.inkSoft)
        }
        SbButton(action, onClick, kind = if (isDone) ButtonKind.Quiet else ButtonKind.Primary)
    }
}
