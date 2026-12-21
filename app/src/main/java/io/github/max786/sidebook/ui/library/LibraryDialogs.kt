package io.github.max786.sidebook.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.kit.SbTextField
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.ui.theme.color

@Composable
fun CoverPicker(selected: Cover, onPick: (Cover) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    .size(width = 42.dp, height = 52.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (cover == selected) Icon(Icons.Check, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }
}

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
        SbTextField(text, { text = it }, label = "What is it about?", placeholder = "Piano", focusAtStart = true, onDone = save)
        Text("Cover", style = Type.meta, color = Theme.colors.inkSoft, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
        CoverPicker(picked, { picked = it })
    }
}

@Composable
internal fun MoveDialog(library: Library, lesson: Lesson, onDismiss: () -> Unit, onMove: (String) -> Unit) {
    SbDialog(
        title = "Move to",
        onDismiss = onDismiss,
        actions = { SbButton("Cancel", onDismiss, kind = ButtonKind.Quiet) },
    ) {
        for (notebook in library.notebooks) {
            MenuItem(
                notebook.name,
                onClick = { onMove(notebook.id) },
                modifier = Modifier.fillMaxWidth(),
                checked = notebook.id == lesson.notebookId,
            )
        }
    }
}
