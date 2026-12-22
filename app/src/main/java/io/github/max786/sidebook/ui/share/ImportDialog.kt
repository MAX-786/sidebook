package io.github.max786.sidebook.ui.share

import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.export.NotebookFile
import io.github.max786.sidebook.export.NotebookFile.Change
import io.github.max786.sidebook.export.NotebookFile.Incoming
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.kit.countOf
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Shows what is in a file that was opened, and adds it. */
@Composable
fun ImportDialog(uri: Uri, onDismiss: () -> Unit, onAdded: (notebookId: String?) -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val file = graph.notebookFile
    val notices = LocalNotices.current
    val colors = Theme.colors
    var incoming by remember(uri) { mutableStateOf<Incoming?>(null) }
    var problem by remember(uri) { mutableStateOf<String?>(null) }
    var adding by remember(uri) { mutableStateOf(false) }
    var isShown by remember(uri) { mutableStateOf(true) }

    LaunchedEffect(uri) {
        try {
            incoming = withContext(Dispatchers.IO) {
                // A file from the internet is fetched first, and that can take a while.
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No content at $uri")
                input.use { file.open(it) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unreadable: NotebookFile.UnreadableFile) {
            problem = unreadable.message
        } catch (failure: Exception) {
            Log.w("Sidebook", "Could not open the file", failure)
            problem = "This file could not be opened."
        }
    }

    DisposableEffect(uri) {
        onDispose {
            isShown = false
            incoming?.let { if (!adding) graph.scope.launch(Dispatchers.IO) { file.discard(it) } }
        }
    }

    val found = incoming
    val close = { if (!adding) onDismiss() }
    SbDialog(
        title = when {
            problem != null -> "Cannot open this file"
            found == null -> "Opening the file"
            !found.hasNews -> "You already have this"
            else -> "Add to your notebooks?"
        },
        onDismiss = close,
        actions = {
            when {
                problem != null || found == null -> SbButton("Close", close, kind = ButtonKind.Quiet)
                else -> {
                    SbButton("Cancel", close, kind = ButtonKind.Quiet, enabled = !adding)
                    SbButton(
                        if (found.hasNews) "Add" else "Show",
                        {
                            adding = true
                            // It is brought to an end even when something else takes the place of this dialog.
                            graph.scope.launch {
                                try {
                                    val notebookId = file.add(found)
                                    if (isShown) onAdded(notebookId) else notices.show("The lessons were added")
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    Log.e("Sidebook", "Could not add the lessons", failure)
                                    adding = false
                                    problem = "The lessons could not be added. The storage may be full."
                                    if (!isShown) notices.show(problem.orEmpty())
                                }
                            }
                        },
                        enabled = !adding,
                    )
                }
            }
        },
    ) {
        when {
            problem != null -> Text(problem.orEmpty(), style = Type.body)
            found == null -> Text("This takes a moment for a file with many clips.", style = Type.bodySoft, color = colors.inkSoft)
            else -> Column(
                Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                val contents = remember(found) { Library(notebooks = found.notebooks, lessons = found.items.map { it.lesson }) }
                for (notebook in found.notebooks) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(notebook.name, style = Type.name)
                        for (group in contents.groupsIn(notebook.id)) {
                            group.section?.let { Text(it.name, style = Type.meta, color = colors.inkSoft, modifier = Modifier.padding(top = 4.dp)) }
                            for (lesson in group.lessons) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(lesson.title, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    val change = found.items.first { it.lesson.id == lesson.id }.change
                                    Text(change.text(lesson.pages.size), style = Type.meta, color = colors.inkSoft, modifier = Modifier.padding(start = 12.dp))
                                }
                            }
                        }
                    }
                }
                if (found.items.any { it.change == Change.Both }) {
                    Text("A lesson that was changed on both devices is kept in both versions.", style = Type.bodySoft, color = colors.inkSoft)
                }
                if (found.damaged > 0) {
                    val words = if (found.damaged == 1) "One lesson in this file is damaged and is left out."
                    else "${found.damaged} lessons in this file are damaged and are left out."
                    Text(words, style = Type.bodySoft, color = colors.inkSoft)
                }
            }
        }
    }
}

private fun Change.text(pages: Int): String = when (this) {
    Change.New -> countOf(pages, "page")
    Change.Same -> "Already here"
    Change.Moved -> "New place"
    Change.Older -> "Yours is newer"
    Change.Newer -> "Newer version"
    Change.Both -> "Changed on both"
}
