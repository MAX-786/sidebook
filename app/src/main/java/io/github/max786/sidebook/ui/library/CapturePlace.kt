package io.github.max786.sidebook.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.capture.Access
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.data.notebookForNew
import io.github.max786.sidebook.data.oneLesson
import io.github.max786.sidebook.data.sectionForNew
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuDivider
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.ui.theme.color

/** Decides where everything goes that is captured from now on. */
@Composable
internal fun CapturePlaceDialog(library: Library, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val findsVideo = remember { Access.canFindVideo(context) }
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val one = settings.oneLesson(library)
    val here = library.notebookForNew(settings.lastNotebookId)
    fun keepTo(target: CaptureTarget) {
        graph.capture.keepTo(target)
        onDismiss()
    }
    SbDialog(
        title = "Captures go to",
        onDismiss = onDismiss,
        actions = { SbButton("Cancel", onDismiss, kind = ButtonKind.Quiet) },
    ) {
        MenuItem(
            "Auto",
            {
                graph.capture.goByVideo()
                onDismiss()
            },
            icon = Icons.Play,
            detail = if (findsVideo) "Every video gets a lesson of its own" else "For another video, start a new lesson",
            checked = one == null,
        )
        if (here == null) return@SbDialog
        MenuDivider()
        Text(
            "Or everything into one lesson, whatever video plays",
            style = Type.meta, color = Theme.colors.inkSoft, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
        )
        MenuItem(
            "New lesson",
            { keepTo(CaptureTarget.NewLesson(here.id, here.sectionForNew()?.id, isChosen = true)) },
            icon = Icons.Plus,
            checked = one != null && one.lesson == null,
        )
        Lessons(library, one?.lesson, openId = one?.lesson?.notebookId ?: here.id) { keepTo(CaptureTarget.Into(it.id, isChosen = true)) }
    }
}

private sealed interface Line {
    data class OfNotebook(val notebook: Notebook) : Line
    data class Heading(val section: Section) : Line
    data class OfLesson(val lesson: Lesson) : Line
}

/** All lessons, one notebook at a time. */
@Composable
private fun Lessons(library: Library, chosen: Lesson?, openId: String, onChoose: (Lesson) -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(openId) }
    val lines = remember(library, open) {
        buildList {
            for (notebook in library.notebooks) {
                val groups = library.groupsIn(notebook.id).filter { it.lessons.isNotEmpty() }
                if (groups.isEmpty()) continue
                add(Line.OfNotebook(notebook))
                if (notebook.id != open) continue
                for (group in groups) {
                    group.section?.let { add(Line.Heading(it)) }
                    group.lessons.forEach { add(Line.OfLesson(it)) }
                }
            }
        }
    }
    // With a phone on its side, the whole dialog scrolls. That needs room for a finger beside the list.
    val isLow = LocalWindowInfo.current.containerDpSize.height < 480.dp
    // The chosen one is in sight, with what is above it.
    val above = if (isLow) 0 else 2
    val state = rememberLazyListState((lines.indexOfFirst { it is Line.OfLesson && it.lesson.id == chosen?.id } - above).coerceAtLeast(0))
    LazyColumn(Modifier.heightIn(max = if (isLow) 180.dp else 360.dp), state) {
        items(lines, contentType = { it::class }) { line ->
            when (line) {
                is Line.OfNotebook -> NotebookLine(line.notebook, line.notebook.id == open) {
                    open = line.notebook.id.takeIf { it != open }
                    // Now there are only notebooks above it. The last of them stays in sight, too.
                    state.requestScrollToItem((lines.filterIsInstance<Line.OfNotebook>().indexOf(line) - 1).coerceAtLeast(0))
                }
                is Line.Heading -> Text(
                    line.section.name,
                    style = Type.meta, color = Theme.colors.inkSoft, modifier = Modifier.padding(start = 47.dp, top = 10.dp, bottom = 2.dp),
                )
                is Line.OfLesson -> MenuItem(line.lesson.title, { onChoose(line.lesson) }, Modifier.padding(start = 35.dp), checked = line.lesson.id == chosen?.id)
            }
        }
    }
}

/** Its name stands where the names in a [MenuItem] with an icon do. */
@Composable
private fun NotebookLine(notebook: Notebook, isOpen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .semantics { stateDescription = if (isOpen) "Open" else "Closed" }
            .pressable(RoundedCornerShape(12.dp), pressedScale = 0.985f, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(end = 13.dp).width(22.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 15.dp, height = 20.dp).background(notebook.cover.color, RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 1.dp, bottomEnd = 1.dp)))
        }
        Text(notebook.name, style = Type.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(if (isOpen) Icons.Up else Icons.Down, null, tint = Theme.colors.inkSoft, modifier = Modifier.padding(start = 8.dp).size(20.dp))
    }
}
