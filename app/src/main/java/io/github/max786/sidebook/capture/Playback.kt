package io.github.max786.sidebook.capture

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent

/** Pauses the video while notes are written, and lets it go on after that. */
class Playback(private val context: Context) {
    private class Paused(val app: String?, val positionMs: Long?)

    private val audio = context.getSystemService(AudioManager::class.java)
    private var paused: Paused? = null

    /** Something is playing that can be heard, as far as this app can tell. */
    val wasHeard: Boolean get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0 && (paused != null || audio.isMusicActive)

    /** The video on the screen. Null when the user did not allow finding it. */
    fun video(): PlayingVideo? = PlayingVideo.find(context)

    fun pause() {
        val video = video()
        // Without access to the player, all that can be known is whether something plays.
        if (!(video?.isPlaying ?: audio.isMusicActive)) return
        paused = Paused(video?.app, video?.positionMs)
        if (video != null) video.pause() else press(KeyEvent.KEYCODE_MEDIA_PAUSE)
    }

    /**
     * Goes on a little before the place where [pause] stopped it, and returns that place if it is
     * known. Leaves a video alone that the user paused.
     */
    fun resume(): Long? {
        val was = paused ?: return null
        paused = null
        val video = was.app?.let { PlayingVideo.find(context, it) }
        if (video == null) {
            press(KeyEvent.KEYCODE_MEDIA_PLAY)
            return null
        }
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
    }
}
