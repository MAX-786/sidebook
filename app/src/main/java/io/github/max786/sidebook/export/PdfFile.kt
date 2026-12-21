package io.github.max786.sidebook.export

import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.asImageBitmap
import io.github.max786.sidebook.data.Images
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.ink.PAGE_LAYER
import io.github.max786.sidebook.ink.PagePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/** Lessons as a PDF with one A4 sheet for each page. Ink and text stay sharp at any size. */
class PdfFile(
    private val notes: NotesRepository,
    private val images: Images,
    private val painter: () -> PagePainter,
) {
    suspend fun write(lessons: List<Lesson>, output: OutputStream, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.Default) {
        val pages = lessons.flatMap { lesson -> lesson.pages.map { lesson.id to it } }
        val document = PdfDocument()
        try {
            pages.forEachIndexed { i, (lessonId, page) ->
                coroutineContext.ensureActive()
                val pictures = page.pictureNames().associateWith { name ->
                    images.load(notes.mediaFile(lessonId, name), PICTURE_SIDE, software = true)?.asImageBitmap()
                }
                val ink = notes.ink(lessonId, page.id)[PAGE_LAYER].orEmpty()
                val sheet = document.startPage(PdfDocument.PageInfo.Builder(page.width.roundToInt(), page.height.roundToInt(), i + 1).create())
                painter().drawPage(sheet.canvas, page, ink, scale = 1f) { pictures[it] }
                document.finishPage(sheet)
                onProgress((i + 1f) / pages.size)
            }
            withContext(Dispatchers.IO) { document.writeTo(output) }
        } finally {
            document.close()
        }
    }

    private companion object {
        /** Enough for a sharp print of a picture that fills most of an A4 sheet. */
        const val PICTURE_SIDE = 1600
    }
}
