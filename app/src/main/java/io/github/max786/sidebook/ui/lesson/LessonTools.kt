package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.PenColors
import io.github.max786.sidebook.data.PenSettings
import io.github.max786.sidebook.ui.kit.ColorDot
import io.github.max786.sidebook.ui.kit.Divider
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbSlider
import io.github.max786.sidebook.ui.kit.Segmented
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.Kalam
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlin.math.roundToInt

private val Tool.icon: ImageVector
    get() = when (this) {
        Tool.Pen -> Icons.Pen
        Tool.Highlighter -> Icons.Highlighter
        Tool.Eraser -> Icons.Eraser
        Tool.Text -> Icons.Text
        Tool.Select -> Icons.Lasso
    }

private val Tool.label: String
    get() = when (this) {
        Tool.Pen -> "Pen"
        Tool.Highlighter -> "Highlighter"
        Tool.Eraser -> "Eraser"
        Tool.Text -> "Text"
        Tool.Select -> "Select"
    }

/**
 * Everything to write with. Tapping the tool in use, or the colour in use, opens its options, so
 * they are out of the way until they are wanted.
 */
@Composable
internal fun ToolGroup(
    model: LessonModel,
    pen: PenSettings,
    onPen: ((PenSettings) -> PenSettings) -> Unit,
    /** The page that is open, when others can be in sight as well. */
    number: Int?,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    var options by remember { mutableStateOf<Tool?>(null) }
    var palette by remember { mutableStateOf<Int?>(null) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.background(Theme.colors.sheet, shape).height(52.dp).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (tool in Tool.entries) {
            Box {
                ToolButton(tool.icon, tool.label, selected = model.tool == tool) {
                    if (model.tool == tool && tool != Tool.Select) options = tool else model.pick(tool)
                }
                Popover(options == tool, onDismiss = { options = null }) {
                    ToolOptions(tool, model, pen, onPen, number) { options = null }
                }
            }
        }
        Divider(Modifier.padding(horizontal = if (compact) 2.dp else 6.dp))

        val highlights = model.tool == Tool.Highlighter
        val colors = if (highlights) pen.highlighterColors else pen.colors
        val index = if (highlights) pen.highlighterIndex else pen.colorIndex
        val usesColor = model.tool != Tool.Eraser && model.tool != Tool.Select
        fun pick(i: Int) {
            onPen { if (highlights) it.copy(highlighterIndex = i) else it.copy(colorIndex = i) }
            if (!usesColor) model.pick(Tool.Pen)
            if (model.tool == Tool.Text) model.styleText { it.copy(color = colors[i]) }
        }
        val shown = if (compact) listOf(index) else colors.indices.toList()
        for (i in shown) {
            Box {
                ColorDot(
                    color = Color(colors[i]),
                    label = PenColors.name(colors[i]),
                    selected = usesColor && i == index,
                    onClick = { if (usesColor && i == index) palette = i else pick(i) },
                    touch = 40.dp,
                    onLongClickLabel = "Change this colour",
                    onLongClick = {
                        pick(i)
                        palette = i
                    },
                )
                Popover(palette == i, onDismiss = { palette = null }) {
                    Palette(if (highlights) PenColors.forHighlighter else PenColors.forPaper, selected = colors[i]) { color ->
                        onPen {
                            if (highlights) it.copy(highlighterColors = it.highlighterColors.replaced(i, color))
                            else it.copy(colors = it.colors.replaced(i, color))
                        }
                        if (model.tool == Tool.Text) model.styleText { it.copy(color = color) }
                        palette = null
                    }
                }
            }
        }
        if (!compact) Divider(Modifier.padding(horizontal = 6.dp))
        if (!compact) {
            var sizing by remember { mutableStateOf(false) }
            Box {
                SizeButton(model.tool, pen) { sizing = true }
                Popover(sizing, onDismiss = { sizing = false }) {
                    val tool = if (usesColor) model.tool else Tool.Pen
                    ToolOptions(tool, model, pen, onPen, number) { sizing = false }
                }
            }
        }
    }
}

internal fun List<Int>.replaced(index: Int, color: Int): List<Int> {
    val present = indexOf(color)
    // Picking a colour that is already in the toolbar swaps the two.
    return mapIndexed { i, old ->
        when (i) {
            index -> color
            present -> this[index]
            else -> old
        }
    }
}

@Composable
internal fun ToolButton(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = Theme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .semantics {
                contentDescription = label
                this.selected = selected
            }
            .pressable(shape, pressedScale = 0.92f, onClick = onClick)
            .background(if (selected) colors.ink else Color.Transparent, shape)
            .size(width = 46.dp, height = 44.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) colors.sheet else colors.inkSoft, modifier = Modifier.size(23.dp))
    }
}

/** Shows how thick the line is, or how large the text. */
@Composable
private fun SizeButton(tool: Tool, pen: PenSettings, onClick: () -> Unit) {
    val colors = Theme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .semantics { contentDescription = if (tool == Tool.Text) "Text size" else "Thickness" }
            .pressable(shape, pressedScale = 0.92f, onClick = onClick)
            .size(width = 46.dp, height = 44.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (tool == Tool.Text) {
            Text(pen.textSize.roundToInt().toString(), style = Type.label, color = colors.ink)
        } else {
            val highlights = tool == Tool.Highlighter
            Canvas(Modifier.size(24.dp)) {
                if (highlights) {
                    val h = (pen.highlighterSize * 0.55f).coerceIn(4f, 20f).dp.toPx()
                    drawRoundRect(colors.ink, Offset(0f, center.y - h / 2), Size(size.width, h), CornerRadius(3.dp.toPx()))
                } else {
                    drawCircle(colors.ink, (pen.penSize * 1.5f).coerceIn(2f, 11f).dp.toPx())
                }
            }
        }
    }
}

@Composable
private fun ToolOptions(
    tool: Tool,
    model: LessonModel,
    pen: PenSettings,
    onPen: ((PenSettings) -> PenSettings) -> Unit,
    number: Int?,
    onClose: () -> Unit,
) {
    Column(Modifier.width(300.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (tool) {
            Tool.Pen -> {
                Text("Thickness", style = Type.meta, color = Theme.colors.inkSoft)
                LinePreview(Color(pen.color), pen.penSize)
                SbSlider(pen.penSize, { size -> onPen { it.copy(penSize = size) } }, 0.8f..9f, "Thickness")
            }
            Tool.Highlighter -> {
                Text("Thickness", style = Type.meta, color = Theme.colors.inkSoft)
                LinePreview(Color(pen.highlighterColor), pen.highlighterSize)
                SbSlider(pen.highlighterSize, { size -> onPen { it.copy(highlighterSize = size) } }, 6f..32f, "Thickness")
            }
            Tool.Eraser -> {
                Text("Removes", style = Type.meta, color = Theme.colors.inkSoft)
                Segmented(
                    options = listOf(true, false),
                    selected = pen.eraseWholeStrokes,
                    onSelect = { whole -> onPen { it.copy(eraseWholeStrokes = whole) } },
                    label = { if (it) "Whole strokes" else "Only what it touches" },
                )
                val pageId = if (model.behindLast) null else model.currentPageId
                MenuItem(
                    if (number == null) "Clear all ink on this page" else "Clear all ink on page $number",
                    icon = Icons.Trash,
                    enabled = pageId != null && model.hasInk(pageId),
                    onClick = {
                        pageId?.let(model::clearInk)
                        onClose()
                    },
                )
            }
            Tool.Text -> {
                Segmented(
                    options = listOf(false, true),
                    selected = pen.textHand,
                    onSelect = { hand ->
                        onPen { it.copy(textHand = hand) }
                        model.styleText { it.copy(hand = hand) }
                    },
                    label = { if (it) "Handwriting" else "Print" },
                )
                Text(
                    "Size ${pen.textSize.roundToInt()}",
                    style = Type.meta,
                    color = Theme.colors.inkSoft,
                )
                SbSlider(
                    pen.textSize,
                    { size ->
                        val whole = size.roundToInt().toFloat()
                        onPen { it.copy(textSize = whole) }
                        model.styleText { it.copy(size = whole) }
                    },
                    10f..56f,
                    "Text size",
                )
                Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.CenterStart) {
                    Text(
                        "Left hand first",
                        style = Type.body.copy(
                            fontFamily = if (pen.textHand) Kalam else Type.body.fontFamily,
                            fontSize = Type.body.fontSize * (pen.textSize / 16f).coerceIn(0.7f, 2.2f),
                        ),
                        maxLines = 1,
                    )
                }
            }
            Tool.Select -> Unit
        }
    }
}

/** A line as it will look on the page. */
@Composable
internal fun LinePreview(color: Color, thickness: Float, paper: Color = Theme.colors.paper) {
    Canvas(Modifier.fillMaxWidth().height(64.dp).background(paper, RoundedCornerShape(10.dp))) {
        val path = Path().apply {
            moveTo(size.width * 0.12f, size.height * 0.62f)
            cubicTo(
                size.width * 0.34f, size.height * 0.05f,
                size.width * 0.52f, size.height * 1.05f,
                size.width * 0.88f, size.height * 0.36f,
            )
        }
        drawPath(path, color, style = Stroke((thickness * 1.15f).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun ColorButton(color: Int, onClick: () -> Unit) {
    ColorDot(Color(color), "Colour", selected = false, onClick = onClick, dot = 22.dp, touch = 46.dp)
}

@Composable
internal fun Palette(colors: List<Int>, selected: Int?, onPick: (Int) -> Unit) {
    FlowRow(Modifier.padding(4.dp), maxItemsInEachRow = 4) {
        for (color in colors) {
            ColorDot(Color(color), PenColors.name(color), color == selected, { onPick(color) }, dot = 27.dp, touch = 50.dp)
        }
    }
}
