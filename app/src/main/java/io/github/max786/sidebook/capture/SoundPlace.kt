package io.github.max786.sidebook.capture

import kotlin.math.abs

/**
 * Finds out where recorded sound belongs in a clip, so that it fits the picture. All places are
 * counted in samples.
 *
 * A busy device can lose some sound without a word, and the times that Android gives are sometimes
 * late, but never early. So the earliest of the last half second counts, and only an error that can
 * be noticed is corrected.
 */
class SoundPlace(private val sampleRate: Int, private val encoderDelay: Int) {
    /** False until the place of the first sample is known. */
    var isAligned = false
        private set

    /** Samples taken from the recorder. */
    private var read = 0L

    /** Samples that still have to be left out. */
    private var skip = 0L

    // When the very first sample was heard, going by the times of this quarter of a second and the one before.
    private var origin = Long.MAX_VALUE
    private var originBefore = Long.MAX_VALUE
    private var turnNs = 0L

    /** What the recorder says about the time of one of its samples. */
    fun heard(sample: Long, timeNs: Long) {
        if (timeNs >= turnNs) {
            originBefore = origin
            origin = Long.MAX_VALUE
            turnNs = timeNs + 250_000_000L
        }
        origin = minOf(origin, timeNs - sample * 1_000_000_000L / sampleRate)
    }

    /** Call for everything that was read. Returns how much of it, from its beginning, must not be used. */
    fun leaveOut(samples: Int): Int {
        read += samples
        if (!isAligned) return samples
        val drop = minOf(skip, samples.toLong()).toInt()
        skip -= drop
        return drop
    }

    /**
     * Call when everything recorded so far was read, with the time of the first picture and the
     * samples in the clip. Returns how much silence has to follow them now.
     */
    fun silenceNeeded(firstPictureNs: Long, written: Long, nowNs: Long): Long {
        var start = minOf(origin, originBefore)
        if (start == Long.MAX_VALUE) {
            if (isAligned || nowNs - firstPictureNs < 200_000_000L) return 0
            // This device gives no times. Reading stopped at the first picture, so that is the place.
            start = firstPictureNs - read * 1_000_000_000L / sampleRate
        }
        val next = (start - firstPictureNs) * sampleRate / 1_000_000_000L + read - encoderDelay
        val gap = next - (written - skip)
        if (isAligned && abs(gap) <= sampleRate / 25) return 0
        isAligned = true
        val left = skip - gap
        skip = maxOf(left, 0)
        return maxOf(-left, 0)
    }
}
