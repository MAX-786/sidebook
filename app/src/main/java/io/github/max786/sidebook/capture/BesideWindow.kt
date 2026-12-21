package io.github.max786.sidebook.capture

import android.view.Gravity
import android.view.View
import android.view.WindowManager.LayoutParams
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.max786.sidebook.ui.overlay.Beside
import io.github.max786.sidebook.ui.overlay.BesideTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A short message, or the page that was just made, next to the tab. */
internal class BesideWindow(private val windows: OverlayWindows, private val tab: EdgeTab, private val scope: CoroutineScope) {
    private var view: View? = null
    private var timer: Job? = null
    private var isLeaving by mutableStateOf(false)

    fun show(content: Beside, forMs: Long = if (content is Beside.Saved) SAVED_MS else WORDS_MS) {
        close()
        isLeaving = false
        val onRight = tab.onRight
        val bounds = tab.bounds
        val screen = windows.screen()
        val params = windows.params(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            @Suppress("RtlHardcoded")
            gravity = Gravity.CENTER_VERTICAL or (if (onRight) Gravity.RIGHT else Gravity.LEFT)
            val gap = (8 * windows.context.resources.displayMetrics.density).roundToInt()
            x = gap + if (onRight) screen.width - bounds.left else bounds.right
            y = bounds.center.y - screen.height / 2
        }
        view = windows.add(params) { BesideTab(content, isLeaving, onRight, onDismiss = ::close) }
        timer = scope.launch {
            delay(forMs)
            isLeaving = true
            delay(LEAVE_MS)
            close()
        }
    }

    fun close() {
        timer?.cancel()
        timer = null
        view?.let(windows::remove)
        view = null
    }

    private companion object {
        const val SAVED_MS = 3_500L
        const val WORDS_MS = 5_000L
        const val LEAVE_MS = 140L
    }
}
