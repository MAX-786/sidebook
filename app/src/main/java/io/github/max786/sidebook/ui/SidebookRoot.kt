package io.github.max786.sidebook.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.lifecycle.withResumed
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.export.Format
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.clip.ClipScreen
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.Notice
import io.github.max786.sidebook.ui.kit.NoticeHost
import io.github.max786.sidebook.ui.kit.ignoreHandWhilePenWrites
import io.github.max786.sidebook.ui.lesson.LessonScreen
import io.github.max786.sidebook.ui.lesson.PageRef
import io.github.max786.sidebook.ui.lesson.PageSource
import io.github.max786.sidebook.ui.library.LibraryActions
import io.github.max786.sidebook.ui.library.LibraryScreen
import io.github.max786.sidebook.ui.settings.DeletedScreen
import io.github.max786.sidebook.ui.settings.LicencesScreen
import io.github.max786.sidebook.ui.settings.SettingsScreen
import io.github.max786.sidebook.ui.share.ImportDialog
import io.github.max786.sidebook.ui.share.ShareDialog
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.SidebookTheme
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.WindowLook
import io.github.max786.sidebook.ui.theme.colors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.time.LocalDate

private val stackSaver = listSaver<SnapshotStateList<Destination>, String>(
    save = { stack -> stack.map { Json.encodeToString(Destination.serializer(), it) } },
    restore = { saved -> saved.map { Json.decodeFromString(Destination.serializer(), it) }.toMutableStateList() },
)

/** Android's list of recent files leaves out types it does not know, so the choice starts where files from others end up. */
private object OpenFromDownloads : ActivityResultContracts.OpenDocument() {
    private val downloads = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")

    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads)
}

/** What only the activity can do. */
interface AppHost {
    fun startCapture(target: CaptureTarget)

    fun stopCapture()

    /** Makes room for the video and lets it play on. False when this app stays, because the video is beside it. */
    fun returnToVideo(): Boolean
}

@Composable
fun SidebookRoot(host: AppHost) {
    val graph = LocalContext.current.graph
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val colors = settings.theme.colors()
    WindowLook(settings.theme, colors)
    SidebookTheme(colors) {
        val notices = graph.notices
        // What can be undone belongs to the screens of this window.
        DisposableEffect(notices) {
            val window = Any()
            notices.window = window
            // "OK" does nothing. It belongs to words that must be read, for example that a backup failed.
            onDispose { if (notices.window === window && notices.current?.action !in listOf(null, "OK")) notices.current = null }
        }
        CompositionLocalProvider(LocalNotices provides notices) {
            // Here, and not in the screens, because messages have buttons, too.
            Box(Modifier.fillMaxSize().background(Theme.colors.desk).ignoreHandWhilePenWrites()) {
                Screens(host)
                NoticeHost(notices, Modifier.align(Alignment.BottomCenter))
                if (notices.busy != null) NothingToTouch()
            }
            val saveFailed by graph.notes.saveFailed.collectAsStateWithLifecycle()
            val isBackingUp by graph.outbox.isBackingUp.collectAsStateWithLifecycle()
            LaunchedEffect(saveFailed, isBackingUp, notices.busy) {
                // Most of the time it is over before anybody could read about it.
                if (notices.busy != null) delay(400)
                notices.standing = notices.busy ?: when {
                    saveFailed -> "Your notes cannot be saved. The storage may be full."
                    isBackingUp -> "Saving the backup"
                    else -> null
                }
            }
        }
    }
}

/** Lies over everything else while something must not be disturbed. */
@Composable
private fun NothingToTouch() {
    BackHandler { }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        },
    )
}

@Composable
private fun Screens(host: AppHost) {
    val graph = LocalContext.current.graph
    val notices = LocalNotices.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val stack = rememberSaveable(saver = stackSaver) { mutableStateListOf(LibraryDestination) }
    var document by rememberSaveable { mutableStateOf<Uri?>(null) }
    /** Goes up with every file that was added. */
    var added by rememberSaveable { mutableIntStateOf(0) }
    /** A name, followed by the lessons that are being shared under it. */
    var sharing by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val shareLesson: (String) -> Unit = { id -> sharing = listOf(graph.notes.lesson(id)?.title.orEmpty(), id) }
    val captureTarget by graph.capture.target.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    fun open(destination: Destination) {
        if (stack.lastOrNull() != destination) stack += destination
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    /** A screen that is still on its way out must not close the next one, for example when its lesson is gone. */
    fun backFrom(place: Destination): () -> Unit = { if (stack.lastOrNull() == place) back() }
    // While pages move, something else can have been opened, for example a capture.
    val followPages: (String, String, String?, Boolean) -> Unit = { fromId, toId, pageId, writing ->
        val place = stack.lastOrNull() as? LessonDestination
        if (place?.lessonId == fromId) stack[stack.lastIndex] = place.copy(lessonId = toId, pageId = pageId, write = place.write || writing)
    }
    /** The video is in front again, but Android has not put this app away yet. */
    var wentBack by remember { mutableStateOf(false) }
    /** Goes up with everything that is opened from outside. */
    var arrived by remember { mutableIntStateOf(0) }
    DisposableEffect(graph) {
        var said: Notice? = null
        val receiver = { arrival: Arrival ->
            wentBack = false
            // A page that arrives is there to be written on, so no dialog may lie over it.
            sharing = null
            document = (arrival as? Arrival.Document)?.uri
            val places = (arrival as? Arrival.Places)?.destinations.orEmpty()
            val isOpen = arrival is Arrival.Places && stack.drop(1) == places
            if (!isOpen) {
                // Replaces what was open, with the library behind it.
                stack.clear()
                stack += LibraryDestination
                stack += places
                arrived++
                // The words about the capture before can still wait for somebody to read them.
                said?.let(notices::takeBack)
                said = (arrival as? Arrival.Places)?.words?.let { notices.show(it) }
            }
        }
        graph.arrivals.receive(receiver)
        onDispose { graph.arrivals.stopReceiving(receiver) }
    }
    /** Leaves the page to read, with nothing left over from the capture. */
    fun endCapture() {
        stack.removeAll { it is ClipDestination && it.fromCapture }
        for (i in stack.indices) (stack[i] as? LessonDestination)?.takeIf { it.fromCapture }?.let { stack[i] = it.copy(write = false, fromCapture = false) }
    }
    // Only while there is a tab to go back to.
    val returnToVideo: (() -> Unit)? = if (captureTarget == null) null else ({
        if (host.returnToVideo()) wentBack = true else if (stack.lastOrNull() is ClipDestination) endCapture()
    })
    // Once the page is out of sight, or when it is wanted again before that.
    val tidyUp = {
        if (wentBack) endCapture()
        wentBack = false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { tidyUp() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        tidyUp()
        graph.newVersions.look()
        graph.supportAsk.look()
    }
    val openLesson: (String, String?) -> Unit = { lessonId, pageId -> stack[stack.lastIndex] = LessonDestination(lessonId, pageId) }
    val openClip: (PageRef, Clip, Boolean) -> Unit = { ref, clip, notesHidden ->
        open(ClipDestination(ref.lessonId, ref.id, clip.id, notesHidden = notesHidden))
    }
    val capture: (String) -> Unit = { lessonId -> host.startCapture(CaptureTarget.Into(lessonId)) }
    val pickDocument = rememberLauncherForActivityResult(OpenFromDownloads) { if (it != null) document = it }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Format.Sidebook.mime)) { uri ->
        // It can take minutes, and goes on when this window is closed or made anew.
        if (uri != null) graph.scope.launch {
            if (graph.outbox.backUp(uri)) notices.show("Backup saved")
            else notices.show("The backup could not be saved there", "OK", forMs = 60_000)
        }
    }
    // Messengers and file managers do not know this kind of file, so nothing can be filtered out.
    val import = { pickDocument.launch(arrayOf("*/*")) }
    val shareClip: (File, String) -> Unit = { file, title ->
        scope.launch {
            try {
                val copy = graph.outbox.copy(file, title)
                // Android lets nothing open while another app is in front.
                lifecycle.withResumed { if (!graph.outbox.send(graph.app, copy, "video/mp4")) notices.show("No app on this device takes files") }
            } catch (failure: IOException) {
                Log.w("Sidebook", "Could not share a clip", failure)
                notices.show("The clip could not be shared. The storage may be full.")
            }
        }
    }
    val enter = if (reducedMotion) EnterTransition.None else fadeIn(tween(180))
    val exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(120))
    val entries = rememberDecoratedNavEntries(
        backStack = stack,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        entryProvider = entryProvider {
            entry<LibraryDestination> {
                LibraryScreen(
                    capturing = captureTarget != null,
                    actions = LibraryActions(
                        onOpenLesson = { lessonId, pageId, write -> open(LessonDestination(lessonId, pageId, write)) },
                        onPractice = { notebookId, sectionId -> open(PracticeDestination(notebookId, sectionId)) },
                        onStartCapture = host::startCapture,
                        onStopCapture = host::stopCapture,
                        onShare = { name, lessonIds -> sharing = listOf(name) + lessonIds },
                        onImport = import,
                        onSettings = { open(SettingsDestination) },
                        onDeleted = { open(DeletedDestination) },
                    ),
                    added = added,
                )
            }
            entry<LessonDestination> { place ->
                LessonScreen(
                    source = PageSource.OfLesson(place.lessonId),
                    pageId = place.pageId,
                    write = place.write,
                    onBack = backFrom(place),
                    onOpenClip = openClip,
                    onShare = shareLesson,
                    onOpenLesson = openLesson,
                    onFollowPages = followPages,
                    onCapture = capture,
                    onReturnToVideo = returnToVideo.takeIf { place.fromCapture },
                )
            }
            entry<PracticeDestination> { place ->
                LessonScreen(
                    source = PageSource.Practice(place.notebookId, place.sectionId),
                    pageId = null,
                    write = false,
                    onBack = ::back,
                    onOpenClip = openClip,
                    onShare = shareLesson,
                    onOpenLesson = openLesson,
                    onFollowPages = followPages,
                    onCapture = capture,
                )
            }
            entry<ClipDestination> { place ->
                ClipScreen(
                    lessonId = place.lessonId,
                    pageId = place.pageId,
                    clipId = place.clipId,
                    onBack = ::back,
                    onShareClip = shareClip,
                    notesHidden = place.notesHidden,
                    onReturnToVideo = returnToVideo.takeIf { place.fromCapture },
                )
            }
            entry<SettingsDestination> {
                SettingsScreen(
                    onBack = ::back,
                    onLicences = { open(LicencesDestination) },
                    onDeleted = { open(DeletedDestination) },
                    onImport = import,
                    onBackup = { saveBackup.launch("Sidebook backup ${LocalDate.now()}.${Format.Sidebook.extension}") },
                )
            }
            entry<DeletedDestination> { DeletedScreen(onBack = ::back) }
            entry<LicencesDestination> { LicencesScreen(onBack = ::back) }
        },
    )
    // What comes from outside is there at once. On the way to it, what was open before would show up again.
    key(arrived) {
        NavDisplay(
            entries = entries,
            transitionSpec = { enter togetherWith exit },
            popTransitionSpec = { enter togetherWith exit },
            predictivePopTransitionSpec = { enter togetherWith exit },
            onBack = ::back,
        )
    }

    document?.let { uri ->
        // The same file can be opened once more, for example after some storage was freed. Then it is read again.
        key(arrived) {
            ImportDialog(
                uri,
                onDismiss = { document = null },
                onAdded = { notebookId ->
                    document = null
                    added++
                    if (notebookId != null) graph.settings.update { it.copy(lastNotebookId = notebookId) }
                    while (stack.size > 1) stack.removeAt(stack.lastIndex)
                },
            )
        }
    }
    sharing?.let { shared ->
        val library by graph.notes.library.collectAsStateWithLifecycle()
        val lessons = remember(library, shared) { shared.drop(1).mapNotNull(library::lesson) }
        if (lessons.isNotEmpty()) ShareDialog(shared.first(), lessons, onDismiss = { sharing = null })
    }
    // Never in the way of a lesson: only in the library, and not while something else is going on.
    val newVersion by graph.newVersions.offer.collectAsStateWithLifecycle()
    val isIdle = stack.lastOrNull() == LibraryDestination && document == null && sharing == null && captureTarget == null
    val asksForSupport by graph.supportAsk.isDue.collectAsStateWithLifecycle()
    val version = newVersion
    if (isIdle && version != null) {
        NewVersionDialog(version) {
            graph.newVersions.answered()
            graph.supportAsk.putOff()
        }
    } else if (isIdle && asksForSupport) {
        SupportDialog(graph.supportAsk)
    }
}
