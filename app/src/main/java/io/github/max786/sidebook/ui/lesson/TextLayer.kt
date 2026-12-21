package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.ink.PagePainter
import io.github.max786.sidebook.ui.canvas.Viewport
import kotlin.math.roundToInt

/**
 * The text field on the page. It uses the same style and width as the painter that draws finished
 * text, so nothing moves when typing starts or ends.
 */
@Composable
internal fun TextLayer(model: LessonModel, spread: Spread?, viewport: Viewport, screen: Size) {
    val edit = model.editing
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density)
    LaunchedEffect(edit == null) { if (edit == null) viewport.settle() }
    if (edit == null) return
    val placed = spread?.pages?.firstOrNull { it.ref.id == edit.pageId } ?: return

    val placement = viewport.placement
    val box = edit.box
    val corner = placement.toScreen(placed.offset + Offset(box.frame.x, box.frame.y))
    val focus = remember(box.id) { FocusRequester() }
    var height by remember(box.id) { mutableIntStateOf(0) }
    LaunchedEffect(box.id) { focus.requestFocus() }

    // Keeps the line being typed above the keyboard.
    val bottom by rememberUpdatedState(corner.y + height)
    LaunchedEffect(keyboard, height, screen) {
        val limit = screen.height - keyboard - with(density) { 20.dp.toPx() }
        if (keyboard > 0 && bottom > limit) viewport.lift(limit - bottom)
    }

    val scale = placement.scale
    val scaleNow by rememberUpdatedState(scale)
    val tint = Color(0xFF17191C)
    Box(Modifier.offset { IntOffset(corner.x.roundToInt(), corner.y.roundToInt()) }) {
        CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) {
            BasicTextField(
                state = edit.field,
                textStyle = PagePainter.textStyle(box, placed.ref.page.paper == Paper.Ruled),
                cursorBrush = SolidColor(Color(box.color)),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .width(box.frame.width.roundToInt().dp)
                    .onSizeChanged { height = it.height }
                    .focusRequester(focus),
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .offsetOutline(tint),
        )
        // Drag to make the text wider or narrower.
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 22.dp)
                .size(44.dp)
                .pointerInput(box.id) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        model.styleText {
                            val most = placed.ref.page.width - it.frame.x
                            it.copy(frame = it.frame.copy(width = (it.frame.width + drag.x / scaleNow).coerceIn(60f.coerceAtMost(most), most)))
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(width = 8.dp, height = 26.dp).background(Color.White, CircleShape).border(1.5.dp, tint, CircleShape))
        }
    }
}

private fun Modifier.offsetOutline(color: Color) = this
    .fillMaxWidth()
    .fillMaxHeight()
    .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(3.dp))
