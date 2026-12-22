package io.github.max786.sidebook.ui.settings

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.data.DeletedLesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.ConfirmDialog
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.PagePreview
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.countOf
import io.github.max786.sidebook.ui.library.dayOf
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.launch
import java.io.IOException

/** Something that was deleted. [folder] is where the files of [page] are. */
private class Deleted(
    val key: String,
    val title: String,
    val detail: String,
    val at: Long,
    val folder: String,
    val page: Page?,
    /** Puts it back, and returns what there is to say about it. */
    val restore: suspend () -> String,
)

/** The lessons and pages that were deleted lately, to put them back. */
@Composable
fun DeletedScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val notes = graph.notes
    val notices = LocalNotices.current
    val library by notes.library.collectAsStateWithLifecycle()
    var lessons by remember { mutableStateOf<List<DeletedLesson>?>(null) }
    LaunchedEffect(library) { lessons = notes.deletedLessons() }
    val deleted = remember(library, lessons) { lessons?.let { gather(notes, library, it) } }
    var asks by remember { mutableStateOf(false) }
    val onTheirWay = remember { HashSet<String>() }

    Column(
        Modifier.fillMaxSize().background(Theme.colors.sheet)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SbIconButton(Icons.Back, "Back", onBack)
            Text("Recently deleted", style = Type.title, modifier = Modifier.weight(1f).padding(start = 6.dp).semantics { heading() })
        }
        if (deleted == null) return@Column
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 24.dp).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(top = 10.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (deleted.isEmpty()) "Nothing was deleted in the last ${NotesRepository.KEEP_DELETED_DAYS} days."
                        else "Lessons and pages stay here for ${NotesRepository.KEEP_DELETED_DAYS} days. After that they are gone for good.",
                        style = Type.body,
                        color = Theme.colors.inkSoft,
                    )
                    // Not beside the title: with large letters there is no room for both.
                    if (deleted.isNotEmpty()) SbButton("Delete all now", { asks = true }, kind = ButtonKind.Quiet)
                }
            }
            items(deleted, key = { it.key }) { item ->
                DeletedRow(item, Modifier.animateItem()) {
                    if (onTheirWay.add(item.key)) graph.scope.launch {
                        val words = try {
                            item.restore()
                        } catch (failure: IOException) {
                            Log.e("Sidebook", "Could not put a lesson back", failure)
                            onTheirWay -= item.key
                            "${item.title} could not be put back. The storage may be full."
                        }
                        notices.show(words)
                    }
                }
            }
        }
    }
    if (asks) ConfirmDialog(
        title = "Delete all of this for good?",
        text = "It frees the storage, but nothing here can be put back after that.",
        confirm = "Delete",
        onConfirm = {
            asks = false
            // An Undo that is still offered would bring back a lesson or a page without its files.
            notices.current = null
            notes.emptyTrash()
            lessons = emptyList()
        },
        onDismiss = { asks = false },
    )
}

private fun gather(notes: NotesRepository, library: Library, lessons: List<DeletedLesson>): List<Deleted> {
    val pages = library.lessons.flatMap { lesson ->
        lesson.removed.map { removed ->
            val title = "Page ${removed.index + 1} of ${lesson.title}"
            Deleted(
                key = "${lesson.id}/${removed.page.id}",
                title = title,
                detail = listOfNotNull(library.notebook(lesson.notebookId)?.name, "deleted ${dayOf(removed.deletedAt)}").joinToString(),
                at = removed.deletedAt,
                folder = lesson.id,
                page = removed.page,
            ) {
                notes.restorePage(lesson.id, removed.page, removed.index)
                "$title is back"
            }
        }
    }
    val whole = lessons.map { gone ->
        val lesson = gone.lesson
        val notebook = gone.notebook ?: library.notebook(lesson.notebookId)
        val pages = if (lesson.pages.isEmpty()) countOf(lesson.removed.size, "deleted page") else countOf(lesson.pages.size, "page")
        Deleted(
            key = gone.folder,
            title = lesson.title,
            detail = listOfNotNull(notebook?.name, pages, "deleted ${dayOf(gone.deletedAt)}").joinToString(),
            at = gone.deletedAt,
            folder = NotesRepository.inTrash(gone.folder),
            page = lesson.pages.firstOrNull() ?: lesson.removed.firstOrNull()?.page,
        ) {
            val back = notes.restore(gone)
            if (back.id == lesson.id) "${lesson.title} is back" else "${lesson.title} is back as a second lesson"
        }
    }
    return (pages + whole).sortedByDescending { it.at }
}

@Composable
private fun DeletedRow(item: Deleted, modifier: Modifier, onRestore: () -> Unit) {
    val colors = Theme.colors
    // On a phone the button goes below, or the name would be cut off before it says which lesson it is.
    FlowRow(
        modifier.widthIn(max = 620.dp).fillMaxWidth().padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = RoundedCornerShape(6.dp)
        Box(Modifier.size(width = 92.dp, height = 65.dp).clip(shape).background(colors.paper)) {
            if (item.page != null) PagePreview(item.folder, item.page, Modifier.fillMaxWidth().aspectRatio(item.page.width / item.page.height))
            Box(Modifier.matchParentSize().border(1.dp, colors.line, shape))
        }
        Column(Modifier.weight(1f).widthIn(min = 140.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = Type.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.detail, style = Type.meta, color = colors.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        SbButton("Put back", onRestore, kind = ButtonKind.Quiet)
    }
}
