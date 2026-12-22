package io.github.max786.sidebook.capture

import android.graphics.Bitmap
import androidx.compose.ui.unit.IntRect
import io.github.max786.sidebook.data.Area
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The pixels of a screenshot. */
class Pixels(val width: Int, val height: Int, private val color: (x: Int, y: Int) -> Int) {
    /**
     * True when at least [share] of the picture is black. Apps that forbid screenshots leave nothing
     * else. A dark slide with a line of text on it comes close, so only all of it means that for sure.
     */
    fun isBlack(share: Float = 0.999f): Boolean {
        var black = 0
        var seen = 0
        for (y in STEP / 2 until height step STEP) {
            for (x in STEP / 2 until width step STEP) {
                seen++
                if (color(x, y) and 0xFFFFFF == 0) black++
            }
        }
        return seen > 0 && black > seen * share
    }

    /**
     * The picture without what is around it: the bars of the system, which leave [free] to the app, and the
     * black bars that players put around a video of another shape than the screen. A black slide stays whole,
     * however little is on it. While a clip [goesOn] more can be written there. So a clip only leaves out what
     * are bars for sure.
     */
    fun withoutBars(free: IntRect = IntRect(0, 0, width, height), goesOn: Boolean = false): IntRect {
        // Nobody needs the clock in their notes. The strip for gestures can be a part of the app, though.
        val app = IntRect(
            if (isStrip(IntRect(0, 0, free.left, height))) free.left else 0,
            free.top,
            if (isStrip(IntRect(free.right, 0, width, height))) free.right else width,
            if (isStrip(IntRect(0, free.bottom, width, height))) free.bottom else height,
        )
        // What is outside of the app counts as black.
        val bar = bars(height, SHAPES.map { width / it }, goesOn) { y, at ->
            if (y in app.top until app.bottom) color(app.left + at * (app.width - 1) / SAMPLES, y) else BLACK
        }
        val top = max(app.top, bar)
        val bottom = min(app.bottom, height - bar)
        val side = bars(width, SHAPES.map { (bottom - top) * it }, goesOn) { x, at ->
            if (x in app.left until app.right) color(x, top + at * (bottom - 1 - top) / SAMPLES) else BLACK
        }
        return IntRect(max(app.left, side), top, min(app.right, width - side), bottom)
    }

    /**
     * How wide the bars at both ends of a picture with this [length] are. [videos] are the lengths that videos of
     * usual shapes have there. The bars are equally wide. Anything beyond that is a dark part of the video.
     */
    private fun bars(length: Int, videos: List<Float>, goesOn: Boolean, color: (line: Int, at: Int) -> Int): Int {
        val ends = listOf(End(length, color), End(length) { line, at -> color(length - 1 - line, at) })
        val usual = videos.map { ((length - it) / 2).toInt() }
        return (if (goesOn) usual else usual + ends.minOf { it.darkLines() })
            .filter { it >= length * SMALLEST_BAR }
            .filter { width -> ends.any { if (goesOn) it.begins(width) else it.beginsInPart(width) } && ends.all { it.isBar(width) } }
            .maxOrNull() ?: 0
    }

    /** The picture line by line, from one end inwards. */
    private inner class End(private val length: Int, private val color: (line: Int, at: Int) -> Int) {
        private fun lit(line: Int) = (0..SAMPLES).filter { !isDark(color(line, it)) }

        fun darkLines() = (0 until length * 9 / 20).takeWhile { lit(it).isEmpty() }.size

        /** Where another colour begins behind a bar of this width, and goes on. Words and thin lines on black do not. */
        private fun changes(width: Int) = (0..SAMPLES).map { at ->
            (0..4).count { !isLike(color(width - 3, at), color(width + 2 + it * length / 200, at)) } >= 4
        }

        /** The picture begins there, along two thirds of the bar or more. */
        fun begins(width: Int) = changes(width).count { it } > SAMPLES * 2 / 3

        /** The same with less to go by: beside a bar at the side of a piano there are only its keys, and black above them. */
        fun beginsInPart(width: Int) = changes(width).windowed(PART).any { part -> part.all { it } }

        /**
         * True when it is dark from side to side. Channels can show a small sign of theirs in the corner of the
         * player, which lies on a bar then. Something that can be seen is only cut off where the picture begins.
         */
        fun isBar(width: Int): Boolean {
            var first = SAMPLES
            var last = -1
            for (line in 0 until width - 2 step 2) {
                for (at in lit(line)) {
                    first = min(first, at)
                    last = max(last, at)
                }
                if (last - first >= LARGEST_SIGN) return false
            }
            return last < 0 || begins(width)
        }
    }

    /**
     * True for a strip of its own beside the app. Buttons and the line for gestures leave its long edges
     * free. Its ends do not count: on a divided screen the corners are round.
     */
    private fun isStrip(strip: IntRect): Boolean {
        if (strip.width <= 0 || strip.height <= 0) return false
        val isWide = strip.width > strip.height
        val edges = (CORNER..SAMPLES - CORNER).flatMap {
            val x = strip.left + it * (strip.width - 1) / SAMPLES
            val y = strip.top + it * (strip.height - 1) / SAMPLES
            if (isWide) listOf(color(x, strip.top), color(x, strip.bottom - 1)) else listOf(color(strip.left, y), color(strip.right - 1, y))
        }
        return edges.all { isLike(edges.first(), it) }
    }

    private fun isLike(a: Int, b: Int) = intArrayOf(0, 8, 16).all { abs((a shr it and 0xFF) - (b shr it and 0xFF)) <= 6 }

    private fun isDark(color: Int) = max(color shr 16 and 0xFF, max(color shr 8 and 0xFF, color and 0xFF)) <= 16

    private companion object {
        const val STEP = 24
        const val SAMPLES = 60
        const val CORNER = 3
        const val SMALLEST_BAR = 0.015f
        const val BLACK = 0xFF000000.toInt()

        /** Width to height of most videos. */
        val SHAPES = listOf(16f / 9, 4f / 3, 2f, 1f, 9f / 16)

        /** How much of a bar a sign can take, in samples. */
        const val LARGEST_SIGN = 8

        /** How much of a picture is enough to see where it begins, in samples. */
        const val PART = 9
    }
}

fun Bitmap.pixels(part: IntRect = IntRect(0, 0, width, height)) = Pixels(part.width, part.height) { x, y -> getPixel(part.left + x, part.top + y) }

/**
 * What a [window] on one side of this screen leaves to others, without the [divider] between them. A small
 * window somewhere above another app leaves everything.
 */
fun IntRect.beside(window: IntRect, divider: Int): IntRect {
    val rest = when {
        window.height > height * MOST -> if (window.center.x > center.x) copy(right = window.left - divider) else copy(left = window.right + divider)
        window.width > width * MOST -> if (window.center.y > center.y) copy(bottom = window.top - divider) else copy(top = window.bottom + divider)
        else -> this
    }
    return if (rest.width < SMALLEST || rest.height < SMALLEST) this else rest
}

/** This area in a [place] on the screen. */
fun Area.on(place: IntRect): IntRect {
    val x = (left * place.width).roundToInt().coerceIn(0, place.width - SMALLEST)
    val y = (top * place.height).roundToInt().coerceIn(0, place.height - SMALLEST)
    val right = (right * place.width).roundToInt().coerceIn(x + SMALLEST, place.width)
    val bottom = (bottom * place.height).roundToInt().coerceIn(y + SMALLEST, place.height)
    return IntRect(x, y, right, bottom).translate(place.topLeft)
}

/** The other way round. What lies outside of [place] is left out, and all of it is meant when nothing is left. */
fun IntRect.areaOn(place: IntRect): Area {
    val part = intersect(place).translate(-place.topLeft)
    if (part.width < SMALLEST || part.height < SMALLEST) return Area(0f, 0f, 1f, 1f)
    val width = place.width.toFloat()
    val height = place.height.toFloat()
    return Area(part.left / width, part.top / height, part.right / width, part.bottom / height)
}

fun Bitmap.cut(part: IntRect): Bitmap =
    if (part.width == width && part.height == height) this
    else Bitmap.createBitmap(this, part.left, part.top, part.width, part.height)

private const val SMALLEST = 48

/** A window that takes a side of the screen can still leave a strip for the bars of the system. */
private const val MOST = 0.85f
