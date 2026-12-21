package io.github.max786.sidebook.ui.lesson

import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.ink.authoring.compose.InProgressStrokes
import androidx.ink.brush.Brush as InkBrush
import androidx.ink.strokes.Stroke as FinishedStroke
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.InkTool
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ink.bounds
import io.github.max786.sidebook.ink.brush
import io.github.max786.sidebook.ink.map
import io.github.max786.sidebook.ui.canvas.Placement
import io.github.max786.sidebook.ui.canvas.SurfaceTouch
import io.github.max786.sidebook.ui.canvas.Viewport
import io.github.max786.sidebook.ui.canvas.drawEraser
import io.github.max786.sidebook.ui.canvas.drawSelectionLine
import io.github.max786.sidebook.ui.canvas.fit
import io.github.max786.sidebook.ui.canvas.follow
import io.github.max786.sidebook.ui.canvas.inkMask
import io.github.max786.sidebook.ui.canvas.isPen
import io.github.max786.sidebook.ui.canvas.letInkWrite
import io.github.max786.sidebook.ui.canvas.pinch
import io.github.max786.sidebook.ui.canvas.rememberWorldTransform
import io.github.max786.sidebook.ui.theme.Theme
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The open pages, and every touch on them. A pen writes. Fingers move, zoom and turn pages, or
 * write when that is switched on. A hand resting on the screen while the pen writes is ignored.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LessonCanvas(
    model: LessonModel,
    spreads: List<Spread>,
    pager: PagerState,
    viewport: Viewport,
    settings: Settings,
    actions: CanvasActions,
    modifier: Modifier = Modifier,
    /** Follows the last page. A tap on it calls [CanvasActions.onEndTapped]. */
    afterLastPage: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val current = spreads.getOrNull(pager.currentPage)
    val touch = remember(model, pager, viewport) { TouchState(model, pager, viewport, scope) }
    touch.spreads = spreads
    touch.settings = settings
    touch.dp = density.density
    touch.actions = actions

    LaunchedEffect(current?.key, current?.size) { if (current != null) viewport.open(current.key, current.size) }

    // Buttons and text fields lie on top of the area that watches for ink, so touches on them
    // never reach it.
    Box(modifier.fillMaxSize().onSizeChanged { touch.size = it.toSize() }) {
        InkArea(touch, spreads, afterLastPage)
        SelectionBar(model, current, viewport.placement, touch.size, onOpenClip = actions::onOpenClip)
        TextLayer(model, current, viewport, touch.size)
    }
}

/** What the canvas asks the screen around it to do. */
interface CanvasActions {
    fun onPenSeen()

    fun onOpenClip(ref: PageRef, clip: Clip)

    /** The time at the foot of a page was tapped. */
    fun onOpenMoment(ref: PageRef)

    /** A tap that did not hit anything while reading. */
    fun onPageTapped()

    fun onEndTapped()
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun InkArea(touch: TouchState, spreads: List<Spread>, afterLastPage: @Composable () -> Unit) {
    val model = touch.model
    val pager = touch.pager
    val viewport = touch.viewport
    Box(
        Modifier
            .fillMaxSize()
            .motionEventSpy { touch.watchButtons(it) }
            .pointerInput(touch) { handleTouches(touch) },
    ) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = false,
            beyondViewportPageCount = 1,
            key = { spreads.getOrNull(it)?.key ?: "end" },
            modifier = Modifier.fillMaxSize(),
        ) { index ->
            val spread = spreads.getOrNull(index)
            if (spread == null) afterLastPage() else SpreadView(model, spread, viewport)
        }

        val current = spreads.getOrNull(pager.currentPage)
        val placement = viewport.placement
        val pen = touch.settings.pen
        val brush: InkBrush? = when (model.tool) {
            Tool.Pen -> remember(pen.color, pen.penSize) { InkTool.Pen.brush(pen.color, pen.penSize) }
            Tool.Highlighter -> remember(pen.highlighterColor, pen.highlighterSize) {
                InkTool.Highlighter.brush(pen.highlighterColor, pen.highlighterSize)
            }
            else -> null
        }
        InProgressStrokes(
            defaultBrush = brush,
            nextBrush = { if (touch.mayWrite) brush else null },
            pointerEventToWorldTransform = rememberWorldTransform(placement),
            maskPath = remember(current, placement, touch.size) { inkMask(touch.size, current?.pages.orEmpty().map { it.bounds }, placement) },
            onStrokesFinished = { touch.finished(it) },
        )
        SelectionOutline(model, current, placement)
        TouchMarks(touch)
    }
}

/** Pages of one spread at their place on the screen. */
@Composable
private fun SpreadView(model: LessonModel, spread: Spread, viewport: Viewport) {
    val density = LocalDensity.current
    val isOpen = viewport.openKey == spread.key
    val base = fit(spread.size, viewport.area)
    val drawScale = base.scale * if (isOpen) viewport.sharpZoom else 1f
    val dark = Theme.colors.isDark
    Box(
        Modifier
            .fillMaxSize()
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .graphicsLayer {
                val placement = if (isOpen) viewport.placement else base
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = placement.origin.x
                translationY = placement.origin.y
                scaleX = placement.scale / drawScale
                scaleY = scaleX
            }
            .size(with(density) { (spread.size.width * drawScale).toDp() }, with(density) { (spread.size.height * drawScale).toDp() }),
    ) {
        spread.pages.forEachIndexed { i, placed ->
            val ref = placed.ref
            LaunchedEffect(ref.lessonId, ref.id) { model.loadInk(ref) }
            val edit = model.editing?.takeIf { it.pageId == ref.id }
            val selection = model.selection?.takeIf { it.pageId == ref.id && (it.shift != Offset.Zero || it.scale != 1f) }
            Box(
                Modifier
                    .offset { IntOffset((placed.offset.x * drawScale).toInt(), (placed.offset.y * drawScale).toInt()) }
                    .shadow(if (dark) 0.dp else 5.dp, clip = false)
                    .semantics { contentDescription = "Page" },
            ) {
                PageView(
                    ref = ref,
                    ink = model.inkOf(ref.id).orEmpty(),
                    scale = drawScale,
                    notesHidden = model.notesHidden,
                    lifted = selection,
                    typing = edit?.box?.id,
                )
                if (spread.pages.size == 2 && placed.offset.y == 0f && spread.pages[1].offset.y == 0f) Spine(onRight = i == 0)
            }
        }
    }
}

/** The soft shadow where two pages of a book meet. */
@Composable
private fun Spine(onRight: Boolean) {
    Box(
        Modifier.fillMaxSize().drawBehind {
            val width = 26.dp.toPx()
            val dark = Color(0x2614181C)
            val colors = if (onRight) listOf(Color.Transparent, dark) else listOf(dark, Color.Transparent)
            val left = if (onRight) size.width - width else 0f
            drawRect(
                Brush.horizontalGradient(colors, startX = left, endX = left + width),
                topLeft = Offset(left, 0f),
                size = size.copy(width = width),
            )
        },
    )
}

/** The loop of the select tool and the outline of the eraser, while they are in use. */
@Composable
private fun TouchMarks(touch: TouchState) {
    Canvas(Modifier.fillMaxSize()) {
        touch.eraser?.let { drawEraser(it, touch.eraserRadius) }
        val loop = touch.loop
        if (loop.size > 1) {
            drawSelectionLine(
                Path().apply {
                    moveTo(loop[0].x, loop[0].y)
                    for (i in 1 until loop.size) lineTo(loop[i].x, loop[i].y)
                },
            )
        }
    }
}

/** What the fingers and the pen are doing right now. */
@Stable
internal class TouchState(
    val model: LessonModel,
    val pager: PagerState,
    viewport: Viewport,
    scope: CoroutineScope,
) : SurfaceTouch(viewport, scope) {
    var spreads: List<Spread> = emptyList()
    var settings: Settings = Settings()
    lateinit var actions: CanvasActions
    var size by mutableStateOf(Size.Zero)
    var eraser by mutableStateOf<Offset?>(null)
    var loop by mutableStateOf<List<Offset>>(emptyList())

    private var lastTapTime = 0L
    private var lastTap = Offset.Zero

    val spread: Spread? get() = spreads.getOrNull(pager.currentPage)
    fun erases(change: PointerInputChange) = model.tool == Tool.Eraser || penErases(change)

    fun finished(strokes: List<FinishedStroke>) {
        val spread = spread ?: return
        val tool = if (model.tool == Tool.Highlighter) InkTool.Highlighter else InkTool.Pen
        strokes.groupBy { stroke ->
            val start = stroke.inputs[0]
            spread.nearestPage(Offset(start.x, start.y))
        }.forEach { (placed, onPage) ->
            model.addStrokes(
                placed.ref.id,
                onPage.map { stroke ->
                    if (placed.offset == Offset.Zero) InkStroke(tool, stroke)
                    else InkStroke(tool, FinishedStroke(stroke.brush, stroke.inputs.map(1f, -placed.offset.x, -placed.offset.y)))
                },
            )
        }
    }

    fun dragPage(dx: Float) {
        // Past the first or the last page the pages follow the finger only a little.
        pager.dispatchRawDelta(-dx)
    }

    /** Turns to the next page, or back to the one that was left, depending on how the finger let go. */
    fun releasePage(velocity: Float) {
        val fast = abs(velocity) > 450 * dp
        val offset = pager.currentPageOffsetFraction
        val target = when {
            fast && velocity < 0 -> if (offset > 0) pager.currentPage + 1 else pager.currentPage
            fast -> if (offset < 0) pager.currentPage - 1 else pager.currentPage
            else -> pager.currentPage
        }
        turnTo(target)
    }

    fun turnTo(index: Int) = move {
        pager.animateScrollToPage(
            index.coerceIn(0, (pager.pageCount - 1).coerceAtLeast(0)),
            animationSpec = spring(dampingRatio = 1f, stiffness = 420f),
        )
    }

    fun tap(position: Offset, time: Long) {
        val doubleTap = time - lastTapTime < 320 && (position - lastTap).getDistance() < 48 * dp
        lastTapTime = if (doubleTap) 0 else time
        lastTap = position
        if (doubleTap) {
            move { viewport.toggleZoom(position) }
            return
        }
        val spread = spread
        if (spread == null) {
            actions.onEndTapped()
            return
        }
        val point = toPoints(position)
        val placed = spread.pageAt(point)
        if (placed == null) {
            if (model.editing == null && model.selection == null) actions.onPageTapped()
            model.finishText()
            model.clearSelection()
            return
        }
        model.touched(placed.ref.id)
        val onPage = point - placed.offset
        val page = placed.ref.page
        val clip = page.elements.lastOrNull { it is Clip && it.frame.contains(onPage.x, onPage.y) }
        // Small on the page, so it answers to a finger that lands a little beside it.
        val onMoment = page.moment?.positionMs != null &&
            PageGeometry.momentFrame(page).let { Rect(it.x, it.y, it.right, it.bottom) }.inflate(10f).contains(onPage)
        when {
            model.writing && model.tool == Tool.Text && clip == null -> model.editTextAt(placed, onPage)
            model.writing && model.tool == Tool.Select -> model.selectAt(placed, onPage, reach = 8 * dp / viewport.placement.scale)
            model.editing != null -> model.finishText()
            clip is Clip -> actions.onOpenClip(placed.ref, clip)
            onMoment -> actions.onOpenMoment(placed.ref)
            model.selection != null -> model.clearSelection()
            else -> actions.onPageTapped()
        }
    }

    /** A tap with two fingers undoes, with three it redoes. */
    override fun onFingersTapped(count: Int) {
        if (!model.writing) return
        if (count == 2) model.undo() else if (count == 3) model.redo()
    }

    /** Two fingers turn the page too, also while one finger draws. */
    override fun onSwiped(dx: Float) = turnTo(pager.currentPage + if (dx < 0) 1 else -1)
}

/**
 * Watches every touch before the ink layer sees it, and takes away those that should not leave
 * ink. The ink layer ignores a pointer that was consumed when it went down, and drops a stroke
 * whose pointer is consumed later.
 */
private suspend fun PointerInputScope.handleTouches(touch: TouchState) = awaitEachGesture {
    touch.mayWrite = false
    val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val model = touch.model
    when {
        // There is nothing to write on after the last page.
        touch.spread == null -> navigate(touch, first)
        first.isPen -> usePen(touch, first)
        model.writing && touch.settings.drawWithFinger && first.type == PointerType.Touch -> useTool(touch, first)
        // A mouse writes too. Only the first button: the others are for scrolling and menus.
        model.writing && first.type == PointerType.Mouse -> useTool(touch, first)
        else -> navigate(touch, first)
    }
}

private suspend fun AwaitPointerEventScope.usePen(touch: TouchState, first: PointerInputChange) {
    touch.stopMotion()
    touch.actions.onPenSeen()
    if (!touch.model.writing) touch.model.startWriting()
    useTool(touch, first)
}

private suspend fun AwaitPointerEventScope.useTool(touch: TouchState, first: PointerInputChange) {
    touch.spread?.nearestPage(touch.toPoints(first.position))?.let { touch.model.touched(it.ref.id) }
    when {
        touch.erases(first) -> erase(touch, first)
        touch.model.tool == Tool.Select -> select(touch, first)
        touch.model.tool == Tool.Text -> placeText(touch, first)
        else -> {
            touch.model.finishText()
            touch.model.clearSelection()
            letInkWrite(touch, first)?.let { usePen(touch, it) }
        }
    }
}

private suspend fun AwaitPointerEventScope.erase(touch: TouchState, first: PointerInputChange) {
    first.consume()
    val model = touch.model
    model.finishText()
    model.clearSelection()
    val placed = touch.spread?.nearestPage(touch.toPoints(first.position)) ?: return
    val radius = touch.eraserRadius / touch.viewport.placement.scale
    val whole = touch.settings.pen.eraseWholeStrokes
    model.beginGesture(placed.ref.id)
    var last = touch.toPoints(first.position) - placed.offset
    model.erase(placed.ref.id, last, last, radius, whole)
    touch.eraser = first.position
    try {
        follow(touch, first) { change ->
            for (past in change.historical) {
                val point = touch.toPoints(past.position) - placed.offset
                model.erase(placed.ref.id, last, point, radius, whole)
                last = point
            }
            val point = touch.toPoints(change.position) - placed.offset
            model.erase(placed.ref.id, last, point, radius, whole)
            last = point
            touch.eraser = change.position
        }
    } finally {
        touch.eraser = null
        model.endGesture()
    }
}

/** Moves or resizes what is selected, or draws a loop to select something else. */
private suspend fun AwaitPointerEventScope.select(touch: TouchState, first: PointerInputChange) {
    first.consume()
    val model = touch.model
    val spread = touch.spread ?: return
    val placement = touch.viewport.placement
    val picked = model.selection
    val owner = picked?.let { spread.pages.firstOrNull { placed -> placed.ref.id == it.pageId } }
    if (picked != null && owner != null) {
        val frame = picked.shown.translate(owner.offset)
        val handle = placement.toScreen(frame.bottomRight)
        val onHandle = (first.position - handle).getDistance() < 28 * touch.dp
        val inside = Rect(placement.toScreen(frame.topLeft), handle).inflate(10 * touch.dp).contains(first.position)
        if (onHandle || inside) {
            val diagonal = hypot(picked.bounds.width, picked.bounds.height).coerceAtLeast(1f)
            var moved = Offset.Zero
            val completed = follow(touch, first) { change ->
                moved += change.positionChangeIgnoreConsumed() / placement.scale
                if (onHandle) {
                    val corner = Offset(picked.bounds.width, picked.bounds.height) + moved
                    // Resizing follows the finger along the diagonal, so shapes keep their proportions.
                    val along = (corner.x * picked.bounds.width + corner.y * picked.bounds.height) / (diagonal * diagonal)
                    model.dragSelection(along.coerceIn(0.15f, 6f), Offset.Zero)
                } else {
                    model.dragSelection(1f, moved)
                }
            }
            if (completed) model.dropSelection() else model.dragSelection(1f, Offset.Zero)
            return
        }
    }
    val points = ArrayList<Offset>()
    points += first.position
    var length = 0f
    val completed = follow(touch, first) { change ->
        for (past in change.historical) points += past.position
        length += (change.position - points.last()).getDistance()
        points += change.position
        if (length > viewConfiguration.touchSlop) touch.loop = points.toList()
    }
    touch.loop = emptyList()
    if (!completed) return
    val placed = spread.nearestPage(placement.toPoints(points.first()))
    if (length <= viewConfiguration.touchSlop) {
        model.selectAt(placed, placement.toPoints(first.position) - placed.offset, reach = 8 * touch.dp / placement.scale)
    } else {
        val loop = points.map { placement.toPoints(it) - placed.offset }
        model.selectInside(placed, loop, loop.bounds())
    }
}

/** A tap starts typing. Dragging text that is already there moves it. */
private suspend fun AwaitPointerEventScope.placeText(touch: TouchState, first: PointerInputChange) {
    first.consume()
    val model = touch.model
    val placed = touch.spread?.nearestPage(touch.toPoints(first.position)) ?: return
    val start = touch.toPoints(first.position) - placed.offset
    val scale = touch.viewport.placement.scale
    var moved = Offset.Zero
    var dragging = false
    val completed = follow(touch, first) { change ->
        moved += change.positionChangeIgnoreConsumed()
        if (!dragging && moved.getDistance() > viewConfiguration.touchSlop) {
            model.finishText()
            dragging = model.selectAt(placed, start, reach = 0f) && model.selectedElement() is TextBox
            if (!dragging) model.clearSelection()
        }
        if (dragging) model.dragSelection(1f, moved / scale)
    }
    when {
        dragging && completed -> {
            model.dropSelection()
            model.clearSelection()
        }
        dragging -> model.clearSelection()
        completed && moved.getDistance() <= viewConfiguration.touchSlop -> model.editTextAt(placed, start)
    }
}

/** One finger turns pages, or moves the page when it is zoomed in. */
private suspend fun AwaitPointerEventScope.navigate(touch: TouchState, first: PointerInputChange) {
    first.consume()
    touch.stopMotion()
    val velocity = VelocityTracker()
    velocity.addPointerInputChange(first)
    var moved = Offset.Zero
    var turning = false
    var moving = false
    var ignored = false
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val pen = event.changes.firstOrNull { it.isPen && it.changedToDownIgnoreConsumed() }
        if (pen != null) {
            // What looked like a finger was the hand holding the pen.
            event.changes.forEach { if (!it.isPen) it.consume() }
            if (turning) touch.turnTo(touch.pager.currentPage)
            usePen(touch, pen)
            return
        }
        event.changes.forEach { it.consume() }
        if (event.changes.count { it.pressed } > 1) {
            if (turning) touch.turnTo(touch.pager.currentPage)
            pinch(touch)
            return
        }
        val change = event.changes.firstOrNull { it.id == first.id } ?: return
        if (!change.pressed) {
            when {
                turning -> touch.releasePage(velocity.calculateVelocity().x)
                moving -> touch.settle()
                !ignored && change.uptimeMillis - first.uptimeMillis < viewConfiguration.longPressTimeoutMillis ->
                    touch.tap(change.position, change.uptimeMillis)
            }
            return
        }
        velocity.addPointerInputChange(change)
        val step = change.positionChangeIgnoreConsumed()
        moved += step
        if (!turning && !moving && !ignored && moved.getDistance() > viewConfiguration.touchSlop) {
            when {
                touch.viewport.isZoomed -> moving = true
                abs(moved.x) > abs(moved.y) -> {
                    touch.model.finishText()
                    turning = true
                }
                else -> ignored = true
            }
        }
        if (turning) touch.dragPage(step.x)
        if (moving) touch.viewport.pan(step)
    }
}
