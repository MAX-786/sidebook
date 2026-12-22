package io.github.max786.sidebook.ink

import android.graphics.Color
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch

/** [code] is written to ink files, so existing values must never change. */
enum class InkTool(val code: Int) {
    Pen(0),
    Highlighter(1),
    ;

    val family: BrushFamily
        get() = when (this) {
            Pen -> penFamily
            Highlighter -> highlighterFamily
        }

    companion object {
        fun of(code: Int): InkTool? = entries.firstOrNull { it.code == code }
    }
}

// Files hold the way of the pen, not the shape of the line. With fixed versions, old notes keep their
// look when the library gets better pens.
private val penFamily by lazy { StockBrushes.pressurePen(StockBrushes.PressurePenVersion.V1) }
private val highlighterFamily by lazy { StockBrushes.highlighter(SelfOverlap.DISCARD, StockBrushes.HighlighterVersion.V1) }

/** One finished pen stroke. Never changes: moving or recolouring one makes a new one. */
class InkStroke(val tool: InkTool, val stroke: Stroke) {
    /** The colour without the highlighter's transparency. */
    val color: Int get() = stroke.brush.colorIntArgb or OPAQUE
    val size: Float get() = stroke.brush.size

    fun recolored(color: Int): InkStroke = InkStroke(tool, stroke.copy(tool.brush(color, size)))

    /** Moves by ([dx], [dy]) after scaling by [scale] around the page's top left corner. */
    fun transformed(scale: Float, dx: Float, dy: Float): InkStroke {
        val brush = tool.brush(color, size * scale)
        val inputs = stroke.inputs.map(scale, dx, dy)
        return InkStroke(tool, Stroke(brush, inputs))
    }
}

/** A brush for this tool. Lengths are in points. */
fun InkTool.brush(color: Int, size: Float): Brush {
    val tint = when (this) {
        InkTool.Pen -> color or OPAQUE
        InkTool.Highlighter -> Color.argb(HIGHLIGHTER_ALPHA, Color.red(color), Color.green(color), Color.blue(color))
    }
    // Small enough that curves stay smooth when the page is zoomed in or printed. The library takes none that is larger than the line.
    val epsilon = (size / 40f).coerceIn(0.012f, 0.05f).coerceAtMost(size)
    return Brush.createWithColorIntArgb(family, tint, size, epsilon)
}

fun StrokeInputBatch.map(scale: Float, dx: Float, dy: Float): StrokeInputBatch {
    val result = MutableStrokeInputBatch()
    val input = StrokeInput()
    for (i in 0 until size) {
        populate(i, input)
        result.add(
            type = input.toolType,
            x = input.x * scale + dx,
            y = input.y * scale + dy,
            elapsedTimeMillis = input.elapsedTimeMillis,
            strokeUnitLengthCm = input.strokeUnitLengthCm / scale,
            pressure = input.pressure,
            tiltRadians = input.tiltRadians,
            orientationRadians = input.orientationRadians,
        )
    }
    return result.toImmutable()
}

private const val OPAQUE = 0xFF shl 24
private const val HIGHLIGHTER_ALPHA = 110
