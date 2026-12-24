package io.github.max786.sidebook.ui.overlay

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.capture.SharedVideo
import io.github.max786.sidebook.capture.VideoLinks
import io.github.max786.sidebook.data.LONGEST_NAME
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.VideoSource
import io.github.max786.sidebook.data.isNumberedLesson
import io.github.max786.sidebook.data.nextCover
import io.github.max786.sidebook.data.nextLessonName
import io.github.max786.sidebook.data.notebookForNew
import io.github.max786.sidebook.data.oneLesson
import io.github.max786.sidebook.data.placeOf
import io.github.max786.sidebook.data.shortened
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbChip
import io.github.max786.sidebook.ui.kit.SbTextField
import io.github.max786.sidebook.ui.kit.TwoButtons
import io.github.max786.sidebook.ui.kit.countOf
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.library.SectionPicker
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.ui.theme.color
import kotlinx.coroutines.launch

/** Decides where the notes on a video go. Everything is filled in, so one tap is usually enough. */
@Composable
fun StartSheet(
    video: SharedVideo,
    onClose: () -> Unit,
    onStart: (CaptureTarget) -> Unit,
    /** Called with the name of the notebook. */
    onSaved: (String) -> Unit,
) {
    val graph = LocalContext.current.graph
    val library by graph.notes.library.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    val shown = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(240, easing = EaseOutStrong)) }
    val close: () -> Unit = {
        scope.launch {
            shown.animateTo(0f, tween(140, easing = EaseOutStrong))
            onClose()
        }
    }
    BackHandler(onBack = close)
    // A second tap can come before the sheet is gone. It must not make another lesson.
    var isDone by remember { mutableStateOf(false) }
    val start = { target: () -> CaptureTarget ->
        if (!isDone) {
            isDone = true
            onStart(target())
        }
    }
    val save = { name: () -> String ->
        if (!isDone) {
            isDone = true
            onSaved(name())
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f * shown.value))
            .pointerInput(Unit) { detectTapGestures { close() } }
            .statusBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .graphicsLayer {
                    if (reducedMotion) alpha = shown.value else translationY = (1f - shown.value) * size.height
                }
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .background(Theme.colors.sheet, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 26.dp),
        ) {
            // Notes are read from the storage first. That takes a moment when the app was not running.
            if (library.loaded) {
                val known = remember { video.lessonIn(library) }
                // Everything goes there, whatever video this is.
                val one = remember { graph.settings.value.oneLesson(library)?.lesson }
                val last = remember { graph.settings.value.captureLessonId?.let(library::lesson)?.takeIf(video::canBeIn) }
                // From the quick settings nobody knows which video it is. Most of the time it is still the one of before.
                val offered = one ?: known ?: last.takeIf { video.url == null && video.title == null }
                var startsNew by rememberSaveable { mutableStateOf(offered == null) }
                fun goOnWith(lesson: Lesson) {
                    val source = lesson.source
                    val link = video.url?.let(VideoLinks::clean)
                    val isItsOwn = video.title?.let { source?.isNamed(it) } == true
                    // Its pages may be about several videos. Then only the new ones get this link.
                    val hasSeveral = lesson.pages.isNotEmpty() && (lesson == one || lesson.pages.any { it.moment?.url != null })
                    if (link != null && source?.url == null && (isItsOwn || (video.canBeIn(lesson) && !hasSeveral))) {
                        // Its notes were started from the tab. Now there is a way back to the video, and maybe a name.
                        val hasNoName = source?.isKnown == false && isNumberedLesson(lesson.title)
                        graph.notes.updateLesson(lesson.id, Touch.Details) {
                            val before = it.source ?: VideoSource()
                            it.copy(
                                title = video.title?.takeIf { hasNoName }?.shortened(LONGEST_NAME) ?: it.title,
                                source = before.copy(url = link, title = before.title ?: video.title),
                            )
                        }
                    }
                    start { CaptureTarget.Into(lesson.id, isChosen = true, link?.let { VideoSource(it, video.title) }) }
                }
                if (offered != null && !startsNew) {
                    GoOn(
                        title = when {
                            offered == known -> "You have notes on this video"
                            video.url != null -> "Take notes on this video"
                            else -> "Take notes on a video"
                        },
                        library, offered,
                        onContinue = { goOnWith(offered) },
                        onNew = { startsNew = true },
                    )
                } else {
                    NewLesson(library, video, last.takeIf { offered == null }, ::goOnWith, start, save)
                }
            }
        }
    }
}

@Composable
private fun GoOn(title: String, library: Library, lesson: Lesson, onContinue: () -> Unit, onNew: () -> Unit) {
    Text(title, style = Type.title, modifier = Modifier.semantics { heading() })
    Text(lesson.title, style = Type.name, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.dp))
    Text(
        "${library.placeOf(lesson)}, ${countOf(lesson.pages.size, "page", none = "no")}",
        style = Type.meta, color = Theme.colors.inkSoft, modifier = Modifier.padding(top = 3.dp),
    )
    TwoButtons(Modifier.padding(top = 26.dp)) {
        SbButton("New lesson", onNew, kind = ButtonKind.Quiet)
        SbButton("Continue", onContinue, kind = ButtonKind.Capture, icon = Icons.Capture)
    }
}

@Composable
private fun NewLesson(
    library: Library,
    video: SharedVideo,
    /** The lesson that was captured into last, when it can be about this video, too. */
    last: Lesson?,
    onContinue: (Lesson) -> Unit,
    onStart: (() -> CaptureTarget) -> Unit,
    onSave: (() -> String) -> Unit,
) {
    val context = LocalContext.current
    val graph = context.graph
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    var notebookId by rememberSaveable { mutableStateOf(library.notebookForNew(settings.lastNotebookId)?.id) }
    var sectionId by rememberSaveable { mutableStateOf(notebookId?.let(library::notebook)?.currentSectionId) }
    val notebook = notebookId?.let(library::notebook)
    var notebookName by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf(video.title ?: library.nextLessonName(notebookId ?: "")) }
    val canStart = name.isNotBlank() && (notebook != null || notebookName.isNotBlank())

    fun make(): Pair<Lesson, Notebook> {
        val place = notebook ?: graph.notes.addNotebook(notebookName, library.nextCover())
        val source = if (video.url != null || video.title != null) VideoSource(url = video.url?.let(VideoLinks::clean), title = video.title) else null
        graph.settings.update { it.copy(lastNotebookId = place.id) }
        return graph.notes.addLesson(place.id, name, source, place.section(sectionId)?.id) to place
    }

    Text(if (video.url == null) "Take notes on a video" else "Take notes on this video", style = Type.title, modifier = Modifier.semantics { heading() })
    if (last != null) {
        Row(
            Modifier
                .padding(top = 18.dp)
                .fillMaxWidth()
                .pressable(RoundedCornerShape(14.dp), pressedScale = 0.985f) { onContinue(last) }
                .border(1.5.dp, Theme.colors.line, RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Continue with ${last.title}", style = Type.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(library.placeOf(last), style = Type.meta, color = Theme.colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    SbTextField(name, { name = it }, Modifier.padding(top = 18.dp), label = "Lesson name")
    Text("Notebook", style = Type.meta, color = Theme.colors.inkSoft, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
    if (library.notebooks.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (each in library.notebooks) {
                NotebookChip(each, isSelected = each.id == notebookId) {
                    notebookId = each.id
                    sectionId = each.currentSectionId
                }
            }
            SbChip("New", { notebookId = null }, selected = notebook == null, icon = Icons.Plus)
        }
    }
    if (notebook == null) {
        SbTextField(notebookName, { notebookName = it }, Modifier.padding(top = if (library.notebooks.isEmpty()) 0.dp else 10.dp), placeholder = "For example cooking or maths", focusAtStart = true)
    } else if (notebook.sections.isNotEmpty()) {
        SectionPicker(notebook.sections, sectionId, { sectionId = it }, Modifier.padding(top = 18.dp))
    }
    val start = { onStart { CaptureTarget.Into(make().first.id) } }
    if (video.url == null) {
        SbButton("Start capturing", start, Modifier.padding(top = 26.dp).fillMaxWidth(), kind = ButtonKind.Capture, icon = Icons.Capture, enabled = canStart)
    } else {
        TwoButtons(Modifier.padding(top = 26.dp)) {
            SbButton("Save for later", { onSave { make().second.name } }, kind = ButtonKind.Quiet, enabled = canStart)
            SbButton("Start capturing", start, kind = ButtonKind.Capture, icon = Icons.Capture, enabled = canStart)
        }
    }
}

@Composable
private fun NotebookChip(notebook: Notebook, isSelected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val ring = if (isSelected) Theme.colors.ink else Color.Transparent
    // The ring leaves a gap, so it can be seen around every colour.
    Box(
        Modifier
            .semantics { selected = isSelected }
            .pressable(shape, onClick = onClick)
            .border(2.dp, ring, RoundedCornerShape(15.dp))
            .padding(4.dp)
            .background(notebook.cover.color, shape)
            .height(42.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(notebook.name, style = Type.labelSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
