package io.github.max786.sidebook.ui.kit

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

/** A hand resting on the screen while the pen writes must not press buttons. */
fun Modifier.ignoreHandWhilePenWrites() = pointerInput(Unit) {
    awaitPointerEventScope {
        var penUsed = Long.MIN_VALUE / 2
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pen = event.changes.firstOrNull { it.type == PointerType.Stylus || it.type == PointerType.Eraser }
            if (pen != null && pen.pressed) penUsed = pen.uptimeMillis
            val now = event.changes.firstOrNull()?.uptimeMillis ?: continue
            if (now - penUsed < 350) event.changes.forEach { if (it.type == PointerType.Touch) it.consume() }
        }
    }
}
