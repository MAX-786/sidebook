package io.github.max786.sidebook.ink

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.data.CaptureLayout
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

val Frame.rect: Rect get() = Rect(x, y, right, bottom)

/** True on the words of a text, [around] them, and [behind] the last one, where typing goes on. */
fun Rect.isTouchedAt(point: Offset, around: Float, behind: Float): Boolean =
    Rect(left - around, top - around, right + max(around, behind), bottom + around).contains(point)

/** Distances on a page, in points. */
object PageGeometry {
    const val MARGIN = 28f

    /** Between the lines of ruled paper. Comfortable for a pen on a 10 to 12 inch tablet. */
    const val RULE = 30f
    const val FIRST_RULE = 60f
    const val GRID = 20f

    /** How round the corners of pictures are. */
    const val PICTURE_CORNER = 4f

    /** Kept free of lines around a picture. */
    private const val GAP = 16f
    private const val SHORTEST_RULE = 48f

    /** Part of the page a picture takes when notes go beside or below it. */
    private const val BESIDE = 0.62f
    private const val BELOW = 0.52f

    /** From a rule to the bottom of the line of text on it, so letters stand on the rule. */
    private const val BASELINE_GAP = 7f

    /** At least this much of a thing that is moved stays on the page. */
    private const val GRIP = 32f

    /** Horizontal lines at height [y] that leave room for the pictures on the page. */
    fun ruleSpans(page: Page, y: Float, reach: Float = 0f): List<ClosedFloatingPointRange<Float>> {
        var free = listOf(MARGIN..page.width - MARGIN)
        for (element in page.elements) {
            if (element !is Picture && element !is Clip) continue
            val frame = element.frame
            if (y + reach < frame.y - GAP || y - reach > frame.bottom + GAP) continue
            val from = frame.x - GAP
            val to = frame.right + GAP
            free = free.flatMap { span ->
                listOf(span.start..min(span.endInclusive, from), max(span.start, to)..span.endInclusive)
            }.filter { it.endInclusive > it.start }
        }
        return free.filter { it.endInclusive - it.start >= SHORTEST_RULE }
    }

    fun rules(page: Page): Sequence<Float> =
        generateSequence(FIRST_RULE) { it + RULE }.takeWhile { it <= page.height - MARGIN + 1f }

    /** An empty page for a capture of the given shape, and the place of the capture on it. */
    fun captureLayout(layout: CaptureLayout, imageWidth: Int, imageHeight: Int): Triple<Float, Float, Frame> {
        val long = Page.A4_LONG
        val short = Page.A4_SHORT
        return when (layout) {
            CaptureLayout.NotesBeside -> {
                val frame = fit(imageWidth, imageHeight, MARGIN, MARGIN, long * BESIDE, short - 2 * MARGIN)
                Triple(long, short, frame)
            }
            CaptureLayout.NotesBelow -> {
                val frame = fit(imageWidth, imageHeight, MARGIN, MARGIN, short - 2 * MARGIN, long * BELOW, center = short)
                Triple(short, long, frame)
            }
            CaptureLayout.FullPage -> {
                val landscape = imageWidth >= imageHeight
                val width = if (landscape) long else short
                val height = if (landscape) short else long
                val inner = fit(imageWidth, imageHeight, MARGIN, MARGIN, width - 2 * MARGIN, height - 2 * MARGIN, center = width)
                Triple(width, height, inner)
            }
        }
    }

    /** The size of a page without a capture. It lies the same way as the others, so that two of them fit side by side. */
    fun emptyPage(layout: CaptureLayout): Size =
        if (layout == CaptureLayout.NotesBelow) Size(Page.A4_SHORT, Page.A4_LONG) else Size(Page.A4_LONG, Page.A4_SHORT)

    /** Where a picture goes when it is added to a page that already has something on it. */
    fun place(page: Page, imageWidth: Int, imageHeight: Int): Frame {
        val lowest = page.elements.maxOfOrNull { it.frame.bottom } ?: (MARGIN - GAP)
        val room = page.height - MARGIN - (lowest + GAP)
        val maxWidth = (page.width - 2 * MARGIN) * if (page.elements.isEmpty()) 0.8f else 0.5f
        return if (room >= page.height * 0.22f) {
            fit(imageWidth, imageHeight, MARGIN, lowest + GAP, maxWidth, room)
        } else {
            val size = fit(imageWidth, imageHeight, 0f, 0f, maxWidth, page.height * 0.5f)
            size.copy(x = (page.width - size.width) / 2, y = (page.height - size.height) / 2)
        }
    }

    /** The time of the video at the foot of the page. */
    fun momentFrame(page: Page): Frame = Frame(MARGIN, page.height - MARGIN + 2f, 64f, 20f)

    /** How far something has to go back so that enough of it stays on the page to take hold of it again. */
    fun backOnPage(bounds: Rect, page: Page): Offset {
        fun back(from: Float, to: Float, end: Float): Float {
            val rest = minOf(GRIP, to - from)
            return if (to < rest) rest - to else if (from > end - rest) end - rest - from else 0f
        }
        return Offset(back(bounds.left, bounds.right, page.width), back(bounds.top, bounds.bottom, page.height))
    }

    /** The top of a line of typed text whose letters stand on the rule below [y], or on the last one of the [page]. */
    fun snapToRules(y: Float, lineHeight: Float, page: Page): Float {
        val last = rules(page).lastOrNull() ?: FIRST_RULE
        val rule = (FIRST_RULE + ceil((y - FIRST_RULE) / RULE) * RULE).coerceIn(FIRST_RULE, last)
        return rule - lineHeight + BASELINE_GAP
    }

    /** Height of one line of typed text, so that it sits on the rules of ruled paper. */
    fun lineHeight(ruled: Boolean, textSize: Float): Float =
        if (ruled) ceil(textSize * 1.12f / RULE) * RULE else textSize * 1.4f

    private fun fit(
        imageWidth: Int,
        imageHeight: Int,
        x: Float,
        y: Float,
        maxWidth: Float,
        maxHeight: Float,
        center: Float? = null,
    ): Frame {
        val scale = min(maxWidth / imageWidth, maxHeight / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        return Frame(if (center != null) (center - width) / 2 else x, y, width, height)
    }
}
