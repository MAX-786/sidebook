package io.github.max786.sidebook.ui.kit

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** One hand-drawn set: 24 dp grid, 1.7 dp round strokes. */
object Icons {
    val Capture = line("M4 8.5V6a2 2 0 0 1 2-2h2.5M15.5 4H18a2 2 0 0 1 2 2v2.5M20 15.5V18a2 2 0 0 1-2 2h-2.5M8.5 20H6a2 2 0 0 1-2-2v-2.5", circle(12f, 12f, 3.2f))
    val Area = line("M7 3v14h14M3 7h14v14")
    val Clip = line("M6 6h12a2.5 2.5 0 0 1 2.5 2.5v7A2.5 2.5 0 0 1 18 18H6a2.5 2.5 0 0 1-2.5-2.5v-7A2.5 2.5 0 0 1 6 6z", solid = "M10.5 9.2v5.6l4.4-2.8z")
    val Write = line("M4 20l1-4.5L16.5 4a2 2 0 0 1 2.8 0l.7.7a2 2 0 0 1 0 2.8L8.500 19z")
    val Pen = line("M12 3l4.5 10.500L12 21l-4.500-7.500z", "M12 12.500V21")
    val Highlighter = line("M8 13l-3 5h7l1-2M8 13l7.500-9 5 4L13 16z", "M4 21h16")
    val Eraser = line("M10 19h10M5.200 13.200l7.500-7.700a2 2 0 0 1 2.900 0l3.200 3.200a2 2 0 0 1 0 2.900L12 18.500a2 2 0 0 1-1.400.5H9.200a2 2 0 0 1-1.400-.6l-2.600-2.600a1.900 1.900 0 0 1 0-2.600z", "M9 9.500l5.500 5.500")
    val Text = line("M5 7V5h14v2M12 5v14M9.500 19h5")
    val Lasso = line("M8.200 14.500C5.300 13.800 3.500 12 3.500 9.700 3.500 6.500 7.300 4 12 4s8.500 2.500 8.500 5.700-3.800 5.700-8.500 5.700", "M8.200 13a1.800 1.800 0 1 1 0 3.600 1.800 1.800 0 0 1 0-3.600z", "M8.200 16.600c.2 1.800-.9 3.100-2.700 3.900")
    val Undo = line("M8 5L4 9l4 4M4 9h10a5.500 5.500 0 0 1 0 11h-3")
    val Redo = line("M16 5l4 4-4 4M20 9H10a5.500 5.500 0 0 0 0 11h3")
    val Back = line("M15 5l-7 7 7 7")
    val Forward = line("M9 5l7 7-7 7")
    val Down = line("M6 9.500l6 6 6-6")
    val Up = line("M6 14.500l6-6 6 6")
    val More = dots(12f to 5f, 12f to 12f, 12f to 19f)
    val Plus = line("M12 5v14M5 12h14")
    val Minus = line("M5 12h14")
    val Close = line("M6 6l12 12M18 6L6 18")
    val Check = line("M5 12.500l4.500 4.500L19 7.500")
    val Search = line(circle(11f, 11f, 6.5f), "M16 16l4.500 4.500")
    val Contents = line(square(4f, 4f, 6.5f), square(13.5f, 4f, 6.5f), square(4f, 13.5f, 6.5f), square(13.5f, 13.5f, 6.5f))
    val Play = fill("M8 5.300v13.400a.6.6 0 0 0 .9.500l10.800-6.700a.6.6 0 0 0 0-1L8.900 4.800a.6.6 0 0 0-.9.500z")
    val Pause = fill("M7.500 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM14.500 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z")
    val StepBack = line("M6.500 6v12", solid = "M17.500 7v10a.7.7 0 0 1-1.100.6L9.500 12.600a.7.7 0 0 1 0-1.200l6.900-5a.7.7 0 0 1 1.100.6z")
    val StepForward = line("M17.500 6v12", solid = "M6.500 7v10a.7.7 0 0 0 1.100.6l6.900-5a.7.7 0 0 0 0-1.200l-6.900-5a.7.7 0 0 0-1.100.6z")
    val Stop = fill("M8.500 6h7A2.500 2.500 0 0 1 18 8.500v7a2.500 2.500 0 0 1-2.500 2.500h-7A2.500 2.500 0 0 1 6 15.500v-7A2.500 2.500 0 0 1 8.500 6z")
    val Record = fill(circle(12f, 12f, 6f))
    val Flag = line("M6 21V4h12l-2.700 4.200L18 12.500H6")
    val FlagOn = line("M6 21V4", solid = "M6 4h12l-2.700 4.200L18 12.500H6z")
    val Loop = line("M17 3l3 3-3 3M20 6H8a4 4 0 0 0-4 4v1M7 21l-3-3 3-3M4 18h12a4 4 0 0 0 4-4v-1")
    val Eye = line("M2.800 12C4.600 8.300 8 6 12 6s7.400 2.300 9.200 6c-1.800 3.700-5.200 6-9.200 6s-7.400-2.300-9.200-6z", circle(12f, 12f, 2.8f))
    val EyeOff = line("M4 4l16 16M9.900 6.200A9.700 9.700 0 0 1 12 6c4 0 7.400 2.300 9.200 6a11.300 11.300 0 0 1-2.900 3.700M14.500 17.700a9.900 9.900 0 0 1-2.500.3c-4 0-7.400-2.300-9.200-6a11.400 11.400 0 0 1 3.900-4.400")
    val Trash = line("M4.500 7h15M9.500 7V5a1 1 0 0 1 1-1h3a1 1 0 0 1 1 1v2M6.500 7l.7 11.100a2 2 0 0 0 2 1.900h5.600a2 2 0 0 0 2-1.900L17.500 7M10 11v5M14 11v5")
    val Copy = line("M10.500 8.500H18a2 2 0 0 1 2 2V18a2 2 0 0 1-2 2h-7.500a2 2 0 0 1-2-2v-7.500a2 2 0 0 1 2-2z", "M5.500 15.500A1.500 1.500 0 0 1 4 14V6a2 2 0 0 1 2-2h8a1.500 1.500 0 0 1 1.500 1.500")
    val Share = line("M12 15V4M8 7.500L12 3.500l4 4M5 13v5a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-5")
    val Import = line("M12 4v11M8 11.500l4 4 4-4M5 15v3a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-3")
    val Print = line("M7.500 9V4h9v5M7.500 17H6a2 2 0 0 1-2-2v-4a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2h-1.500M7.500 14h9v6h-9z")
    val Pdf = line("M7 3.500h7l4.500 4.500V18.500a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M13.500 3.500V8.500h5M8.500 13h7M8.500 16.500h4.500")
    val Settings = line("M4 7h9M17.500 7H20M4 17h2.500M11 17h9", circle(15.2f, 7f, 2.3f), circle(8.8f, 17f, 2.3f))
    val Image = line("M6 4.500h12a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M4.500 16.500l4.300-4.300 3.200 3.200 2.500-2.500 5 5", circle(15.2f, 8.8f, 1.2f))
    val OpenVideo = line("M10 5H7a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-3M13.500 4.500h6v6M19 5l-8 8")
    val Hand = line("M8.500 12.500V5.700a1.400 1.400 0 0 1 2.800 0V11M11.300 11V4.700a1.400 1.400 0 0 1 2.800 0V11M14.100 11V6.200a1.400 1.400 0 0 1 2.800 0v8.300c0 3.500-2.200 5.700-5.500 5.700-2.500 0-3.900-1-5.200-3.200L4 13.200a1.400 1.400 0 0 1 2.300-1.500l2.200 2.300")
    val Sound = line("M4.500 9.500v5H8l4.500 3.700V5.800L8 9.500zM16 9a4.200 4.200 0 0 1 0 6M18.500 6.500a7.700 7.700 0 0 1 0 11")
    val SoundOff = line("M4.500 9.500v5H8l4.500 3.700V5.800L8 9.500zM16.500 9.500l5 5M21.500 9.500l-5 5")
    val Notebook = line("M7 3.500h10a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2zM8.500 3.500v17")
    val Page = line("M7 3.500h7l4.500 4.500V18.500a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M13.500 3.500V8.500h5")
    val Move = line("M12 3.500v17M3.500 12h17M9.500 6L12 3.500 14.500 6M9.500 18l2.500 2.500 2.500-2.500M6 9.500L3.500 12 6 14.500M18 9.500l2.500 2.500-2.500 2.500")
    val Resize = line("M19 9v10H9M19 19L9.500 9.500")
    val Clock = line(circle(12f, 12f, 8f), "M12 7.500V12l3 2")
    val Bell = line("M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 1.500h-15zM10 20.500h4")
    val Shield = line("M12 3.500l7 2.500v5.500c0 4.300-2.800 7.400-7 9-4.200-1.600-7-4.700-7-9V6z")
}

private const val STROKE = 1.7f
private val black = SolidColor(Color.Black)

private fun line(vararg strokes: String, solid: String? = null): ImageVector = builder().apply {
    strokes.forEach { data ->
        addPath(
            pathData = addPathNodes(data),
            stroke = black,
            strokeLineWidth = STROKE,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    if (solid != null) {
        addPath(pathData = addPathNodes(solid), fill = black, stroke = black, strokeLineWidth = 0.8f, strokeLineJoin = StrokeJoin.Round)
    }
}.build()

private fun fill(vararg shapes: String): ImageVector = builder().apply {
    shapes.forEach { addPath(pathData = addPathNodes(it), fill = black) }
}.build()

private fun dots(vararg centers: Pair<Float, Float>): ImageVector =
    fill(*centers.map { (x, y) -> circle(x, y, 1.7f) }.toTypedArray())

private fun circle(x: Float, y: Float, r: Float) =
    "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

private fun square(x: Float, y: Float, size: Float): String {
    val r = 1.5f
    val side = size - 2 * r
    return "M${x + r} ${y}h${side}a$r $r 0 0 1 $r ${r}v${side}a$r $r 0 0 1 ${-r} ${r}h${-side}a$r $r 0 0 1 ${-r} ${-r}v${-side}a$r $r 0 0 1 $r ${-r}z"
}

private fun builder() = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
