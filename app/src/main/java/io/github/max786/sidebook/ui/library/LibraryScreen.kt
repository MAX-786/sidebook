package io.github.max786.sidebook.ui.library

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.combineLessons
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.data.nextCover
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.KeepNoticesAbove
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.lesson.RenameDialog
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.color
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/** What the library asks the rest of the app to do. */
class LibraryActions(
    val onOpenLesson: (lessonId: String, pageId: String?, write: Boolean) -> Unit,
    /** Opens the pages marked for practice, of one section or of the whole notebook. */
    val onPractice: (notebookId: String, sectionId: String?) -> Unit,
    val onStartCapture: (CaptureTarget) -> Unit,
    val onStopCapture: () -> Unit,
    val onShare: (name: String, lessonIds: List<String>) -> Unit,
    val onImport: () -> Unit,
    val onSettings: () -> Unit,
    /** Opens what was deleted lately. The settings lead there too. */
    val onDeleted: () -> Unit,
)

/** Lessons being chosen, to do something with all of them. They are all in one notebook. */
internal data class Choice(
    val notebookId: String,
    val lessonIds: Set<String> = emptySet(),
    /** Set when they are chosen to be brought into this section. */
    val into: Section? = null,
) {
    fun toggle(id: String) = copy(lessonIds = if (id in lessonIds) lessonIds - id else lessonIds + id)
}

@Composable
fun LibraryScreen(
    capturing: Boolean,
    actions: LibraryActions,
    /** Goes up with every file that was added. What is new is to be seen then, and not an old search. */
    added: Int,
) {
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
        val hasDeleted by produceState(false, library) { value = notes.deletedLessons().isNotEmpty() }
        Welcome(hasDeleted, actions) { name, cover ->
            val notebook = notes.addNotebook(name, cover)
            graph.settings.update { it.copy(lastNotebookId = notebook.id) }
        }
        return
    }

    val notebook = library.notebook(settings.lastNotebookId.orEmpty()) ?: library.notebooks.first()
    val drag = remember { LessonDrag() }
    var dialog by remember { mutableStateOf<LibraryDialog?>(null) }
    // A search is over when another notebook opens or a file was added, also while this screen was away.
    val here = "${notebook.id} $added"
    var searchedAt by rememberSaveable { mutableStateOf(here) }
    var words by rememberSaveable { mutableStateOf<String?>(null) }
    val query = words.takeIf { searchedAt == here }
    LaunchedEffect(here) { if (query == null) words = null }
    var choice by remember { mutableStateOf<Choice?>(null) }
    /** Nothing can be chosen among the results of a search. They may lie in other notebooks. */
    val chosen = choice?.takeIf { it.notebookId == notebook.id && query == null }
    /** The lesson whose menu is open. */
    var menuOf by remember { mutableStateOf<String?>(null) }
    /** The section or lesson to scroll to. */
    var goTo by remember { mutableStateOf<String?>(null) }
    /** Where every notebook was left, to come back there. */
    val places = rememberSaveable(saver = placesSaver) { HashMap() }
    /** Every search begins at the top. */
    val results = rememberSaveable(query == null, saver = LazyGridState.Saver) { LazyGridState() }
    val grid = if (query == null) places.getOrPut(notebook.id) { LazyGridState() } else results
    DisposableEffect(notebook.id) {
        onDispose {
            // A list holds on to what it showed last, pictures included. Of a closed one only the place is needed.
            places.computeIfPresent(notebook.id) { _, left -> LazyGridState(left.firstVisibleItemIndex, left.firstVisibleItemScrollOffset) }
        }
    }
    val notices = LocalNotices.current
    val capture = graph.capture

    fun search(text: String?) {
        words = text
        searchedAt = here
    }
    BackHandler(enabled = query != null) { search(null) }
    BackHandler(enabled = chosen != null) { choice = null }

    fun open(id: String) {
        search(null)
        goTo = null
        if (id != notebook.id) choice = null
        graph.settings.update { it.copy(lastNotebookId = id) }
    }

    fun file(ids: List<String>, notebookId: String, sectionId: String?, before: String?): () -> Unit {
        // By itself the list would follow the lesson at its top to the new place, or hide what is put in front of it.
        val top = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == grid.firstVisibleItemIndex }?.key as? String
        if (top != null && (top == before || top in ids)) {
            grid.requestScrollToItem(grid.firstVisibleItemIndex - library.countAbove(top, ids), grid.firstVisibleItemScrollOffset)
        }
        return notes.fileLessons(ids, notebookId, sectionId, before)
    }

    fun move(ids: List<String>, notebookId: String, sectionId: String?, before: String? = null) {
        val undo = file(ids, notebookId, sectionId, before)
        choice = null
        val target = notes.notebook(notebookId) ?: return
        val name = target.section(sectionId)?.name ?: target.name
        // Within the open notebook the move can be seen. Undo is offered anyway, a slip is easy.
        notices.show(if (ids.size == 1) "Moved to $name" else "${ids.size} lessons moved to $name", "Undo", onAction = undo)
    }

    fun drop(ids: List<String>, target: Drop) {
        when (target) {
            is Drop.Into -> move(ids, target.notebookId, target.sectionId)
            is Drop.Beside -> {
                val lesson = library.lesson(target.lessonId) ?: return
                val group = library.groupsIn(lesson.notebookId).first { group -> group.lessons.any { it.id == lesson.id } }
                val before = if (!target.after) lesson
                else group.lessons.dropWhile { it.id != lesson.id }.drop(1).firstOrNull { it.id !in ids }
                val moves = ids.mapNotNull(library::lesson)
                val stays = moves.all { it in group.lessons }
                if (stays) file(ids, lesson.notebookId, group.section?.id, before?.id)
                else move(ids, lesson.notebookId, group.section?.id, before?.id)
            }
        }
    }

    fun delete(lessons: List<Lesson>) {
        val deleted = notes.deleteLessons(lessons.map { it.id })
        choice = null
        notices.show(if (lessons.size == 1) "Lesson deleted" else "${lessons.size} lessons deleted", "Undo") { notes.restore(deleted) }
    }

    /** What is chosen becomes one lesson, for example when every capture from a video began a new one. */
    fun combine(ids: List<String>) {
        choice = null
        if (ids.size < 2) return
        val others = ids.drop(1)
        val aimedAt = capture.lastLessonId?.takeIf { it in others }
        val video = aimedAt?.let(notes::lesson)?.source?.takeIf { it.url != null }
        fun aimBack() {
            if (aimedAt != null && notes.lesson(aimedAt) != null) capture.follow(ids.take(1), aimedAt)
        }
        // It must not stop half way when this screen closes.
        graph.scope.launch {
            // At once, because the tab can be used in the meantime.
            capture.follow(others, ids.first(), video)
            try {
                val undo = notices.whileBusy("Combining the lessons") { notes.combineLessons(ids) }
                notices.show("${ids.size} lessons are one now", "Undo") {
                    undo()
                    aimBack()
                }
            } catch (failure: IOException) {
                Log.w("Sidebook", "Could not combine lessons", failure)
                aimBack()
                notices.show("Not all of these lessons could be combined. The storage may be full.")
            }
        }
    }

    fun deleteNotebook() {
        val deleted = notes.deleteNotebook(notebook.id)
        choice = null
        notices.show("${notebook.name} deleted", "Undo") { notes.restore(deleted) }
    }

    val lessonActions = LessonActions(
        onCapture = { actions.onStartCapture(CaptureTarget.Into(it.id, isChosen = true)) },
        onRename = { dialog = LibraryDialog.RenameLesson(it) },
        onMove = { dialog = LibraryDialog.MoveLessons(listOf(it.id)) },
        onChoose = { lesson ->
            if (query != null) {
                // It is chosen where it belongs, next to the lessons around it.
                open(lesson.notebookId)
                goTo = lesson.id
            }
            val others = choice?.takeIf { it.notebookId == lesson.notebookId } ?: Choice(lesson.notebookId)
            choice = others.copy(lessonIds = others.lessonIds + lesson.id)
        },
        onShare = { actions.onShare(it.title, listOf(it.id)) },
        onDelete = { delete(listOf(it)) },
    )
    val sectionActions = SectionActions(
        onOpen = { notebookId, section ->
            open(notebookId)
            goTo = section.id
        },
        onCapture = { actions.onStartCapture(CaptureTarget.NewLesson(notebook.id, it.id, isChosen = true)) },
        onNewLesson = { dialog = LibraryDialog.NewLesson(notebook.id, it.id) },
        onChooseLessons = { choice = Choice(notebook.id, into = it) },
        onPractice = { actions.onPractice(notebook.id, it.id) },
        onShare = { section, lessons -> actions.onShare("${notebook.name}, ${section.name}", lessons.map { it.id }) },
        onRename = { dialog = LibraryDialog.RenameSection(notebook.id, it) },
        onMove = { section, by ->
            notes.moveSection(notebook.id, section.id, notebook.sections.indexOf(section) + by)
            if (!section.folded) goTo = section.id
        },
        onRemove = {
            val undo = notes.removeSection(notebook.id, it.id)
            if (choice?.into?.id == it.id) choice = null
            notices.show("${it.name} removed", "Undo", onAction = undo)
        },
        onFold = { section -> notes.updateSection(notebook.id, section.id) { it.copy(folded = !it.folded) } },
    )

    // Holding lessons over the tab of another notebook opens it, to put them in the right place there.
    LaunchedEffect(drag.target) {
        val over = (drag.target as? Drop.Into)?.notebookId ?: return@LaunchedEffect
        if (over == notebook.id) return@LaunchedEffect
        delay(OPEN_WHILE_HOLDING_MS)
        open(over)
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(colors.desk)
            .movesLessons(
                drag,
                enabled = query == null,
                together = { held -> chosen?.lessonIds?.takeIf { held in it }?.let(library::inBookOrder) ?: listOf(held) },
                onHeld = { if (chosen == null) menuOf = it else choice = chosen.toggle(it) },
                onDrop = ::drop,
            ),
    ) {
        val sideBySide = maxWidth >= 720.dp
        val sideWidth = if (maxWidth >= 1000.dp) 304.dp else 232.dp
        val side = when {
            maxWidth >= 1000.dp -> 36.dp
            sideBySide -> 24.dp
            else -> 18.dp
        }

        @Composable
        fun Pages() = OpenNotebook(
            library, notebook, grid, side, !sideBySide, query, ::search, capturing, drag, chosen, { choice = it }, menuOf, { menuOf = it },
            goTo, { goTo = null }, ::deleteNotebook, actions, lessonActions, sectionActions, { dialog = it },
        )
        if (sideBySide) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start))) {
                NotebookColumn(
                    library,
                    openId = notebook.id,
                    drag = drag,
                    onOpen = { open(it.id) },
                    onSection = { section ->
                        search(null)
                        goTo = section.id
                    },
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
                        .background(colors.sheet)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End)),
                ) {
                    Box(Modifier.width(10.dp).fillMaxHeight().background(notebook.cover.color))
                    Pages()
                }
            }
        } else {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Brand(Modifier.weight(1f))
                    SbIconButton(Icons.Import, "Open a Sidebook file", actions.onImport, tint = colors.inkSoft)
                    SbIconButton(Icons.Settings, "Settings", actions.onSettings, tint = colors.inkSoft)
                }
                NotebookRow(library, notebook.id, drag, { open(it.id) }, onNew = { dialog = LibraryDialog.NewNotebook })
                Column(Modifier.fillMaxSize().background(colors.sheet)) {
                    Box(Modifier.fillMaxWidth().height(6.dp).background(notebook.cover.color))
                    Pages()
                }
            }
        }
        if (chosen != null) {
            KeepNoticesAbove(78.dp)
            ChoiceBar(
                // The section can have got another name since.
                chosen.copy(into = notebook.section(chosen.into?.id)),
                onClose = { choice = null },
                onMove = { dialog = LibraryDialog.MoveLessons(library.inBookOrder(chosen.lessonIds)) },
                onBring = { section -> move(library.inBookOrder(chosen.lessonIds), notebook.id, section.id) },
                onCombine = { combine(library.inBookOrder(chosen.lessonIds)) },
                onShare = {
                    val ids = library.inBookOrder(chosen.lessonIds)
                    actions.onShare(library.nameOf(ids), ids)
                    choice = null
                },
                onDelete = { delete(chosen.lessonIds.mapNotNull(library::lesson)) },
                width = maxWidth,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = 18.dp)
                    .coversLessons(drag),
            )
        }
        LiftedLessons(drag, library)
    }

    dialog?.let { open ->
        LibraryDialogs(
            open, library, notes, settings,
            onDismiss = { dialog = null },
            onDialog = { dialog = it },
            onOpenNotebook = ::open,
            onOpenLesson = { actions.onOpenLesson(it.id, null, true) },
            onMove = ::move,
            onSectionAdded = { section ->
                val loose = library.groupsIn(notebook.id).first().lessons
                // Sorting what is there already is the reason for most first sections.
                if (loose.isEmpty()) goTo = section.id else choice = Choice(notebook.id, into = section)
            },
        )
    }
}

internal sealed interface LibraryDialog {
    data object NewNotebook : LibraryDialog
    data class EditNotebook(val notebook: Notebook) : LibraryDialog
    data class NewSection(val notebookId: String, val lessonIds: List<String> = emptyList()) : LibraryDialog
    data class RenameSection(val notebookId: String, val section: Section) : LibraryDialog
    data class NewLesson(val notebookId: String, val sectionId: String?) : LibraryDialog
    data class RenameLesson(val lesson: Lesson) : LibraryDialog
    data class MoveLessons(val lessonIds: List<String>) : LibraryDialog
    data object CapturePlace : LibraryDialog
}

@Composable
private fun LibraryDialogs(
    dialog: LibraryDialog,
    library: Library,
    notes: NotesRepository,
    /** For the first page of a new lesson. */
    settings: Settings,
    onDismiss: () -> Unit,
    onDialog: (LibraryDialog) -> Unit,
    onOpenNotebook: (String) -> Unit,
    onOpenLesson: (Lesson) -> Unit,
    onMove: (lessonIds: List<String>, notebookId: String, sectionId: String?) -> Unit,
    onSectionAdded: (Section) -> Unit,
) {
    when (dialog) {
        LibraryDialog.NewNotebook -> NotebookDialog(
            title = "New notebook",
            confirm = "Create",
            name = "",
            cover = library.nextCover(),
            onDismiss = onDismiss,
        ) { name, cover ->
            onOpenNotebook(notes.addNotebook(name, cover).id)
            onDismiss()
        }
        is LibraryDialog.EditNotebook -> NotebookDialog(
            title = "Name and cover",
            confirm = "Save",
            name = dialog.notebook.name,
            cover = dialog.notebook.cover,
            onDismiss = onDismiss,
        ) { name, cover ->
            notes.updateNotebook(dialog.notebook.id) { it.copy(name = name, cover = cover) }
            onDismiss()
        }
        is LibraryDialog.NewSection -> RenameDialog(
            "New section",
            // Most courses are divided into units, and the next one is likely to be the next number.
            nextName(library.notebook(dialog.notebookId)?.sections.orEmpty().map { it.name }),
            confirm = "Create",
            onDismiss = onDismiss,
        ) { name ->
            val section = notes.addSection(dialog.notebookId, name)
            onDismiss()
            if (dialog.lessonIds.isEmpty()) onSectionAdded(section) else onMove(dialog.lessonIds, dialog.notebookId, section.id)
        }
        is LibraryDialog.RenameSection -> RenameDialog("Section name", dialog.section.name, onDismiss = onDismiss) { name ->
            notes.updateSection(dialog.notebookId, dialog.section.id) { it.copy(name = name) }
            onDismiss()
        }
        is LibraryDialog.NewLesson -> NewLessonDialog(library, dialog.notebookId, dialog.sectionId, onDismiss) { name, sectionId ->
            val lesson = notes.addLesson(dialog.notebookId, name, sectionId = sectionId)
            // The pen can start at once.
            val time = System.currentTimeMillis()
            val (width, height) = PageGeometry.emptyPage(settings.layout)
            notes.addPage(lesson.id, Page(newId(), width, height, settings.paper, createdAt = time, editedAt = time))
            onDismiss()
            onOpenLesson(lesson)
        }
        is LibraryDialog.RenameLesson -> RenameDialog("Lesson name", dialog.lesson.title, onDismiss = onDismiss) { name ->
            notes.updateLesson(dialog.lesson.id, Touch.Details) { it.copy(title = name) }
            onDismiss()
        }
        is LibraryDialog.MoveLessons -> MoveDialog(
            library,
            dialog.lessonIds.mapNotNull(library::lesson),
            onDismiss,
            onNewSection = { onDialog(LibraryDialog.NewSection(it, dialog.lessonIds)) },
        ) { notebookId, sectionId ->
            onMove(dialog.lessonIds, notebookId, sectionId)
            onDismiss()
        }
        LibraryDialog.CapturePlace -> CapturePlaceDialog(library, onDismiss)
    }
}

private fun Library.inBookOrder(ids: Set<String>): List<String> =
    notebooks.flatMap { lessonsIn(it.id) }.map { it.id }.filter(ids::contains)

/** How many of these lessons are listed above another one in its notebook. A folded section lists none. */
internal fun Library.countAbove(lessonId: String, ids: List<String>): Int =
    groupsIn(lesson(lessonId)?.notebookId.orEmpty()).filter { it.section?.folded != true }.flatMap { it.lessons }
        .takeWhile { it.id != lessonId }.count { it.id in ids }

/** What lessons of one notebook are called together: a single one by its title, others by their section if they share it. */
internal fun Library.nameOf(lessonIds: List<String>): String {
    val lessons = lessonIds.mapNotNull(::lesson)
    if (lessons.size == 1) return lessons.single().title
    val notebook = lessons.firstOrNull()?.let { notebook(it.notebookId) } ?: return ""
    val section = lessons.map { notebook.section(it.sectionId) }.distinct().singleOrNull()
    return if (section == null) notebook.name else "${notebook.name}, ${section.name}"
}

/** One list for each notebook, saved as its id and the item and pixel at the top. */
internal val placesSaver = listSaver<HashMap<String, LazyGridState>, Any>(
    save = { places -> places.flatMap { (id, grid) -> listOf(id, grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset) } },
    restore = { saved ->
        saved.chunked(3).associateTo(HashMap()) { (id, index, offset) -> id as String to LazyGridState(index as Int, offset as Int) }
    },
)

/** After "Unit 1" and "Unit 2" comes "Unit 3". Without a number to go on, it is left to the user. */
internal fun nextName(names: List<String>): String {
    if (names.isEmpty()) return "Unit 1"
    val (word, number) = Regex("""^(.*\D)(\d+)$""").matchEntire(names.last().trim())?.destructured ?: return ""
    return word + (number.toIntOrNull() ?: return "").plus(1)
}

private const val OPEN_WHILE_HOLDING_MS = 700L
