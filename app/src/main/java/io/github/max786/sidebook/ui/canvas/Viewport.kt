package io.github.max786.sidebook.ui.canvas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlin.math.max
import kotlin.math.min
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

/**
 * Zoom and position of the open pages, or of a clip. [zoom] is relative to the size at which the
 * whole content fits the screen.
 */
@Stable
class Viewport {
    private val room = mutableStateOf(Rect.Zero)

    /** Part of the screen that belongs to the content. */
    var area: Rect
        get() = room.value
        set(value) {
            if (value == room.value) return
            room.value = value
            // On a turned tablet, what was zoomed in could be out of sight.
            if (isZoomed) put(zoom, limited(shift, zoom))
        }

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

    val base: Placement get() = fit(content, area)
    val placement: Placement
        get() {
            val base = base
            return Placement(base.scale * zoom, base.origin + shift)
        }
    val isZoomed: Boolean get() = zoom > 1.01f

    fun open(key: String, size: Size) {
        if (openKey != key || content != size) {
            put(1f, Offset.Zero)
            sharpZoom = 1f
            lifted = 0f
            staysLifted = false
        }
        openKey = key
        content = size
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
        val next = (zoom * change).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val point = placement.toPoints(center)
        val moved = center + pan - point * (base.scale * next) - base.origin
        // Made smaller than the screen, it follows the fingers until they let go.
        put(next, if (next < 1f) moved else limited(moved, next))
    }

    fun pan(by: Offset) = put(zoom, limited(shift + by, zoom))

    /** Draws sharply at the present zoom, and springs back when zoomed out too far. */
    suspend fun settle() {
        if (isInUse) awaitPause()
        if (!staysLifted) lifted = 0f
        val next = restingZoom
        if (animate(next, limited(shift, next))) sharpZoom = zoom
    }

    /** The same without the way there. Content that is lifted for typed text stays so. */
    fun settleNow() {
        val next = restingZoom
        put(next, limited(shift, next))
        sharpZoom = zoom
    }

    private val restingZoom: Float get() = if (zoom < 1.04f) 1f else zoom

    /** Zooms in on [position], or back out when already zoomed in. */
    suspend fun toggleZoom(position: Offset) {
        val arrived = if (isZoomed) {
            animate(1f, Offset.Zero)
        } else {
            val base = base
            val target = 2.2f
            val raw = position - placement.toPoints(position) * (base.scale * target) - base.origin
            animate(target, limited(raw, target))
        }
        if (arrived) sharpZoom = zoom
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
        if (toZoom == zoom && toShift == shift) return true
        val own = ++changes
        val fromZoom = zoom
        val fromShift = shift
        Animatable(0f).animateTo(1f, tween(220, easing = EaseOutStrong)) {
            if (own != changes) return@animateTo
            zoom = fromZoom + (toZoom - fromZoom) * value
            shift = fromShift + (toShift - fromShift) * value
        }
        if (own != changes) return false
        zoom = toZoom
        shift = toShift
        return true
    }

    /** Keeps the content on the screen: in the middle of it, or without empty space at a side while there is more to see. */
    private fun limited(shift: Offset, zoom: Float, beyond: Float = lifted): Offset {
        val base = base
        val size = content * (base.scale * zoom)
        fun axis(shift: Float, origin: Float, size: Float, from: Float, to: Float, beyond: Float): Float {
            val spare = to - from - size
            val lowest = if (spare >= 0f) from + spare / 2 - origin else to - size - origin
            val highest = if (spare >= 0f) lowest else from - origin
            return shift.coerceIn(lowest - beyond, highest)
        }
        return Offset(
            axis(shift.x, base.origin.x, size.width, area.left, area.right, beyond = 0f),
            axis(shift.y, base.origin.y, size.height, area.top, area.bottom, beyond),
        )
    }

    private companion object {
        const val MIN_ZOOM = 0.7f
        const val MAX_ZOOM = 8f
        val PAUSE = 1.seconds
    }
}
