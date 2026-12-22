package io.github.max786.sidebook.capture

import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import io.github.max786.sidebook.data.Moment

/**
 * Empty on purpose. That it is switched on is what allows asking Android which video is playing.
 * It never looks at a notification.
 */
class MediaWatch : NotificationListenerService()

/** The video that is playing, or that was playing last, in another app. */
class PlayingVideo(private val controller: MediaController) {
    val app: String get() = controller.packageName
    val title: String? get() = controller.metadata?.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString()?.takeIf { it.isNotBlank() }
    val isPlaying: Boolean get() = controller.playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
    val canSeek: Boolean get() = ((controller.playbackState?.actions ?: 0) and PlaybackState.ACTION_SEEK_TO) != 0L

    /** Null when the app does not say, and during advertisements and live videos, where the time means nothing. */
    val positionMs: Long?
        get() {
            val state = controller.playbackState ?: return null
            if (!canSeek || state.position == PlaybackState.PLAYBACK_POSITION_UNKNOWN) return null
            // The app reports its position now and then. What has played since is added.
            val since = if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
                ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
            } else {
                0
            }
            return (state.position + since).coerceAtLeast(0)
        }

    fun moment(): Moment = Moment(positionMs = positionMs, title = title, app = app)

    fun pause() = controller.transportControls.pause()

    fun play() = controller.transportControls.play()

    /** Returns false when this video cannot be moved to another place. */
    fun seekTo(positionMs: Long): Boolean {
        if (!canSeek) return false
        controller.transportControls.seekTo(positionMs.coerceAtLeast(0))
        return true
    }

    companion object {
        /** The player of [app], or of whichever app plays. Null without permission, or when it cannot be told. */
        fun find(context: Context, app: String? = null): PlayingVideo? {
            if (!Access.canFindVideo(context)) return null
            val sessions = try {
                context.getSystemService(MediaSessionManager::class.java).getActiveSessions(Access.watcher(context))
            } catch (denied: SecurityException) {
                // Switched off a moment ago.
                return null
            }.filter { it.packageName != context.packageName }
            fun playerIn(state: Int) = sessions.firstOrNull { it.playbackState?.state == state }
            val session = when {
                app != null -> sessions.firstOrNull { it.packageName == app }
                else -> playerIn(PlaybackState.STATE_PLAYING)
                    ?: playerIn(PlaybackState.STATE_BUFFERING)
                    // What can be heard comes from an app without a session. A player that rests in another app is not it.
                    ?: if (context.getSystemService(AudioManager::class.java).isMusicActive) null else sessions.firstOrNull()
            }
            return session?.let(::PlayingVideo)
        }
    }
}
