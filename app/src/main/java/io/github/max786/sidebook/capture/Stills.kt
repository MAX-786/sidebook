package io.github.max786.sidebook.capture

import android.graphics.Bitmap
import androidx.compose.ui.unit.IntRect
import io.github.max786.sidebook.data.Area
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

    /** The part inside the black bars that players put around a video of another shape than the screen. */
    fun withoutBars(): IntRect {
        // The bars on opposite sides are equally wide. Anything beyond that is a dark part of the video.
        val bar = min(darkRows((0 until height / 3)), darkRows((height - 1 downTo height - height / 3)))
        val top = if (bar >= height * SMALLEST_BAR) bar else 0
        val rows = top until height - top
        val side = min(darkColumns(0 until width / 3, rows), darkColumns(width - 1 downTo width - width / 3, rows))
        val left = if (side >= width * SMALLEST_BAR) side else 0
        return IntRect(left, top, width - left, height - top)
    }

    /** How many rows, counted from the first of [rows], are dark from end to end. */
    private fun darkRows(rows: IntProgression): Int =
        rows.takeWhile { y -> (0..SAMPLES).all { isDark(it * (width - 1) / SAMPLES, y) } }.size

    private fun darkColumns(columns: IntProgression, rows: IntRange): Int =
        columns.takeWhile { x -> (0..SAMPLES).all { isDark(x, rows.first + it * (rows.last - rows.first) / SAMPLES) } }.size

    private fun isDark(x: Int, y: Int): Boolean {
        val c = color(x, y)
        return max(c shr 16 and 0xFF, max(c shr 8 and 0xFF, c and 0xFF)) <= 16
    }

    private companion object {
        const val STEP = 24
        const val SAMPLES = 60
        const val SMALLEST_BAR = 0.015f
    }
}

fun Bitmap.pixels() = Pixels(width, height, ::getPixel)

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
