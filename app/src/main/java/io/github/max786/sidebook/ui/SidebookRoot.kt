package io.github.max786.sidebook.ui

import android.net.Uri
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.export.Format
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.clip.ClipScreen
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.NoticeHost
import io.github.max786.sidebook.ui.kit.Notices
import io.github.max786.sidebook.ui.lesson.LessonScreen
import io.github.max786.sidebook.ui.lesson.PageSource
import io.github.max786.sidebook.ui.library.LibraryActions
import io.github.max786.sidebook.ui.library.LibraryScreen
import io.github.max786.sidebook.ui.settings.SettingsScreen
import io.github.max786.sidebook.ui.share.ImportDialog
import io.github.max786.sidebook.ui.share.ShareDialog
import io.github.max786.sidebook.ui.theme.DarkColors
import io.github.max786.sidebook.ui.theme.LightColors
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.SidebookTheme
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.isDark
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

private val stackSaver = listSaver<SnapshotStateList<Destination>, String>(
    save = { stack -> stack.map { Json.encodeToString(Destination.serializer(), it) } },
    restore = { saved -> saved.map { Json.decodeFromString(Destination.serializer(), it) }.toMutableStateList() },
)

/** Something that was opened from outside the app. */
sealed interface Arrival {
    data class Place(val destination: Destination) : Arrival

    data class Document(val uri: Uri) : Arrival
}

/** What only the activity can do. */
interface AppHost {
    fun startCapture(target: CaptureTarget)

    fun stopCapture()

    /** Goes back to the video app and lets the video play on. */
    fun returnToVideo()
}

@Composable
fun SidebookRoot(host: AppHost, arrivals: Flow<Arrival>) {
    val graph = LocalContext.current.graph
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    SidebookTheme(if (settings.theme.isDark()) DarkColors else LightColors) {
        val notices = remember { Notices() }
        CompositionLocalProvider(LocalNotices provides notices) {
            Box(Modifier.fillMaxSize().background(Theme.colors.desk)) {
                Screens(host, arrivals)
                NoticeHost(notices, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding())
            }
            val saveFailed by graph.notes.saveFailed.collectAsStateWithLifecycle()
            LaunchedEffect(saveFailed) {
                if (saveFailed) notices.show("Your notes cannot be saved. The storage may be full.")
            }
        }
    }
}

@Composable
private fun Screens(host: AppHost, arrivals: Flow<Arrival>) {
    val graph = LocalContext.current.graph
    val notices = LocalNotices.current
    val scope = rememberCoroutineScope()
    val stack = rememberSaveable(saver = stackSaver) { mutableStateListOf(LibraryDestination) }
    var document by rememberSaveable { mutableStateOf<Uri?>(null) }
    /** The lesson or the notebook that is being shared. */
    var sharing by rememberSaveable { mutableStateOf<String?>(null) }
    val reducedMotion = LocalReducedMotion.current
    fun open(destination: Destination) {
        if (stack.lastOrNull() != destination) stack += destination
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    LaunchedEffect(arrivals) {
        arrivals.collect { arrival ->
            // Something opened from outside replaces what was open, with the library behind it.
            stack.clear()
            stack += LibraryDestination
            when (arrival) {
                is Arrival.Place -> if (arrival.destination != LibraryDestination) stack += arrival.destination
                is Arrival.Document -> document = arrival.uri
            }
        }
    }
    val pickDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) document = it }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Format.Sidebook.mime)) { uri ->
        if (uri != null) scope.launch {
            notices.show("Saving the backup")
            notices.show(if (graph.outbox.backUp(uri)) "Backup saved" else "The backup could not be saved there")
        }
    }
    // Messengers and file managers do not know this kind of file, so nothing can be filtered out.
    val import = { pickDocument.launch(arrayOf("*/*")) }
    val shareClip: (File, String) -> Unit = { file, title -> scope.launch { graph.outbox.sendCopy(graph.app, file, title, "video/mp4") } }
    val enter = if (reducedMotion) EnterTransition.None else fadeIn(tween(180))
    val exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(120))
    NavDisplay(
        backStack = stack,
        onBack = ::back,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        transitionSpec = { enter togetherWith exit },
        popTransitionSpec = { enter togetherWith exit },
        predictivePopTransitionSpec = { enter togetherWith exit },
        entryProvider = entryProvider {
            entry<LibraryDestination> {
                LibraryScreen(
                    capturing = false,
                    actions = LibraryActions(
                        onOpenLesson = { lessonId, pageId, write -> open(LessonDestination(lessonId, pageId, write)) },
                        onPractice = { open(PracticeDestination(it)) },
                        onStartCapture = host::startCapture,
                        onStopCapture = host::stopCapture,
                        onShareLesson = { sharing = it },
                        onShareNotebook = { sharing = it },
                        onImport = import,
                        onSettings = { open(SettingsDestination) },
                    ),
                )
            }
            entry<LessonDestination> { place ->
                LessonScreen(
                    source = PageSource.OfLesson(place.lessonId),
                    pageId = place.pageId,
                    write = place.write,
                    onBack = ::back,
                    onOpenClip = { ref, clip -> open(ClipDestination(ref.lessonId, ref.id, clip.id)) },
                    onShare = { sharing = it },
                    onReturnToVideo = if (place.fromCapture) host::returnToVideo else null,
                )
            }
            entry<PracticeDestination> { place ->
                LessonScreen(
                    source = PageSource.Practice(place.notebookId),
                    pageId = null,
                    write = false,
                    onBack = ::back,
                    onOpenClip = { ref, clip -> open(ClipDestination(ref.lessonId, ref.id, clip.id)) },
                    onShare = { sharing = it },
                )
            }
            entry<ClipDestination> { place ->
                ClipScreen(
                    lessonId = place.lessonId,
                    pageId = place.pageId,
                    clipId = place.clipId,
                    onBack = ::back,
                    onShareClip = shareClip,
                    onReturnToVideo = if (place.fromCapture) host::returnToVideo else null,
                )
            }
            entry<SettingsDestination> {
                SettingsScreen(
                    onBack = ::back,
                    onImport = import,
                    onBackup = { saveBackup.launch("Sidebook backup ${LocalDate.now()}.${Format.Sidebook.extension}") },
                )
            }
        },
    )

    document?.let { uri ->
        ImportDialog(
            uri,
            onDismiss = { document = null },
            onAdded = { notebookId ->
                document = null
                if (notebookId != null) graph.settings.update { it.copy(lastNotebookId = notebookId) }
                while (stack.size > 1) stack.removeAt(stack.lastIndex)
            },
        )
    }
    sharing?.let { id ->
        val library by graph.notes.library.collectAsStateWithLifecycle()
        val lesson = library.lesson(id)
        val notebook = library.notebook(id)
        when {
            lesson != null -> ShareDialog(lesson.title, listOf(lesson), onDismiss = { sharing = null })
            notebook != null -> {
                val lessons = remember(library, id) { library.lessonsIn(id).sortedBy { it.createdAt } }
                ShareDialog(notebook.name, lessons, onDismiss = { sharing = null })
            }
        }
    }
}
