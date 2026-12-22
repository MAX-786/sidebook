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
import kotlin.math.ceil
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
    val reach = radius + size / 2
    val pieces = mutableListOf(mutableListOf<Point>())
    for (point in points(radius / 2)) {
        when {
            distanceToSegment(point.input.x, point.input.y, from, to) > reach -> pieces.last() += point
            pieces.last().isNotEmpty() -> pieces += mutableListOf<Point>()
        }
    }
    return pieces.filter { it.size > 1 }.map { piece ->
        val inputs = MutableStrokeInputBatch()
        val start = piece.first().input.elapsedTimeMillis
        piece.forEachIndexed { i, point ->
            // Of the points in between, only those next to a cut matter.
            if (point.isMeasured || i == 0 || i == piece.lastIndex) inputs.add(point.input.at(point.input.elapsedTimeMillis - start))
        }
        InkStroke(tool, Stroke(stroke.brush, inputs.toImmutable()))
    }
}

private class Point(val input: StrokeInput, val isMeasured: Boolean)

/** Fast strokes have few points. With more in between, no [step] is wider than asked, and neither is a cut. */
private fun InkStroke.points(step: Float): List<Point> {
    val inputs = stroke.inputs
    val points = ArrayList<Point>(inputs.size * 2)
    for (i in 0 until inputs.size) {
        val input = inputs[i]
        if (i > 0) {
            val before = inputs[i - 1]
            val steps = ceil(hypot(input.x - before.x, input.y - before.y) / step).toInt().coerceAtMost(64)
            for (n in 1 until steps) points += Point(before.towards(input, n / steps.toFloat()), isMeasured = false)
        }
        points += Point(input, isMeasured = true)
    }
    return points
}

private fun StrokeInput.towards(next: StrokeInput, part: Float): StrokeInput {
    fun between(a: Float, b: Float) = a + (b - a) * part
    return StrokeInput.create(
        x = between(x, next.x),
        y = between(y, next.y),
        elapsedTimeMillis = elapsedTimeMillis + ((next.elapsedTimeMillis - elapsedTimeMillis) * part).toLong(),
        toolType = toolType,
        strokeUnitLengthCm = strokeUnitLengthCm,
        pressure = if (hasPressure && next.hasPressure) between(pressure, next.pressure) else pressure,
        tiltRadians = tiltRadians,
        orientationRadians = orientationRadians,
    )
}

private fun StrokeInput.at(time: Long) =
    StrokeInput.create(x, y, time, toolType, strokeUnitLengthCm, pressure, tiltRadians, orientationRadians)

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
