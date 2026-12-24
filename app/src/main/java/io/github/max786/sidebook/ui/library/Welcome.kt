package io.github.max786.sidebook.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbTextField
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

/** Shown while there is no notebook, so also at the very start. One question, and the first notebook exists. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun Welcome(
    /** Something can be put back, so there have to be ways to it. The very first start does without them. */
    hasDeleted: Boolean,
    actions: LibraryActions,
    onStart: (String, Cover) -> Unit,
) {
    val colors = Theme.colors
    var name by rememberSaveable { mutableStateOf("") }
    var cover by rememberSaveable { mutableStateOf(Cover.Green) }
    val start = { if (name.isNotBlank()) onStart(name.trim(), cover) }
    Box(Modifier.fillMaxSize().background(colors.sheet).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(28.dp).widthIn(max = 480.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // With the keyboard open the button must still be in sight.
            if (!WindowInsets.isImeVisible) Logo(Modifier.size(84.dp, 77.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Write on any video lesson", style = Type.display, modifier = Modifier.semantics { heading() })
                Text(
                    "Take a picture or a short clip of the video you are watching, write on it, and keep every lesson as a book.",
                    style = Type.body,
                    color = colors.inkSoft,
                )
            }
            SbTextField(name, { name = it }, label = "What are you learning?", placeholder = "For example cooking or maths", onDone = start)
            CoverPicker(cover, { cover = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SbButton("Make my first notebook", start, enabled = name.isNotBlank())
                SbButton("Open a file", actions.onImport, kind = ButtonKind.Quiet)
                if (hasDeleted) {
                    SbButton("Recently deleted", actions.onDeleted, kind = ButtonKind.Quiet)
                    SbButton("Settings", actions.onSettings, kind = ButtonKind.Quiet)
                }
            }
        }
    }
}

/** Shown in an empty notebook: three small pictures instead of a tour. */
@Composable
internal fun HowItWorks(modifier: Modifier = Modifier) {
    val steps = listOf<Pair<String, DrawScope.() -> Unit>>(
        "Tap Start capturing, then open your video" to { drawVideo(tab = true, touched = false) },
        "Tap the tab at the edge when something matters. Hold it for a clip or a part of the screen" to { drawVideo(tab = true, touched = true) },
        "Write on the picture. It is already in this notebook" to { drawNotes() },
    )
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = 8.dp)) {
        val content: @Composable (Modifier) -> Unit = { each ->
            for ((text, picture) in steps) {
                Column(each, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Canvas(Modifier.fillMaxWidth().aspectRatio(1.5f)) { picture() }
                    Text(text, style = Type.bodySoft, color = Theme.colors.inkSoft, modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        if (maxWidth >= 560.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { content(Modifier.weight(1f)) }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) { content(Modifier.widthIn(max = 320.dp)) }
        }
    }
}

private val Screen = Color(0xFF17191C)
private val Signal = Color(0xFFDE3426)
private val Orange = Color(0xFFF0A33C)
private val Mint = Color(0xFF5FC3A0)

/** A lesson with falling notes over a keyboard. [frame] is where it plays. */
private fun DrawScope.drawLesson(frame: Rect, radius: Float) {
    drawRoundRect(Screen, frame.topLeft, frame.size, CornerRadius(radius))
    val keys = Rect(frame.left, frame.top + frame.height * 0.68f, frame.right, frame.bottom)
    val outline = Path().apply {
        addRoundRect(RoundRect(keys, bottomLeft = CornerRadius(radius), bottomRight = CornerRadius(radius)))
    }
    drawPath(outline, Color(0xFFF6F6F4))
    val white = keys.width / 14
    for (i in 1 until 14) drawLine(Color(0xFFC9CBCD), Offset(keys.left + i * white, keys.top), Offset(keys.left + i * white, keys.bottom), 1f)
    for (i in 0 until 14) if (i % 7 != 2 && i % 7 != 6) {
        drawRect(Screen, Offset(keys.left + (i + 0.7f) * white, keys.top), Size(white * 0.6f, keys.height * 0.6f))
    }
    fun note(key: Int, from: Float, to: Float, color: Color) {
        val top = frame.top + (keys.top - frame.top) * from
        drawRoundRect(color, Offset(keys.left + key * white, top), Size(white * 0.9f, (keys.top - frame.top) * (to - from)), CornerRadius(white * 0.15f))
    }
    note(4, 0.55f, 1f, Orange)
    note(6, 0.34f, 0.56f, Orange)
    note(8, 0.12f, 0.34f, Orange)
    note(10, 0.62f, 1f, Mint)
}

/** The same lesson on a screen, with the tab at its edge. */
internal fun DrawScope.drawVideo(tab: Boolean, touched: Boolean) {
    val radius = size.width * 0.035f
    val frame = Rect(0f, 0f, size.width, size.height)
    drawLesson(frame, radius)
    if (!tab) return
    val width = size.width * if (touched) 0.075f else 0.05f
    val height = size.height * 0.26f
    val top = size.height * 0.3f
    val shape = Path().apply {
        addRoundRect(
            RoundRect(
                Rect(size.width - width, top, size.width, top + height),
                topLeft = CornerRadius(width * 0.55f),
                bottomLeft = CornerRadius(width * 0.55f),
            ),
        )
    }
    drawPath(shape, Signal, alpha = if (touched) 1f else 0.5f)
    if (touched) {
        val center = Offset(size.width - width * 0.55f, top + height * 0.55f)
        drawCircle(Color.White.copy(alpha = 0.22f), size.width * 0.085f, center)
        drawCircle(Color.White.copy(alpha = 0.8f), size.width * 0.085f, center, style = Stroke(size.width * 0.007f))
    }
}

private fun DrawScope.drawNotes() {
    val radius = size.width * 0.02f
    drawRoundRect(Color.White, size = size, cornerRadius = CornerRadius(radius))
    drawRoundRect(Color(0x1F17191C), size = size, cornerRadius = CornerRadius(radius), style = Stroke(1.dp.toPx()))
    val margin = size.width * 0.045f
    val picture = Rect(margin, margin, size.width * 0.62f, margin + size.width * 0.575f * 0.6f)
    val rule = Color(0xFFD3DDE8)
    var y = margin * 2
    while (y < size.height - margin) {
        val from = if (y < picture.bottom + margin * 0.6f) picture.right + margin * 0.7f else margin
        drawLine(rule, Offset(from, y), Offset(size.width - margin, y), 1.dp.toPx())
        y += margin * 1.25f
    }
    drawLesson(picture, radius)
    val pen = Stroke(size.width * 0.0095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val blue = Color(0xFF1F3FA8)
    fun scribble(x: Float, base: Float, length: Float) {
        val step = size.width * 0.021f
        drawPath(
            Path().apply {
                moveTo(x, base)
                var at = x
                var up = true
                while (at < x + length) {
                    quadraticTo(at + step * 0.5f, base - (if (up) step * 1.5f else -step * 0.25f), at + step, base - if (up) step * 0.4f else 0f)
                    at += step
                    up = !up
                }
            },
            blue,
            style = pen,
        )
    }
    scribble(size.width * 0.66f, margin * 2 + margin * 1.1f, size.width * 0.24f)
    scribble(size.width * 0.66f, margin * 2 + margin * 2.35f, size.width * 0.16f)
    scribble(margin * 1.3f, picture.bottom + margin * 1.9f, size.width * 0.34f)
    drawPath(
        Path().apply {
            addOval(Rect(Offset(picture.left + picture.width * 0.33f, picture.top + picture.height * 0.74f), size.width * 0.05f))
            moveTo(picture.left + picture.width * 0.42f, picture.top + picture.height * 0.64f)
            quadraticTo(picture.left + picture.width * 0.75f, picture.top + picture.height * 0.1f, size.width * 0.655f, picture.top + picture.height * 0.52f)
        },
        Color(0xFFD8322A),
        style = pen,
    )
}
