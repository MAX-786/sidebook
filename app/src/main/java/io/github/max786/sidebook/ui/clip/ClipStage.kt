package io.github.max786.sidebook.ui.clip

import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.toSize
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.InkTool
import io.github.max786.sidebook.ink.PagePainter
import io.github.max786.sidebook.ink.brush
import io.github.max786.sidebook.ui.canvas.PlacedTextField
import io.github.max786.sidebook.ui.canvas.SurfaceTouch
import io.github.max786.sidebook.ui.canvas.Viewport
import io.github.max786.sidebook.ui.canvas.WetInkLayer
import io.github.max786.sidebook.ui.canvas.awaitPen
import io.github.max786.sidebook.ui.canvas.drawEraser
import io.github.max786.sidebook.ui.canvas.fit
import io.github.max786.sidebook.ui.canvas.follow
import io.github.max786.sidebook.ui.canvas.isPen
import io.github.max786.sidebook.ui.canvas.write
import io.github.max786.sidebook.ui.kit.Fade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

/** The clip itself, with the notes that belong to the moment it is at. Writing on it stops it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ClipStage(
    model: ClipModel,
    clip: Clip,
    player: ClipPlayer,
    poster: ImageBitmap?,
    settings: Settings,
    viewport: Viewport,
    onPenSeen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val touch = remember(model, player, viewport, view) { ClipTouch(model, player, viewport, view, scope) }
    val video = Size(clip.videoWidth.toFloat(), clip.videoHeight.toFloat())
    touch.dp = LocalDensity.current.density
    touch.settings = settings
    touch.onPenSeen = onPenSeen
    touch.sheet = Rect(Offset.Zero, video)
    touch.unit = clip.unit
    SideEffect { viewport.open(clip.id, video) }

    Box(
        modifier.fillMaxSize().clipToBounds().onGloballyPositioned {
            touch.size = it.size.toSize()
            touch.below = it.findRootCoordinates().size.height - it.boundsInRoot().bottom
        },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .motionEventSpy { touch.see(it) }
                .pointerInput(touch) { handleTouches(touch) },
        ) {
            Video(clip, player, poster, viewport)

            val shown by remember(model, clip, player) { derivedStateOf { model.shown(clip, player.positionMs).mapTo(HashSet()) { it.id } } }
            for (mark in clip.marks) {
                key(mark.id) {
                    Fade(mark.id in shown && !model.notesHidden) {
                        Note(mark, model.ink?.get(mark.id).orEmpty(), video, viewport, typing = model.editing?.box?.id)
                    }
                }
            }

            WetInkLayer(touch.wet)
            Canvas(Modifier.fillMaxSize()) { touch.eraser?.let { drawEraser(it, touch.eraserRadius) } }
        }
        val typing = model.editing
        LaunchedEffect(typing == null) { if (typing == null) viewport.settle() }
        if (typing != null) {
            PlacedTextField(
                box = typing.box,
                field = typing.field,
                style = PagePainter.textStyle(typing.box, ruled = false, onVideo = true),
                origin = Offset.Zero,
                viewport = viewport,
                screen = touch.size,
                below = touch.below,
                onWidth = model::widenText,
                onMove = model::moveText,
                onMoved = model::dropText,
            )
        }
    }
}

@Composable
private fun Video(clip: Clip, player: ClipPlayer, poster: ImageBitmap?, viewport: Viewport) {
    val density = LocalDensity.current
    val base = fit(Size(clip.videoWidth.toFloat(), clip.videoHeight.toFloat()), viewport.area)
    val width = clip.videoWidth * base.scale
    val height = clip.videoHeight * base.scale
    Box(
        Modifier
            .fillMaxSize()
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .graphicsLayer {
                val placement = viewport.placement
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = placement.origin.x
                translationY = placement.origin.y
                scaleX = placement.scale / base.scale
                scaleY = scaleX
            }
            .size(with(density) { width.toDp() }, with(density) { height.toDp() })
            .semantics { contentDescription = "Clip" },
    ) {
        AndroidEmbeddedExternalSurface(Modifier.fillMaxSize()) {
            onSurface { surface, _, _ ->
                player.show(surface)
                surface.onDestroyed { player.hide(surface) }
            }
        }
        if (!player.hasPicture && poster != null) {
            Image(poster, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
        // While the screen is being made, a picture can get lost. A clip that stands still draws no other one by itself.
        LaunchedEffect(player.hasPicture) {
            if (!player.hasPicture) return@LaunchedEffect
            delay(500)
            player.drawAgain()
        }
    }
}

@Composable
private fun Note(mark: Mark, ink: List<InkStroke>, video: Size, viewport: Viewport, typing: String?) {
    val painter = LocalContext.current.graph.painter
    Canvas(Modifier.fillMaxSize()) {
        val placement = viewport.placement
        withTransform({
            translate(placement.origin.x, placement.origin.y)
            scale(placement.scale, placement.scale, Offset.Zero)
        }) {
            with(painter) {
                drawTexts(mark.texts, onVideo = true, except = typing)
                clipRect(0f, 0f, video.width, video.height) { drawInk(ink, placement.scale) }
            }
        }
    }
}

@Stable
private class ClipTouch(
    val model: ClipModel,
    val player: ClipPlayer,
    viewport: Viewport,
    view: View,
    scope: CoroutineScope,
) : SurfaceTouch(viewport, view, scope) {
    var settings = Settings()

    /** The picture, in pixels of the clip. */
    var sheet = Rect.Zero
    var unit = 1f
    var onPenSeen: () -> Unit = {}
    var size by mutableStateOf(Size.Zero)
    var below by mutableFloatStateOf(0f)
    var eraser by mutableStateOf<Offset?>(null)

    override fun onFingersTapped(count: Int) {
        if (count == 2) model.undo() else if (count == 3) model.redo()
    }

    /** A mouse writes too. Only the first button: the others play, stop and move the clip. */
    fun isForTool(first: PointerInputChange): Boolean =
        if (first.type == PointerType.Mouse) event.buttonState and MotionEvent.BUTTON_PRIMARY.inv() == 0
        else settings.drawWithFinger || canMoveAt(first.position)

    /** True where even a finger that does not draw moves something: on text, while the text tool is chosen. */
    private fun canMoveAt(position: Offset): Boolean =
        model.tool == ClipTool.Text && !model.notesHidden && model.textAt(toPoints(position), player.positionMs) != null
}

private suspend fun PointerInputScope.handleTouches(touch: ClipTouch) = awaitEachGesture {
    val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    var pen: PointerInputChange? = null
    when {
        first.isPen -> pen = first
        touch.isRestingHand(first) -> Unit
        touch.isForTool(first) -> pen = useTool(touch, first, touch.toPoints(first.position))
        else -> pen = moveOrPlay(touch, first)
    }
    // The hand often stays on the screen from one stroke to the next.
    while (true) {
        val next = pen ?: awaitPen() ?: break
        // The pen means what lies under it now. Holding still, the picture can jump to its place.
        val start = touch.toPoints(next.position)
        touch.holdStill()
        touch.onPenSeen()
        pen = useTool(touch, next, start)
    }
}

/** Uses the tool from [start] on, a point of the clip. Returns the pen when it came down while a finger was at work. */
private suspend fun AwaitPointerEventScope.useTool(touch: ClipTouch, first: PointerInputChange, start: Offset): PointerInputChange? {
    val model = touch.model
    // The picture holds still for as long as something is written on it. What is written belongs to this moment.
    touch.player.pause()
    val at = touch.player.positionMs
    model.notesHidden = false
    return when {
        model.tool == ClipTool.Eraser || touch.penErases(first) -> erase(touch, first, start, at)
        model.tool == ClipTool.Text -> placeText(touch, first, start, at)
        else -> {
            model.finishText()
            val pen = touch.settings.pen
            val brush = InkTool.Pen.brush(pen.clipColor, pen.clipPenSize * touch.unit)
            write(touch, first, touch.sheet, InkTool.Pen, brush) { model.write(listOf(it), at) }
        }
    }
}

/** A tap starts typing. Dragging text that is already there moves it. */
private suspend fun AwaitPointerEventScope.placeText(touch: ClipTouch, first: PointerInputChange, start: Offset, at: Long): PointerInputChange? {
    first.consume()
    val model = touch.model
    val scale = touch.viewport.placement.scale
    var moved = Offset.Zero
    var isDrag = false
    var held: TextBox? = null
    val end = follow(touch, first) { change ->
        moved += change.positionChangeIgnoreConsumed()
        if (!isDrag && moved.getDistance() > viewConfiguration.touchSlop) {
            isDrag = true
            moved = Offset.Zero
            model.finishText()
            model.textAt(start, at)?.let { (mark, box) ->
                held = box
                model.select(mark.id)
                model.beginGesture()
            }
        }
        held?.let { model.dragText(it, moved / scale) }
    }
    held?.let {
        if (!end.completed) model.dragText(it, Offset.Zero)
        model.endGesture()
    }
    if (end.completed && !isDrag) model.editTextAt(start, at)
    return end.pen
}

private suspend fun AwaitPointerEventScope.erase(touch: ClipTouch, first: PointerInputChange, start: Offset, at: Long): PointerInputChange? {
    first.consume()
    val model = touch.model
    val radius = touch.eraserRadius / touch.viewport.placement.scale
    val whole = touch.settings.pen.eraseWholeStrokes
    var last = touch.toPoints(first.position)
    model.finishText()
    model.beginGesture()
    model.erase(at, start, start, radius, whole)
    touch.eraser = first.position
    try {
        // The first of two fingers erases nothing, and neither does the hand that holds the pen.
        val onPinch = {
            touch.eraser = null
            model.cancelErasing()
        }
        val end = follow(touch, first, onPinch) { change ->
            for (position in change.historical.map { it.position } + change.position) {
                val point = touch.toPoints(position)
                model.erase(at, last, point, radius, whole)
                last = point
            }
            touch.eraser = change.position
        }
        if (!first.isPen && end.pen != null) model.cancelErasing()
        return end.pen
    } finally {
        touch.eraser = null
        model.endGesture()
    }
}

/** A finger plays and stops the clip with a tap, or says where to type. It moves the clip when it is zoomed in. */
private suspend fun AwaitPointerEventScope.moveOrPlay(touch: ClipTouch, first: PointerInputChange): PointerInputChange? {
    first.consume()
    touch.stopMotion()
    var moved = 0f
    val end = follow(touch, first) { change ->
        val by = change.positionChangeIgnoreConsumed()
        moved += by.getDistance()
        if (touch.viewport.isZoomed) touch.viewport.pan(by)
    }
    if (!end.completed) return end.pen
    if (moved < viewConfiguration.touchSlop) {
        val model = touch.model
        when {
            model.editing != null -> model.finishText()
            model.tool == ClipTool.Text -> {
                touch.player.pause()
                model.editTextAt(touch.toPoints(first.position), touch.player.positionMs)
            }
            else -> touch.player.toggle()
        }
    } else {
        touch.settle()
    }
    return null
}
