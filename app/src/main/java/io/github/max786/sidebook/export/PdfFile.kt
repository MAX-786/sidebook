package io.github.max786.sidebook.export

import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.max786.sidebook.capture.VideoLinks
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Images
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.export.PdfFinish.Link
import io.github.max786.sidebook.export.PdfFinish.Target
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.PAGE_LAYER
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ink.PagePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Lessons as a PDF with one A4 sheet for each page. Ink and text stay sharp at any size, and the
 * time at the foot of a page leads to that second of the video.
 */
class PdfFile(
    private val notes: NotesRepository,
    private val images: Images,
    private val cache: File,
    private val painter: () -> PagePainter,
) {
    private sealed interface Sheet {
        /** A page of contents, for several lessons. */
        class Contents(val lines: List<ContentsLine>, val title: String?) : Sheet

        class Notes(val lesson: Lesson, val page: Page) : Sheet
    }

    /** [title] is the name of everything together, for example of the notebook. */
    suspend fun write(title: String, lessons: List<Lesson>, output: OutputStream, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.Default) {
        val sheets = sheets(title, lessons.filter { it.pages.isNotEmpty() })
        val folder = File(cache, "pdf ${newId()}")
        try {
            folder.mkdirs()
            val pictures = LinkedHashMap<File, PdfFinish.Jpeg>()
            for ((i, sheet) in sheets.withIndex()) {
                coroutineContext.ensureActive()
                if (sheet is Sheet.Notes) for (name in sheet.page.pictureNames()) {
                    val original = notes.mediaFile(sheet.lesson.id, name)
                    if (original in pictures) continue
                    val small = File(folder, "${pictures.size}.jpg")
                    val size = images.shrink(original, small, PICTURE_SIDE) ?: continue
                    pictures[original] = PdfFinish.Jpeg(small, size.width, size.height)
                }
                onProgress((i + 1f) / sheets.size * 0.7f)
            }
            val standIns = pictures.keys.withIndex().associate { (i, file) ->
                file to Bitmap.createBitmap(PdfFinish.STAND_IN_WIDTH, PdfFinish.STAND_IN_HEIGHT + i, Bitmap.Config.RGB_565).asImageBitmap()
            }
            val draft = ByteArrayOutputStream()
            draw(sheets, draft, onProgress = { onProgress(0.7f + 0.3f * it) }) { standIns[it] }
            val isFinished = withContext(Dispatchers.IO) { PdfFinish.finish(draft.toByteArray(), pictures.values.toList(), links(sheets), output) }
            if (!isFinished) {
                Log.w("Sidebook", "This Android writes PDFs in another way. The file gets bigger and has no links.")
                draw(sheets, output, onProgress) { images.load(it, PICTURE_SIDE, software = true)?.asImageBitmap() }
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    private fun sheets(title: String, lessons: List<Lesson>): List<Sheet> {
        val pages = lessons.flatMap { lesson -> lesson.pages.map { Sheet.Notes(lesson, it) } }
        if (lessons.size < 2) return pages
        val library = notes.library.value
        // First only to see how long it gets, because the page numbers depend on that.
        fun contents(pagesBefore: Int): List<ContentsLine> = buildList {
            var section: String? = null
            var number = pagesBefore + 1
            for (lesson in lessons) {
                val name = library.notebook(lesson.notebookId)?.section(lesson.sectionId)?.name
                if (name != null && name != section) add(ContentsLine(name, null))
                section = name
                add(ContentsLine(lesson.title, number))
                number += lesson.pages.size
            }
        }
        val length = ContentsPage.split(contents(0)).size
        return ContentsPage.split(contents(length)).mapIndexed { i, lines -> Sheet.Contents(lines, title.takeIf { i == 0 }) } + pages
    }

    private suspend fun draw(sheets: List<Sheet>, output: OutputStream, onProgress: (Float) -> Unit, picture: suspend (File) -> ImageBitmap?) {
        val document = PdfDocument()
        try {
            sheets.forEachIndexed { i, sheet ->
                coroutineContext.ensureActive()
                when (sheet) {
                    is Sheet.Contents -> {
                        val paper = document.startPage(PdfDocument.PageInfo.Builder(ContentsPage.WIDTH, ContentsPage.HEIGHT, i + 1).create())
                        ContentsPage.draw(paper.canvas, painter(), sheet.title, sheet.lines)
                        document.finishPage(paper)
                    }
                    is Sheet.Notes -> {
                        val page = sheet.page
                        val pictures = page.pictureNames().associateWith { picture(notes.mediaFile(sheet.lesson.id, it)) }
                        val ink: List<InkStroke> = notes.ink(sheet.lesson.id, page.id)[PAGE_LAYER].orEmpty()
                        val paper = document.startPage(PdfDocument.PageInfo.Builder(page.width.roundToInt(), page.height.roundToInt(), i + 1).create())
                        painter().drawPage(paper.canvas, page, ink, scale = 1f) { pictures[it] }
                        painter().drawFoot(paper.canvas, page, "${sheet.lesson.title}   ${i + 1}")
                        document.finishPage(paper)
                    }
                }
                onProgress((i + 1f) / sheets.size)
            }
            withContext(Dispatchers.IO) { document.writeTo(output) }
        } finally {
            document.close()
        }
    }

    private fun links(sheets: List<Sheet>): Map<Int, List<Link>> = sheets.withIndex().associate { (i, sheet) ->
        i to when (sheet) {
            is Sheet.Contents -> ContentsPage.places(sheet.lines, sheet.title != null).mapNotNull { (line, top) ->
                val number = line.number ?: return@mapNotNull null
                Link(ContentsPage.MARGIN, top, ContentsPage.WIDTH - ContentsPage.MARGIN, top + ContentsPage.LESSON, Target.Page(number - 1))
            }
            is Sheet.Notes -> {
                val page = sheet.page
                val moment = page.moment
                val url = VideoLinks.linkTo(sheet.lesson.source, moment)
                if (url == null || moment == null) emptyList() else {
                    val foot = PageGeometry.momentFrame(page).takeIf { moment.positionMs != null }
                    // A clip cannot play on paper. What it shows can still be found in the video.
                    val clips = page.elements.filterIsInstance<Clip>().map { it.frame }
                    (listOfNotNull(foot) + clips).map { Link(it.x, it.y, it.right, it.bottom, Target.Web(url)) }
                }
            }
        }
    }.filterValues { it.isNotEmpty() }

    private companion object {
        /** About 240 dots per inch for a picture that takes most of an A4 sheet. */
        const val PICTURE_SIDE = 1800
    }
}
