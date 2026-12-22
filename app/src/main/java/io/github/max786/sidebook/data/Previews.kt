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
import kotlinx.coroutines.CancellationException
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
    makePainter: () -> PagePainter,
) {
    // Its own, because the screens draw at the same time.
    private val painter by lazy(makePainter)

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
                val file = File(folder, "$key.jpg")
                val known = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
                if (known != null) return@withContext known.asImageBitmap().also { memory.put(key, it) }
                val pictures = page.pictureNames().associateWith {
                    images.load(notes.mediaFile(lessonId, it), LONGEST_SIDE.toInt(), software = true)?.asImageBitmap()
                }
                val bitmap = draw(lessonId, page, pictures)
                val image = bitmap.asImageBitmap()
                // The files may just be on their way to or from the trash. Then the next try will find them.
                if (null !in pictures.values && notes.lessonFolder(lessonId).exists()) {
                    save(bitmap, page, file)
                    memory.put(key, image)
                }
                image
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // Whatever is wrong with one page, the library has to open.
                Log.w("Sidebook", "Could not draw a preview", failure)
                null
            }
        }
    }

    private suspend fun draw(lessonId: String, page: Page, pictures: Map<String, ImageBitmap?>): Bitmap {
        val scale = LONGEST_SIDE / max(page.width, page.height)
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).roundToInt(),
            (page.height * scale).roundToInt(),
            Bitmap.Config.ARGB_8888,
        )
        val ink = notes.ink(lessonId, page.id)[PAGE_LAYER].orEmpty()
        painter.drawPage(Canvas(bitmap), page, ink, scale) { pictures[it] }
        return bitmap
    }

    private fun save(bitmap: Bitmap, page: Page, file: File) {
        folder.mkdirs()
        folder.listFiles { old -> old.name.startsWith(page.id) }?.forEach { it.delete() }
        val unfinished = File(folder, "${file.name}.tmp")
        try {
            bitmap.writeJpeg(unfinished, 90)
            unfinished.renameTo(file)
        } catch (failure: IOException) {
            // It is on screen all the same, and will be drawn again next time.
            Log.w("Sidebook", "Could not keep a preview", failure)
        }
    }

    private fun key(page: Page) = "${page.id}-${page.editedAt}"

    private companion object {
        const val LONGEST_SIDE = 640f
    }
}
