package io.github.max786.sidebook.ui.clip

import android.content.Context
import android.net.Uri
import android.view.Surface
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import io.github.max786.sidebook.data.Loop
import kotlinx.coroutines.flow.collectLatest
import java.io.File

/** Plays one clip: at any speed without changing its pitch, frame by frame, or one part of it again and again. */
@Stable
@OptIn(UnstableApi::class)
class ClipPlayer(context: Context, file: File, private val durationMs: Long, hasSound: Boolean) {
    var positionMs by mutableLongStateOf(0L)
        private set

    /** The picture moves at this moment. */
    var isPlaying by mutableStateOf(false)
        private set

    /** It was told to play. Stays true while the player looks for a place, at every turn of a loop for example. */
    var wantsToPlay by mutableStateOf(false)
        private set

    /** Until then the still picture of the clip is shown. */
    var hasPicture by mutableStateOf(false)
        private set

    /** Set when the clip cannot be played. Every try that fails sets a new one. */
    var failure by mutableStateOf<PlaybackException?>(null)
        private set
    var loop by mutableStateOf<Loop?>(null)
        private set
    private var lastLoop: Loop? = null

    private val player: ExoPlayer

    init {
        // Only what a clip made by this app needs. The rest of the player is left out of the app.
        val renderers = RenderersFactory { handler, video, audio, _, _ ->
            arrayOf(
                MediaCodecVideoRenderer.Builder(context)
                    .setMediaCodecSelector(MediaCodecSelector.DEFAULT)
                    .setEventHandler(handler)
                    .setEventListener(video)
                    .setMaxDroppedFramesToNotify(10)
                    .build(),
                MediaCodecAudioRenderer(context, MediaCodecSelector.DEFAULT, handler, audio),
            )
        }
        val sources = ProgressiveMediaSource.Factory(FileDataSource.Factory(), ExtractorsFactory { arrayOf(Mp4Extractor(SubtitleParser.Factory.UNSUPPORTED)) })
        player = ExoPlayer.Builder(context, renderers, sources)
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                // Other apps only fall silent for a clip that can be heard.
                hasSound,
            )
            .setSeekParameters(SeekParameters.EXACT)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) positionMs = clamp(player.currentPosition)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = updateWish()

            override fun onRenderedFirstFrame() {
                hasPicture = true
            }

            override fun onPlayerError(error: PlaybackException) {
                failure = error
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    val part = loop
                    // It can have been stopped just when it came to its end. Then it stays there.
                    if (part != null && player.playWhenReady) seekTo(part.startMs) else player.pause()
                }
                updateWish()
            }
        })
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
    }

    private fun updateWish() {
        val state = player.playbackState
        wantsToPlay = player.playWhenReady && (state == Player.STATE_BUFFERING || state == Player.STATE_READY)
    }

    /** Runs while the clip is on the screen, and keeps [positionMs] and the loop up to date. */
    suspend fun follow() = snapshotFlow { isPlaying }.collectLatest { plays ->
        while (plays) {
            withFrameNanos { }
            // It may have been stopped, and moved, since the last frame.
            if (!isPlaying) continue
            val position = clamp(player.currentPosition)
            val part = loop
            if (part != null && position >= part.endMs) seekTo(part.startMs) else positionMs = position
        }
    }

    fun show(surface: Surface) = player.setVideoSurface(surface)

    fun hide(surface: Surface) = player.clearVideoSurface(surface)

    fun play() {
        recover()
        val start = placeToPlayFrom(positionMs, durationMs, loop)
        if (start != positionMs) seekTo(start)
        player.play()
    }

    fun pause() = player.pause()

    fun toggle() = if (wantsToPlay) pause() else play()

    /**
     * After an error the player has to be made ready again. Often nothing is wrong with the clip: Android takes the
     * decoder away when another app needs it.
     */
    fun recover() {
        if (player.playerError == null) return
        failure = null
        player.prepare()
    }

    /** Stops to show one picture. */
    fun standStill() {
        player.pause()
        recover()
    }

    fun seekTo(position: Long) {
        val target = clamp(position)
        positionMs = target
        player.seekTo(target)
    }

    /** While a finger moves along the pictures of the clip, only the newest place matters. */
    fun scrub(active: Boolean) {
        if (active) standStill()
        player.isScrubbingModeEnabled = active
    }

    /** Shows the picture once more where the clip stands still. To the very same place, the player would not go. */
    fun drawAgain() {
        if (!player.playWhenReady) player.seekTo(if (positionMs > 0) positionMs - 1 else 1)
    }

    /** One frame forward or back. */
    fun step(frames: Int) {
        standStill()
        seekTo(positionMs + frames * FRAME_MS)
    }

    fun setSpeed(speed: Float) = player.setPlaybackSpeed(speed)

    fun repeat(part: Loop?) {
        loop = part
        if (part != null) lastLoop = part
    }

    /** Plays on to the end, or repeats the same part as before again. At first that is the whole clip. */
    fun toggleLoop() = repeat(if (loop == null) lastLoop ?: Loop(0, durationMs) else null)

    fun release() = player.release()

    // The very last moment has no picture of its own.
    private fun clamp(position: Long) = position.coerceIn(0, (durationMs - 1).coerceAtLeast(0))

    private companion object {
        const val FRAME_MS = 33L
    }
}
