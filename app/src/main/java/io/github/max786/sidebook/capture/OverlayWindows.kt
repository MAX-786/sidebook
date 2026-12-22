package io.github.max786.sidebook.capture

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.SurfaceControl
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntRect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.max786.sidebook.R
import io.github.max786.sidebook.ui.theme.OverlayColors
import io.github.max786.sidebook.ui.theme.SidebookTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Windows above other apps, with Compose in them. Only for the main thread. */
class OverlayWindows(
    service: Context,
    /** The screen was turned, for example. By now, everything here has the new measures. */
    private val onScreenChanged: () -> Unit,
) {
    private val display: Display = service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)

    val context: Context = service.createDisplayContext(display).let {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) it.createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null) else it
    }.apply { setTheme(R.style.Theme_Sidebook_Over) }
    private val manager = context.getSystemService(WindowManager::class.java)
    private val owner = OverlayOwner()
    private val views = LinkedHashMap<View, LayoutParams>()
    private val changes = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) = context.mainExecutor.execute(onScreenChanged)

        @Deprecated("Android does not call this any more")
        override fun onLowMemory() = Unit
    }

    init {
        context.registerComponentCallbacks(changes)
    }

    /** Whether the screen is held across to its usual way. Up to Android 12, this changes before the windows get their new measures. For any thread. */
    val isTurned: Boolean get() = display.rotation % 2 != 0

    /** The whole screen, turned the way it is held now. */
    fun screen(): ScreenSize {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val bounds = manager.maximumWindowMetrics.bounds
            return ScreenSize(bounds.width(), bounds.height(), context.resources.configuration.densityDpi)
        }
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        return ScreenSize(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }

    /** The part clear of system bars, and of cameras too when asked. It stays the same while a player hides the bars. */
    fun area(clearOfCameras: Boolean): IntRect {
        val screen = screen()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return IntRect(0, 0, screen.width, screen.height)
        val types = WindowInsets.Type.systemBars() or if (clearOfCameras) WindowInsets.Type.displayCutout() else 0
        val insets = manager.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(types)
        return IntRect(insets.left, insets.top, screen.width - insets.right, screen.height - insets.bottom)
    }

    /** The part that the bars of the system leave free now. All of the screen while a player hides them. */
    fun free(): IntRect {
        val screen = screen()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return IntRect(0, 0, screen.width, screen.height)
        val bars = manager.maximumWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
        return IntRect(bars.left, bars.top, screen.width - bars.right, screen.height - bars.bottom)
    }

    /** The places of cameras in the screen. */
    fun cameras(): List<IntRect> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return manager.maximumWindowMetrics.windowInsets.displayCutout?.boundingRects.orEmpty().map { IntRect(it.left, it.top, it.right, it.bottom) }
    }

    /**
     * A window counted from the top left corner of the screen. It never takes the keyboard or the Back
     * gesture, and touches next to it go to the app below.
     */
    fun params(width: Int, height: Int, flags: Int = 0): LayoutParams = LayoutParams(
        width, height, LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_HARDWARE_ACCELERATED or flags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        @Suppress("RtlHardcoded")
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Or the window would jump whenever a player hides or shows the system bars.
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    fun add(params: LayoutParams, container: FrameLayout = FrameLayout(context), content: @Composable () -> Unit): View {
        // Compose looks for these on the view that is given to the window manager.
        container.setViewTreeLifecycleOwner(owner)
        container.setViewTreeSavedStateRegistryOwner(owner)
        container.addView(ComposeView(context).apply { setContent { SidebookTheme(OverlayColors, content) } })
        try {
            manager.addView(container, params)
            views[container] = params
        } catch (denied: WindowManager.BadTokenException) {
            // The permission can go at any moment, together with the view of the screen.
            Log.w("Sidebook", "Not allowed to show a window", denied)
        }
        return container
    }

    fun place(view: View, change: LayoutParams.() -> Unit) {
        val params = views[view] ?: return
        params.change()
        manager.updateViewLayout(view, params)
    }

    fun remove(view: View) {
        if (views.remove(view) != null) manager.removeViewImmediate(view)
    }

    /** Makes all windows invisible, and returns when the screen really no longer shows them. */
    suspend fun hide() = coroutineScope {
        for (view in views.keys) if (view.isShown && view.alpha > 0f) launch { view.hideAndWait() }
    }

    fun show() {
        for (view in views.keys) view.alpha = 1f
    }

    fun close() {
        context.unregisterComponentCallbacks(changes)
        for (view in views.keys.toList()) remove(view)
        owner.close()
    }

    private suspend fun View.hideAndWait() {
        withTimeoutOrNull(HIDE_MS) {
            suspendCancellableCoroutine { waiting ->
                val done = { if (waiting.isActive) waiting.resume(Unit) }
                // Not GONE: that can bring an animation of the window with it.
                alpha = 0f
                val surface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) rootSurfaceControl else null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && surface != null) {
                    val transaction = SurfaceControl.Transaction()
                    transaction.addTransactionCommittedListener(context.mainExecutor) { done() }
                    surface.applyTransactionOnDraw(transaction)
                } else {
                    // This only tells that the frame was handed over, so it gets a few refreshes more.
                    viewTreeObserver.registerFrameCommitCallback { postDelayed({ done() }, 50) }
                }
                invalidate()
            }
        }
    }

    /** Stands in for the activity. */
    private class OverlayOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performAttach()
            saved.performRestore(null)
            // Compose only draws from STARTED on.
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun close() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    private companion object {
        const val HIDE_MS = 250L
    }
}
