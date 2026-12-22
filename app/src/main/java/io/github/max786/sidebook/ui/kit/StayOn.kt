package io.github.max786.sidebook.ui.kit

import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay

private const val LONG_ENOUGH = 10 * 60_000L

private val screenOn = Need<View>(begin = { it.keepScreenOn = true }, end = { it.keepScreenOn = false })

/**
 * Keeps the screen on for ten minutes after the last touch, for playing from a page with both hands.
 * It also matters while capturing: Android ends the sharing of the screen as soon as it is locked.
 */
@Composable
fun Modifier.staysOn(): Modifier {
    val view = LocalView.current
    val touched = remember { longArrayOf(SystemClock.uptimeMillis()) }
    LaunchedEffect(view) {
        while (true) {
            view.keepScreenOn = SystemClock.uptimeMillis() - touched[0] < LONG_ENOUGH
            delay(20_000)
        }
    }
    DisposableEffect(view) {
        screenOn.add(view)
        onDispose { screenOn.remove(view) }
    }
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial)
                touched[0] = SystemClock.uptimeMillis()
            }
        }
    }
}
