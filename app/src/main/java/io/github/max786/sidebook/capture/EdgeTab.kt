package io.github.max786.sidebook.capture

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntRect
import io.github.max786.sidebook.data.SettingsStore
import io.github.max786.sidebook.ui.overlay.TabFace
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What the tab shows. */
sealed interface TabLook {
    data object Ready : TabLook

    /** Android has ended screen sharing. A tap asks for it again. */
    data object Asleep : TabLook

    /** [slim] while the tab would otherwise be in the clip itself. */
    data class Recording(val startedAtMs: Long, val limitMs: Long, val slim: Boolean, val endedAtMs: Long? = null) : TabLook
}

/** The tab at the edge of the screen. Tap it, hold it, or drag it to another place. */
class EdgeTab(
    private val windows: OverlayWindows,
    private val settings: SettingsStore,
    private val onTap: () -> Unit,
    private val onHold: () -> Unit,
) {
    var look by mutableStateOf<TabLook>(TabLook.Ready)
    var onRight by mutableStateOf(settings.value.tabOnRight)
        private set
    private var isHeld by mutableStateOf(false)
    private var snap: ValueAnimator? = null

    private val density = windows.context.resources.displayMetrics.density
    private val width = (WIDTH_DP * density).roundToInt()
    private val height = (HEIGHT_DP * density).roundToInt()
    private val params = windows.params(width, height)
    private val container = Container(windows.context)

    init {
        place()
        windows.add(params, container) {
            val state by settings.state.collectAsState()
            TabFace(look, isHeld, onRight, state.tabOpacity)
        }
        // The container speaks for the whole tab.
        container.getChildAt(0).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    var isVisible: Boolean
        get() = container.visibility == View.VISIBLE
        set(value) {
            container.visibility = if (value) View.VISIBLE else View.GONE
        }

    /** The place of the tab on the screen, including the room around it that can be touched. */
    val bounds: IntRect get() = IntRect(params.x, params.y, params.x + width, params.y + height)

    /** Puts the tab where the settings say. Call this after the screen was turned, too. False when it is there already. */
    fun place(): Boolean {
        snap?.cancel()
        onRight = settings.value.tabOnRight
        val area = area()
        val y = area.top + (settings.value.tabPosition * travel(area)).roundToInt()
        val x = restingX(area, y)
        if (params.x == x && params.y == y) return false
        params.x = x
        params.y = y
        if (container.isAttachedToWindow) windows.place(container) {}
        return true
    }

    /** Back to where it was at first, for a tab that got lost. */
    fun reset() {
        settings.update { it.copy(tabOnRight = true, tabPosition = 0.4f, tabOpacity = maxOf(it.tabOpacity, 0.38f)) }
        place()
    }

    private fun area() = windows.area(clearOfCameras = false)

    /** At the very edge. Only where a camera is, a little further in. */
    private fun restingX(area: IntRect, y: Int): Int {
        val x = if (onRight) area.right - width else area.left
        val spot = IntRect(x, y, x + width, y + height)
        val camera = windows.cameras().firstOrNull { it.overlaps(spot) } ?: return x
        return if (onRight) camera.left - width else camera.right
    }

    /** The lowest part of the screen is left out: that is where players have their controls. */
    private fun travel(area: IntRect): Int = (area.height * LOWEST).roundToInt() - height

    private fun drop() {
        val area = area()
        onRight = params.x + width / 2 > area.center.x
        val position = ((params.y - area.top).toFloat() / travel(area)).coerceIn(0f, 1f)
        settings.update { it.copy(tabOnRight = onRight, tabPosition = position) }
        val y = area.top + (position * travel(area)).roundToInt()
        val fromX = params.x
        val fromY = params.y
        val toX = restingX(area, y)
        snap = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200
            interpolator = PathInterpolator(0.23f, 1f, 0.32f, 1f)
            addUpdateListener { animation ->
                val done = animation.animatedValue as Float
                windows.place(container) {
                    this.x = (fromX + (toX - fromX) * done).roundToInt()
                    this.y = (fromY + (y - fromY) * done).roundToInt()
                }
            }
            start()
        }
    }

    /**
     * Takes all touches itself, in coordinates of the screen: those of the view shift under the finger
     * while the window moves.
     */
    @SuppressLint("ViewConstructor")
    private inner class Container(context: Context) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var isDragging = false
        private var wasHeld = false
        private val hold = Runnable {
            wasHeld = true
            isHeld = false
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onHold()
        }

        init {
            layoutParams = ViewGroup.LayoutParams(this@EdgeTab.width, this@EdgeTab.height)
            isClickable = true
            isLongClickable = true
            // No keyboard gets here, but with one Android would mark the tab in grey.
            focusable = View.NOT_FOCUSABLE
            contentDescription = "Sidebook. Tap to capture, hold for more."
            // Only screen readers get here, because touches are handled below.
            setOnLongClickListener {
                onHold()
                true
            }
        }

        override fun onInterceptTouchEvent(event: MotionEvent) = true

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snap?.cancel()
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    isDragging = false
                    wasHeld = false
                    isHeld = true
                    if (look !is TabLook.Recording) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!isDragging && !wasHeld && look !is TabLook.Recording && hypot(dx, dy) > slop) {
                        isDragging = true
                        removeCallbacks(hold)
                    }
                    if (isDragging) {
                        windows.place(this) {
                            x = startX + dx.roundToInt()
                            y = startY + dy.roundToInt()
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(hold)
                    isHeld = false
                    if (isDragging) drop() else if (!wasHeld) performClick()
                }
                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(hold)
                    isHeld = false
                    if (isDragging) drop()
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            onTap()
            return true
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            // Without this, dragging the tab away from the edge would count as the Back gesture.
            systemGestureExclusionRects = listOf(Rect(0, 0, right - left, bottom - top))
        }
    }

    companion object {
        /** As wide as the tab gets under a finger. */
        private const val WIDTH_DP = 34
        private const val HEIGHT_DP = 92

        /** Width of the line that is left of the tab while it records the whole screen. */
        const val SLIM_DP = 4
        private const val LOWEST = 0.82f
    }
}
