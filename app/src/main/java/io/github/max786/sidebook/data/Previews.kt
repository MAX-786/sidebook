package io.github.max786.sidebook.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.max786.sidebook.ink.PAGE_LAYER
import io.github.max786.sidebook.ink.PagePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Small pictures of pages for the library and the page overview. Each is drawn once for every
 * version of its page and kept in the cache folder, which the system may clear at any time.
 */
class Previews(
    private val folder: File,
    private val notes: NotesRepository,
    private val images: Images,
    private val painter: () -> PagePainter,
) {
    // Drawing pages is heavy. One at a time keeps scrolling smooth.
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val memory = object : LruCache<String, ImageBitmap>(24 shl 20) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun cached(page: Page): ImageBitmap? = memory[key(page)]

    suspend fun load(lessonId: String, page: Page): ImageBitmap? {
        val key = key(page)
        memory[key]?.let { return it }
        return withContext(worker) {
            memory[key] ?: try {
                val file = File(folder, "$key.webp")
                val bitmap = (if (file.exists()) BitmapFactory.decodeFile(file.path) else null)
                    ?: draw(lessonId, page).also { save(it, page, file) }
                bitmap.asImageBitmap().also { memory.put(key, it) }
            } catch (failure: IOException) {
                Log.w("Sidebook", "Could not draw a preview", failure)
                null
            }
        }
    }

    private suspend fun draw(lessonId: String, page: Page): Bitmap {
        val scale = LONGEST_SIDE / max(page.width, page.height)
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).roundToInt(),
            (page.height * scale).roundToInt(),
            Bitmap.Config.ARGB_8888,
        )
        val pictures = page.elements.mapNotNull { element ->
            when (element) {
                is Picture -> element.file
                is Clip -> element.poster
                is TextBox -> null
            }
        }.associateWith { images.load(notes.mediaFile(lessonId, it), LONGEST_SIDE.toInt(), software = true)?.asImageBitmap() }
        val ink = notes.ink(lessonId, page.id)[PAGE_LAYER].orEmpty()
        painter().drawPage(Canvas(bitmap), page, ink, scale) { pictures[it] }
        return bitmap
    }

    private fun save(bitmap: Bitmap, page: Page, file: File) {
        folder.mkdirs()
        folder.listFiles { old -> old.name.startsWith(page.id) }?.forEach { it.delete() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, it) }
    }

    private fun key(page: Page) = "${page.id}-${page.editedAt}"

    private companion object {
        const val LONGEST_SIDE = 640f
    }
}
