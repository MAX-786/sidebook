package io.github.max786.sidebook.capture

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.opengl.EGLSurface
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Process
import android.util.Log
import android.view.Surface
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

data class ScreenSize(val width: Int, val height: Int, val dpi: Int)

/**
 * What the screen shows, for one session of screen sharing.
 *
 * Android allows one virtual display per session, so there is one, and it draws into a texture.
 * Screenshots and clips are both taken from that texture. While nothing is being taken the display
 * is off and costs nothing.
 *
 * The caller has registered a MediaProjection.Callback before, or Android refuses the display.
 */
class ScreenSource(private val projection: MediaProjection, size: ScreenSize) {
    fun interface FrameListener {
        /** Called on the thread of [handler] with the time of the frame on the clock of System.nanoTime(). */
        fun onFrame(timeNs: Long)
    }

    @Volatile
    var size: ScreenSize = size
        private set

    private val thread = HandlerThread("screen", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    internal val handler = Handler(thread.looper)

    // From here on, everything is only touched on that thread.
    private lateinit var egl: Egl
    private lateinit var painter: ScreenPainter
    private lateinit var texture: SurfaceTexture
    private lateinit var surface: Surface
    private lateinit var display: VirtualDisplay
    private val matrix = FloatArray(16)
    private var on = false
    private var hasFrame = false
    private var isReleased = false
    private var recorder: FrameListener? = null
    private val waiting = ArrayDeque<() -> Unit>()

    /** What is still black by now is a dark slide, or an app that shows itself to nobody. */
    private val takeBlack = Runnable {
        if (isReleased || !on || hasFrame) return@Runnable
        hasFrame = true
        handOut(System.nanoTime())
    }

    /**
     * The screen was turned, and what it shows lies small in the middle of the picture. From Android 14
     * on, this is known before the first such picture. The rest of the app learns it a good deal later.
     */
    @Volatile
    internal var isTurned = false
        private set
    private val turns = object : MediaProjection.Callback() {
        override fun onCapturedContentResize(width: Int, height: Int) {
            isTurned = width > height != size.width > size.height
        }
    }

    init {
        try {
            call {
                egl = Egl()
                painter = ScreenPainter()
                texture = SurfaceTexture(painter.texture)
                texture.setDefaultBufferSize(size.width, size.height)
                texture.setOnFrameAvailableListener({ onFrameAvailable() }, handler)
                surface = Surface(texture)
                projection.registerCallback(turns, AtOnce(thread.looper))
                display = createDisplay()
            }
        } catch (failure: Exception) {
            release()
            throw failure
        }
    }

    /** Without a surface the display is off. */
    private fun createDisplay(): VirtualDisplay = checkNotNull(
        projection.createVirtualDisplay(
            "Sidebook", size.width, size.height, size.dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, handler,
        ),
    )

    private fun onFrameAvailable() {
        // A frame can be on its way when the sharing ends.
        if (isReleased) return
        // Always taken over, even if nobody wants it, or no further frame would come.
        texture.updateTexImage()
        texture.getTransformMatrix(matrix)
        if (!on) return
        if (!hasFrame) {
            // The first frame of a display that was just turned on can arrive before the GPU has painted
            // all of it, and what is missing is black. This thread has nothing else to do.
            Thread.sleep(PAINTED_AFTER_MS)
            // A busy device takes longer for that, or sends a black frame ahead.
            if (painter.isBlack(matrix, size)) {
                if (!handler.hasCallbacks(takeBlack)) handler.postDelayed(takeBlack, STAYS_BLACK_MS)
                return
            }
            hasFrame = true
        }
        handOut(texture.timestamp)
    }

    private fun handOut(timeNs: Long) {
        while (waiting.isNotEmpty()) waiting.removeFirst().invoke()
        recorder?.onFrame(timeNs)
        turnOffIfUnused()
    }

    private fun turnOn() {
        if (on) return
        on = true
        // The texture still holds an old picture.
        hasFrame = false
        handler.removeCallbacks(takeBlack)
        isTurned = false
        display.surface = surface
    }

    private fun turnOffIfUnused() {
        if (!on || recorder != null || waiting.isNotEmpty()) return
        on = false
        display.surface = null
    }

    /**
     * The whole screen as it is now. Pass the size it has now, too: nobody tells the display while it
     * is off. Null if Android does not deliver a picture in time.
     */
    suspend fun still(now: ScreenSize): Bitmap? {
        if (now != size) fit(now)
        val picture = CompletableDeferred<Bitmap?>()
        val take = {
            if (picture.isActive) {
                picture.complete(
                    try {
                        painter.read(matrix, size)
                    } catch (failure: RuntimeException) {
                        Log.w(TAG, "Could not read the screen", failure)
                        null
                    },
                )
            }
        }
        // Turning the display on makes Android draw a new frame, even when a paused video shows nothing new.
        handler.post {
            if (on && hasFrame) take() else {
                waiting += take
                turnOn()
            }
        }
        return withTimeoutOrNull(FIRST_FRAME_MS) { picture.await() }.also {
            handler.post {
                waiting -= take
                turnOffIfUnused()
            }
        }
    }

    /** Sends every frame to [listener] and returns the surface to draw them into. */
    internal fun attach(listener: FrameListener, input: Surface): EGLSurface {
        check(recorder == null) { "A clip is being recorded already" }
        val target = egl.windowSurface(input)
        recorder = listener
        if (on && hasFrame) handler.post { recorder?.onFrame(System.nanoTime()) } else turnOn()
        return target
    }

    internal fun detach(target: EGLSurface) {
        recorder = null
        egl.destroy(target)
        turnOffIfUnused()
    }

    /** Draws the newest picture of the screen into a surface from [attach]. */
    internal fun drawInto(target: EGLSurface, region: IntRect, width: Int, height: Int, timeNs: Long) =
        egl.drawInto(target, timeNs) { painter.draw(matrix, region, size, width, height) }

    /** Follows a rotation. End a clip before this: its region belongs to the old size. */
    private fun fit(now: ScreenSize) {
        size = now
        handler.post {
            hasFrame = false
            handler.removeCallbacks(takeBlack)
            isTurned = false
            texture.setDefaultBufferSize(now.width, now.height)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                display.resize(now.width, now.height, now.dpi)
                // Only a new surface makes the producer use the new size.
                val old = surface
                surface = Surface(texture)
                if (on) display.surface = surface
                old.release()
            } else {
                // Before Android 12 resize() gives a distorted picture. A new display is still allowed there.
                display.release()
                display = createDisplay()
                if (on) display.surface = surface
            }
        }
    }

    fun release() {
        try {
            call {
                isReleased = true
                projection.unregisterCallback(turns)
                if (::display.isInitialized) display.release()
                if (::surface.isInitialized) surface.release()
                if (::texture.isInitialized) texture.release()
                if (::painter.isInitialized) painter.release()
                if (::egl.isInitialized) egl.release()
            }
        } catch (failure: Exception) {
            Log.w(TAG, "Could not release the screen", failure)
        }
        thread.quitSafely()
    }

    /** Runs [block] on the thread of this class and waits for it, but not forever if a codec hangs. */
    internal fun <T> call(block: () -> T): T {
        if (Thread.currentThread() === thread) return block()
        val task = FutureTask(block)
        check(handler.post(task)) { "The session has ended" }
        return task.get(4, TimeUnit.SECONDS)
    }

    /** Lets a callback run where it comes from. In the queue of the thread, it would stand behind the next picture. */
    private class AtOnce(looper: Looper) : Handler(looper) {
        override fun sendMessageAtTime(message: Message, uptimeMs: Long): Boolean {
            dispatchMessage(message)
            return true
        }
    }

    private companion object {
        const val TAG = "Sidebook"

        /** Usually a few hundredths of a second. A device that is busy with a video can take seconds. */
        const val FIRST_FRAME_MS = 6_000L
        const val PAINTED_AFTER_MS = 50L
        const val STAYS_BLACK_MS = 300L
    }
}
