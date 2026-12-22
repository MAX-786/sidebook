package io.github.max786.sidebook

import io.github.max786.sidebook.ink.InkLayers
import io.github.max786.sidebook.ink.InkStroke
import java.io.File

/** From now on this file cannot be written, as when the storage is full. A folder is in the place that is used on the way. */
fun File.block() {
    File(parentFile, "$name.tmp/full").apply { parentFile?.mkdirs() }.writeText("")
}

fun File.unblock() {
    File(parentFile, "$name.tmp").deleteRecursively()
}

/** Ink that is not empty but has no strokes, because only a device can make them. The name of its layer tells which ink it is. */
fun inkCalled(name: String): InkLayers = mapOf(
    name to object : AbstractList<InkStroke>() {
        override val size = 0

        override fun isEmpty() = false

        override fun get(index: Int): InkStroke = throw IndexOutOfBoundsException()
    },
)
