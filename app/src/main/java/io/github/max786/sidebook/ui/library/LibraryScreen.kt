package io.github.max786.sidebook.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Hit
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.search
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.MenuDivider
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbChip
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.SbTextField
import io.github.max786.sidebook.ui.lesson.RenameDialog
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.ui.theme.color

/** What the library asks the rest of the app to do. */
class LibraryActions(
    val onOpenLesson: (lessonId: String, pageId: String?, write: Boolean) -> Unit,
    val onPractice: (notebookId: String) -> Unit,
    val onStartCapture: (CaptureTarget) -> Unit,
    val onStopCapture: () -> Unit,
    val onShareLesson: (lessonId: String) -> Unit,
    val onShareNotebook: (notebookId: String) -> Unit,
    val onImport: () -> Unit,
    val onSettings: () -> Unit,
)

@Composable
fun LibraryScreen(capturing: Boolean, actions: LibraryActions) {
    val graph = LocalContext.current.graph
    val notes = graph.notes
    val library by notes.library.collectAsStateWithLifecycle()
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val colors = Theme.colors
    if (!library.loaded) {
        Box(Modifier.fillMaxSize().background(colors.desk))
        return
    }
    if (library.notebooks.isEmpty()) {
        Welcome(onStart = { name, cover -> graph.settings.update { it.copy(lastNotebookId = notes.addNotebook(name, cover).id) } }, onImport = actions.onImport)
        return
    }

    val notebook = library.notebook(settings.lastNotebookId.orEmpty()) ?: library.notebooks.first()
    fun open(id: String) = graph.settings.update { it.copy(lastNotebookId = id) }

    var dialog by remember { mutableStateOf<LibraryDialog?>(null) }
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val notices = LocalNotices.current
    BackHandler(enabled = query != null) { query = null }

    val lessonActions = LessonActions(
        onCapture = { actions.onStartCapture(CaptureTarget.Into(it.id)) },
        onRename = { dialog = LibraryDialog.RenameLesson(it) },
        onMove = { dialog = LibraryDialog.MoveLesson(it) },
        onShare = { actions.onShareLesson(it.id) },
        onDelete = {
            val deleted = notes.deleteLesson(it.id)
            notices.show("Lesson deleted", "Undo") { notes.restore(deleted) }
        },
    )
    val openNotebook: (Notebook) -> Unit = {
        query = null
        open(it.id)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.desk)) {
        val sideBySide = maxWidth >= 720.dp
        val sideWidth = if (maxWidth >= 1000.dp) 304.dp else 232.dp
        val margin = if (maxWidth >= 1000.dp) 36.dp else 24.dp
        if (sideBySide) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start))) {
                NotebookColumn(
                    library,
                    openId = notebook.id,
                    onOpen = openNotebook,
                    onNew = { dialog = LibraryDialog.NewNotebook },
                    onImport = actions.onImport,
                    onSettings = actions.onSettings,
                    modifier = Modifier.width(sideWidth).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                )
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(top = 14.dp)
                        .clip(RoundedCornerShape(topStart = 18.dp))
                        .background(colors.sheet),
                ) {
                    Box(Modifier.width(10.dp).fillMaxHeight().background(notebook.cover.color))
                    OpenNotebook(library, notebook, query, { query = it }, capturing, actions, lessonActions, { dialog = it }, side = margin)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Brand(Modifier.weight(1f))
                    SbIconButton(Icons.Import, "Open a Sidebook file", actions.onImport, tint = colors.inkSoft)
                    SbIconButton(Icons.Settings, "Settings", actions.onSettings, tint = colors.inkSoft)
                }
                NotebookRow(library, notebook.id, openNotebook, onNew = { dialog = LibraryDialog.NewNotebook })
                Column(Modifier.fillMaxSize().background(colors.sheet)) {
                    Box(Modifier.fillMaxWidth().height(6.dp).background(notebook.cover.color))
                    OpenNotebook(library, notebook, query, { query = it }, capturing, actions, lessonActions, { dialog = it }, side = 18.dp)
                }
            }
        }
    }

    when (val open = dialog) {
        null -> Unit
        LibraryDialog.NewNotebook -> NotebookDialog(
            title = "New notebook",
            confirm = "Create",
            name = "",
            cover = Cover.entries.firstOrNull { cover -> library.notebooks.none { it.cover == cover } } ?: Cover.entries.random(),
            onDismiss = { dialog = null },
        ) { name, cover ->
            open(notes.addNotebook(name, cover).id)
            dialog = null
        }
        is LibraryDialog.EditNotebook -> NotebookDialog(
            title = "Name and cover",
            confirm = "Save",
            name = open.notebook.name,
            cover = open.notebook.cover,
            onDismiss = { dialog = null },
        ) { name, cover ->
            notes.putNotebook(open.notebook.copy(name = name, cover = cover))
            dialog = null
        }
        is LibraryDialog.RenameLesson -> RenameDialog("Lesson name", open.lesson.title, onDismiss = { dialog = null }) { name ->
            notes.updateLesson(open.lesson.id, Touch.Details) { it.copy(title = name) }
            dialog = null
        }
        is LibraryDialog.NewLesson -> RenameDialog("New lesson", open.name, confirm = "Create", onDismiss = { dialog = null }) { name ->
            val lesson = notes.addLesson(open.notebookId, name)
            dialog = null
            actions.onOpenLesson(lesson.id, null, true)
        }
        is LibraryDialog.MoveLesson -> MoveDialog(library, open.lesson, onDismiss = { dialog = null }) { target ->
            notes.updateLesson(open.lesson.id, Touch.Details) { it.copy(notebookId = target) }
            dialog = null
            library.notebook(target)?.let { notices.show("Moved to ${it.name}", "Open") { open(it.id) } }
        }
    }
}

internal sealed interface LibraryDialog {
    data object NewNotebook : LibraryDialog
    data class EditNotebook(val notebook: Notebook) : LibraryDialog
    data class NewLesson(val notebookId: String, val name: String) : LibraryDialog
    data class RenameLesson(val lesson: Lesson) : LibraryDialog
    data class MoveLesson(val lesson: Lesson) : LibraryDialog
}

@Composable
private fun OpenNotebook(
    library: Library,
    notebook: Notebook,
    query: String?,
    onQuery: (String?) -> Unit,
    capturing: Boolean,
    actions: LibraryActions,
    lessonActions: LessonActions,
    onDialog: (LibraryDialog) -> Unit,
    side: Dp,
) {
    val colors = Theme.colors
    val lessons = remember(library, notebook.id) { library.lessonsIn(notebook.id) }
    val flagged = remember(lessons) { lessons.sumOf { lesson -> lesson.pages.count { it.flagged } } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val roomy = maxWidth >= 640.dp
        val columns = when {
            maxWidth >= 860.dp -> 3
            maxWidth >= 500.dp -> 2
            maxWidth >= 380.dp && lessons.size > 3 -> 2
            else -> 1
        }
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // Every notebook keeps its own place.
        key(notebook.id, query != null) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = rememberLazyGridState(),
                contentPadding = PaddingValues(start = side, end = side, top = if (roomy) 26.dp else 18.dp, bottom = bottom + 40.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (query == null) {
                    wide("header") {
                        Header(library, notebook, lessons, roomy, capturing, onSearch = { onQuery("") }, actions, onDialog)
                    }
                    if (lessons.isEmpty()) {
                        wide("empty") { HowItWorks() }
                    } else {
                        wide("label") {
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Lessons", style = Type.label, modifier = Modifier.weight(1f).semantics { heading() })
                                if (flagged > 0) {
                                    SbChip("Practise ${countOf(flagged, "marked page")}", { actions.onPractice(notebook.id) }, icon = Icons.FlagOn)
                                }
                            }
                        }
                        items(lessons, key = { it.id }) { lesson ->
                            LessonCard(lesson, lessonActions, onOpen = { actions.onOpenLesson(lesson.id, null, false) }, modifier = Modifier.animateItem())
                        }
                    }
                } else {
                    wide("search") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SbTextField(
                                query,
                                onQuery,
                                Modifier.weight(1f),
                                placeholder = "Search lessons and typed notes",
                                icon = Icons.Search,
                                focusAtStart = query.isEmpty(),
                                imeAction = ImeAction.Search,
                                trailing = { SbIconButton(Icons.Close, "Close search", { onQuery(null) }) },
                            )
                        }
                    }
                    results(library, query, lessonActions, actions)
                }
            }
        }
    }
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.results(library: Library, query: String, lessonActions: LessonActions, actions: LibraryActions) {
    val hits = library.search(query)
    if (query.isBlank()) return
    if (hits.isEmpty()) {
        wide("none") {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Nothing found for \"${query.trim()}\"", style = Type.name)
                Text("Search looks at lesson names and typed text. It cannot read handwriting.", style = Type.bodySoft, color = Theme.colors.inkSoft)
            }
        }
        return
    }
    items(hits.filterIsInstance<Hit.InTitle>(), key = { it.lesson.id }) { hit ->
        LessonCard(hit.lesson, lessonActions, onOpen = { actions.onOpenLesson(hit.lesson.id, null, false) })
    }
    items(hits.filterIsInstance<Hit.OnPage>(), key = { it.page.id }) { hit ->
        PageHit(hit, onOpen = { actions.onOpenLesson(hit.lesson.id, hit.page.id, false) })
    }
}

@Composable
private fun Header(
    library: Library,
    notebook: Notebook,
    lessons: List<Lesson>,
    roomy: Boolean,
    capturing: Boolean,
    onSearch: () -> Unit,
    actions: LibraryActions,
    onDialog: (LibraryDialog) -> Unit,
) {
    val notes = LocalContext.current.graph.notes
    val notices = LocalNotices.current
    var menu by remember { mutableStateOf(false) }
    val newLesson = { onDialog(LibraryDialog.NewLesson(notebook.id, "Lesson ${lessons.size + 1}")) }

    @Composable
    fun IconButtons() {
        SbIconButton(Icons.Search, "Search", onSearch)
        Box {
            SbIconButton(Icons.More, "More for ${notebook.name}", { menu = true })
            Popover(menu, onDismiss = { menu = false }) {
                fun then(action: () -> Unit): () -> Unit = {
                    menu = false
                    action()
                }
                val index = library.notebooks.indexOf(notebook)
                MenuItem("Name and cover", then { onDialog(LibraryDialog.EditNotebook(notebook)) }, icon = Icons.Notebook)
                if (index > 0) MenuItem("Move up", then { notes.moveNotebook(notebook.id, index - 1) }, icon = Icons.Up)
                if (index < library.notebooks.lastIndex) MenuItem("Move down", then { notes.moveNotebook(notebook.id, index + 1) }, icon = Icons.Down)
                if (lessons.isNotEmpty()) MenuItem("Share, print or save", then { actions.onShareNotebook(notebook.id) }, icon = Icons.Share)
                MenuDivider()
                MenuItem(
                    "Delete notebook",
                    then {
                        val deleted = notes.deleteNotebook(notebook.id)
                        notices.show("${notebook.name} deleted", "Undo") { notes.restore(deleted) }
                    },
                    icon = Icons.Trash,
                )
            }
        }
    }

    @Composable
    fun Buttons(modifier: Modifier = Modifier) {
        SbButton("New lesson", newLesson, modifier, kind = ButtonKind.Quiet, icon = Icons.Plus)
        if (capturing) {
            SbButton("Stop capturing", actions.onStopCapture, modifier, kind = ButtonKind.Quiet, icon = Icons.Stop)
        } else {
            SbButton(
                "Start capturing",
                { actions.onStartCapture(CaptureTarget.NewLesson(notebook.id)) },
                modifier,
                kind = ButtonKind.Capture,
                icon = Icons.Capture,
            )
        }
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    notebook.name,
                    style = if (roomy) Type.display else Type.displaySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    if (lessons.isEmpty()) "No lessons yet" else "${countOf(lessons.size, "lesson")}, ${countOf(lessons.sumOf { it.pages.size }, "page")}",
                    style = Type.bodySoft,
                    color = Theme.colors.inkSoft,
                )
            }
            IconButtons()
            if (roomy) Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) { Buttons() }
        }
        if (!roomy) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) { Buttons(Modifier.weight(1f)) }
        }
    }
}
