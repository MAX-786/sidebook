package io.github.max786.sidebook.export

import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.max786.sidebook.ink.PagePainter
import io.github.max786.sidebook.ui.theme.Schibsted

/** A lesson with the number of its first page, or the heading of a section, which has none. */
internal data class ContentsLine(val text: String, val number: Int?)

/** The list of lessons at the beginning of a PDF. Measures are in points. */
internal object ContentsPage {
    const val WIDTH = 595
    const val HEIGHT = 842
    const val MARGIN = 56f
    const val LESSON = 23f
    private const val SECTION = 40f
    private const val TITLE = 74f

    private val ink = Color(0xFF17191C)
    private val soft = Color(0xFF8B9197)
    private val titleStyle = TextStyle(fontFamily = Schibsted, fontWeight = FontWeight.SemiBold, fontSize = 27.sp, color = ink)
    private val sectionStyle = TextStyle(fontFamily = Schibsted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = ink)
    private val lessonStyle = TextStyle(fontFamily = Schibsted, fontSize = 12.sp, color = ink, fontFeatureSettings = "tnum")

    private fun height(line: ContentsLine) = if (line.number == null) SECTION else LESSON

    /** The lines of each page. The first page also has the title. */
    fun split(lines: List<ContentsLine>): List<List<ContentsLine>> {
        val pages = arrayListOf(ArrayList<ContentsLine>())
        var room = HEIGHT - 2 * MARGIN - TITLE
        for ((i, line) in lines.withIndex()) {
            // A heading stays together with the first lesson below it.
            val needed = height(line) + if (line.number == null && i < lines.lastIndex) LESSON else 0f
            if (needed > room) {
                pages += ArrayList<ContentsLine>()
                room = HEIGHT - 2 * MARGIN
            }
            pages.last() += line
            room -= height(line)
        }
        return pages
    }

    /** Every line with its distance from the top. */
    fun places(lines: List<ContentsLine>, hasTitle: Boolean): List<Pair<ContentsLine, Float>> {
        var y = MARGIN + if (hasTitle) TITLE else 0f
        return lines.map { line -> (line to y).also { y += height(line) } }
    }

    fun draw(canvas: Canvas, painter: PagePainter, title: String?, lines: List<ContentsLine>) {
        val inner = WIDTH - 2 * MARGIN
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(WIDTH.toFloat(), HEIGHT.toFloat())) {
            drawRect(Color.White)
            if (title != null) drawText(painter.line(title, titleStyle, inner), topLeft = Offset(MARGIN, MARGIN))
            for ((line, top) in places(lines, title != null)) {
                if (line.number == null) {
                    val text = painter.line(line.text, sectionStyle, inner)
                    drawText(text, topLeft = Offset(MARGIN, top + SECTION - text.size.height - 5f))
                    continue
                }
                val number = painter.line(line.number.toString(), lessonStyle, 60f)
                val text = painter.line(line.text, lessonStyle, inner - 70f)
                val y = top + (LESSON - text.size.height) / 2
                drawText(text, topLeft = Offset(MARGIN, y))
                drawText(number, topLeft = Offset(WIDTH - MARGIN - number.size.width, y))
                val from = MARGIN + text.size.width + 8f
                val to = WIDTH - MARGIN - number.size.width - 8f
                if (to > from) {
                    val base = y + text.firstBaseline - 1f
                    drawLine(soft, Offset(from, base), Offset(to, base), 0.9f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0.1f, 4.5f)))
                }
            }
        }
    }
}
