package io.github.max786.sidebook.capture

import android.view.Gravity
import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.max786.sidebook.ui.overlay.Beside
import io.github.max786.sidebook.ui.overlay.BesideTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/** A short message, or the page that was just made, next to the tab. */
internal class BesideWindow(private val windows: OverlayWindows, private val tab: EdgeTab, private val scope: CoroutineScope) {
    private var view: View? = null
    private var timer: Job? = null
    private var isLeaving by mutableStateOf(false)

    fun show(content: Beside, forMs: Long = timeFor(content)) {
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
            delay(atLeast(forMs, content))
            isLeaving = true
            delay(LEAVE_MS)
            close()
        }
    }

    private fun timeFor(content: Beside) = when (content) {
        is Beside.Words -> timeToRead(content.text)
        is Beside.Saved -> content.words?.let(::timeToRead) ?: SAVED_MS
    }

    private fun timeToRead(text: String) = max(SHORTEST_MS, NOTICED_MS + text.length * LETTER_MS)

    /** Who needs more time than others can say so in Android's settings. */
    private fun atLeast(forMs: Long, content: Beside): Long {
        val shown = AccessibilityManager.FLAG_CONTENT_TEXT or (if (content is Beside.Saved) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0)
        return windows.context.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(forMs.toInt(), shown).toLong()
    }

    fun close() {
        timer?.cancel()
        timer = null
        view?.let(windows::remove)
        view = null
    }

    private companion object {
        const val SAVED_MS = 3_500L
        const val SHORTEST_MS = 4_500L
        const val NOTICED_MS = 2_500L
        const val LETTER_MS = 45L
        const val LEAVE_MS = 140L
    }
}
