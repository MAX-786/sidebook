package io.github.max786.sidebook.ui.lesson

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Images
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import java.io.File

/**
 * One page with everything on it. [scale] is in pixels for each point. Paper and pictures, typed
 * text, and ink are separate layers, so adding a stroke does not draw the pictures again.
 */
@Composable
fun PageView(
    ref: PageRef,
    ink: List<InkStroke>,
    scale: Float,
    modifier: Modifier = Modifier,
    notesHidden: Boolean = false,
    /** Being dragged, so it is drawn above the page instead. */
    lifted: Selection? = null,
    /** Being typed in, so it is drawn by the text field instead. */
    typing: String? = null,
) {
    val context = LocalContext.current
    val painter = context.graph.painter
    val page = ref.page
    val pictures = rememberPictures(ref.lessonId, page)
    val visible by animateFloatAsState(
        if (notesHidden) 0f else 1f,
        tween(if (LocalReducedMotion.current) 0 else 180),
        label = "notes",
    )
    val density = LocalDensity.current
    val shownPage = if (lifted == null) page else page.copy(elements = page.elements.filterNot { it.id in lifted.elementIds })
    val shownInk = if (lifted == null) ink else ink.filterNot { it in lifted.strokes }
    Box(
        modifier
            .size(with(density) { (page.width * scale).toDp() }, with(density) { (page.height * scale).toDp() })
            .background(Theme.colors.paper)
            .clipToBounds(),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            scale(scale, scale, Offset.Zero) {
                with(painter) {
                    drawPaper(shownPage, scale)
                    drawPictures(shownPage.elements) { pictures[it] }
                    drawMoment(shownPage)
                }
            }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = visible }) {
            scale(scale, scale, Offset.Zero) {
                with(painter) { drawTexts(shownPage, except = typing) }
            }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = visible }) {
            scale(scale, scale, Offset.Zero) {
                with(painter) { drawInk(shownInk, scale) }
            }
        }
    }
}

/** The images on a page by file name. Missing ones are still being read. */
@Composable
fun rememberPictures(lessonId: String, page: Page): Map<String, ImageBitmap?> {
    val notes = LocalContext.current.graph.notes
    val result = LinkedHashMap<String, ImageBitmap?>()
    for (element in page.elements) {
        val name = when (element) {
            is Picture -> element.file
            is Clip -> element.poster
            else -> continue
        }
        key(name) { result[name] = rememberImage(notes.mediaFile(lessonId, name)) }
    }
    return result
}

@Composable
fun rememberImage(file: File, longestSide: Int = Images.FULL): ImageBitmap? {
    val images = LocalContext.current.graph.images
    var image by remember(file, longestSide) { mutableStateOf(images.cached(file, longestSide)?.asImageBitmap()) }
    LaunchedEffect(file, longestSide) {
        if (image == null) image = images.load(file, longestSide)?.asImageBitmap()
    }
    return image
}
