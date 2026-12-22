package io.github.max786.sidebook.ink

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.InProgressStroke
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Element
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.data.formatTime
import io.github.max786.sidebook.ui.theme.Kalam
import io.github.max786.sidebook.ui.theme.Schibsted
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Draws pages. The screen, page previews, PDFs and prints all go through this one class, so a page
 * looks the same everywhere. Every function draws in points; the caller scales the canvas.
 */
class PagePainter(context: Context) {
    private val strokeRenderer = CanvasStrokeRenderer.create()
    private val measurer = TextMeasurer(createFontFamilyResolver(context), LocaleList(context.resources.configuration.locales.toLanguageTags()), Density(1f), LayoutDirection.Ltr, cacheSize = 96)
    private val transform = Matrix()
    private val highlight = Paint().apply { blendMode = BlendMode.MULTIPLY }

    /** Draws a whole page into any canvas, for previews and PDFs. */
    fun drawPage(
        canvas: android.graphics.Canvas,
        page: Page,
        ink: List<InkStroke>,
        scale: Float,
        paper: Color = Color.White,
        image: (String) -> ImageBitmap?,
    ) {
        val size = Size(page.width * scale, page.height * scale)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(canvas), size) {
            drawRect(paper)
            scale(scale, scale, Offset.Zero) {
                drawPaper(page, scale)
                drawPictures(page.elements, image)
                drawMoment(page)
                drawTexts(page)
                drawInk(ink, scale)
            }
        }
    }

    /** Lines, dots or staves, leaving room for the pictures. */
    fun DrawScope.drawPaper(page: Page, scale: Float) {
        // Never thinner than a pixel, so the lines stay even at every zoom.
        val hair = max(0.75f, 1f / scale)
        when (page.paper) {
            Paper.Plain -> Unit
            Paper.Ruled -> for (y in PageGeometry.rules(page)) {
                for (span in PageGeometry.ruleSpans(page, y)) {
                    drawLine(RULE_COLOR, Offset(span.start, y), Offset(span.endInclusive, y), hair)
                }
            }
            Paper.Grid -> {
                val step = PageGeometry.GRID
                var x = step
                while (x < page.width) {
                    drawLine(GRID_COLOR, Offset(x, 0f), Offset(x, page.height), hair)
                    x += step
                }
                var y = step
                while (y < page.height) {
                    drawLine(GRID_COLOR, Offset(0f, y), Offset(page.width, y), hair)
                    y += step
                }
            }
            Paper.Dots -> {
                val step = PageGeometry.GRID
                val radius = max(0.9f, 0.8f / scale)
                var y = step
                while (y < page.height) {
                    var x = step
                    while (x < page.width) {
                        drawCircle(DOT_COLOR, radius, Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            Paper.Staff -> {
                val space = 7f
                var top = 54f
                while (top + 4 * space <= page.height - PageGeometry.MARGIN) {
                    for (span in PageGeometry.ruleSpans(page, top + 2 * space, reach = 2 * space)) {
                        repeat(5) { line ->
                            val y = top + line * space
                            drawLine(STAFF_COLOR, Offset(span.start, y), Offset(span.endInclusive, y), hair)
                        }
                    }
                    top += 4 * space + 40f
                }
            }
        }
    }

    fun DrawScope.drawPictures(elements: List<Element>, image: (String) -> ImageBitmap?) {
        for (element in elements) {
            when (element) {
                is Picture -> drawPicture(element.frame, image(element.file))
                is Clip -> {
                    drawPicture(element.frame, image(element.poster))
                    drawPlayBadge(element.frame)
                }
                is TextBox -> Unit
            }
        }
    }

    fun DrawScope.drawTexts(page: Page, except: String? = null) =
        drawTexts(page.elements.filterIsInstance<TextBox>(), ruled = page.paper == Paper.Ruled, except = except)

    fun DrawScope.drawTexts(texts: List<TextBox>, ruled: Boolean = false, onVideo: Boolean = false, except: String? = null) {
        for (box in texts) {
            if (box.id != except) drawText(measure(box, ruled, onVideo), topLeft = Offset(box.frame.x, box.frame.y))
        }
    }

    /** Where the video was when the page was made, small at the bottom left. */
    fun DrawScope.drawMoment(page: Page) {
        val position = page.moment?.positionMs ?: return
        val frame = PageGeometry.momentFrame(page)
        val text = measurer.measure(formatTime(position), momentStyle)
        drawText(text, topLeft = Offset(frame.x, frame.y + (frame.height - text.size.height) / 2))
    }

    /** [scale] is the full scale from points to pixels. With a wrong one, edges look soft or rough. */
    fun DrawScope.drawInk(strokes: List<InkStroke>, scale: Float) {
        if (strokes.isEmpty()) return
        transform.setScale(scale, scale)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            var i = 0
            while (i < strokes.size) {
                val stroke = strokes[i]
                if (stroke.tool == InkTool.Highlighter) {
                    // Highlighting darkens what is under it instead of covering it.
                    var end = i
                    while (end < strokes.size && strokes[end].tool == InkTool.Highlighter) end++
                    val layer = native.saveLayer(null, highlight)
                    for (k in i until end) drawStroke(native, strokes[k])
                    native.restoreToCount(layer)
                    i = end
                } else {
                    drawStroke(native, stroke)
                    i++
                }
            }
        }
    }

    /** The stroke that is still being written looks as it will on the page. */
    fun DrawScope.drawWetInk(tool: InkTool, stroke: InProgressStroke, scale: Float) {
        transform.setScale(scale, scale)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val saved = if (tool == InkTool.Highlighter) native.saveLayer(null, highlight) else native.save()
            strokeRenderer.draw(native, stroke, transform)
            native.restoreToCount(saved)
        }
    }

    /** The name of the lesson and the number at the foot of a printed page, on the right. Left out where something else is. */
    fun drawFoot(canvas: android.graphics.Canvas, page: Page, title: String, number: Int) {
        // Measured first, because a long name is cut off and the number never.
        val end = line("   $number", momentStyle, page.width / 2)
        val name = line(title, momentStyle, page.width / 2 - end.size.width)
        val foot = PageGeometry.momentFrame(page)
        val right = page.width - PageGeometry.MARGIN
        val left = right - end.size.width - name.size.width
        val isTaken = page.elements.any { element ->
            val area = if (element is TextBox) Rect(element.frame.rect.topLeft, sizeOf(element, page.paper == Paper.Ruled)) else element.frame.rect
            area.right > left && area.left < right && area.bottom > foot.y
        }
        if (isTaken) return
        val top = foot.y + (foot.height - name.size.height) / 2
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(canvas), Size(page.width, page.height)) {
            drawText(name, topLeft = Offset(left, top))
            drawText(end, topLeft = Offset(right - end.size.width, top + name.firstBaseline - end.firstBaseline))
        }
    }

    /** One line of text, cut off with dots when it is longer than [maxWidth]. */
    fun line(text: String, style: TextStyle, maxWidth: Float): TextLayoutResult = measurer.measure(
        text, style, overflow = TextOverflow.Ellipsis, softWrap = false, maxLines = 1,
        constraints = Constraints(maxWidth = maxWidth.roundToInt()),
    )

    private fun drawStroke(canvas: android.graphics.Canvas, ink: InkStroke) {
        val saved = canvas.save()
        strokeRenderer.draw(canvas, ink.stroke, transform)
        canvas.restoreToCount(saved)
    }

    fun measure(box: TextBox, ruled: Boolean, onVideo: Boolean = false): TextLayoutResult = measurer.measure(
        text = box.text,
        style = textStyle(box, ruled, onVideo),
        constraints = Constraints(maxWidth = box.frame.width.roundToInt().coerceAtLeast(1)),
    )

    /** How much room the words of a text take, in points. Its frame can go on far behind them. */
    fun sizeOf(box: TextBox, ruled: Boolean): Size = measure(box, ruled).size.toSize()

    private fun DrawScope.drawPicture(frame: Frame, bitmap: ImageBitmap?) {
        val corner = CornerRadius(PageGeometry.PICTURE_CORNER)
        if (bitmap == null) {
            drawRoundRect(EMPTY_COLOR, Offset(frame.x, frame.y), Size(frame.width, frame.height), corner)
            return
        }
        val outline = Path().apply {
            addRoundRect(RoundRect(frame.rect, corner))
        }
        clipPath(outline) {
            // Drawn in the image's own pixels, so the frame can have a fractional size.
            drawContext.canvas.save()
            drawContext.canvas.translate(frame.x, frame.y)
            drawContext.canvas.scale(frame.width / bitmap.width, frame.height / bitmap.height)
            drawImage(
                bitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(bitmap.width, bitmap.height),
                dstSize = IntSize(bitmap.width, bitmap.height),
                filterQuality = FilterQuality.Medium,
            )
            drawContext.canvas.restore()
        }
    }

    private fun DrawScope.drawPlayBadge(frame: Frame) {
        val center = Offset(frame.x + frame.width / 2, frame.y + frame.height / 2)
        val r = (minOf(frame.width, frame.height) * 0.13f).coerceIn(12f, 30f)
        drawCircle(Color(0xCC17191C), r, center)
        val triangle = Path().apply {
            moveTo(center.x - r * 0.3f, center.y - r * 0.45f)
            lineTo(center.x + r * 0.5f, center.y)
            lineTo(center.x - r * 0.3f, center.y + r * 0.45f)
            close()
        }
        drawPath(triangle, Color.White)
    }

    companion object {
        private val RULE_COLOR = Color(0xFFD3DDE8)
        private val GRID_COLOR = Color(0xFFE3E9F0)
        private val DOT_COLOR = Color(0xFFBCC6D1)
        private val STAFF_COLOR = Color(0xFF9AA1A9)
        private val EMPTY_COLOR = Color(0xFFE9EBED)
        private val momentStyle = TextStyle(
            fontFamily = Schibsted,
            fontSize = 10.sp,
            color = Color(0xFF6A7178),
            textMotion = TextMotion.Animated,
        )

        fun textStyle(box: TextBox, ruled: Boolean, onVideo: Boolean = false): TextStyle = TextStyle(
            fontFamily = if (box.hand) Kalam else Schibsted,
            fontSize = box.size.sp,
            lineHeight = PageGeometry.lineHeight(ruled, box.size).sp,
            color = Color(box.color),
            // A moving picture has light and dark places. The shadow keeps letters readable on both.
            shadow = if (onVideo) Shadow(Color(0xCC000000), Offset(0f, box.size * 0.03f), box.size * 0.16f) else null,
            // Letters keep their exact spacing at every zoom, so lines always break in the same place.
            textMotion = TextMotion.Animated,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None),
        )
    }
}
