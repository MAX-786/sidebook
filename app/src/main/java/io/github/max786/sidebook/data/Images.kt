package io.github.max786.sidebook.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/** Reads screenshots and clip stills, and keeps the ones used last in memory. */
class Images {
    private val cache = object : LruCache<String, Bitmap>(budget()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    /** The image if it is in memory, so a page that was just on screen appears without a flash. */
    fun cached(file: File, longestSide: Int = FULL): Bitmap? = cache[key(file, longestSide, false)]

    /**
     * Reads an image, scaled down so that its longest side is not much larger than [longestSide].
     * Set [software] when the bitmap is drawn into another bitmap or a PDF.
     */
    suspend fun load(file: File, longestSide: Int = FULL, software: Boolean = false): Bitmap? {
        val key = key(file, longestSide, software)
        cache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                decode(file, longestSide, software).also { cache.put(key, it) }
            } catch (failure: IOException) {
                Log.w("Sidebook", "Could not read image ${file.name}", failure)
                null
            }
        }
    }

    /** Remembers an image that was just written to [file], so that it can be shown at once. */
    fun keep(file: File, image: Bitmap) {
        cache.put(key(file, FULL, false), image)
    }

    fun trim() = cache.evictAll()

    /**
     * Copies a photo from another app into [target], upright and no larger than a page needs.
     * Returns its size, or null when it cannot be read.
     */
    suspend fun import(context: Context, from: Uri, target: File): IntSize? =
        copy(ImageDecoder.createSource(context.contentResolver, from), target, IMPORT_SIDE, quality = 92)

    /** Makes a smaller copy for a file that is sent. Returns its size, or null when it cannot be read. */
    suspend fun shrink(from: File, target: File, longestSide: Int): IntSize? = copy(ImageDecoder.createSource(from), target, longestSide, quality = 82)

    private suspend fun copy(from: ImageDecoder.Source, target: File, longestSide: Int, quality: Int): IntSize? = withContext(Dispatchers.IO) {
        try {
            val bitmap = ImageDecoder.decodeBitmap(from) { decoder, info, _ ->
                val shrink = longestSide.toFloat() / max(info.size.width, info.size.height)
                if (shrink < 1f) decoder.setTargetSize((info.size.width * shrink).roundToInt(), (info.size.height * shrink).roundToInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            // JPEG has no transparency. On a page, what is behind a picture is white.
            val opaque = if (bitmap.hasAlpha()) bitmap.onWhite() else bitmap
            opaque.writeJpeg(target, quality)
            IntSize(bitmap.width, bitmap.height)
        } catch (failure: Exception) {
            // Other apps hand out what they like, so anything can go wrong here.
            Log.w("Sidebook", "Could not copy a picture", failure)
            null
        }
    }

    private fun decode(file: File, longestSide: Int, software: Boolean): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val longest = max(info.size.width, info.size.height)
            var sample = 1
            while (longest / (sample * 2) >= longestSide) sample *= 2
            decoder.setTargetSampleSize(sample)
            decoder.allocator = if (software) ImageDecoder.ALLOCATOR_SOFTWARE else ImageDecoder.ALLOCATOR_HARDWARE
        }

    private fun Bitmap.onWhite(): Bitmap {
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(result).apply {
            drawColor(Color.WHITE)
            drawBitmap(this@onWhite, 0f, 0f, null)
        }
        return result
    }

    private fun key(file: File, longestSide: Int, software: Boolean) = "${file.path}@$longestSide$software"

    companion object {
        const val FULL = Int.MAX_VALUE / 4
        private const val IMPORT_SIDE = 2400

        private fun budget(): Int = (Runtime.getRuntime().maxMemory() / 4).coerceIn(48L shl 20, 160L shl 20).toInt()
    }
}

/** Writes a picture as a JPEG. One that did not get complete is not left behind. */
fun Bitmap.writeJpeg(file: File, quality: Int) {
    var isWritten = false
    try {
        // When the storage is full, only this result says so.
        isWritten = file.outputStream().use { compress(Bitmap.CompressFormat.JPEG, quality, it) }
        if (!isWritten) throw IOException("Could not write $file")
    } finally {
        if (!isWritten) file.delete()
    }
}
