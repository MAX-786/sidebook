package io.github.max786.sidebook.capture

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Pauses the video while notes are written, and lets it go on after that. */
class Playback(private val context: Context) {
    private class Paused(val app: String?, val positionMs: Long?) {
        /** The video has not been touched since. Without access to the player, nobody can tell. */
        fun isStill(video: PlayingVideo?) = app == video?.app && abs((positionMs ?: 0) - (video?.positionMs ?: 0)) < STILL_MS
    }

    private val audio = context.getSystemService(AudioManager::class.java)
    private var paused: Paused? = null

    /** Was asked to go on, but does not play yet. */
    private var goingOn: Paused? = null

    /** Something is playing that can be heard, as far as this app can tell. */
    val wasHeard: Boolean get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0 && (paused != null || audio.isMusicActive)

    /** The video on the screen. Null when the user did not allow finding it. */
    fun video(): PlayingVideo? = PlayingVideo.find(context)

    fun pause() {
        val video = video()
        // Without access to the player, all that can be known is whether something plays.
        if (video?.isPlaying ?: audio.isMusicActive) {
            paused = Paused(video?.app, video?.positionMs)
            if (video != null) video.pause() else press(KeyEvent.KEYCODE_MEDIA_PAUSE)
        } else {
            // It was just about to go on, or was paused here for the capture before. If neither, the user has paused it.
            paused = goingOn ?: paused?.takeIf { it.isStill(video) }
        }
        goingOn = null
    }

    /**
     * Goes on a little before the place where [pause] stopped it, and returns that place if it is
     * known. Leaves a video alone that the user paused.
     */
    fun resume(): Long? {
        val was = paused ?: return null
        paused = null
        return goOn(was)
    }

    /**
     * The same for a player whose window is still coming back. It ignores the request until then, and
     * nobody tells when that is.
     */
    suspend fun resumeWhenReady() {
        val was = paused ?: return
        paused = null
        goingOn = was
        for ((tries, wait) in WAITS_MS.withIndex()) {
            delay(wait)
            // Captured again in the meantime.
            if (goingOn !== was) return
            if (tries > 0 && goesOn(was)) break
            goOn(was)
        }
        goingOn = null
    }

    private fun goesOn(was: Paused): Boolean =
        if (was.app == null) audio.isMusicActive else PlayingVideo.find(context, was.app)?.isPlaying == true

    private fun goOn(was: Paused): Long? {
        if (was.app == null) {
            press(KeyEvent.KEYCODE_MEDIA_PLAY)
            return null
        }
        // Some players are closed while they are out of sight. Whatever else could play is not what was paused.
        val video = PlayingVideo.find(context, was.app) ?: return null
        if (video.isPlaying) return video.positionMs
        val from = was.positionMs?.let { (it - REWIND_MS).coerceAtLeast(0) }?.takeIf(video::seekTo)
        video.play()
        return from ?: was.positionMs
    }

    /** What headset buttons do. PLAY and PAUSE, because PLAY_PAUSE could do the opposite of what is meant. */
    private fun press(key: Int) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0))
    }

    private companion object {
        const val REWIND_MS = 3_000L

        /** Players are not exact about the place where they stopped. */
        const val STILL_MS = 2_000L

        /** Close together at first: most windows are back after half a second. */
        val WAITS_MS = longArrayOf(300, 300, 300, 400, 500, 700, 1_000, 1_500)
    }
}
