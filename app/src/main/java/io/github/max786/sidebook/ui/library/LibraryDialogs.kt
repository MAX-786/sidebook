package io.github.max786.sidebook.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.data.nextLessonName
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbChip
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.kit.SbTextField
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.ui.theme.color

/** The covers to choose from, in one row or in two rows of the same length. */
@Composable
fun CoverPicker(selected: Cover, onPick: (Cover) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val all = Cover.entries.size
        val fits = (maxWidth + CoverGap) / (CoverWidth + CoverGap) >= all
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(CoverGap),
            verticalArrangement = Arrangement.spacedBy(CoverGap),
            maxItemsInEachRow = if (fits) all else (all + 1) / 2,
        ) {
            for (cover in Cover.entries) {
                val shape = RoundedCornerShape(topStart = 7.dp, bottomStart = 7.dp, topEnd = 3.dp, bottomEnd = 3.dp)
                Box(
                    Modifier
                        .semantics {
                            contentDescription = cover.name
                            this.selected = cover == selected
                        }
                        .pressable(shape, role = Role.RadioButton, pressedScale = 0.92f) { onPick(cover) }
                        .background(cover.color, shape)
                        .size(width = CoverWidth, height = 52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (cover == selected) Icon(Icons.Check, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

private val CoverWidth = 42.dp
private val CoverGap = 8.dp

/** Makes a notebook, or changes the name and cover of one. */
@Composable
internal fun NotebookDialog(
    title: String,
    confirm: String,
    name: String,
    cover: Cover,
    onDismiss: () -> Unit,
    onSave: (String, Cover) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(name) }
    var picked by rememberSaveable { mutableStateOf(cover) }
    val save = { if (text.isNotBlank()) onSave(text.trim(), picked) }
    SbDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            SbButton("Cancel", onDismiss, kind = ButtonKind.Quiet)
            SbButton(confirm, save, enabled = text.isNotBlank())
        },
    ) {
        SbTextField(text, { text = it }, label = "What is it about?", placeholder = "For example cooking or maths", focusAtStart = true, onDone = save)
        Text("Cover", style = Type.meta, color = Theme.colors.inkSoft, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
        CoverPicker(picked, { picked = it })
    }
}

/** Makes a lesson. When the notebook has sections, one of them can be picked. */
@Composable
internal fun NewLessonDialog(
    library: Library,
    notebookId: String,
    sectionId: String?,
    onDismiss: () -> Unit,
    onSave: (name: String, sectionId: String?) -> Unit,
) {
    val sections = library.notebook(notebookId)?.sections.orEmpty()
    var section by rememberSaveable { mutableStateOf(sectionId) }
    // Many courses count their lessons through. The next number is a guess that is easy to change.
    var text by rememberSaveable { mutableStateOf(library.nextLessonName(notebookId)) }
    val save = { if (text.isNotBlank()) onSave(text.trim(), section) }
    SbDialog(
        title = "New lesson",
        onDismiss = onDismiss,
        actions = {
            SbButton("Cancel", onDismiss, kind = ButtonKind.Quiet)
            SbButton("Create", save, enabled = text.isNotBlank())
        },
    ) {
        SbTextField(text, { text = it }, focusAtStart = true, onDone = save)
        if (sections.isNotEmpty()) SectionPicker(sections, section, { section = it }, Modifier.padding(top = 18.dp))
    }
}

/** The sections of a notebook, and none of them. */
@Composable
internal fun SectionPicker(sections: List<Section>, selected: String?, onPick: (String?) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Section", style = Type.meta, color = Theme.colors.inkSoft)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (section in sections) SbChip(section.name, { onPick(section.id) }, selected = section.id == selected)
            SbChip("None", { onPick(null) }, selected = sections.none { it.id == selected })
        }
    }
}

/** All notebooks with their sections, as places for [lessons]. */
@Composable
internal fun MoveDialog(
    library: Library,
    lessons: List<Lesson>,
    onDismiss: () -> Unit,
    onNewSection: (notebookId: String) -> Unit,
    onMove: (notebookId: String, sectionId: String?) -> Unit,
) {
    val here = lessons.map { it.notebookId to library.notebook(it.notebookId)?.section(it.sectionId)?.id }.distinct().singleOrNull()
    val home = lessons.firstOrNull()?.notebookId
    SbDialog(
        title = if (lessons.size == 1) "Move ${lessons.first().title}" else "Move ${lessons.size} lessons",
        onDismiss = onDismiss,
        actions = { SbButton("Cancel", onDismiss, kind = ButtonKind.Quiet) },
    ) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            for (notebook in library.notebooks) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 15.dp, height = 20.dp).background(notebook.cover.color, RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 1.dp, bottomEnd = 1.dp)))
                    MenuItem(notebook.name, { onMove(notebook.id, null) }, Modifier.weight(1f), checked = here == notebook.id to null)
                }
                for (section in notebook.sections) {
                    MenuItem(section.name, { onMove(notebook.id, section.id) }, Modifier.padding(start = 38.dp), checked = here == notebook.id to section.id)
                }
                if (notebook.id == home) {
                    MenuItem("New section", { onNewSection(notebook.id) }, Modifier.padding(start = 38.dp), icon = Icons.Plus)
                }
            }
        }
    }
}
