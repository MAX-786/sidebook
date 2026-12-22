package io.github.max786.sidebook.ui.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.AppGraph
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.capture.OverlayActions
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.TapAction
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuDivider
import io.github.max786.sidebook.ui.kit.Segmented
import io.github.max786.sidebook.ui.kit.countOf
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

/** Everything besides the quick tap. Opens where the tab was held, a touch beside it closes it. */
@Composable
fun CapturePanel(
    graph: AppGraph,
    /** The place of the tab, and the part of the screen the panel may use. */
    tab: IntRect,
    safeArea: IntRect,
    onRight: Boolean,
    canGoBack: Boolean,
    /** A part of the screen was chosen, for the way the device is held now. */
    hasArea: Boolean,
    actions: OverlayActions,
    onClose: () -> Unit,
) {
    val colors = Theme.colors
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    // A phone on its side, the way videos are watched, has no room for a list of everything.
    val isLow = with(density) { safeArea.height.toDp() } < 450.dp
    // Large letters need more room, up to all there is.
    val width = 284.dp * density.fontScale.coerceIn(1f, 1.5f)
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(170, easing = EaseOutStrong)) }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } }.semantics {
                contentDescription = "Close"
                role = Role.Button
                onClick {
                    onClose()
                    true
                }
            },
        )
        Column(
            Modifier
                .layout { measurable, window ->
                    val margin = 12.dp.roundToPx()
                    // On Android 10, the window ends at the bar with the buttons.
                    val right = minOf(safeArea.right, window.maxWidth)
                    val bottom = minOf(safeArea.bottom, window.maxHeight)
                    val panel = measurable.measure(
                        Constraints(maxWidth = right - safeArea.left - 2 * margin, maxHeight = bottom - safeArea.top - 2 * margin),
                    )
                    val x = if (onRight) right - margin - panel.width else safeArea.left + margin
                    val lowest = bottom - margin - panel.height
                    val y = (tab.center.y - panel.height / 2).coerceIn(safeArea.top + margin, maxOf(lowest, safeArea.top + margin))
                    layout(panel.width, panel.height) { panel.place(x, y) }
                }
                .graphicsLayer {
                    alpha = appear.value
                    if (!reducedMotion) {
                        scaleX = 0.93f + 0.07f * appear.value
                        scaleY = scaleX
                    }
                    transformOrigin = TransformOrigin(if (onRight) 1f else 0f, 0.5f)
                }
                .width(width)
                .background(colors.sheet, RoundedCornerShape(22.dp))
                .border(1.dp, colors.line, RoundedCornerShape(22.dp))
                // Touches between the rows must not close the panel.
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(8.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            val library by graph.notes.library.collectAsState()
            val target by graph.capture.target.collectAsState()
            val settings by graph.settings.state.collectAsState()
            var isChoosing by remember { mutableStateOf(false) }
            Header(library, target, isChoosing, isLow) { isChoosing = !isChoosing }
            if (isChoosing) {
                Lessons(library, target) {
                    actions.onAim(it)
                    isChoosing = false
                }
            } else {
                Segmented(
                    options = TapAction.entries,
                    selected = settings.tap,
                    onSelect = { choice ->
                        graph.settings.update { it.copy(tap = choice) }
                        if (choice == TapAction.Area && !hasArea) actions.onChooseArea()
                    },
                    label = { if (it == TapAction.WholeScreen) "Whole screen" else "My area" },
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 8.dp),
                )
                val height = if (isLow) 50.dp else 54.dp
                Line(Icons.Capture, "Screenshot", height = height, isMain = true, onClick = actions::onScreenshot)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Line(Icons.Clip, "Record a clip", Modifier.weight(1f), height) { actions.onRecord(fromBefore = false) }
                    if (canGoBack) {
                        Box(
                            Modifier
                                .pressable(RoundedCornerShape(14.dp), label = "Record, starting 10 seconds back") { actions.onRecord(fromBefore = true) }
                                .height(height)
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Last 10 s", style = Type.meta, color = colors.inkSoft)
                        }
                    }
                }
                val area = if (hasArea) "Change my area" else "Choose an area"
                val write = "Write without capture"
                val stop = "Stop capturing"
                if (isLow) {
                    Row {
                        Tile(Icons.Area, "Area", area, onClick = actions::onChooseArea)
                        Tile(Icons.Write, "Write", write, onClick = actions::onWrite)
                        Tile(Icons.Stop, "Stop", stop, color = colors.inkSoft, onClick = actions::onStop)
                    }
                } else {
                    Line(Icons.Area, area, onClick = actions::onChooseArea)
                    Line(Icons.Write, write, onClick = actions::onWrite)
                    MenuDivider()
                    Line(Icons.Stop, stop, color = colors.inkSoft, onClick = actions::onStop)
                }
            }
        }
    }
}

@Composable
private fun Header(library: Library, target: CaptureTarget?, isOpen: Boolean, isLow: Boolean, onClick: () -> Unit) {
    val lesson = (target as? CaptureTarget.Into)?.let { library.lesson(it.lessonId) }
    val place = target as? CaptureTarget.NewLesson
    val notebook = library.notebook(lesson?.notebookId ?: place?.notebookId ?: "")
    val section = notebook?.section(lesson?.sectionId ?: place?.sectionId)
    val pages = lesson?.let { countOf(it.pages.size, "page", none = "no") }
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(RoundedCornerShape(14.dp), label = if (isOpen) "Close the list" else "Choose another lesson", pressedScale = 0.985f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (isLow) 8.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(lesson?.title ?: "New lesson", style = Type.name, color = Theme.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(notebook?.name, section?.name, pages).joinToString(", "),
                style = Type.meta, color = Theme.colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(if (isOpen) Icons.Up else Icons.Down, null, tint = Theme.colors.inkSoft, modifier = Modifier.padding(start = 8.dp).size(20.dp))
    }
}

/** The lessons next to the current one, the ones used last first. */
@Composable
private fun Lessons(library: Library, target: CaptureTarget?, onAim: (CaptureTarget) -> Unit) {
    val current = (target as? CaptureTarget.Into)?.let { library.lesson(it.lessonId) }
    val place = target as? CaptureTarget.NewLesson
    val notebookId = current?.notebookId ?: place?.notebookId ?: return
    val sectionId = library.notebook(notebookId)?.section(current?.sectionId ?: place?.sectionId)?.id
    val near = library.lessons
        .filter { it.notebookId == notebookId && (sectionId == null || it.sectionId == sectionId) }
        .sortedByDescending { it.usedAt }
        .take(12)
    Column(Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState())) {
        Line(Icons.Plus, "New lesson") { onAim(CaptureTarget.NewLesson(notebookId, sectionId, isChosen = true)) }
        for (lesson in near) {
            Line(if (lesson.id == current?.id) Icons.Check else null, lesson.title) { onAim(CaptureTarget.Into(lesson.id, isChosen = true)) }
        }
    }
}

@Composable
private fun Line(
    icon: ImageVector?,
    text: String,
    modifier: Modifier = Modifier,
    height: Dp = 54.dp,
    isMain: Boolean = false,
    color: Color = Theme.colors.ink,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val content = if (isMain) Theme.colors.onSignal else color
    Row(
        modifier
            .fillMaxWidth()
            .pressable(shape, pressedScale = 0.985f, onClick = onClick)
            .background(if (isMain) Theme.colors.signal else Color.Transparent, shape)
            .height(height)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(end = 14.dp).size(22.dp).clearAndSetSemantics { }) {
            if (icon != null) Icon(icon, null, tint = content, modifier = Modifier.fillMaxSize())
        }
        Text(text, style = Type.label, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One of a few beside each other, where a [Line] each would take too much height. */
@Composable
private fun RowScope.Tile(icon: ImageVector, text: String, description: String, color: Color = Theme.colors.ink, onClick: () -> Unit) {
    Column(
        Modifier
            .weight(1f)
            .pressable(RoundedCornerShape(14.dp), onClick = onClick)
            .height(56.dp)
            .clearAndSetSemantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(21.dp))
        Text(text, style = Type.meta, color = color, maxLines = 1)
    }
}
