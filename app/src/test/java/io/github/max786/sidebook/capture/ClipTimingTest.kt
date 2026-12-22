package io.github.max786.sidebook.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class ClipTimingTest {
    private val anything = { _: Int, _: Int -> true }

    @Test
    fun `a part of the screen keeps its pixels, spare ones are cut off`() {
        assertEquals(ClipPlan(1600, 1000, 1600, 1000), ClipPlan.of(1600, 1000, 2, 2, isSupported = anything))
        assertEquals(ClipPlan(1600, 1002, 1600, 1002), ClipPlan.of(1601, 1003, 2, 2, isSupported = anything))
        assertEquals(ClipPlan(1600, 992, 1600, 992), ClipPlan.of(1601, 1003, 16, 16, isSupported = anything))
    }

    @Test
    fun `whole screens shrink to what every decoder can play, and keep their shape`() {
        for ((width, height) in listOf(2560 to 1600, 2800 to 1752, 2000 to 1200, 2960 to 1848, 1600 to 2560, 1080 to 2400)) {
            val plan = ClipPlan.of(width, height, 2, 2, isSupported = anything)!!
            assertTrue("$plan", (plan.width + 15) / 16 * ((plan.height + 15) / 16) <= 8192)
            assertTrue("$plan", plan.cropWidth <= width && plan.cropHeight <= height)
            assertEquals(1.0, plan.cropWidth.toDouble() / plan.width / (plan.cropHeight.toDouble() / plan.height), 0.002)
        }
    }

    @Test
    fun `a narrow strip grows to what the encoder takes`() {
        val isLarge = { width: Int, height: Int -> width >= 128 && height >= 128 }
        // The keys of a piano on a tablet with few pixels.
        assertEquals(ClipPlan(1200, 96, 1608, 128), ClipPlan.of(1200, 96, 2, 2, 128, 128, isLarge))
        for ((width, height, step) in listOf(Triple(1280, 85, 2), Triple(90, 700, 16), Triple(99, 99, 2), Triple(64, 1700, 8))) {
            val plan = ClipPlan.of(width, height, step, step, 128, 128, isLarge)!!
            assertTrue("$plan", isLarge(plan.width, plan.height) && plan.cropWidth <= width && plan.cropHeight <= height)
            assertEquals(1.0, plan.cropWidth.toDouble() / plan.width / (plan.cropHeight.toDouble() / plan.height), 0.02)
        }
        // Nothing changes for what is large enough.
        assertEquals(ClipPlan(1600, 1000, 1600, 1000), ClipPlan.of(1600, 1000, 2, 2, 128, 128, isLarge))
    }

    @Test
    fun `an encoder that refuses everything is not a crash`() {
        assertNull(ClipPlan.of(1600, 1000, 2, 2) { _, _ -> false })
        // From one side to the other and as flat as can be. Made high enough, it is too wide. Other encoders take it.
        assertNull(ClipPlan.of(1920, 96, 2, 2, 128, 128) { w, h -> w in 128..1920 && h in 128..1088 })
        assertEquals(ClipPlan(1920, 96, 1920, 96), ClipPlan.of(1920, 96, 2, 2, 16, 16) { w, h -> w in 16..2048 && h in 16..2048 })
        assertNull(ClipPlan.of(1, 1, 2, 2, isSupported = anything))
    }

    @Test
    fun `sound and picture stay together`() {
        checkSound()
        checkSound(firstPictureAfterMs = 400, lateByUpToMs = 30, lateShare = 0.1)
    }

    @Test
    fun `late times do not move the sound`() = checkSound(lateByUpToMs = 90, lateShare = 0.15)

    @Test
    fun `sound that a busy device lost is replaced by silence`() {
        checkSound(lost = 6_000, lateByUpToMs = 20, lateShare = 0.1)
        checkSound(lost = 48_000, lateByUpToMs = 90, lateShare = 0.2)
    }

    @Test
    fun `sound fits without any times`() = checkSound(givesTimes = false)

    /** Records ten seconds and compares where every piece of sound ends up with when it was heard. */
    private fun checkSound(
        firstPictureAfterMs: Int = 0,
        lateByUpToMs: Int = 0,
        lateShare: Double = 0.0,
        /** Samples that disappear after four seconds. */
        lost: Int = 0,
        givesTimes: Boolean = true,
    ) {
        val rate = SOUND_RATE
        val delay = ENCODER_DELAY
        val random = Random(7)
        val place = SoundPlace(rate, delay)
        val begin = 5_000_000_000L
        val firstPicture = begin + (120 + firstPictureAfterMs) * 1_000_000L
        var written = 0L
        var read = 0L
        var gone = 0L
        var silences = 0
        for (step in 1..2_000) {
            val now = begin + step * 5_000_000L
            if (step == 800) gone += lost
            val recorded = (now - begin) * rate / 1_000_000_000L - gone
            val hasPicture = now >= firstPicture
            val samples = if (!hasPicture || place.isAligned) maxOf(0, recorded - read).toInt() else 0
            val unused = place.leaveOut(samples)
            if (samples > unused) {
                val heardAt = begin + (read + unused + gone) * 1e9 / rate
                val placedAt = firstPicture + (written + delay) * 1e9 / rate
                // Right after a loss it takes up to half a second to notice.
                if (step in 300..799 || step > 920) assertEquals("after ${step * 5} ms", 0.0, abs(placedAt - heardAt) / 1e6, 6.0)
                written += samples - unused
            }
            read += samples
            val late = if (random.nextDouble() < lateShare) (random.nextDouble() * lateByUpToMs * 1e6).toLong() else 0
            if (givesTimes) place.heard(recorded, now + late)
            if (hasPicture) {
                val wasAligned = place.isAligned
                val silence = place.silenceNeeded(firstPicture, written, now)
                if (silence > 0 && wasAligned) silences++
                written += silence
            }
        }
        assertEquals("gaps that were filled", if (lost > 0) 1 else 0, silences)
    }
}
