package io.github.max786.sidebook.ui.canvas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import kotlin.math.min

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
    /** Part of the screen that belongs to the content. */
    var area by mutableStateOf(Rect.Zero)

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

    val base: Placement get() = fit(content, area)
    val placement: Placement
        get() {
            val base = base
            return Placement(base.scale * zoom, base.origin + shift)
        }
    val isZoomed: Boolean get() = zoom > 1.01f

    fun open(key: String, size: Size) {
        if (openKey != key || content != size) {
            zoom = 1f
            sharpZoom = 1f
            shift = Offset.Zero
        }
        openKey = key
        content = size
    }

    /** Applies a pinch: [change] around [center], and a move by [pan]. */
    fun transform(center: Offset, pan: Offset, change: Float) {
        val next = (zoom * change).coerceIn(MIN_ZOOM, MAX_ZOOM)
        moveTo(next, center, center + pan)
        limit(soft = true)
    }

    fun pan(by: Offset) {
        shift += by
        limit(soft = false)
    }

    /** Draws sharply at the present zoom, and springs back when zoomed out too far. */
    suspend fun settle() {
        if (zoom < 1.04f) {
            animate(1f, Offset.Zero)
        } else {
            limit(soft = false)
        }
        sharpZoom = zoom
    }

    /** The same without the way there. */
    fun settleNow() {
        if (zoom < 1.04f) {
            zoom = 1f
            shift = Offset.Zero
        } else {
            limit(soft = false)
        }
        sharpZoom = zoom
    }

    /** Zooms in on [position], or back out when already zoomed in. */
    suspend fun toggleZoom(position: Offset) {
        if (isZoomed) {
            animate(1f, Offset.Zero)
        } else {
            val base = base
            val target = 2.2f
            val point = (position - base.origin) / base.scale
            val raw = position - point * (base.scale * target) - base.origin
            animate(target, limited(raw, target))
        }
        sharpZoom = zoom
    }

    suspend fun showAll() {
        animate(1f, Offset.Zero)
        sharpZoom = 1f
    }

    /** Moves the content past its limits, to keep typed text above the keyboard. */
    fun lift(dy: Float) {
        shift += Offset(0f, dy)
    }

    private suspend fun animate(toZoom: Float, toShift: Offset) {
        val fromZoom = zoom
        val fromShift = shift
        Animatable(0f).animateTo(1f, tween(220, easing = EaseOutStrong)) {
            zoom = fromZoom + (toZoom - fromZoom) * value
            shift = fromShift + (toShift - fromShift) * value
        }
        zoom = toZoom
        shift = toShift
    }

    private fun moveTo(nextZoom: Float, from: Offset, to: Offset) {
        val before = placement
        val point = before.toPoints(from)
        zoom = nextZoom
        shift = to - point * (base.scale * nextZoom) - base.origin
    }

    private fun limit(soft: Boolean) {
        if (soft && zoom < 1f) return
        shift = limited(shift, zoom)
    }

    /** Keeps the content on the screen: no empty space at a side while there is more to see. */
    private fun limited(shift: Offset, zoom: Float): Offset {
        val base = base
        val size = content * (base.scale * zoom)
        fun axis(shift: Float, origin: Float, size: Float, from: Float, to: Float): Float {
            val room = to - from
            return if (size <= room) {
                from + (room - size) / 2 - origin
            } else {
                (origin + shift).coerceIn(to - size, from) - origin
            }
        }
        return Offset(
            axis(shift.x, base.origin.x, size.width, area.left, area.right),
            axis(shift.y, base.origin.y, size.height, area.top, area.bottom),
        )
    }

    private companion object {
        const val MIN_ZOOM = 0.7f
        const val MAX_ZOOM = 8f
    }
}
