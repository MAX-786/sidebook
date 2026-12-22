package io.github.max786.sidebook.capture

import android.media.MediaCodec
import android.media.MediaCodec.BufferInfo
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecInfo.EncoderCapabilities
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Surface
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.EnumMap

internal enum class Track { Picture, Sound }

/**
 * Writes the mp4 file. It can only be started when the formats of picture and sound are both known,
 * so whatever arrives before that waits in memory. When it cannot be written, because the storage is
 * full for example, [onBroken] is called and the rest is dropped. The encoders must not get stuck then.
 */
internal class ClipFile(file: File, private var expectsSound: Boolean, private val onBroken: () -> Unit) {
    private class Early(val track: Track, val data: ByteBuffer, val info: BufferInfo)

    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val formats = EnumMap<Track, MediaFormat>(Track::class.java)
    private val ids = EnumMap<Track, Int>(Track::class.java)
    private val lastUs = EnumMap<Track, Long>(Track::class.java)
    private val early = ArrayList<Early>()
    private var started = false
    private var closed = false
    private var broken = false

    @Synchronized
    fun setFormat(track: Track, format: MediaFormat) {
        formats[track] = format
        startIfReady()
    }

    /** The sound failed before it began: the picture is saved alone. Does nothing once the file has started. */
    @Synchronized
    fun withoutSound() {
        expectsSound = false
        startIfReady()
    }

    private fun startIfReady() {
        if (started || closed || broken || Track.Picture !in formats || (expectsSound && Track.Sound !in formats)) return
        orBreak {
            for ((track, format) in formats) ids[track] = muxer.addTrack(format)
            muxer.start()
            started = true
        }
        for (sample in early) put(sample.track, sample.data, sample.info)
        early.clear()
    }

    @Synchronized
    fun write(track: Track, data: ByteBuffer, info: BufferInfo) {
        if (closed || broken) return
        if (started) return put(track, data, info)
        val part = data.duplicate()
        part.position(info.offset)
        part.limit(info.offset + info.size)
        val copy = ByteBuffer.allocateDirect(info.size)
        copy.put(part)
        early += Early(track, copy, BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) })
    }

    private fun put(track: Track, data: ByteBuffer, info: BufferInfo) {
        val id = ids[track]
        if (id == null || broken) return
        // A single step back in time would make the whole file unreadable.
        val time = maxOf(info.presentationTimeUs, (lastUs[track] ?: -1L) + 1)
        lastUs[track] = time
        orBreak { muxer.writeSampleData(id, data, BufferInfo().apply { set(info.offset, info.size, time, info.flags) }) }
    }

    private inline fun orBreak(write: () -> Unit) {
        try {
            write()
        } catch (failure: Exception) {
            Log.w("Sidebook", "A clip cannot be written", failure)
            broken = true
            onBroken()
        }
    }

    /** Call when both encoders are done. Returns false when the file cannot be used. */
    @Synchronized
    fun finish(endUs: Long): Boolean {
        closed = true
        val isGood = started && !broken && runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Gives the last picture its length. Without this it lasts as long as the one before.
                val end = maxOf(endUs, (lastUs[Track.Picture] ?: 0L) + 1)
                val info = BufferInfo().apply { set(0, 0, end, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
                muxer.writeSampleData(ids.getValue(Track.Picture), ByteBuffer.allocateDirect(1), info)
            }
            muxer.stop()
        }.isSuccess
        ignoringFailure { muxer.release() }
        return isGood
    }
}

/**
 * H.264 from a surface. The screen is drawn into [input], and a thread of its own carries the result into the
 * file. When the encoder fails on the way, [onFailed] is called.
 */
internal class PictureEncoder(regionWidth: Int, regionHeight: Int, private val file: ClipFile, private val onFailed: () -> Unit) {
    val plan: ClipPlan
    val input: Surface
    private val codec: MediaCodec
    private val output = Thread(::carry, "clip picture")

    @Volatile private var isComplete = false
    @Volatile private var written = 0
    @Volatile private var lastKeyUs = 0L
    private var lastRequestUs = 0L

    init {
        val (encoder, size) = encoderFor(regionWidth, regionHeight)
        codec = encoder
        plan = size
        try {
            configure(codec.codecInfo.getCapabilitiesForType(MIME))
            input = codec.createInputSurface()
            codec.start()
            output.start()
        } catch (failure: Exception) {
            codec.release()
            throw failure
        }
    }

    private fun configure(abilities: CodecCapabilities) {
        val format = MediaFormat.createVideoFormat(MIME, plan.width, plan.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_FRAME_RATE, FRAMES_PER_SECOND)
            // Many key frames, so that seeking and loops are exact.
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            val bitrate = ClipPlan.bitrate(plan.width, plan.height, FRAMES_PER_SECOND)
            setInteger(MediaFormat.KEY_BIT_RATE, abilities.videoCapabilities?.bitrateRange?.clamp(bitrate) ?: bitrate)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (abilities.encoderCapabilities?.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_VBR) == true) {
                setInteger(MediaFormat.KEY_BITRATE_MODE, EncoderCapabilities.BITRATE_MODE_VBR)
            }
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val offersHigh = abilities.profileLevels.any { it.profile == CodecProfileLevel.AVCProfileHigh && it.level >= CodecProfileLevel.AVCLevel4 }
        if (offersHigh) {
            try {
                val sharper = MediaFormat(format).apply {
                    setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.AVCProfileHigh)
                    setInteger(MediaFormat.KEY_LEVEL, CodecProfileLevel.AVCLevel4)
                }
                codec.configure(sharper, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return
            } catch (_: Exception) {
                // Some encoders say they can do this and then refuse.
                codec.reset()
            }
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }

    /**
     * Call before each frame. The encoder takes "a key frame every second" to mean every 30 frames,
     * which on a quiet screen can take many seconds. So a key frame is requested when one is due.
     */
    fun beforeFrame(timeUs: Long) {
        if (timeUs - maxOf(lastKeyUs, lastRequestUs) < 1_100_000) return
        lastRequestUs = timeUs
        codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
    }

    private fun carry() {
        val info = BufferInfo()
        try {
            while (!isComplete) {
                val index = codec.dequeueOutputBuffer(info, 20_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) file.setFormat(Track.Picture, codec.outputFormat)
                if (index < 0) continue
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    if (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) lastKeyUs = info.presentationTimeUs
                    codec.getOutputBuffer(index)?.let { file.write(Track.Picture, it, info) }
                    written++
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) isComplete = true
            }
        } catch (_: Exception) {
            // The encoder failed or was stopped early. Then isComplete stays false.
            onFailed()
        }
    }

    fun signalEnd() = codec.signalEndOfInputStream()

    /** Waits for as long as the encoder gets on with its work. True when the last picture is in the file. */
    fun awaitEnd(): Boolean {
        do {
            val before = written
            output.join(PATIENCE_MS)
        } while (output.isAlive && written != before)
        return isComplete
    }

    fun release() {
        // Stopping also ends a thread that still waits for output.
        ignoringFailure { codec.stop() }
        output.join(1_000)
        codec.release()
        input.release()
    }

    companion object {
        const val FRAMES_PER_SECOND = 30
        private const val PATIENCE_MS = 4_000L
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC

        /** The encoder of the device, or another one when a long and flat strip does not fit into that. */
        private fun encoderFor(width: Int, height: Int): Pair<MediaCodec, ClipPlan> {
            val usual = MediaCodec.createEncoderByType(MIME)
            usual.codecInfo.planFor(width, height)?.let { return usual to it }
            usual.release()
            for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
                val plan = if (info.isEncoder && MIME in info.supportedTypes) info.planFor(width, height) else null
                if (plan != null) return MediaCodec.createByCodecName(info.name) to plan
            }
            throw IOException("$width x $height cannot be recorded on this device")
        }

        private fun MediaCodecInfo.planFor(width: Int, height: Int): ClipPlan? {
            val video = getCapabilitiesForType(MIME).videoCapabilities ?: return null
            return ClipPlan.of(
                width, height, video.widthAlignment, video.heightAlignment, video.supportedWidths.lower, video.supportedHeights.lower,
            ) { w, h -> video.areSizeAndRateSupported(w, h, FRAMES_PER_SECOND.toDouble()) }
        }
    }
}

/** For cleaning up: what cannot be stopped any more needs no further care. */
internal inline fun ignoringFailure(block: () -> Unit) {
    try {
        block()
    } catch (failure: Exception) {
        Log.d("Sidebook", "While cleaning up", failure)
    }
}
