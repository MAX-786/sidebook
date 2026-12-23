package io.github.max786.sidebook.ui.lesson

import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ink.InkTool
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ink.bounds
import io.github.max786.sidebook.ink.brush
import io.github.max786.sidebook.ink.rect
import io.github.max786.sidebook.ui.canvas.Filling
import io.github.max786.sidebook.ui.canvas.SurfaceTouch
import io.github.max786.sidebook.ui.canvas.Viewport
import io.github.max786.sidebook.ui.canvas.WetInkLayer
import io.github.max786.sidebook.ui.canvas.awaitPen
import io.github.max786.sidebook.ui.canvas.drawEraser
import io.github.max786.sidebook.ui.canvas.drawSelectionLine
import io.github.max786.sidebook.ui.canvas.follow
import io.github.max786.sidebook.ui.canvas.isCancelled
import io.github.max786.sidebook.ui.canvas.isFinger
import io.github.max786.sidebook.ui.canvas.isPen
import io.github.max786.sidebook.ui.canvas.landingPen
import io.github.max786.sidebook.ui.canvas.pinch
import io.github.max786.sidebook.ui.canvas.write
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** The name that a [Viewport] has for all pages one below the other. */
internal const val COLUMN = "column"

/**
 * The open pages, and every touch on them. A pen writes. Fingers move, zoom and turn pages, or
 * write when that is switched on. A hand resting on the screen while the pen writes is ignored.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LessonCanvas(
    model: LessonModel,
    /** With a [pager] they are turned one by one. Without, there is only one, a column with all pages. */
    spreads: List<Spread>,
    pager: PagerState?,
    viewport: Viewport,
    settings: Settings,
    actions: CanvasActions,
    modifier: Modifier = Modifier,
    /** Follows the last page. A tap on it calls [CanvasActions.onEndTapped]. */
    afterLastPage: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val current = spreads.getOrNull(pager?.currentPage ?: 0)
    val view = LocalView.current
    val touch = remember(model, pager, viewport, view) { TouchState(model, pager, viewport, view, scope) }
    touch.spreads = spreads
    touch.settings = settings
    touch.dp = density.density
    touch.actions = actions
    touch.decay = rememberSplineBasedDecay()

    if (pager == null) {
        SideEffect { if (current != null) touch.arrange(current) }
    } else {
        LaunchedEffect(current?.key, current?.size) { if (current != null) viewport.openAfterWriting(current.key, current.size) }
        LaunchedEffect(touch) { snapshotFlow { touch.isTurning }.collect { if (!it) viewport.forgetLeft() } }
    }

    // Buttons and text fields lie on top of the area that watches for ink, so touches on them
    // never reach it.
    Box(modifier.fillMaxSize().clipToBounds().onSizeChanged { touch.size = it.toSize() }) {
        InkArea(touch, spreads, afterLastPage)
        // Only what is selected or typed has to follow every movement of the pages.
        if (model.selection != null) {
            val seen = viewport.area.copy(left = 0f, right = touch.size.width)
            // The page numbers lie on pages that are as wide as the screen.
            val free = when {
                viewport.filling == Filling.Whole -> seen
                touch.size.width > touch.size.height -> seen.copy(left = 44 * touch.dp)
                else -> seen.copy(bottom = seen.bottom - 72 * touch.dp)
            }
            SelectionBar(model, current, viewport.placement, seen, free, onOpenClip = actions::onOpenClip)
        }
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
            .motionEventSpy { touch.see(it) }
            .pointerInput(touch) { handleTouches(touch) }
            .pointerInput(touch) { handleWheel(touch) }
            .then(if (pager == null) Modifier.scrollsFor(touch) else Modifier),
    ) {
        if (pager == null) {
            val column = spreads.firstOrNull()
            if (column == null) afterLastPage() else {
                ColumnView(model, column, viewport)
                Foot(touch, column)
            }
        } else {
            // The number of the first page of each spread. The last one is that of a page that could still be added.
            val numbers = remember(spreads) { spreads.runningFold(1) { number, spread -> number + spread.pages.size } }
            HorizontalPager(
                state = pager,
                userScrollEnabled = false,
                beyondViewportPageCount = 1,
                key = { spreads.getOrNull(it)?.key ?: "end" },
                modifier = Modifier.fillMaxSize(),
            ) { index ->
                val spread = spreads.getOrNull(index)
                if (spread == null) afterLastPage() else SpreadView(model, spread, viewport, numbers[index], count = numbers.last() - 1)
            }
        }

        WetInkLayer(touch.wet)
        if (model.selection != null) SelectionOutline(model, spreads.getOrNull(pager?.currentPage ?: 0), viewport.placement)
        TouchMarks(touch)
    }
}

/** The page of the [column] that one looks at. */
internal fun Viewport.pageInSight(column: Spread, current: String?): PlacedPage {
    val sight = sight
    return column.pageInSight(sight.top, sight.bottom, current, isAtStart, isAtEnd)
}

/** Lets a screen reader scroll the pages. */
private fun Modifier.scrollsFor(touch: TouchState) = semantics {
    verticalScrollAxisRange = ScrollAxisRange({ touch.viewport.passed }, { touch.viewport.length })
    scrollBy { _, y ->
        touch.scrollBy(y)
        true
    }
}

/** Pages of one spread at their place on the screen. The first of them is page [number] of [count]. */
@Composable
private fun SpreadView(model: LessonModel, spread: Spread, viewport: Viewport, number: Int, count: Int) {
    val density = LocalDensity.current
    val isOpen = viewport.openKey == spread.key
    // A page that was just put beside the open one gets its room later, when nothing is written.
    val base = if (isOpen) viewport.base else viewport.baseFor(spread.size)
    val drawScale = base.scale * if (isOpen) viewport.sharpZoom else 1f
    val dark = Theme.colors.isDark
    Box(
        Modifier
            .fillMaxSize()
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .graphicsLayer {
                // On its way out, a page stays as it was.
                val placement = if (isOpen) viewport.placement else viewport.leftAt(spread.key) ?: base
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = placement.origin.x
                translationY = placement.origin.y
                scaleX = placement.scale / drawScale
                scaleY = scaleX
            }
            .size(with(density) { (spread.size.width * drawScale).toDp() }, with(density) { (spread.size.height * drawScale).toDp() }),
    ) {
        spread.pages.forEachIndexed { i, placed ->
            Box(
                Modifier
                    .offset { IntOffset((placed.offset.x * drawScale).toInt(), (placed.offset.y * drawScale).toInt()) }
                    .shadow(if (dark) 0.dp else 5.dp, clip = false),
            ) {
                OpenPage(model, placed.ref, drawScale, number + i, count, asPicture = isOpen)
                if (spread.pages.size == 2 && placed.offset.y == 0f && spread.pages[1].offset.y == 0f) {
                    Spine(onRight = i == 0, Modifier.matchParentSize())
                }
            }
        }
    }
}

/** The pages of a column that are in sight, and the next ones above and below. */
@Composable
private fun ColumnView(model: LessonModel, column: Spread, viewport: Viewport) {
    val near by remember(column, viewport) {
        derivedStateOf {
            val area = viewport.area
            val placement = viewport.placement
            val top = placement.toPoints(Offset(0f, -0.75f * area.height)).y
            val bottom = placement.toPoints(Offset(0f, area.bottom + 0.75f * area.height)).y
            column.pages.indices.filter { column.pages[it].bounds.run { this.bottom > top && this.top < bottom } }
        }
    }
    val drawScale = viewport.base.scale * viewport.sharpZoom
    val line = Theme.colors.line
    for (index in near) {
        val placed = column.pages.getOrNull(index) ?: continue
        key(placed.ref.id) {
            Box(
                Modifier
                    .fillMaxSize()
                    // Each page by itself: all of them together would be longer than anything can be laid out.
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .graphicsLayer {
                        val placement = viewport.placement
                        val corner = placement.toScreen(placed.offset)
                        val scale = placement.scale / drawScale
                        // Between two pixels everything on the page would be blurred.
                        val isAtRest = abs(scale - 1f) < 0.0001f
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = if (isAtRest) round(corner.x) else corner.x
                        translationY = if (isAtRest) round(corner.y) else corner.y
                        scaleX = scale
                        scaleY = scale
                    }
                    .drawBehind {
                        if (index == 0) return@drawBehind
                        // The line between this page and the one before.
                        val gap = (placed.offset.y - column.pages[index - 1].bounds.bottom) * drawScale
                        drawRect(line, Offset(-placed.offset.x * drawScale, -gap), Size(column.size.width * drawScale, gap))
                    },
            ) {
                OpenPage(model, placed.ref, drawScale, index + 1, column.pages.size, asPicture = true)
            }
        }
    }
}

/** A page with everything that is done to it at the moment. It is page [number] of [count]. */
@Composable
private fun OpenPage(model: LessonModel, ref: PageRef, scale: Float, number: Int, count: Int, asPicture: Boolean) {
    LaunchedEffect(ref.lessonId, ref.id) { model.loadInk(ref) }
    val awaiting by LocalContext.current.graph.capture.awaitingPicture.collectAsState()
    val edit = model.editing?.takeIf { it.pageId == ref.id }
    val selection = model.selection?.takeIf { it.pageId == ref.id && (it.shift != Offset.Zero || it.scale != 1f) }
    PageView(
        ref = ref,
        ink = { model.inkOf(ref.id).orEmpty() },
        scale = scale,
        asPicture = asPicture,
        notesHidden = model.notesHidden,
        lifted = selection,
        modifier = Modifier
            .semantics { contentDescription = inWords(ref.page, number, count, model.notesHidden) }
            .then(if (awaiting == ref.id) Modifier.awaitsPicture(ref) else Modifier),
        awaitsPicture = awaiting == ref.id,
        typing = edit?.box?.id,
    )
}

/** What comes after the last page of a column: pulled up and held, it becomes a page. */
@Composable
private fun Foot(touch: TouchState, column: Spread) {
    val viewport = touch.viewport
    val colors = Theme.colors
    val isPulled by remember(touch) { derivedStateOf { touch.held > 0f } }
    Column(
        Modifier
            .fillMaxSize()
            .wrapContentSize(Alignment.TopCenter, unbounded = true)
            .graphicsLayer {
                translationX = viewport.area.center.x - touch.size.width / 2
                translationY = round(viewport.placement.toScreen(Offset(0f, column.size.height)).y)
            }
            .padding(top = 20.dp)
            .clearAndSetSemantics {
                if (!viewport.canPull) {
                    contentDescription = LAST_MARKED
                    return@clearAndSetSemantics
                }
                contentDescription = "Add a page"
                role = Role.Button
                onClick {
                    touch.actions.onEndTapped()
                    true
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (viewport.canPull) {
            Box(
                Modifier.size(36.dp).drawBehind {
                    val stroke = 2.dp.toPx()
                    val inset = Offset(stroke / 2, stroke / 2)
                    val ring = Size(size.width - stroke, size.height - stroke)
                    drawArc(colors.inkFaint, 0f, 360f, useCenter = false, inset, ring, style = Stroke(stroke))
                    drawArc(colors.ink, -90f, 360f * touch.held, useCenter = false, inset, ring, style = Stroke(stroke, cap = StrokeCap.Round))
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Plus, null, tint = colors.inkSoft, modifier = Modifier.size(20.dp))
            }
            Text(if (isPulled) "Keep holding" else "Pull up to add a page", style = Type.labelSmall, color = colors.inkSoft)
        } else {
            Text(LAST_MARKED, style = Type.labelSmall, color = colors.inkSoft)
        }
    }
}

private const val LAST_MARKED = "That was the last marked page"

/** What is read out for a page: its number, and what was typed on it from top to bottom, unless that is hidden. */
internal fun inWords(page: Page, number: Int, count: Int, notesHidden: Boolean): String {
    val texts = if (notesHidden) emptyList() else page.elements.filterIsInstance<TextBox>().sortedBy { it.frame.y }.map { it.text }
    return (listOf("Page $number of $count") + texts).joinToString(". ")
}

/** Once the page is there, this tells where on it the picture belongs that is on its way. */
@Composable
private fun Modifier.awaitsPicture(ref: PageRef): Modifier {
    val capture = LocalContext.current.graph.capture
    val frame = (ref.page.elements.firstOrNull() as? Picture)?.frame ?: return this
    val page = remember { arrayOfNulls<LayoutCoordinates>(1) }
    LaunchedEffect(ref.id) {
        // The page is measured in the first frame, and drawn where it belongs in the second.
        repeat(3) { withFrameNanos { } }
        val shown = page[0]?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val scale = shown.size.width / ref.page.width
        val from = shown.localToScreen(Offset(frame.x, frame.y) * scale)
        capture.pictureGoesTo(ref.id, Rect(from, shown.localToScreen(Offset(frame.right, frame.bottom) * scale)))
    }
    return onGloballyPositioned { page[0] = it }
}

/** The soft shadow where two pages of a book meet. */
@Composable
private fun Spine(onRight: Boolean, modifier: Modifier) {
    Box(
        modifier.drawBehind {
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
    /** Null while the pages lie one below the other. */
    val pager: PagerState?,
    viewport: Viewport,
    view: View,
    scope: CoroutineScope,
) : SurfaceTouch(viewport, view, scope) {
    var spreads: List<Spread> = emptyList()
    var settings: Settings = Settings()
    lateinit var actions: CanvasActions
    lateinit var decay: DecayAnimationSpec<Float>
    var size by mutableStateOf(Size.Zero)
    var eraser by mutableStateOf<Offset?>(null)
    var loop by mutableStateOf<List<Offset>>(emptyList())

    private var lastTapTime = 0L
    private var lastTap = Offset.Zero

    /** The key of the pages that were tapped last. Null behind the last page. */
    private var lastTapped: String? = null

    /** True while the pages glide on after the fingers have let go. */
    var isGliding = false
        private set

    /** How much of the time has passed for which the end has to be held up to add a page, from 0 to 1. */
    var held by mutableFloatStateOf(0f)
        private set
    private var holding: Job? = null

    /** True when this touch has added a page. It does nothing more then, until it is lifted. */
    private var isSpent = false

    /** True when this touch has stopped pages that were gliding. */
    private var isCatch = false

    /** The column as the viewport shows it. */
    private var arranged: Spread? = null

    val spread: Spread? get() = spreads.getOrNull(pager?.currentPage ?: 0)

    /** True where there is nothing to write on: after the last page. What is selected can reach that far. */
    fun isAfterPages(position: Offset): Boolean {
        val spread = spread ?: return true
        if (pager != null || toPoints(position).y <= spread.size.height) return false
        return !model.writing || model.tool != Tool.Select || gripAt(position) == null
    }

    fun erases(change: PointerInputChange) = model.tool == Tool.Eraser || penErases(change)

    /** Where a touch at [position] takes hold of what is selected. */
    fun gripAt(position: Offset): Grip? {
        val picked = model.selection ?: return null
        val owner = spread?.pages?.firstOrNull { it.ref.id == picked.pageId } ?: return null
        val frame = picked.shown.translate(owner.offset)
        return gripOn(Rect(viewport.placement.toScreen(frame.topLeft), viewport.placement.toScreen(frame.bottomRight)), position, dp)
    }

    /** True where even a finger that only turns pages moves something: the selection, or text while the text tool is chosen. */
    fun canMoveAt(position: Offset): Boolean {
        if (model.tool == Tool.Select) return gripAt(position) != null
        if (model.tool != Tool.Text) return false
        val point = toPoints(position)
        val placed = spread?.pageAt(point) ?: return false
        return model.textAt(placed, point - placed.offset) != null
    }

    /** A page that is still turning lies flat at once, so that the ink ends up where the pen is. */
    override fun holdStill() {
        letGo()
        val target = pager?.targetPage
        super.holdStill()
        if (pager == null || target == null) return
        if (pager.currentPage != target || isTurning) pager.requestScrollToPage(target)
        turnedTo(target)
        // A new size of the open pages waits for a pause.
        spread?.let { if (it.key != viewport.openKey) viewport.open(it.key, it.size) }
    }

    // Pages one below the other

    /** Shows a column in which pages may have come, gone or changed. What is in sight stays where it is. */
    fun arrange(column: Spread) {
        val old = arranged
        arranged = column
        if (old == null || viewport.openKey != COLUMN) return viewport.open(COLUMN, column.size)
        if (old === column) return
        val seen = viewport.pageInSight(old, model.currentPageId)
        val same = column.pages.firstOrNull { it.ref.id == seen.ref.id }
        val (from, to) = if (same != null) {
            // What is at the top of the screen stays there, also when the page has another shape now.
            val part = ((viewport.sight.top - seen.offset.y) / seen.ref.page.height).coerceIn(0f, 1f)
            seen.partway(part) to same.partway(part)
        } else {
            // The next one takes the place of a page that is gone.
            val index = old.pages.indexOf(seen)
            val next = (old.pages.drop(index) + old.pages.take(index).asReversed())
                .firstNotNullOfOrNull { before -> column.pages.firstOrNull { it.ref.id == before.ref.id } }
            seen.offset to (next?.offset ?: Offset.Zero)
        }
        // Most changes are only about what is on a page. They must not stop pages that glide.
        if (from != to || column.size != old.size) viewport.rearrange(column.size, from, to)
    }

    private fun PlacedPage.partway(part: Float) = offset + Offset(0f, part * ref.page.height)

    /** The page one looks at is the current one. */
    fun look() {
        if (pager != null) return
        val id = viewport.pageInSight(spread ?: return, model.currentPageId).ref.id
        if (id != model.currentPageId) model.touched(id)
    }

    /** Has to be called before the first finger does anything. */
    fun begin() {
        isSpent = false
        isCatch = isGliding
    }

    override fun pinch(center: Offset, pan: Offset, change: Float) {
        if (isSpent) return
        super.pinch(center, pan, change)
        moved()
    }

    override fun pan(by: Offset) {
        if (isSpent) return
        super.pan(by)
        moved()
    }

    private fun moved() {
        look()
        if (viewport.pull > 64 * dp) hold() else letGo()
    }

    /** Pulled up far enough and held there for a moment, the end becomes another page. */
    private fun hold() {
        if (holding != null) return
        holding = scope.launch {
            launch { animate(0f, 1f, animationSpec = tween(HOLD_MS, easing = LinearEasing)) { value, _ -> held = value } }
            delay(HOLD_MS.toLong())
            isSpent = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            actions.onEndTapped()
        }
    }

    private fun letGo() {
        holding?.cancel()
        holding = null
        held = 0f
    }

    override fun settle() {
        letGo()
        if (!isSpent) return super.settle()
        // First the screen goes to the new page. If there is none, for example on a full tablet, the end comes back.
        move {
            delay(500)
            viewport.settle()
        }
    }

    override fun release(velocity: Velocity) {
        val speed = Offset(velocity.x, velocity.y)
        if (isSpent || viewport.filling == Filling.Whole || viewport.pull > 0f || speed.getDistance() < 60 * dp) return settle()
        letGo()
        val jumps = model.jumps
        move {
            isGliding = true
            try {
                // A button can lead to another page in the meantime.
                viewport.fling(speed, decay) { if (model.jumps == jumps) look() else stopMotion() }
            } finally {
                isGliding = false
            }
            viewport.settle()
        }
    }

    fun scrollBy(dy: Float) = move {
        viewport.scrollBy(dy)
        look()
    }

    // Pages beside each other

    /** True while the screen shows parts of two pages. */
    val isTurning: Boolean get() = pager != null && abs(pager.currentPageOffsetFraction) > 0.001f

    fun dragPage(dx: Float) {
        pager?.dispatchRawDelta(-dx)
    }

    /**
     * Turns to the next page, or back to the one that was left, depending on how the finger let go.
     * It came down when page [from] was open or being turned to, so quick swipes turn a page each.
     */
    fun releasePage(from: Int, moved: Float, velocity: Float) {
        if (pager == null) return
        val fast = abs(velocity) > 450 * dp
        val position = pager.currentPage + pager.currentPageOffsetFraction
        val target = when {
            fast && velocity < 0 -> max(ceil(position).toInt(), if (moved < 0) from + 1 else 0)
            fast -> min(floor(position).toInt(), if (moved > 0) from - 1 else pager.pageCount)
            else -> pager.currentPage
        }
        turnTo(target)
    }

    fun turnTo(index: Int) {
        if (pager == null) return
        val target = index.coerceIn(0, (pager.pageCount - 1).coerceAtLeast(0))
        turnedTo(target)
        move {
            launch { pager.animateScrollToPage(target, animationSpec = spring(dampingRatio = 1f, stiffness = 420f)) }
            // Two fingers move the page itself too. It goes back to its place, also when there is no other to turn to.
            viewport.settle()
        }
    }

    private fun turnedTo(index: Int) {
        val spread = spreads.getOrNull(index)
        val stays = spread != null && spread.pages.any { it.ref.id == model.currentPageId }
        model.turnedTo(if (stays) model.currentPageId else spread?.pages?.first()?.ref?.id)
    }

    fun tap(position: Offset, time: Long) {
        val spread = spread
        val doubleTap = time - lastTapTime < DOUBLE_TAP_MS && (position - lastTap).getDistance() < 48 * dp
        lastTapTime = if (doubleTap) 0 else time
        lastTap = position
        if (doubleTap) {
            // The first of the two may have selected something, or added this page.
            model.clearSelection()
            if (spread != null && spread.key == lastTapped) move { viewport.toggleZoom(position) }
            return
        }
        lastTapped = spread?.key
        if (spread == null || isOnFoot(position)) {
            lastTapped = null
            actions.onEndTapped()
            return
        }
        val point = toPoints(position)
        val placed = spread.pageAt(point)
        if (placed == null) {
            if (model.editing == null && model.selection == null) ifNotTwice { actions.onPageTapped() }
            model.finishText()
            model.clearSelection()
            return
        }
        model.touched(placed.ref.id)
        val onPage = point - placed.offset
        val page = placed.ref.page
        val clip = page.elements.lastOrNull { it is Clip && it.frame.contains(onPage.x, onPage.y) }
        // Small on the page, so it answers to a finger that lands a little beside it.
        val onMoment = page.moment?.positionMs != null && PageGeometry.momentFrame(page).rect.inflate(10f).contains(onPage)
        when {
            model.writing && model.tool == Tool.Text && clip == null -> {
                val isNew = model.editing == null && model.textAt(placed, onPage) == null
                if (isNew) ifNotTwice { startText(placed, onPage) } else model.editTextAt(placed, onPage)
            }
            model.writing && model.tool == Tool.Select -> model.selectAt(placed, onPage, reach = 8 * dp / viewport.placement.scale)
            model.editing != null -> model.finishText()
            clip is Clip -> actions.onOpenClip(placed.ref, clip)
            onMoment -> actions.onOpenMoment(placed.ref)
            model.selection != null -> model.clearSelection()
            else -> ifNotTwice { actions.onPageTapped() }
        }
    }

    /** What says that a page can be added also answers to a tap. */
    private fun isOnFoot(position: Offset): Boolean {
        val column = spread.takeIf { pager == null } ?: return false
        val top = viewport.placement.toScreen(Offset(0f, column.size.height)).y
        return position.y in top..top + 110 * dp && abs(position.x - viewport.area.center.x) < 120 * dp
    }

    /** Waits until it is certain that no second tap follows. That one would zoom, and nothing else. */
    private fun ifNotTwice(act: () -> Unit) = move {
        viewport.settle()
        delay(DOUBLE_TAP_MS)
        act()
    }

    /** Types on the page that was tapped, unless another tool or page was chosen since. */
    private fun startText(placed: PlacedPage, point: Offset) {
        if (model.writing && model.tool == Tool.Text && model.currentPageId == placed.ref.id) model.editTextAt(placed, point)
    }

    /** A tap with two fingers undoes, with three it redoes. */
    override fun onFingersTapped(count: Int) {
        if (!model.writing || isCatch) return
        if (count == 2) model.undo() else if (count == 3) model.redo()
    }

    /** Two fingers turn the page too, also while one finger draws. */
    override fun onSwiped(dx: Float) {
        if (pager != null) turnTo(pager.currentPage + if (dx < 0) 1 else -1)
    }

    private companion object {
        const val DOUBLE_TAP_MS = 320L
        const val HOLD_MS = 600
    }
}

/** How what is selected is held: by its corner to resize it, or anywhere else to move it. */
internal enum class Grip { Corner, Inside }

/** What a touch at [position] holds of a selection that lies in [frame] on the screen. */
internal fun gripOn(frame: Rect, position: Offset, dp: Float): Grip? {
    val outline = outlineOf(frame, dp)
    val (right, below) = position - outline.bottomRight
    // Of the outline itself the corner takes a third at most, so that even a dot can be moved.
    val isCorner = min(right, below) > -outline.minDimension / 3 && (position - frame.bottomRight).getDistance() < 28 * dp
    return when {
        isCorner -> Grip.Corner
        frame.inflate(10 * dp).contains(position) -> Grip.Inside
        else -> null
    }
}

/** Every touch on the pages, from the first finger or the pen until nothing touches the screen. */
private suspend fun PointerInputScope.handleTouches(touch: TouchState) = awaitEachGesture {
    val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val model = touch.model
    var pen: PointerInputChange? = null
    touch.begin()
    when {
        first.isPen -> pen = first
        touch.isRestingHand(first) -> Unit
        // A finger that stops gliding pages does not draw.
        touch.isAfterPages(first.position) || (touch.isGliding && first.isFinger) -> pen = navigate(touch, first)
        model.writing && first.isFinger && (touch.settings.drawWithFinger || touch.canMoveAt(first.position)) ->
            pen = useTool(touch, first)
        // A mouse writes too. Only the first button: the others are for scrolling and menus.
        model.writing && first.type == PointerType.Mouse && touch.event.buttonState and MotionEvent.BUTTON_PRIMARY.inv() == 0 ->
            pen = useTool(touch, first)
        else -> pen = navigate(touch, first)
    }
    // The hand often stays on the screen from one stroke to the next.
    while (true) pen = usePen(touch, pen ?: awaitPen() ?: break)
}

/** A wheel moves the pages up and down. So do two fingers on a touchpad, which newer versions of Android tell apart. */
private suspend fun PointerInputScope.handleWheel(touch: TouchState) = awaitPointerEventScope {
    while (true) {
        val event = awaitPointerEvent()
        val isPad = event.type == PointerEventType.PanStart || event.type == PointerEventType.PanMove || event.type == PointerEventType.PanEnd
        if ((event.type != PointerEventType.Scroll && !isPad) || !touch.viewport.goesOn || touch.viewport.isInUse) continue
        val way = event.changes.fold(Offset.Zero) { sum, change ->
            sum + if (isPad) change.historical.fold(change.panOffset) { all, past -> all + past.panOffset } else change.scrollDelta * (64f * touch.dp)
        }
        event.changes.forEach { it.consume() }
        touch.stopMotion()
        touch.viewport.pan(-way, pulls = false)
        touch.look()
    }
}

private suspend fun AwaitPointerEventScope.usePen(touch: TouchState, first: PointerInputChange): PointerInputChange? {
    touch.holdStill()
    if (touch.isAfterPages(first.position)) return navigate(touch, first)
    touch.actions.onPenSeen()
    if (!touch.model.writing) touch.model.startWriting()
    return useTool(touch, first)
}

/** Returns the pen when it came down while a finger was at work. */
private suspend fun AwaitPointerEventScope.useTool(touch: TouchState, first: PointerInputChange): PointerInputChange? {
    touch.holdStill()
    val model = touch.model
    val placed = touch.spread?.nearestPage(touch.toPoints(first.position)) ?: return null
    model.touched(placed.ref.id)
    model.notesHidden = false
    return when {
        touch.erases(first) -> erase(touch, first)
        model.tool == Tool.Select -> {
            val grip = touch.gripAt(first.position)
            if (grip != null) drag(touch, first, grip) else select(touch, first)
        }
        model.tool == Tool.Text -> placeText(touch, first)
        else -> {
            model.finishText()
            model.clearSelection()
            // A finger may be the first of two that only zoom.
            if (!first.isFinger) model.use(placed.ref.id)
            val pen = touch.settings.pen
            val tool = if (model.tool == Tool.Highlighter) InkTool.Highlighter else InkTool.Pen
            val brush = if (tool == InkTool.Highlighter) tool.brush(pen.highlighterColor, pen.highlighterSize) else tool.brush(pen.color, pen.penSize)
            write(touch, first, placed.bounds, tool, brush) { model.addStrokes(placed.ref.id, listOf(it)) }
        }
    }
}

private suspend fun AwaitPointerEventScope.erase(touch: TouchState, first: PointerInputChange): PointerInputChange? {
    first.consume()
    val model = touch.model
    model.finishText()
    model.clearSelection()
    val placed = touch.spread?.nearestPage(touch.toPoints(first.position)) ?: return null
    val radius = touch.eraserRadius / touch.viewport.placement.scale
    val whole = touch.settings.pen.eraseWholeStrokes
    model.beginGesture(placed.ref.id)
    var last = touch.toPoints(first.position) - placed.offset
    model.erase(placed.ref.id, last, last, radius, whole)
    touch.eraser = first.position
    try {
        // The first of two fingers erases nothing, and neither does the hand that holds the pen.
        val onPinch = {
            touch.eraser = null
            model.cancelGesture()
        }
        val end = follow(touch, first, onPinch) { change ->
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
        if (!first.isPen && end.pen != null) model.cancelGesture()
        return end.pen
    } finally {
        touch.eraser = null
        model.endGesture()
    }
}

/** Moves or resizes what is selected. */
private suspend fun AwaitPointerEventScope.drag(touch: TouchState, first: PointerInputChange, grip: Grip): PointerInputChange? {
    first.consume()
    val model = touch.model
    val scale = touch.viewport.placement.scale
    val (width, height) = model.selection?.bounds?.size ?: return null
    val diagonal = hypot(width, height).coerceAtLeast(1f)
    // Large enough to take hold of it again, or to read it, and not so large that it is lost on the page.
    val side = max(width, height).coerceAtLeast(1f)
    val text = model.selectedElement() as? TextBox
    val smallest = (if (text != null) 10f / text.size else 24f / side).coerceIn(0.15f, 1f)
    val largest = (4_000f / side).coerceIn(1f, 6f)
    var moved = Offset.Zero
    var dragging = false
    val end = follow(touch, first) { change ->
        moved += change.positionChangeIgnoreConsumed()
        if (!dragging) {
            if (moved.getDistance() < viewConfiguration.touchSlop) return@follow
            // Starts from here, so that it does not jump.
            dragging = true
            moved = Offset.Zero
        }
        val by = moved / scale
        if (grip == Grip.Corner) {
            // Resizing follows the finger along the diagonal, so shapes keep their proportions.
            val along = ((width + by.x) * width + (height + by.y) * height) / (diagonal * diagonal)
            model.dragSelection(along.coerceIn(smallest, largest), Offset.Zero)
        } else {
            model.dragSelection(1f, by)
        }
    }
    if (end.completed) model.dropSelection() else model.dragSelection(1f, Offset.Zero)
    return end.pen
}

/** Selects what a loop is drawn around, or what is tapped. */
private suspend fun AwaitPointerEventScope.select(touch: TouchState, first: PointerInputChange): PointerInputChange? {
    first.consume()
    val model = touch.model
    val spread = touch.spread ?: return null
    val placement = touch.viewport.placement
    val points = ArrayList<Offset>()
    points += first.position
    var length = 0f
    val end = follow(touch, first) { change ->
        for (past in change.historical) points += past.position
        length += (change.position - points.last()).getDistance()
        points += change.position
        if (length > viewConfiguration.touchSlop) touch.loop = points.toList()
    }
    touch.loop = emptyList()
    if (!end.completed) return end.pen
    val placed = spread.nearestPage(placement.toPoints(points.first()))
    if (length <= viewConfiguration.touchSlop) {
        model.selectAt(placed, placement.toPoints(first.position) - placed.offset, reach = 8 * touch.dp / placement.scale)
    } else {
        val loop = points.map { placement.toPoints(it) - placed.offset }
        model.selectInside(placed, loop, loop.bounds())
    }
    return end.pen
}

/** A tap starts typing. Dragging text that is already there moves it. */
private suspend fun AwaitPointerEventScope.placeText(touch: TouchState, first: PointerInputChange): PointerInputChange? {
    first.consume()
    val model = touch.model
    val placed = touch.spread?.nearestPage(touch.toPoints(first.position)) ?: return null
    val start = touch.toPoints(first.position) - placed.offset
    val scale = touch.viewport.placement.scale
    var moved = Offset.Zero
    var dragging = false
    val end = follow(touch, first) { change ->
        moved += change.positionChangeIgnoreConsumed()
        if (!dragging && moved.getDistance() > viewConfiguration.touchSlop) {
            model.finishText()
            dragging = model.selectAt(placed, start, reach = 0f) && model.selectedElement() is TextBox
            if (!dragging) model.clearSelection()
        }
        if (dragging) model.dragSelection(1f, moved / scale)
    }
    when {
        dragging && end.completed -> {
            model.dropSelection()
            model.clearSelection()
        }
        dragging -> model.clearSelection()
        end.completed && moved.getDistance() <= viewConfiguration.touchSlop -> model.editTextAt(placed, start)
    }
    return end.pen
}

/** One finger moves the pages up and down, or turns them. Returns the pen when it takes over. */
private suspend fun AwaitPointerEventScope.navigate(touch: TouchState, first: PointerInputChange): PointerInputChange? {
    first.consume()
    val from = touch.pager?.targetPage ?: 0
    // A finger also catches pages that are still turning or gliding.
    var moving = touch.isGliding
    var turning = touch.isTurning
    touch.stopMotion()
    val velocity = VelocityTracker()
    velocity.addPointerInputChange(first)
    var moved = Offset.Zero
    var ignored = false
    // The hand that holds the pen comes down before it, and is not always still.
    val slop = viewConfiguration.touchSlop * if (first.isFinger && touch.isPenNear) 3 else 1
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.isCancelled) {
            if (turning) touch.turnTo(touch.pager?.currentPage ?: 0) else touch.settle()
            return null
        }
        // What looked like a finger was the hand holding the pen.
        val pen = event.landingPen()
        event.changes.forEach { it.consume() }
        if (pen != null) return pen
        // A hand can rest beside the pen.
        if (!first.isPen && event.changes.count { it.pressed } > 1) {
            // A page lies flat before two fingers zoom it.
            if (turning) touch.holdStill()
            return pinch(touch)
        }
        val change = event.changes.firstOrNull { it.id == first.id } ?: return null
        if (!change.pressed) {
            if (turning) {
                touch.releasePage(from, moved.x, velocity.calculateVelocity().x)
                return null
            }
            velocity.addPointerInputChange(change)
            // Also when the finger only stopped what was still moving.
            touch.release(if (moving) velocity.calculateVelocity() else Velocity.Zero)
            val isTap = !moving && !ignored && change.uptimeMillis - first.uptimeMillis < viewConfiguration.longPressTimeoutMillis
            // The hand that holds the pen adds no page.
            val isHand = first.isFinger && touch.isPenNear && touch.isAfterPages(first.position)
            if (isTap && !isHand) touch.tap(change.position, change.uptimeMillis)
            return null
        }
        velocity.addPointerInputChange(change)
        val step = change.positionChangeIgnoreConsumed()
        moved += step
        if (!turning && !moving && !ignored && moved.getDistance() > slop) {
            when {
                touch.viewport.isZoomed || touch.pager == null -> moving = true
                abs(moved.x) > abs(moved.y) -> {
                    touch.model.finishText()
                    turning = true
                }
                touch.viewport.goesOn -> moving = true
                else -> ignored = true
            }
        }
        if (turning) touch.dragPage(step.x)
        if (moving) touch.pan(step)
    }
}
