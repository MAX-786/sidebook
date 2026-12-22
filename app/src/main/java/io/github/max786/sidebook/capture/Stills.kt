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
     * black bars that players put around a video of another shape than the screen.
     */
    fun withoutBars(free: IntRect = IntRect(0, 0, width, height)): IntRect {
        // Nobody needs the clock in their notes. The strip for gestures can be a part of the app, though.
        val app = IntRect(
            if (isStrip(IntRect(0, 0, free.left, height))) free.left else 0,
            free.top,
            if (isStrip(IntRect(free.right, 0, width, height))) free.right else width,
            if (isStrip(IntRect(0, free.bottom, width, height))) free.bottom else height,
        )
        // The bars on opposite sides are equally wide. Anything beyond that is a dark part of the video.
        val bar = min(darkRows(0 until height / 3, app), darkRows(height - 1 downTo height - height / 3, app))
            .let { if (it >= height * SMALLEST_BAR) it else 0 }
        val top = max(app.top, bar)
        val bottom = min(app.bottom, height - bar)
        val side = min(darkColumns(0 until width / 3, app, top, bottom), darkColumns(width - 1 downTo width - width / 3, app, top, bottom))
            .let { if (it >= width * SMALLEST_BAR) it else 0 }
        return IntRect(max(app.left, side), top, min(app.right, width - side), bottom)
    }

    /** How many rows, counted from the first of [rows], are outside of the app or dark from end to end. */
    private fun darkRows(rows: IntProgression, app: IntRect): Int = rows.takeWhile { y ->
        y !in app.top until app.bottom || (0..SAMPLES).all { isDark(app.left + it * (app.width - 1) / SAMPLES, y) }
    }.size

    private fun darkColumns(columns: IntProgression, app: IntRect, top: Int, bottom: Int): Int = columns.takeWhile { x ->
        x !in app.left until app.right || (0..SAMPLES).all { isDark(x, top + it * (bottom - 1 - top) / SAMPLES) }
    }.size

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

    private fun isDark(x: Int, y: Int): Boolean {
        val c = color(x, y)
        return max(c shr 16 and 0xFF, max(c shr 8 and 0xFF, c and 0xFF)) <= 16
    }

    private companion object {
        const val STEP = 24
        const val SAMPLES = 60
        const val CORNER = 3
        const val SMALLEST_BAR = 0.015f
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

/** This area on a screen of the given size. */
fun Area.on(width: Int, height: Int): IntRect {
    val x = (left * width).roundToInt().coerceIn(0, width - SMALLEST)
    val y = (top * height).roundToInt().coerceIn(0, height - SMALLEST)
    return IntRect(x, y, (right * width).roundToInt().coerceIn(x + SMALLEST, width), (bottom * height).roundToInt().coerceIn(y + SMALLEST, height))
}

fun Bitmap.cut(part: IntRect): Bitmap =
    if (part.width == width && part.height == height) this
    else Bitmap.createBitmap(this, part.left, part.top, part.width, part.height)

private const val SMALLEST = 48

/** A window that takes a side of the screen can still leave a strip for the bars of the system. */
private const val MOST = 0.85f
