package io.github.max786.sidebook.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.TextBox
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
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density)
    val placement = viewport.placement
    val corner = placement.toScreen(origin + Offset(box.frame.x, box.frame.y))
    val focus = remember(box.id) { FocusRequester() }
    var height by remember(box.id) { mutableIntStateOf(0) }
    LaunchedEffect(box.id) { focus.requestFocus() }

    // Keeps the line being typed above the keyboard.
    val bottom by rememberUpdatedState(corner.y + height)
    LaunchedEffect(keyboard, height, screen) {
        val limit = screen.height + below - keyboard - with(density) { 20.dp.toPx() }
        if (keyboard > 0 && bottom > limit) viewport.lift(limit - bottom)
    }
    var wasLifted by remember { mutableStateOf(false) }
    LaunchedEffect(keyboard > 0) {
        if (keyboard > 0) wasLifted = true else if (wasLifted) viewport.settle()
    }

    val scale by rememberUpdatedState(placement.scale)
    val resize by rememberUpdatedState(onWidth)
    Box(modifier.offset { IntOffset(corner.x.roundToInt(), corner.y.roundToInt()) }) {
        CompositionLocalProvider(LocalDensity provides Density(placement.scale, 1f)) {
            BasicTextField(
                state = field,
                textStyle = style,
                cursorBrush = SolidColor(style.color),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .width(box.frame.width.roundToInt().dp)
                    .onSizeChanged { height = it.height }
                    .focusRequester(focus),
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

private val Handle = Color(0xFF17191C)
