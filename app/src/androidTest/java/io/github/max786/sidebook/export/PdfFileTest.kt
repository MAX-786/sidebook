package io.github.max786.sidebook.export

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.capture.PageMaker
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Images
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.InkTool
import io.github.max786.sidebook.ink.PAGE_LAYER
import io.github.max786.sidebook.ink.PagePainter
import io.github.max786.sidebook.ink.brush
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random

/** Makes sure that this version of Android still writes PDFs the way [PdfFinish] expects. */
@RunWith(AndroidJUnit4::class)
class PdfFileTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "test ${newId()}").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val notes = NotesRepository(File(root, "notes"), scope)
    private val pdfFile = PdfFile(notes, Images(), root) { PagePainter(context) }

    @After
    fun end() {
        scope.cancel()
        root.deleteRecursively()
    }

    /** Orange, with so much noise that it only gets small as a JPEG. */
    private fun picture(): Bitmap {
        val random = Random(1)
        val pixels = IntArray(1920 * 1200) { Color.rgb(225 + random.nextInt(30), 120 + random.nextInt(30), random.nextInt(30)) }
        return Bitmap.createBitmap(pixels, 1920, 1200, Bitmap.Config.ARGB_8888)
    }

    private fun line(): InkStroke {
        val inputs = MutableStrokeInputBatch()
        repeat(30) { inputs.add(InputToolType.STYLUS, 600f + it * 6f, 450f, elapsedTimeMillis = it * 8L, pressure = 0.6f) }
        return InkStroke(InkTool.Pen, Stroke(InkTool.Pen.brush(Color.BLUE, 6f), inputs.toImmutable()))
    }

    private fun near(expected: Int, actual: Int) =
        listOf(Color.red(expected) - Color.red(actual), Color.green(expected) - Color.green(actual), Color.blue(expected) - Color.blue(actual)).all { it in -40..40 }

    @Test
    fun a_notebook_becomes_a_small_file_with_working_links() = runBlocking {
        notes.ready()
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val unit = notes.addSection(piano.id, "Unit 1")
        val maker = PageMaker(notes, { Settings() })
        val link = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val first = maker.addPicture(CaptureTarget.NewLesson(piano.id, unit.id), picture(), Moment(95_000, "Prelude in C", link))!!
        maker.addPicture(CaptureTarget.Into(first.lesson.id), picture(), Moment(247_000, "Prelude in C", link))
        maker.addPicture(CaptureTarget.NewLesson(piano.id, unit.id), picture(), Moment(null, "Scales"))
        notes.saveInk(first.lesson.id, first.page.id, mapOf(PAGE_LAYER to listOf(line())))
        val file = File(root, "Piano.pdf")
        val lessons = notes.library.value.lessonsIn(piano.id)
        file.outputStream().use { pdfFile.write("Piano", lessons, it) }

        assertTrue("${file.length()} bytes", file.length() in 50_000..3_000_000)
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
            assertEquals("contents and three pages", 4, pdf.pageCount)
            pdf.openPage(1).use { page ->
                assertEquals(842, page.width)
                assertEquals(595, page.height)
                val bitmap = Bitmap.createBitmap(842, 595, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                assertTrue("the picture", near(Color.rgb(240, 135, 15), bitmap.getPixel(200, 200)))
                assertTrue("the ink", near(Color.BLUE, bitmap.getPixel(690, 450)))
            }
            if (Build.VERSION.SDK_INT >= 35) {
                pdf.openPage(0).use { contents -> assertEquals(listOf(1, 3), contents.gotoLinks.map { it.destination.pageNumber }) }
                pdf.openPage(1).use { page ->
                    val found = page.linkContents.single()
                    assertEquals("$link&t=91s", found.uri.toString())
                    assertTrue("${found.bounds}", found.bounds.single().let { it.left < 40 && it.top > 560 })
                }
                pdf.openPage(3).use { page -> assertEquals(0, page.linkContents.size) }
            }
        }
        // Everything that was needed on the way is gone.
        assertEquals(setOf("notes", "Piano.pdf"), root.list()!!.toSet())
    }

    @Test
    fun a_picture_outside_its_page_does_not_make_the_file_large() = runBlocking {
        notes.ready()
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val maker = PageMaker(notes, { Settings() })
        val first = maker.addPicture(CaptureTarget.NewLesson(piano.id), picture(), null)!!
        val second = maker.addPicture(CaptureTarget.Into(first.lesson.id), picture(), null)!!
        // As after a page was turned that had its picture at the end.
        notes.updatePage(second.lesson.id, second.page.id) { page ->
            page.copy(elements = page.elements.map { it.withFrame(it.frame.offset(page.width, 0f)) })
        }
        val file = File(root, "Piano.pdf")
        file.outputStream().use { pdfFile.write("Piano", notes.library.value.lessonsIn(piano.id), it) }
        assertTrue("${file.length()} bytes", file.length() in 20_000..1_500_000)
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { assertEquals(2, it.pageCount) }
    }

    @Test
    fun for_a_printer_all_sheets_lie_the_same_way() = runBlocking {
        notes.ready()
        val piano = notes.addNotebook("Piano", Cover.Navy)
        val maker = PageMaker(notes, { Settings() })
        repeat(2) { maker.addPicture(CaptureTarget.NewLesson(piano.id, null), picture(), Moment(95_000, "Prelude $it")) }
        for (landscape in listOf(true, false)) {
            val file = File(root, "$landscape.pdf")
            file.outputStream().use { pdfFile.write("Piano", notes.library.value.lessonsIn(piano.id), it, landscape) }
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
                assertEquals("contents and two pages", 3, pdf.pageCount)
                repeat(3) { i -> pdf.openPage(i).use { assertEquals("sheet $i", landscape, it.width > it.height) } }
                pdf.openPage(1).use { page ->
                    val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    // The picture is at the top left of the page. Turned, that is the bottom left of the sheet.
                    val pixel = if (landscape) bitmap.getPixel(100, 60) else bitmap.getPixel(60, 842 - 100)
                    assertTrue("the picture", near(Color.rgb(240, 135, 15), pixel))
                }
            }
        }
    }
}
