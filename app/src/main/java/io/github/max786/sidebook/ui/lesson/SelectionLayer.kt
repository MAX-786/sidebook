package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.data.PenColors
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.canvas.Placement
import io.github.max786.sidebook.ui.canvas.drawSelectionLine
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.theme.Theme
import kotlin.math.roundToInt

private val Mark = Color(0xFF17191C)

/** Frames what is selected. While it is moved or resized, draws it above the page. */
@Composable
internal fun SelectionOutline(model: LessonModel, spread: Spread?, placement: Placement) {
    val selection = model.selection ?: return
    val placed = spread?.pages?.firstOrNull { it.ref.id == selection.pageId } ?: return
    val page = placed.ref.page
    val pictures = rememberPictures(placed.ref.lessonId, page)
    val painter = LocalContext.current.graph.painter
    val strokes = remember(selection.strokes, model.inkOf(page.id)) {
        model.inkOf(page.id).orEmpty().filter { it in selection.strokes }
    }
    Canvas(Modifier.fillMaxSize()) {
        if (selection.shift != Offset.Zero || selection.scale != 1f) {
            val corner = placement.toScreen(placed.offset + selection.shown.topLeft)
            val scale = placement.scale * selection.scale
            withTransform({
                translate(corner.x, corner.y)
                scale(scale, scale, Offset.Zero)
                translate(-selection.bounds.left, -selection.bounds.top)
            }) {
                val elements = page.elements.filter { it.id in selection.elementIds }
                with(painter) {
                    drawPictures(elements) { pictures[it] }
                    drawTexts(elements.filterIsInstance<TextBox>(), ruled = page.paper == Paper.Ruled)
                    drawInk(strokes, scale)
                }
            }
        }
        val frame = outlineOf(selection.onScreen(placed, placement), density)
        drawSelectionLine(Path().apply { addRect(frame) })
        drawCircle(Mark, 8.dp.toPx(), frame.bottomRight)
        drawCircle(Color.White, 8.dp.toPx(), frame.bottomRight, style = Stroke(2.dp.toPx()))
    }
}

/** The line around what lies in [frame] on the screen. The handle to resize it sits on the lower right corner. */
internal fun outlineOf(frame: Rect, dp: Float): Rect = frame.inflate(6 * dp)

private fun Selection.onScreen(placed: PlacedPage, placement: Placement): Rect = Rect(
    placement.toScreen(placed.offset + shown.topLeft),
    placement.toScreen(placed.offset + shown.bottomRight),
)

/** What can be done with the selection, next to it. */
@Composable
internal fun SelectionBar(
    model: LessonModel,
    spread: Spread?,
    placement: Placement,
    /** Where pages can be seen. */
    seen: Rect,
    /** Where buttons can be, between the bar at the top and what lies below or beside the page. */
    free: Rect,
    onOpenClip: (PageRef, Clip) -> Unit,
) {
    val selection = model.selection ?: return
    val placed = spread?.pages?.firstOrNull { it.ref.id == selection.pageId } ?: return
    if (selection.shift != Offset.Zero || selection.scale != 1f) return
    val frame = selection.onScreen(placed, placement)
    // The pages were moved on.
    if (!frame.overlaps(seen)) return
    val element = model.selectedElement()
    val hasColor = selection.strokes.isNotEmpty() || element is TextBox || selection.elementIds.size > 1
    var picksColor by remember(selection.pageId, selection.elementIds) { mutableStateOf(false) }
    val colors = Theme.colors
    val shape = RoundedCornerShape(15.dp)
    Row(
        Modifier
            .beside(frame, free)
            .shadow(10.dp, shape)
            .background(colors.sheet, shape)
            .border(1.dp, colors.line, shape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (element is Clip) {
            SbIconButton(Icons.Play, "Open clip", { onOpenClip(placed.ref, element) }, size = 46.dp)
        }
        if (element is TextBox) {
            SbIconButton(Icons.Text, "Edit text", model::editSelectedText, size = 46.dp)
        }
        if (hasColor) {
            Box {
                ColorButton(
                    color = (element as? TextBox)?.color ?: selection.strokes.firstOrNull()?.color ?: PenColors.Black,
                    onClick = { picksColor = true },
                )
                Popover(picksColor, onDismiss = { picksColor = false }) {
                    Palette(PenColors.forPaper, selected = null) {
                        model.recolorSelection(it)
                        picksColor = false
                    }
                }
            }
        }
        SbIconButton(Icons.Copy, "Duplicate", model::duplicateSelection, size = 46.dp)
        SbIconButton(Icons.Trash, "Delete", model::deleteSelection, size = 46.dp)
    }
}

/** Above [frame], or below it when there is no room, and always inside [free]. */
private fun Modifier.beside(frame: Rect, free: Rect) = layout { measurable, _ ->
    val bar = measurable.measure(Constraints())
    val gap = 16.dp.toPx()
    val edge = 8.dp.toPx()
    val x = (frame.center.x - bar.width / 2).coerceIn(free.left + edge, (free.right - bar.width - edge).coerceAtLeast(free.left + edge))
    val above = frame.top - gap - bar.height
    val below = frame.bottom + gap
    val y = when {
        above >= free.top -> above
        below + bar.height <= free.bottom - edge -> below
        else -> frame.top + gap
    }
    val lowest = (free.bottom - bar.height).coerceAtLeast(free.top)
    layout(bar.width, bar.height) { bar.place(x.roundToInt(), y.coerceIn(free.top, lowest).roundToInt()) }
}
