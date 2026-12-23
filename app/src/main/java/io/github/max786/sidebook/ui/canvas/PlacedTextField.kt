package io.github.max786.sidebook.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.TextBox
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A text field lying on a page or a clip. It uses the same style and width as the painter that
 * draws finished text, so nothing moves when typing starts or ends.
 */
@Composable
fun PlacedTextField(
    box: TextBox,
    field: TextFieldState,
    style: TextStyle,
    /** Corner of the page the text is on. */
    origin: Offset,
    viewport: Viewport,
    screen: Size,
    /** Pixels of the window that lie below [screen]. */
    below: Float,
    onWidth: (change: Float) -> Unit,
    onMove: (by: Offset) -> Unit,
    onMoved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density)
    val placement = viewport.placement
    val place by rememberUpdatedState(origin + Offset(box.frame.x, box.frame.y))
    val corner = placement.toScreen(place)
    val focus = remember(box.id) { FocusRequester() }
    LaunchedEffect(box.id) { focus.requestFocus() }

    // Keeps the line with the cursor in sight above the keyboard, however long the text is. Some keyboards are not on
    // the screen, or float over it. Then the line only has to stay on the screen.
    var layout by remember(box.id) { mutableStateOf<() -> TextLayoutResult?>({ null }) }
    var moves by remember { mutableIntStateOf(0) }
    LaunchedEffect(box.id, keyboard, screen, viewport.base, moves) {
        if (keyboard == 0 && viewport.filling == Filling.Whole) return@LaunchedEffect
        val lowest = min(viewport.area.bottom, screen.height + below - keyboard) - with(density) { 20.dp.toPx() }
        if (keyboard > 0) viewport.makeRoom(viewport.area.bottom - lowest)
        var zoom = viewport.zoom
        snapshotFlow { layout()?.run { getCursorRect(field.selection.end.coerceAtMost(layoutInput.text.length)) } }.collect { line ->
            // Fingers that zoom decide themselves what is in sight.
            val isZooming = viewport.zoom != zoom
            zoom = viewport.zoom
            if (line == null || isZooming) return@collect
            // The field is laid out in pixels of the screen.
            val from = viewport.placement.toScreen(place).y
            val tooHigh = viewport.area.top - (from + line.top)
            val tooLow = from + line.bottom - lowest
            if (tooLow > 0f) viewport.lift(-tooLow) else if (tooHigh > 0f) viewport.lift(min(tooHigh, -tooLow))
        }
    }
    LaunchedEffect(keyboard > 0) {
        if (keyboard > 0) return@LaunchedEffect
        viewport.letDown()
        viewport.settle()
    }
    DisposableEffect(viewport) { onDispose { viewport.letDown() } }

    val scale by rememberUpdatedState(placement.scale)
    val resize by rememberUpdatedState(onWidth)
    val move by rememberUpdatedState(onMove)
    val moved by rememberUpdatedState(onMoved)
    Box(modifier.offset { IntOffset(corner.x.roundToInt(), corner.y.roundToInt()) }) {
        CompositionLocalProvider(
            LocalDensity provides Density(placement.scale, 1f),
            // Paper is light in the dark theme, too, and a video can be dark in the light one. The letters are seen on both.
            LocalTextSelectionColors provides TextSelectionColors(handleColor = style.color, backgroundColor = style.color.copy(alpha = 0.25f)),
        ) {
            BasicTextField(
                state = field,
                textStyle = style,
                cursorBrush = SolidColor(style.color),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                onTextLayout = { layout = it },
                modifier = Modifier
                    .width(box.frame.width.roundToInt().dp)
                    .focusRequester(focus)
                    .pointerInput(box.id) {
                        dragWithFinger(onDrag = { move(it / scale) }) {
                            moved()
                            moves++
                        }
                    },
            )
        }
        Box(Modifier.matchParentSize().border(1.dp, Handle.copy(alpha = 0.35f), RoundedCornerShape(3.dp)))
        // Drag to make the text wider or narrower.
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 22.dp)
                .size(44.dp)
                .pointerInput(box.id) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        resize(drag.x / scale)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(width = 8.dp, height = 26.dp).background(Color.White, CircleShape).border(1.5.dp, Handle, CircleShape))
        }
    }
}

/** A finger that drags the text moves it. Holding still first selects words, as in any text field. */
private suspend fun PointerInputScope.dragWithFinger(onDrag: (Offset) -> Unit, onEnd: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    if (!down.isFinger) return@awaitEachGesture
    var way = Offset.Zero
    var isDrag = false
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
        val by = change.positionChange()
        if (!isDrag) {
            if (!change.pressed || change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
            way += by
            isDrag = way.getDistance() > viewConfiguration.touchSlop
        } else {
            onDrag(by)
        }
        if (isDrag) change.consume()
        if (!change.pressed) break
    }
    if (isDrag) onEnd()
}

private val Handle = Color(0xFF17191C)
