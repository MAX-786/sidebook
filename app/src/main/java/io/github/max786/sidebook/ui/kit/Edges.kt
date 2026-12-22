package io.github.max786.sidebook.ui.kit

import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowInsets
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs
import androidx.compose.foundation.layout.WindowInsets as Insets

/**
 * What bars and cameras take of the window. Coming from a player that hides the bars, they slide in only after the
 * app is there. Nothing should move aside for them then.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun steadyInsets(): Insets = Insets.systemBarsIgnoringVisibility.union(Insets.displayCutout)

/**
 * For surfaces that a finger draws on. Android takes a line from the side of the screen for its Back
 * gesture. It leaves the whole side to an app only while the bar at the bottom is hidden as well.
 */
@Composable
fun Modifier.drawnToTheEdge(enabled: Boolean): Modifier {
    val view = LocalView.current
    val window = LocalActivity.current?.window
    DisposableEffect(view, window, enabled) {
        if (!enabled || window == null || !hasBackGesture(view)) return@DisposableEffect onDispose { }
        barAway.add(window)
        onDispose { barAway.remove(window) }
    }
    return if (enabled) systemGestureExclusion() else this
}

private val barAway = Need<Window>(
    begin = {
        val bars = WindowCompat.getInsetsController(it, it.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.navigationBars())
    },
    end = { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.navigationBars()) },
)

/** False on devices with buttons for Back and Home. */
@Suppress("DEPRECATION")
private fun hasBackGesture(view: View): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return view.rootWindowInsets?.systemGestureInsets?.let { it.left > 0 } == true
    return view.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.systemGestures())?.let { it.left > 0 } == true
}

/**
 * Some tablets take a stroke of the pen for the Back gesture too. The pen can be seen before it lands,
 * so the part of the side next to it is claimed in time. More than 200 dp are not given to an app.
 */
class EdgeBesidePen(private val view: View) {
    private val dp = view.resources.displayMetrics.density
    private var claimedAt = Float.NaN
    private val release = Runnable {
        claimedAt = Float.NaN
        view.systemGestureExclusionRects = emptyList()
    }

    /** Has to see every event of a pen that hovers over the window. */
    fun see(event: MotionEvent) {
        val type = event.getToolType(0)
        if (type != MotionEvent.TOOL_TYPE_STYLUS && type != MotionEvent.TOOL_TYPE_ERASER) return
        if (event.x > 48 * dp && event.x < view.width - 48 * dp) return
        if (claimedAt.isNaN() || abs(event.y - claimedAt) > 40 * dp) {
            claimedAt = event.y
            view.systemGestureExclusionRects = listOf(Rect(0, (event.y - 100 * dp).toInt(), view.width, (event.y + 100 * dp).toInt()))
        }
        // It stops hovering just before it lands, so this must not happen at once.
        view.removeCallbacks(release)
        view.postDelayed(release, 1_000)
    }
}
