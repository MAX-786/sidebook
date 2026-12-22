package io.github.max786.sidebook.ui.kit

/** "1 page" or "12 pages". [none] is what comes in front of the word when there is nothing to count. */
internal fun countOf(count: Int, noun: String, none: String = "No"): String = when (count) {
    0 -> "$none ${noun}s"
    1 -> "1 $noun"
    else -> "$count ${noun}s"
}
