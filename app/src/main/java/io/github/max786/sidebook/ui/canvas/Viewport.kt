package io.github.max786.sidebook.ui.canvas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Where something is on the screen: [scale] pixels for each point, its corner at [origin]. */
data class Placement(val scale: Float, val origin: Offset) {
    fun toScreen(point: Offset): Offset = origin + point * scale

    fun toPoints(position: Offset): Offset = (position - origin) / scale
}

/** Content of the given [size], as large as fits into [area], in its middle. */
fun fit(size: Size, area: Rect): Placement {
    if (size.width <= 0f || size.height <= 0f || area.isEmpty) return Placement(1f, area.topLeft)
    val scale = min(area.width / size.width, area.height / size.height)
    val fitted = size * scale
    return Placement(scale, Offset(area.left + (area.width - fitted.width) / 2, area.top + (area.height - fitted.height) / 2))
}

/** How large content is before anybody zooms. */
enum class Filling {
    /** All of it can be seen, in the middle of the area. */
    Whole,

    /** It is as wide as the area, and goes on below when it is too high for it. */
    Width,

    /** The same for pages one below the other. They begin at the top, and there is some room after the last one. */
    Column,
}

/**
 * Zoom and position of the open pages, or of a clip. [zoom] is relative to the size that the content
 * has by its [filling].
 */
@Stable
class Viewport(filling: Filling = Filling.Whole) {
    private val fillingState = mutableStateOf(filling)
    private val room = mutableStateOf(Rect.Zero)

    val filling: Filling get() = fillingState.value

    /** Part of the screen that belongs to the content. */
    var area: Rect
        get() = room.value
        set(value) = arrange(filling, value)

    /** The content that was open before, as it was left. */
    private var left by mutableStateOf<Left?>(null)

    private class Left(val key: String, val size: Size, val zoom: Float, val shift: Offset, val placement: Placement)

    /** The room after the last page of a column, in pixels. */
    var foot by mutableFloatStateOf(0f)

    /** True when fingers can pull the end of the content up, further than it goes by itself. */
    var canPull by mutableStateOf(false)

    /** How far they have pulled it. */
    var pull by mutableFloatStateOf(0f)
        private set

    /** Names the content this viewport shows. */
    var openKey by mutableStateOf<String?>(null)
        private set
    private var content by mutableStateOf(Size.Zero)

    var zoom by mutableFloatStateOf(1f)
        private set
    private var shift by mutableStateOf(Offset.Zero)

    /** The zoom the content is drawn for. Follows [placement] once the fingers have let go. */
    var sharpZoom by mutableFloatStateOf(1f)
        private set

    private val use = mutableStateOf(false)
    private var lastUse: TimeMark? = null

    /** True while something on the content is written, erased or moved. Then the content itself stays where it is. */
    var isInUse: Boolean
        get() = use.value
        set(value) {
            if (use.value && !value) lastUse = TimeSource.Monotonic.markNow()
            use.value = value
        }

    /** How far past its limits the content may go up while something is typed. */
    private var lifted = 0f

    /** True until typing ends. */
    private var staysLifted = false

    /** Goes up with every change. A movement that is still on its way ends when something else moves the content. */
    private var changes = 0

    val base: Placement get() = baseFor(content)

    /** Where the content is, without what fingers have pulled. */
    private val still: Placement
        get() {
            val base = base
            return Placement(base.scale * zoom, base.origin + shift)
        }
    val placement: Placement
        get() {
            val still = still
            if (pull == 0f) return still
            // The further it is, the less it follows.
            val furthest = area.height / 4
            return still.copy(origin = still.origin - Offset(0f, furthest * pull / (furthest + pull)))
        }
    val isZoomed: Boolean get() = zoom > 1.01f

    /** What can be seen in the area, in points of the content. */
    val sight: Rect
        get() {
            val still = still
            return Rect(still.toPoints(area.topLeft), still.toPoints(area.bottomRight))
        }

    /** True where a finger moves the content up and down. */
    val goesOn: Boolean get() = filling == Filling.Column || isZoomed || content.height * base.scale * zoom > area.height + 1f

    /** How far the content can be moved up, and how far it has been, in pixels. */
    val length: Float get() = highest - lowest
    val passed: Float get() = highest - shift.y
    val isAtStart: Boolean get() = passed <= 1f
    val isAtEnd: Boolean get() = passed >= length - 1f
    private val highest: Float get() = limited(shift.copy(y = FAR), zoom, beyond = 0f).y
    private val lowest: Float get() = limited(shift.copy(y = -FAR), zoom, beyond = 0f).y

    /** Where content of this [size] is as long as nobody zooms or moves it. */
    fun baseFor(size: Size): Placement {
        val area = area
        if (filling == Filling.Whole) return fit(size, area)
        if (size.width <= 0f || size.height <= 0f || area.isEmpty) return Placement(1f, area.topLeft)
        val scale = area.width / size.width
        val spare = if (filling == Filling.Column) 0f else max(0f, area.height - size.height * scale)
        return Placement(scale, Offset(area.left, area.top + spare / 2))
    }

    /** For a window of another size, or another way to fill it. */
    fun arrange(filling: Filling, area: Rect) {
        if (filling == this.filling && area == room.value) return
        val isSameWay = filling == this.filling
        val top = still.toPoints(room.value.topLeft)
        fillingState.value = filling
        room.value = area
        left = null
        when {
            !isSameWay -> {
                put(1f, Offset.Zero)
                sharpZoom = 1f
            }
            // On a turned tablet, what was zoomed in could be out of sight.
            filling == Filling.Whole -> if (isZoomed) put(zoom, limited(shift, zoom))
            // What was at the top is there again.
            else -> put(zoom, limited(area.topLeft - top * (base.scale * zoom) - base.origin, zoom))
        }
    }

    fun open(key: String, size: Size) {
        if (!isOpen(key, size)) {
            // A finger that turns back finds the page as it was.
            val again = left?.takeIf { it.key == key && it.size == size }
            left = openKey?.takeIf { it != key }?.let { Left(it, content, zoom, shift, still) }
            put(again?.zoom ?: 1f, again?.shift ?: Offset.Zero)
            sharpZoom = zoom
            lifted = 0f
            staysLifted = false
        }
        openKey = key
        content = size
    }

    fun isOpen(key: String, size: Size): Boolean = openKey == key && content == size

    /** Where content is that was open before, as long as something of it can still be seen. */
    fun leftAt(key: String): Placement? = left?.takeIf { it.key == key }?.placement

    /** What was open before is out of sight. The next time, it begins at its top. */
    fun forgetLeft() {
        left = null
    }

    /** Like [open], but what is written on keeps its place until a pause. A capture can put a page beside it at any time. */
    suspend fun openAfterWriting(key: String, size: Size) {
        val wasJustInUse = lastUse?.let { it.elapsedNow() < PAUSE } ?: false
        if (key == openKey && (isInUse || wasJustInUse)) awaitPause()
        open(key, size)
    }

    /** Waits until nobody writes: not under the pen, and not between two strokes that belong together. */
    private suspend fun awaitPause() {
        snapshotFlow { isInUse }.mapLatest { inUse ->
            if (!inUse) delay(PAUSE)
            inUse
        }.first { !it }
    }

    /** Applies a pinch: [change] around [center], and a move by [pan]. */
    fun transform(center: Offset, pan: Offset, change: Float) {
        val isWhole = filling == Filling.Whole
        val next = (zoom * change).coerceIn(if (isWhole) 0.7f else 0.5f, if (isWhole) 8f else 5f)
        val by = pan.copy(y = slackened(pan.y))
        val moved = center + by - still.toPoints(center) * (base.scale * next) - base.origin
        // Made smaller than the screen, it follows the fingers until they let go.
        if (isWhole && next < 1f) return put(next, moved)
        val to = limited(moved, next)
        // Fingers that only come closer to each other pull nothing.
        tighten(min(to.y - moved.y, -by.y))
        put(next, to)
    }

    /** Only what is let go of in the end can [pull], such as fingers. A wheel cannot. */
    fun pan(by: Offset, pulls: Boolean = true) {
        val moved = shift + by.copy(y = slackened(by.y))
        val to = limited(moved, zoom)
        if (pulls) tighten(to.y - moved.y)
        put(zoom, to)
    }

    private fun tighten(by: Float) {
        if (canPull && by > 0f) pull += by
    }

    /** On the way back down, first the pull is undone. Returns what is left of the way. */
    private fun slackened(dy: Float): Float {
        if (dy <= 0f || pull == 0f) return dy
        val back = min(pull, dy)
        pull -= back
        return dy - back
    }

    /** Draws sharply at the present zoom, and springs back from where the content cannot stay. */
    suspend fun settle() {
        if (isInUse) awaitPause()
        if (!staysLifted) lifted = 0f
        val next = restingZoom
        val to = if (next == zoom || filling == Filling.Whole) shift else shiftFor(next, area.center)
        if (animate(next, limited(to, next))) sharpZoom = zoom
    }

    /** The same without the way there. Content that is lifted for typed text stays so. */
    fun settleNow() {
        pull = 0f
        // Pages that can stay at any zoom must not jump under the pen.
        val next = if (filling == Filling.Whole) restingZoom else zoom
        put(next, limited(shift, next))
        sharpZoom = zoom
    }

    private val restingZoom: Float
        get() = when {
            filling == Filling.Whole -> if (zoom < 1.04f) 1f else zoom
            // Close to the full width, the full width is meant.
            zoom in 0.94f..1.04f -> 1f
            else -> zoom
        }

    /** The shift that keeps in its place what is at [position] now. */
    private fun shiftFor(zoom: Float, position: Offset): Offset =
        position - still.toPoints(position) * (base.scale * zoom) - base.origin

    /** Zooms in on [position], or back to the normal size. */
    suspend fun toggleZoom(position: Offset) {
        val isWhole = filling == Filling.Whole
        val next = if (abs(zoom - 1f) > 0.01f) 1f else if (isWhole) 2.2f else 1.8f
        val to = if (isWhole && next == 1f) Offset.Zero else limited(shiftFor(next, position), next)
        if (animate(next, to)) sharpZoom = zoom
    }

    /** Pages came, went or changed their shape. What was at [from] is at [to] now, and stays where it is on the screen. */
    fun rearrange(size: Size, from: Offset, to: Offset) {
        val place = still.toScreen(from)
        content = size
        put(zoom, limited(place - to * (base.scale * zoom) - base.origin, zoom))
    }

    /** True when enough of a [part] of the content can be seen to know what is there. */
    fun sees(part: Rect): Boolean {
        val sight = sight
        val seen = min(part.bottom, sight.bottom) - max(part.top, sight.top)
        return seen >= min(0.4f * sight.height, 0.95f * part.height)
    }

    /** Brings the content from [y] on to the top of the area. */
    suspend fun scrollTo(y: Float) {
        val to = limited(shiftTo(y), zoom)
        val way = to.y - shift.y
        // Of a long way only the last part is shown.
        val shown = 1.5f * area.height
        if (abs(way) > shown) put(zoom, shift.copy(y = to.y - sign(way) * shown))
        animate(zoom, to)
    }

    /** The same without the way there. */
    fun jumpTo(y: Float) {
        pull = 0f
        put(zoom, limited(shiftTo(y), zoom))
    }

    private fun shiftTo(y: Float) = Offset(shift.x, area.top - y * base.scale * zoom - base.origin.y)

    suspend fun scrollBy(dy: Float) {
        animate(zoom, limited(shift - Offset(0f, dy), zoom))
    }

    /** Glides on after fingers have let go, and calls [onStep] all the way. */
    suspend fun fling(velocity: Offset, decay: DecayAnimationSpec<Float>, onStep: () -> Unit) {
        val speed = velocity.getDistance()
        if (speed == 0f) return
        val direction = velocity / speed
        val own = ++changes
        var before = 0f
        // Like every list, this also glides where animations are switched off.
        withContext(FullMotion) {
            AnimationState(initialValue = 0f, initialVelocity = speed).animateDecay(decay) {
                val step = value - before
                before = value
                if (own != changes) return@animateDecay cancelAnimation()
                val from = shift
                shift = limited(from + direction * step, zoom)
                if (step > 0.5f && shift == from) cancelAnimation()
                onStep()
            }
        }
    }

    /**
     * Moves the content for typed text: up as far as the keyboard makes it necessary, also past the limits,
     * or down again as far as they allow. It stays there until [letDown].
     */
    fun lift(dy: Float) {
        val to = shift + Offset(0f, dy)
        lifted = max(lifted, limited(to, zoom, beyond = 0f).y - to.y)
        staysLifted = true
        put(zoom, limited(to, zoom))
    }

    /** The keyboard covers the lower [height] pixels of the area. Fingers can move the foot of the content above it. */
    fun makeRoom(height: Float) {
        lifted = max(lifted, height)
        staysLifted = true
    }

    /** Nothing is typed any more. The content comes down with the next [settle]. */
    fun letDown() {
        staysLifted = false
    }

    private fun put(zoom: Float, shift: Offset) {
        changes++
        this.zoom = zoom
        this.shift = shift
    }

    /** Returns false when something else moved the content before it arrived. */
    private suspend fun animate(toZoom: Float, toShift: Offset): Boolean {
        if (toZoom == zoom && toShift == shift && pull == 0f) return true
        val own = ++changes
        val fromZoom = zoom
        val fromShift = shift
        val fromPull = pull
        Animatable(0f).animateTo(1f, tween(220, easing = EaseOutStrong)) {
            if (own != changes) return@animateTo
            zoom = fromZoom + (toZoom - fromZoom) * value
            shift = fromShift + (toShift - fromShift) * value
            pull = fromPull * (1f - value)
        }
        if (own != changes) return false
        zoom = toZoom
        shift = toShift
        pull = 0f
        return true
    }

    /** Keeps the content on the screen: in the middle of it, or without empty space at a side while there is more to see. */
    private fun limited(shift: Offset, zoom: Float, beyond: Float = lifted): Offset {
        val base = base
        val size = content * (base.scale * zoom)
        val isColumn = filling == Filling.Column
        fun axis(shift: Float, origin: Float, size: Float, from: Float, to: Float, beyond: Float, fromStart: Boolean): Float {
            val spare = to - from - size
            val lowest = if (spare < 0f) to - size - origin else from + (if (fromStart) 0f else spare / 2) - origin
            val highest = if (spare < 0f) from - origin else lowest
            return shift.coerceIn(lowest - beyond, highest)
        }
        return Offset(
            axis(shift.x, base.origin.x, size.width, area.left, area.right, beyond = 0f, fromStart = false),
            axis(shift.y, base.origin.y, size.height + if (isColumn) foot else 0f, area.top, area.bottom, beyond, fromStart = isColumn),
        )
    }

    private companion object {
        /** Further than any content goes. */
        const val FAR = 1e9f
        val PAUSE = 1.seconds
    }
}

private object FullMotion : MotionDurationScale {
    override val scaleFactor get() = 1f
}
