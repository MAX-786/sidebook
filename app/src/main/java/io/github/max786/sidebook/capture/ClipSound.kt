package io.github.max786.sidebook.capture

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Process
import android.util.Log

/** The time both tracks share: System.nanoTime(), which is also the clock of the screen and of AudioRecord. */
internal class ClipClock {
    /** The first picture. 0 until there is one. */
    @Volatile var startNs = 0L

    /** The last picture. 0 while the clip is being recorded. */
    @Volatile var endNs = 0L

    @Volatile var isCancelled = false
}

/** Samples for each second. */
internal const val SOUND_RATE = 48_000

/** Samples in one packet of AAC. */
private const val PACKET = 1024

/** Bytes per sample: 16 bit, two channels. */
private const val FRAME = 4

/**
 * An AAC encoder starts with sound that nobody gave it, so everything comes out this many samples late.
 * The file format has no place for that number, so it is cut off while recording. SoundEncoderTest measures it.
 */
internal const val ENCODER_DELAY = 2 * PACKET

/** Android's own encoder where possible: the delay of others is not known. */
internal fun soundEncoder(): MediaCodec {
    val codec = runCatching { MediaCodec.createByCodecName("c2.android.aac.encoder") }
        .getOrElse { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC) }
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SOUND_RATE, 2).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PACKET * FRAME)
    }
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    } catch (failure: Exception) {
        codec.release()
        throw failure
    }
    return codec
}

/**
 * Records what the other apps play. If that stops working, or nothing plays, it goes on with silence,
 * so the sound is always as long as the picture.
 */
@SuppressLint("MissingPermission") // The caller has checked RECORD_AUDIO.
internal class ClipSound(projection: MediaProjection, ownUid: Int, private val clock: ClipClock, private val file: ClipFile) {
    /** Still false at the end when the app forbids recording, when the volume is 0, or when nothing was playing. */
    @Volatile
    var heardSomething = false
        private set

    private val record: AudioRecord
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private val silence = ByteArray(PACKET * FRAME)
    private val stamp = AudioTimestamp()

    /** Samples given to the encoder so far, which is also the position in the clip. */
    private var written = 0L
    private val thread = Thread(::run, "clip sound")

    init {
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(ownUid)
            .build()
        record = AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(config)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SOUND_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build(),
            )
            // Half a second, so that nothing is lost when the device is busy.
            .setBufferSizeInBytes(SOUND_RATE / 2 * FRAME)
            .build()
        try {
            codec = soundEncoder()
        } catch (failure: Exception) {
            record.release()
            throw failure
        }
    }

    fun start() = thread.start()

    fun awaitEnd(timeoutMs: Long): Boolean {
        thread.join(timeoutMs)
        return !thread.isAlive
    }

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        try {
            record.startRecording()
            listen()
            if (!clock.isCancelled) endOfStream()
        } catch (failure: Exception) {
            Log.w("Sidebook", "The clip goes on without sound", failure)
            file.withoutSound()
        } finally {
            // Both can be stopped in any state.
            record.release()
            codec.release()
        }
    }

    private fun listen() {
        val chunk = ByteArray(PACKET * FRAME)
        val place = SoundPlace(SOUND_RATE, ENCODER_DELAY)
        var isAlive = true
        while (!clock.isCancelled) {
            val start = clock.startNs
            // Between the first picture and the first known time, sound waits in the recorder.
            val canRead = isAlive && (start == 0L || place.isAligned)
            // Never waits, so the end of screen sharing cannot leave this hanging.
            val bytes = if (canRead) record.read(chunk, 0, chunk.size, AudioRecord.READ_NON_BLOCKING) else 0
            if (bytes < 0) isAlive = false
            val samples = maxOf(bytes, 0) / FRAME
            val unused = place.leaveOut(samples)
            if (samples > unused) {
                if (!heardSomething) heardSomething = (unused * FRAME until samples * FRAME).any { chunk[it] != 0.toByte() }
                encode(chunk, unused, samples - unused)
            }
            if (isAlive && samples < PACKET) {
                if (record.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                    place.heard(stamp.framePosition, stamp.nanoTime)
                }
                if (start != 0L) pad(place.silenceNeeded(start, written, System.nanoTime()))
            }

            val end = clock.endNs
            if (end != 0L) {
                val missing = (end - start) * SOUND_RATE / 1_000_000_000L - written
                if (missing <= 0) return
                // The last sound arrives a little after the last picture. Half a second is enough for it.
                if (!isAlive || System.nanoTime() - end > 500_000_000L) return pad(missing)
            }
            if (samples == 0) Thread.sleep(5)
        }
    }

    private fun pad(samples: Long) {
        var left = samples
        while (left > 0 && !clock.isCancelled) {
            val count = minOf(left, PACKET.toLong()).toInt()
            encode(silence, 0, count)
            left -= count
        }
    }

    private fun encode(data: ByteArray, first: Int, samples: Int) {
        var from = first * FRAME
        var left = samples * FRAME
        while (left > 0 && !clock.isCancelled) {
            val index = codec.dequeueInputBuffer(10_000)
            val buffer = if (index >= 0) codec.getInputBuffer(index) else null
            if (buffer != null) {
                val count = minOf(left, buffer.capacity() / FRAME * FRAME)
                buffer.clear()
                buffer.put(data, from, count)
                codec.queueInputBuffer(index, 0, count, written * 1_000_000L / SOUND_RATE, 0)
                written += count / FRAME
                from += count
                left -= count
            }
            carry(0)
        }
    }

    private fun endOfStream() {
        while (!clock.isCancelled) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, written * 1_000_000L / SOUND_RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            carry(0)
        }
        while (!clock.isCancelled) if (carry(10_000)) return
    }

    /** Moves what the encoder has finished into the file. True after the last of it. */
    private fun carry(waitUs: Long): Boolean {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, waitUs)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return false
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) file.setFormat(Track.Sound, codec.outputFormat)
            if (index < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                codec.getOutputBuffer(index)?.let { file.write(Track.Sound, it, info) }
            }
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
    }
}
