package io.github.max786.sidebook.ui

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.NoticeHost
import io.github.max786.sidebook.ui.kit.Notices
import io.github.max786.sidebook.ui.lesson.LessonScreen
import io.github.max786.sidebook.ui.lesson.PageSource
import io.github.max786.sidebook.ui.library.LibraryActions
import io.github.max786.sidebook.ui.library.LibraryScreen
import io.github.max786.sidebook.ui.theme.DarkColors
import io.github.max786.sidebook.ui.theme.LightColors
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.SidebookTheme
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.isDark
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

private val stackSaver = listSaver<SnapshotStateList<Destination>, String>(
    save = { stack -> stack.map { Json.encodeToString(Destination.serializer(), it) } },
    restore = { saved -> saved.map { Json.decodeFromString(Destination.serializer(), it) }.toMutableStateList() },
)

/** What only the activity can do. */
interface AppHost {
    fun startCapture(target: CaptureTarget)

    fun stopCapture()

    /** Goes back to the video app and lets the video play on. */
    fun returnToVideo()
}

@Composable
fun SidebookRoot(host: AppHost, opened: Flow<Destination>) {
    val graph = LocalContext.current.graph
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    SidebookTheme(if (settings.theme.isDark()) DarkColors else LightColors) {
        val notices = remember { Notices() }
        CompositionLocalProvider(LocalNotices provides notices) {
            Box(Modifier.fillMaxSize().background(Theme.colors.desk)) {
                Screens(host, opened)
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
private fun Screens(host: AppHost, opened: Flow<Destination>) {
    val stack = rememberSaveable(saver = stackSaver) { mutableStateListOf(LibraryDestination) }
    val reducedMotion = LocalReducedMotion.current
    fun open(destination: Destination) {
        if (stack.lastOrNull() != destination) stack += destination
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    LaunchedEffect(opened) {
        opened.collect { destination ->
            // Something opened from outside replaces what was open, with the library behind it.
            stack.clear()
            stack += LibraryDestination
            if (destination != LibraryDestination) stack += destination
        }
    }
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
                        onShareLesson = {},
                        onShareNotebook = {},
                        onImport = {},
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
                    onShare = {},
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
                    onShare = {},
                )
            }
            entry<ClipDestination> { }
            entry<SettingsDestination> { }
        },
    )
}
