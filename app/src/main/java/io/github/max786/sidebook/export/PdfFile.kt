package io.github.max786.sidebook.export

import android.graphics.Bitmap
import android.graphics.Canvas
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
import io.github.max786.sidebook.data.TextBox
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
    private val makePainter: () -> PagePainter,
) {
    private sealed interface Sheet {
        /** A page of contents, for several lessons. */
        class Contents(val lines: List<ContentsLine>, val title: String?) : Sheet

        class Notes(val lesson: Lesson, val page: Page) : Sheet
    }

    /**
     * [title] is the name of everything together, for example of the notebook. A printer wants all
     * sheets to lie the same way: with [landscape] given, pages that do not are turned on their side.
     */
    suspend fun write(
        title: String,
        lessons: List<Lesson>,
        output: OutputStream,
        landscape: Boolean? = null,
        onProgress: (Float) -> Unit = {},
    ) = withContext(Dispatchers.Default) {
        val sheets = sheets(title, lessons.filter { it.pages.isNotEmpty() })
        // Its own, because the screens and other files are drawn at the same time.
        val painter = makePainter()
        val folder = File(cache, "$WORK_FOLDER${newId()}")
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
            draw(painter, sheets, landscape, draft, onProgress = { onProgress(0.7f + 0.3f * it) }) { standIns[it] }
            val links = if (landscape == null) links(sheets) else emptyMap()
            val isFinished = withContext(Dispatchers.IO) { PdfFinish.finish(draft.toByteArray(), pictures.values.toList(), links, output) }
            if (!isFinished) {
                Log.w("Sidebook", "This Android writes PDFs in another way. The file gets bigger and has no links.")
                draw(painter, sheets, landscape, output, onProgress) { images.load(it, PICTURE_SIDE, software = true)?.asImageBitmap() }
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    /**
     * A page without the pictures that lie completely outside, as they can after it was turned. Android leaves
     * them out of the PDF, and then [PdfFinish] looks in vain for the place of the picture.
     */
    private fun Page.withoutHidden(): Page = copy(
        elements = elements.filter { element ->
            val frame = element.frame
            element is TextBox || frame.right > EDGE && frame.bottom > EDGE && frame.x < width - EDGE && frame.y < height - EDGE
        },
    )

    private fun sheets(title: String, lessons: List<Lesson>): List<Sheet> {
        val pages = lessons.flatMap { lesson -> lesson.pages.map { Sheet.Notes(lesson, it.withoutHidden()) } }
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

    private suspend fun draw(
        painter: PagePainter,
        sheets: List<Sheet>,
        landscape: Boolean?,
        output: OutputStream,
        onProgress: (Float) -> Unit,
        picture: suspend (File) -> ImageBitmap?,
    ) {
        val document = PdfDocument()
        try {
            sheets.forEachIndexed { i, sheet ->
                coroutineContext.ensureActive()
                when (sheet) {
                    is Sheet.Contents -> document.addSheet(ContentsPage.WIDTH, ContentsPage.HEIGHT, i + 1, landscape) { canvas ->
                        ContentsPage.draw(canvas, painter, sheet.title, sheet.lines)
                    }
                    is Sheet.Notes -> {
                        val page = sheet.page
                        val pictures = page.pictureNames().associateWith { picture(notes.mediaFile(sheet.lesson.id, it)) }
                        val ink: List<InkStroke> = notes.ink(sheet.lesson.id, page.id)[PAGE_LAYER].orEmpty()
                        document.addSheet(page.width.roundToInt(), page.height.roundToInt(), i + 1, landscape) { canvas ->
                            painter.drawPage(canvas, page, ink, scale = 1f) { pictures[it] }
                            painter.drawFoot(canvas, page, sheet.lesson.title, i + 1)
                        }
                    }
                }
                onProgress((i + 1f) / sheets.size)
            }
            withContext(Dispatchers.IO) { document.writeTo(output) }
        } finally {
            document.close()
        }
    }

    private fun PdfDocument.addSheet(width: Int, height: Int, number: Int, landscape: Boolean?, draw: (Canvas) -> Unit) {
        val isTurned = landscape != null && landscape != width > height
        val info = if (isTurned) PdfDocument.PageInfo.Builder(height, width, number) else PdfDocument.PageInfo.Builder(width, height, number)
        val sheet = startPage(info.create())
        if (isTurned) {
            // The top comes to the left side, where sheets are held together.
            sheet.canvas.translate(0f, width.toFloat())
            sheet.canvas.rotate(-90f)
        }
        draw(sheet.canvas)
        finishPage(sheet)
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

    companion object {
        /** How the names of the folders begin that are only there while a file is being made. */
        const val WORK_FOLDER = "pdf "

        /** About 240 dots per inch for a picture that takes most of an A4 sheet. */
        private const val PICTURE_SIDE = 1800

        /** With less than this many points on the page, a picture counts as outside. */
        private const val EDGE = 2f
    }
}
