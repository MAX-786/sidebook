package io.github.max786.sidebook.capture

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.projection.MediaProjection
import android.opengl.EGLSurface
import android.util.Log
import androidx.compose.ui.unit.IntRect
import java.io.File

/** A finished recording. */
class RecordedClip(
    val file: File,
    /** The first picture, shown wherever the clip is not playing. */
    val poster: Bitmap,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val hasSound: Boolean,
)

/**
 * Records a part of the screen into a file, from the moment it is created until [end]. Then [finish] saves
 * it. Each of them can take a few tenths of a second, so none belongs on the main thread.
 */
class ClipRecorder(
    private val screen: ScreenSource,
    projection: MediaProjection,
    ownUid: Int,
    region: IntRect,
    private val target: File,
    /** The user wants sound, and RECORD_AUDIO is granted. */
    withSound: Boolean,
    /** False once the device is turned or locked. Asked for every picture, on the thread of the screen. */
    private val isAsBefore: () -> Boolean,
    /** Called on any thread when recording cannot go on. What there is can still be saved. */
    private val onFailed: () -> Unit,
) : ScreenSource.FrameListener {
    private val clock = ClipClock()
    private val file = ClipFile(target, withSound, onFailed)
    private val pictures: PictureEncoder
    private val sound: ClipSound?
    private val crop: IntRect
    private val again = Runnable { drawOrGiveUp(System.nanoTime()) }
    private var hasPictures = false

    // Only touched on the thread of the screen.
    private lateinit var input: EGLSurface
    private var isClosed = false
    private var lastDrawnNs = 0L
    private var lastTimeNs = 0L

    init {
        try {
            pictures = PictureEncoder(region.width, region.height, file, onFailed)
        } catch (failure: Exception) {
            file.finish(0)
            target.delete()
            throw failure
        }
        val plan = pictures.plan
        crop = IntRect(region.left, region.top, region.left + plan.cropWidth, region.top + plan.cropHeight)
        sound = if (withSound) {
            try {
                ClipSound(projection, ownUid, clock, file)
            } catch (failure: Exception) {
                Log.w("Sidebook", "This clip has no sound", failure)
                null
            }
        } else null
        try {
            if (sound == null) file.withoutSound() else sound.start()
            screen.call { input = screen.attach(this, pictures.input) }
        } catch (failure: Exception) {
            // Nobody gets this object, so nobody else can end what has begun.
            clock.isCancelled = true
            sound?.awaitEnd(1_000)
            letGoOfScreen()
            pictures.release()
            file.finish(0)
            target.delete()
            throw failure
        }
    }

    override fun onFrame(timeNs: Long) {
        if (!canGoOn()) return
        // Screens with 60 to 144 pictures a second are thinned out. A picture that was left out is
        // still drawn a moment later if no other follows it.
        if (timeNs - lastDrawnNs >= SHORTEST_GAP_NS) drawOrGiveUp(timeNs) else drawAgainIn(CATCH_UP_MS)
    }

    /** A turned screen would lie on its side in the clip, and a locked one is black. The picture before it is the last one. */
    private fun canGoOn(): Boolean {
        if (isClosed) return false
        if (!screen.isTurned && isAsBefore()) return true
        isClosed = true
        onFailed()
        return false
    }

    /** An encoder can fail at any time. On the thread of the screen, that would end the whole app. */
    private fun drawOrGiveUp(timeNs: Long) {
        if (!canGoOn()) return
        try {
            draw(timeNs)
        } catch (failure: Exception) {
            Log.w("Sidebook", "The clip cannot go on", failure)
            isClosed = true
            onFailed()
        }
    }

    private fun draw(timeNs: Long) {
        val isFirst = clock.startNs == 0L
        if (isFirst) clock.startNs = timeNs
        val time = if (isFirst) 0L else maxOf(timeNs - clock.startNs, lastTimeNs + 1_000_000)
        pictures.beforeFrame(time / 1000)
        screen.drawInto(input, crop, pictures.plan.width, pictures.plan.height, time)
        lastDrawnNs = timeNs
        lastTimeNs = time
        drawAgainIn(QUIET_MS)
    }

    private fun drawAgainIn(delayMs: Long) {
        screen.handler.removeCallbacks(again)
        screen.handler.postDelayed(again, delayMs)
    }

    /** Takes the last picture, which marks the end. What the screen shows from then on is not in the clip. */
    fun end() {
        hasPictures = runCatching {
            screen.call {
                val couldGoOn = canGoOn()
                isClosed = true
                if (clock.startNs != 0L) {
                    if (couldGoOn) draw(System.nanoTime())
                    clock.endNs = clock.startNs + lastTimeNs
                    pictures.signalEnd()
                }
                clock.startNs != 0L
            }
        }.getOrDefault(false)
        if (!hasPictures) clock.isCancelled = true
    }

    /**
     * Saves the file after the [end]. Null when nothing usable was recorded. Also works after screen
     * sharing has ended: everything recorded until then is kept.
     */
    fun finish(): RecordedClip? {
        if (hasPictures && !pictures.awaitEnd()) Log.w("Sidebook", "The end of a clip is missing")
        if (sound != null && !sound.awaitEnd(5_000)) {
            clock.isCancelled = true
            sound.awaitEnd(1_000)
        }
        file.withoutSound()
        letGoOfScreen()
        pictures.release()

        val poster = if (file.finish(lastTimeNs / 1000)) firstPicture() else null
        if (poster == null) {
            target.delete()
            return null
        }
        val plan = pictures.plan
        return RecordedClip(target, poster, plan.width, plan.height, lastTimeNs / 1_000_000, sound?.heardSomething == true)
    }

    private fun letGoOfScreen() = ignoringFailure {
        screen.call {
            isClosed = true
            screen.handler.removeCallbacks(again)
            if (::input.isInitialized) screen.detach(input)
        }
    }

    private fun firstPicture(): Bitmap? = try {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(target.path)
            reader.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            reader.release()
        }
    } catch (failure: Exception) {
        Log.w("Sidebook", "Could not read back the clip", failure)
        null
    }

    private companion object {
        /** Four milliseconds less than a thirtieth of a second, for frames that come a little early. */
        const val SHORTEST_GAP_NS = 1_000_000_000L / PictureEncoder.FRAMES_PER_SECOND - 4_000_000L
        const val CATCH_UP_MS = 50L

        /** A still screen sends nothing. Ten pictures a second keep notes and seeking exact there, too. */
        const val QUIET_MS = 100L
    }
}
