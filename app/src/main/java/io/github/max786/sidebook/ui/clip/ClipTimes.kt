package io.github.max786.sidebook.ui.clip

import io.github.max786.sidebook.data.Loop

/** This close to the end there is nothing left to play. */
private const val END_MS = 120L

/** Where playing begins. At its end, or outside the part that repeats, the clip starts anew. */
internal fun placeToPlayFrom(positionMs: Long, durationMs: Long, loop: Loop?): Long = when {
    loop != null && positionMs !in loop.startMs until loop.endMs -> loop.startMs
    positionMs >= durationMs - END_MS -> loop?.startMs ?: 0
    else -> positionMs
}
