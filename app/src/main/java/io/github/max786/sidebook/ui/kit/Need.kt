package io.github.max786.sidebook.ui.kit

import java.util.WeakHashMap

/**
 * Something that screens ask of their window. While one of them fades into the next there are two, and the old one
 * goes after the new one has come. So it only ends when nobody is left who asks for it.
 */
internal class Need<T : Any>(private val begin: (T) -> Unit, private val end: (T) -> Unit) {
    private val counts = WeakHashMap<T, Int>()

    fun add(of: T) {
        val others = counts[of] ?: 0
        counts[of] = others + 1
        if (others == 0) begin(of)
    }

    fun remove(of: T) {
        val others = (counts[of] ?: return) - 1
        if (others > 0) {
            counts[of] = others
        } else {
            counts.remove(of)
            end(of)
        }
    }
}
