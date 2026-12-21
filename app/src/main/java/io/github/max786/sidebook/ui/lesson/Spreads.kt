package io.github.max786.sidebook.ui.lesson

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.max786.sidebook.data.Page
import kotlin.math.max

/** A page together with the lesson it belongs to. */
@Immutable
data class PageRef(val lessonId: String, val page: Page) {
    val id: String get() = page.id
}

/** A page's place within the pages that are visible together. */
@Immutable
data class PlacedPage(val ref: PageRef, val offset: Offset) {
    val bounds: Rect get() = Rect(offset, Size(ref.page.width, ref.page.height))
}

/** One page, or two that lie next to each other like in an open book. Lengths are in points. */
@Immutable
data class Spread(val pages: List<PlacedPage>, val size: Size) {
    val key: String get() = pages.first().ref.id

    fun pageAt(point: Offset): PlacedPage? = pages.firstOrNull { it.bounds.contains(point) }

    /** The page under the point, or the closest one. */
    fun nearestPage(point: Offset): PlacedPage = pageAt(point) ?: pages.minBy { placed ->
        val b = placed.bounds
        val dx = max(0f, max(b.left - point.x, point.x - b.right))
        val dy = max(0f, max(b.top - point.y, point.y - b.bottom))
        dx * dx + dy * dy
    }
}

/**
 * Groups pages for a screen of the given shape. Upright pages lie side by side on a wide screen,
 * wide pages lie one above the other on an upright screen. Everything else is shown alone.
 */
fun spreadsFor(pages: List<PageRef>, screen: Size, allowPairs: Boolean): List<Spread> {
    val wideScreen = screen.width > screen.height
    val result = ArrayList<Spread>(pages.size)
    var i = 0
    while (i < pages.size) {
        val first = pages[i]
        val second = pages.getOrNull(i + 1)
        val pair = allowPairs && second != null &&
            first.page.isLandscape != wideScreen && second.page.isLandscape != wideScreen
        if (pair) {
            result += if (wideScreen) besides(first, second) else stacked(first, second)
            i += 2
        } else {
            result += Spread(listOf(PlacedPage(first, Offset.Zero)), Size(first.page.width, first.page.height))
            i++
        }
    }
    return result
}

private fun besides(first: PageRef, second: PageRef) = Spread(
    pages = listOf(PlacedPage(first, Offset.Zero), PlacedPage(second, Offset(first.page.width, 0f))),
    size = Size(first.page.width + second.page.width, max(first.page.height, second.page.height)),
)

private fun stacked(first: PageRef, second: PageRef) = Spread(
    pages = listOf(PlacedPage(first, Offset.Zero), PlacedPage(second, Offset(0f, first.page.height + STACK_GAP))),
    size = Size(max(first.page.width, second.page.width), first.page.height + STACK_GAP + second.page.height),
)

private const val STACK_GAP = 14f
