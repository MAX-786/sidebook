package io.github.max786.sidebook.capture

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The size of a clip: [cropWidth] x [cropHeight] pixels of the screen become [width] x [height] in the file. */
data class ClipPlan(val cropWidth: Int, val cropHeight: Int, val width: Int, val height: Int) {
    companion object {
        /** Frame limit of H.264 level 4, about 1920x1080. Older phones can still play that. */
        private const val MOST_BLOCKS = 8192

        /**
         * The largest size that the encoder accepts. As long as nothing has to shrink, spare pixels are
         * cut off instead of being squeezed in, so text and notes stay as sharp as on the screen. A strip
         * that is smaller than [leastWidth] or [leastHeight] is made larger.
         */
        fun of(
            width: Int,
            height: Int,
            alignWidth: Int,
            alignHeight: Int,
            leastWidth: Int = 0,
            leastHeight: Int = 0,
            isSupported: (Int, Int) -> Boolean,
        ): ClipPlan? {
            val stepX = max(2, alignWidth)
            val stepY = max(2, alignHeight)
            for (percent in maxOf(100, percentFor(width, leastWidth, stepX), percentFor(height, leastHeight, stepY)) downTo 10) {
                val w = width * percent / 100 / stepX * stepX
                val h = height * percent / 100 / stepY * stepY
                if (w == 0 || h == 0) return null
                val blocks = (w + 15) / 16 * ((h + 15) / 16)
                if (blocks > MOST_BLOCKS || !isSupported(w, h)) continue
                return ClipPlan(min(width, (w * 100.0 / percent).roundToInt()), min(height, (h * 100.0 / percent).roundToInt()), w, h)
            }
            return null
        }

        /** How much [size] has to grow to be [least], which is a multiple of [step] in the file. */
        private fun percentFor(size: Int, least: Int, step: Int): Int =
            if (size <= 0) 100 else ceil((least + step - 1) / step * step * 100.0 / size).toInt()

        /** About 30 MB a minute at 1600x1000 with sound, less when little moves. */
        fun bitrate(width: Int, height: Int, framesPerSecond: Int): Int =
            (width.toLong() * height * framesPerSecond * 8 / 100).coerceIn(1_500_000L, 8_000_000L).toInt()
    }
}
