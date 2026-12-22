package io.github.max786.sidebook.ui.lesson

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.ink.PagePainter
import io.github.max786.sidebook.ui.canvas.PlacedTextField
import io.github.max786.sidebook.ui.canvas.Viewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** The text being typed on a page. */
@Composable
internal fun TextLayer(model: LessonModel, spread: Spread?, viewport: Viewport, screen: Size) {
    val edit = model.editing
    LaunchedEffect(edit == null) { if (edit == null) viewport.settle() }
    if (edit == null) return
    LaunchedEffect(edit) {
        snapshotFlow { edit.field.text.toString() }.collectLatest {
            // Not with every letter, because each time the whole lesson is written.
            delay(1_000)
            model.saveText()
        }
    }
    val placed = spread?.pages?.firstOrNull { it.ref.id == edit.pageId } ?: return
    val page = placed.ref.page
    PlacedTextField(
        box = edit.box,
        field = edit.field,
        style = PagePainter.textStyle(edit.box, page.paper == Paper.Ruled),
        origin = placed.offset,
        viewport = viewport,
        screen = screen,
        below = 0f,
        onWidth = { change ->
            model.styleText {
                val most = page.width - it.frame.x
                it.copy(frame = it.frame.copy(width = (it.frame.width + change).coerceIn(minOf(60f, most), most)))
            }
        },
        onMove = model::moveText,
        onMoved = model::dropText,
    )
}
