package io.github.max786.sidebook.ui.clip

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.toSize
import androidx.ink.authoring.compose.InProgressStrokes
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.InkTool
import io.github.max786.sidebook.ink.PagePainter
import io.github.max786.sidebook.ink.brush
import io.github.max786.sidebook.ui.canvas.Placement
import io.github.max786.sidebook.ui.canvas.PlacedTextField
import io.github.max786.sidebook.ui.canvas.SurfaceTouch
import io.github.max786.sidebook.ui.canvas.Viewport
import io.github.max786.sidebook.ui.canvas.drawEraser
import io.github.max786.sidebook.ui.canvas.fit
import io.github.max786.sidebook.ui.canvas.follow
import io.github.max786.sidebook.ui.canvas.inkMask
import io.github.max786.sidebook.ui.canvas.isPen
import io.github.max786.sidebook.ui.canvas.letInkWrite
import io.github.max786.sidebook.ui.canvas.rememberWorldTransform
import io.github.max786.sidebook.ui.kit.Fade
import kotlinx.coroutines.CoroutineScope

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
    val touch = remember(model, player, viewport) { ClipTouch(model, player, viewport, scope) }
    val video = Size(clip.videoWidth.toFloat(), clip.videoHeight.toFloat())
    touch.dp = LocalDensity.current.density
    touch.settings = settings
    touch.onPenSeen = onPenSeen
    SideEffect { viewport.open(clip.id, video) }

    Box(modifier.fillMaxSize().onSizeChanged { touch.size = it.toSize() }) {
        Box(
            Modifier
                .fillMaxSize()
                .motionEventSpy { touch.watchButtons(it) }
                .pointerInput(touch) { handleTouches(touch) },
        ) {
            Video(clip, player, poster, viewport)

            val placement = viewport.placement
            val shown by remember(model, clip, player) { derivedStateOf { model.shown(clip, player.positionMs).mapTo(HashSet()) { it.id } } }
            for (mark in clip.marks) {
                key(mark.id) {
                    Fade(mark.id in shown && !model.notesHidden) {
                        Note(mark, model.ink?.get(mark.id).orEmpty(), placement, typing = model.editing?.box?.id)
                    }
                }
            }

            val pen = settings.pen
            val size = pen.clipPenSize * clip.unit
            val brush = if (model.tool == ClipTool.Pen) remember(pen.clipColor, size) { InkTool.Pen.brush(pen.clipColor, size) } else null
            InProgressStrokes(
                defaultBrush = brush,
                nextBrush = { if (touch.mayWrite) brush else null },
                pointerEventToWorldTransform = rememberWorldTransform(placement),
                maskPath = remember(video, placement, touch.size) { inkMask(touch.size, listOf(Rect(Offset.Zero, video)), placement) },
                onStrokesFinished = { strokes -> model.write(strokes.map { InkStroke(InkTool.Pen, it) }, player.positionMs) },
            )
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
                onWidth = { model.widenText(it) },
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
    }
}

@Composable
private fun Note(mark: Mark, ink: List<InkStroke>, placement: Placement, typing: String?) {
    val painter = LocalContext.current.graph.painter
    Canvas(Modifier.fillMaxSize()) {
        withTransform({
            translate(placement.origin.x, placement.origin.y)
            scale(placement.scale, placement.scale, Offset.Zero)
        }) {
            with(painter) {
                drawTexts(mark.texts, onVideo = true, except = typing)
                drawInk(ink, placement.scale)
            }
        }
    }
}

@Stable
private class ClipTouch(
    val model: ClipModel,
    val player: ClipPlayer,
    viewport: Viewport,
    scope: CoroutineScope,
) : SurfaceTouch(viewport, scope) {
    var settings = Settings()
    var onPenSeen: () -> Unit = {}
    var size by mutableStateOf(Size.Zero)
    var eraser by mutableStateOf<Offset?>(null)

    override fun onFingersTapped(count: Int) {
        if (count == 2) model.undo() else if (count == 3) model.redo()
    }
}

private suspend fun PointerInputScope.handleTouches(touch: ClipTouch) = awaitEachGesture {
    touch.mayWrite = false
    val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    when {
        first.isPen -> usePen(touch, first)
        touch.settings.drawWithFinger || first.type == PointerType.Mouse -> useTool(touch, first)
        else -> moveOrPlay(touch, first)
    }
}

private suspend fun AwaitPointerEventScope.usePen(touch: ClipTouch, first: PointerInputChange) {
    touch.stopMotion()
    touch.onPenSeen()
    useTool(touch, first)
}

private suspend fun AwaitPointerEventScope.useTool(touch: ClipTouch, first: PointerInputChange) {
    // The picture holds still for as long as something is written on it.
    touch.player.pause()
    touch.model.notesHidden = false
    when {
        touch.model.tool == ClipTool.Eraser || touch.penErases(first) -> erase(touch, first)
        touch.model.tool == ClipTool.Text -> {
            first.consume()
            var moved = 0f
            val completed = follow(touch, first) { moved += it.positionChangeIgnoreConsumed().getDistance() }
            if (completed && moved < viewConfiguration.touchSlop) touch.model.editTextAt(touch.toPoints(first.position), touch.player.positionMs)
        }
        else -> {
            touch.model.finishText()
            letInkWrite(touch, first)?.let { usePen(touch, it) }
        }
    }
}

private suspend fun AwaitPointerEventScope.erase(touch: ClipTouch, first: PointerInputChange) {
    first.consume()
    val model = touch.model
    val radius = touch.eraserRadius / touch.viewport.placement.scale
    val whole = touch.settings.pen.eraseWholeStrokes
    val at = touch.player.positionMs
    var last = touch.toPoints(first.position)
    model.finishText()
    model.beginGesture()
    model.erase(at, last, last, radius, whole)
    touch.eraser = first.position
    try {
        follow(touch, first) { change ->
            for (position in change.historical.map { it.position } + change.position) {
                val point = touch.toPoints(position)
                model.erase(at, last, point, radius, whole)
                last = point
            }
            touch.eraser = change.position
        }
    } finally {
        touch.eraser = null
        model.endGesture()
    }
}

/** A finger plays and stops the clip with a tap, and moves it when it is zoomed in. */
private suspend fun AwaitPointerEventScope.moveOrPlay(touch: ClipTouch, first: PointerInputChange) {
    first.consume()
    touch.stopMotion()
    var moved = 0f
    val completed = follow(touch, first) { change ->
        val by = change.positionChangeIgnoreConsumed()
        moved += by.getDistance()
        if (touch.viewport.isZoomed) touch.viewport.pan(by)
    }
    if (!completed) return
    if (moved < viewConfiguration.touchSlop) {
        if (touch.model.editing != null) touch.model.finishText() else touch.player.toggle()
    } else {
        touch.settle()
    }
}
