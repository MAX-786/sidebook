package io.github.max786.sidebook.capture

import android.media.MediaCodec
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Measures the number that keeps the sound of a clip together with its picture. */
@RunWith(AndroidJUnit4::class)
class SoundEncoderTest {
    private class Packet(val bytes: ByteArray, val timeUs: Long)

    /** Two channels, silent but for a short tone that begins at [toneAt]. */
    private fun recording(samples: Int, toneAt: Int): ByteBuffer {
        val sound = ByteBuffer.allocateDirect(samples * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until samples) {
            val level = if (i in toneAt until toneAt + 4_800) (28_000 * sin(2 * PI * 1_000 * (i - toneAt) / SOUND_RATE)).toInt() else 0
            sound.putShort(level.toShort()).putShort(level.toShort())
        }
        sound.flip()
        return sound
    }

    /** Pushes everything through and hands out what comes back. */
    private fun MediaCodec.run(input: () -> Packet?, output: (ByteBuffer, MediaCodec.BufferInfo) -> Unit) {
        val info = MediaCodec.BufferInfo()
        var isGiven = false
        while (true) {
            if (!isGiven) {
                val index = dequeueInputBuffer(5_000)
                if (index >= 0) {
                    val packet = input()
                    if (packet != null) getInputBuffer(index)!!.apply { clear() }.put(packet.bytes)
                    isGiven = packet == null
                    queueInputBuffer(index, 0, packet?.bytes?.size ?: 0, packet?.timeUs ?: 0, if (isGiven) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                }
            }
            val index = dequeueOutputBuffer(info, 5_000)
            if (index < 0) continue
            if (info.size > 0) output(getOutputBuffer(index)!!, info)
            releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    @Test
    fun sound_comes_out_as_late_as_expected() {
        val toneAt = SOUND_RATE / 2
        val sound = recording(SOUND_RATE, toneAt)
        val packets = ArrayDeque<Packet>()
        lateinit var format: MediaFormat

        val encoder = soundEncoder()
        try {
            encoder.run(
                input = {
                    if (!sound.hasRemaining()) return@run null
                    val at = sound.position() / 4
                    Packet(ByteArray(minOf(4_096, sound.remaining())).also { sound.get(it) }, at * 1_000_000L / SOUND_RATE)
                },
                output = { buffer, info ->
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) packets += Packet(ByteArray(info.size).also { buffer.get(it) }, info.presentationTimeUs)
                },
            )
            format = encoder.outputFormat
        } finally {
            encoder.release()
        }
        assertEquals("the first packet is the beginning of the clip", 0L, packets.first().timeUs)

        var heard = 0
        var toneHeardAt = -1
        val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            decoder.run(
                input = { packets.removeFirstOrNull() },
                output = { buffer, _ ->
                    val levels = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                    while (levels.remaining() >= 2) {
                        val level = abs(levels.get().toInt())
                        levels.get() // The other channel is the same.
                        if (toneHeardAt < 0 && level > 6_000) toneHeardAt = heard
                        heard++
                    }
                },
            )
        } finally {
            decoder.release()
        }
        // Two milliseconds. Nobody can hear that.
        assertEquals(ENCODER_DELAY.toDouble(), (toneHeardAt - toneAt).toDouble(), 96.0)
    }
}
