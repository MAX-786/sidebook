package io.github.max786.sidebook.ink

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.ink.geometry.AffineTransform
import androidx.ink.geometry.ImmutableTriangle
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.Intersection.intersects
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import kotlin.math.hypot

/** Where the stroke's ink is, in points. */
val InkStroke.bounds: Rect
    get() = stroke.shape.computeBoundingBox()?.let { Rect(it.xMin, it.yMin, it.xMax, it.yMax) } ?: Rect.Zero

/** True when a round eraser of the given [radius], moved from [from] to [to], touches the ink. */
fun InkStroke.isTouchedBy(from: Offset, to: Offset, radius: Float): Boolean {
    val reach = Rect(
        minOf(from.x, to.x) - radius,
        minOf(from.y, to.y) - radius,
        maxOf(from.x, to.x) + radius,
        maxOf(from.y, to.y) + radius,
    )
    if (!bounds.overlaps(reach)) return false
    val way = to - from
    val half = radius.coerceAtLeast(0.25f)
    val ahead = if (way == Offset.Zero) Offset(half, 0f) else way * (half / way.getDistance())
    val aside = Offset(-ahead.y, ahead.x)
    val a = from - ahead + aside
    val b = to + ahead + aside
    val c = to + ahead - aside
    val d = from - ahead - aside
    // The library has a shape for a widened line too, but looks for it at the wrong angle.
    return stroke.shape.intersects(triangle(a, b, c), AffineTransform.IDENTITY) ||
        stroke.shape.intersects(triangle(a, c, d), AffineTransform.IDENTITY)
}

private fun triangle(a: Offset, b: Offset, c: Offset) =
    ImmutableTriangle(ImmutableVec(a.x, a.y), ImmutableVec(b.x, b.y), ImmutableVec(c.x, c.y))

/**
 * Removes only the part of the stroke under the eraser. Returns what is left: nothing, one
 * shorter stroke, or two when the eraser went through the middle.
 */
fun InkStroke.erasePart(from: Offset, to: Offset, radius: Float): List<InkStroke> {
    if (!isTouchedBy(from, to, radius)) return listOf(this)
    val inputs = stroke.inputs
    val reach = radius + size / 2
    val pieces = mutableListOf<MutableStrokeInputBatch>()
    var piece = MutableStrokeInputBatch()
    var last: StrokeInput? = null
    var offsetMs = 0L

    fun finishPiece() {
        if (piece.size > 0) pieces += piece
        piece = MutableStrokeInputBatch()
        last = null
    }

    fun add(input: StrokeInput, x: Float = input.x, y: Float = input.y) {
        if (piece.isEmpty()) offsetMs = input.elapsedTimeMillis
        piece.add(
            type = input.toolType,
            x = x,
            y = y,
            elapsedTimeMillis = input.elapsedTimeMillis - offsetMs,
            strokeUnitLengthCm = input.strokeUnitLengthCm,
            pressure = input.pressure,
            tiltRadians = input.tiltRadians,
            orientationRadians = input.orientationRadians,
        )
    }

    var previous: StrokeInput? = null
    for (i in 0 until inputs.size) {
        val input = inputs[i]
        val before = previous
        // Fast strokes have few points. Steps between them keep the cut as narrow as the eraser.
        if (before != null) {
            val length = hypot(input.x - before.x, input.y - before.y)
            val steps = (length / (radius * 0.5f)).toInt().coerceAtMost(64)
            for (step in 1 until steps) {
                val t = step / steps.toFloat()
                val x = before.x + (input.x - before.x) * t
                val y = before.y + (input.y - before.y) * t
                if (distanceToSegment(x, y, from, to) <= reach) {
                    finishPiece()
                } else if (piece.isEmpty()) {
                    add(before, x, y)
                }
            }
        }
        if (distanceToSegment(input.x, input.y, from, to) <= reach) finishPiece() else add(input)
        previous = input
    }
    finishPiece()
    return pieces.filter { it.size > 1 }.map { InkStroke(tool, Stroke(stroke.brush, it.toImmutable())) }
}

/** True when most of the stroke lies inside the loop drawn with the select tool. */
fun InkStroke.isInside(loop: List<Offset>, loopBounds: Rect): Boolean {
    if (!bounds.overlaps(loopBounds)) return false
    val inputs = stroke.inputs
    val input = StrokeInput()
    val step = (inputs.size / 40).coerceAtLeast(1)
    var checked = 0
    var inside = 0
    for (i in 0 until inputs.size step step) {
        inputs.populate(i, input)
        checked++
        if (loop.surrounds(input.x, input.y)) inside++
    }
    return checked > 0 && inside * 10 >= checked * 6
}

fun List<Offset>.surrounds(x: Float, y: Float): Boolean {
    var inside = false
    var j = lastIndex
    for (i in indices) {
        val a = this[i]
        val b = this[j]
        if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside
        j = i
    }
    return inside
}

fun List<Offset>.bounds(): Rect {
    if (isEmpty()) return Rect.Zero
    return Rect(minOf { it.x }, minOf { it.y }, maxOf { it.x }, maxOf { it.y })
}

private fun distanceToSegment(x: Float, y: Float, from: Offset, to: Offset): Float {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val lengthSquared = dx * dx + dy * dy
    val t = if (lengthSquared == 0f) 0f else (((x - from.x) * dx + (y - from.y) * dy) / lengthSquared).coerceIn(0f, 1f)
    return hypot(x - (from.x + t * dx), y - (from.y + t * dy))
}
