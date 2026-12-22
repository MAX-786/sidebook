package io.github.max786.sidebook.ui.clip

import io.github.max786.sidebook.data.Loop
import io.github.max786.sidebook.data.Mark

private const val SHORTEST_LOOP_MS = 400L
private const val SHORTEST_NOTE_MS = 500L

/** This close to the end there is nothing left to play. */
private const val END_MS = 120L

/** Where playing begins. At its end, or outside the part that repeats, the clip starts anew. */
internal fun placeToPlayFrom(positionMs: Long, durationMs: Long, loop: Loop?): Long = when {
    loop != null && positionMs !in loop.startMs until loop.endMs -> loop.startMs
    positionMs >= durationMs - END_MS -> loop?.startMs ?: 0
    else -> positionMs
}

// A clip that was ended at once can be shorter than the shortest loop or note. Then all of it is taken.

internal fun Loop.startingAt(ms: Long): Loop = copy(startMs = ms.coerceIn(0, (endMs - SHORTEST_LOOP_MS).coerceAtLeast(0)))

internal fun Loop.endingAt(ms: Long, durationMs: Long): Loop =
    copy(endMs = ms.coerceIn((startMs + SHORTEST_LOOP_MS).coerceAtMost(durationMs), durationMs))

/** The note at another time, shown for as long as before. */
internal fun Mark.startingAt(ms: Long, durationMs: Long): Mark {
    val length = endMs - startMs
    val start = ms.coerceIn(0, (durationMs - length).coerceAtLeast(0))
    return copy(startMs = start, endMs = start + length)
}

internal fun Mark.endingAt(ms: Long, durationMs: Long): Mark =
    copy(endMs = ms.coerceIn((startMs + SHORTEST_NOTE_MS).coerceAtMost(durationMs), durationMs))
