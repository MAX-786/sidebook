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
import java.io.File

/** Plays one clip: at any speed without changing its pitch, frame by frame, or one part of it again and again. */
@Stable
@OptIn(UnstableApi::class)
class ClipPlayer(context: Context, file: File, val durationMs: Long) {
    var positionMs by mutableLongStateOf(0L)
        private set
    var isPlaying by mutableStateOf(false)
        private set

    /** Until then the still picture of the clip is shown. */
    var hasPicture by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var loop by mutableStateOf<Loop?>(null)
        private set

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
                true,
            )
            .setSeekParameters(SeekParameters.EXACT)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) positionMs = clamp(player.currentPosition)
            }

            override fun onRenderedFirstFrame() {
                hasPicture = true
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }

            override fun onPlaybackStateChanged(state: Int) {
                val part = loop
                if (state == Player.STATE_ENDED && part != null) {
                    player.seekTo(part.startMs)
                    player.play()
                } else if (state == Player.STATE_ENDED) {
                    player.pause()
                }
            }
        })
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
    }

    /** Runs while the clip is on the screen, and keeps [positionMs] and the loop up to date. */
    suspend fun follow() {
        while (true) {
            withFrameNanos { }
            if (!isPlaying) continue
            val position = clamp(player.currentPosition)
            val part = loop
            if (part != null && position >= part.endMs) seekTo(part.startMs) else positionMs = position
        }
    }

    fun show(surface: Surface) = player.setVideoSurface(surface)

    fun hide(surface: Surface) = player.clearVideoSurface(surface)

    fun play() {
        val part = loop
        when {
            part != null && positionMs !in part.startMs until part.endMs -> seekTo(part.startMs)
            positionMs >= durationMs - END_MS -> seekTo(0)
        }
        player.play()
    }

    fun pause() = player.pause()

    fun toggle() = if (player.playWhenReady && !atEnd()) pause() else play()

    private fun atEnd() = player.playbackState == Player.STATE_ENDED

    fun seekTo(position: Long) {
        val target = clamp(position)
        positionMs = target
        player.seekTo(target)
    }

    /** While a finger moves along the pictures of the clip, only the newest place matters. */
    fun scrub(active: Boolean) {
        if (active) player.pause()
        player.isScrubbingModeEnabled = active
    }

    /** One frame forward or back. */
    fun step(frames: Int) {
        player.pause()
        seekTo(positionMs + frames * FRAME_MS)
    }

    fun setSpeed(speed: Float) = player.setPlaybackSpeed(speed)

    fun repeat(part: Loop?) {
        loop = part
    }

    fun release() = player.release()

    // The very last moment has no picture of its own.
    private fun clamp(position: Long) = position.coerceIn(0, (durationMs - 1).coerceAtLeast(0))

    private companion object {
        const val FRAME_MS = 33L
        const val END_MS = 120L
    }
}
