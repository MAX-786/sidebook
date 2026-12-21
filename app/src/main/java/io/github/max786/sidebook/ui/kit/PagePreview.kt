package io.github.max786.sidebook.ui.kit

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.theme.Theme

/** A small picture of a page. Keeps showing the last version while a new one is being drawn. */
@Composable
fun PagePreview(lessonId: String, page: Page, modifier: Modifier = Modifier) {
    val previews = LocalContext.current.graph.previews
    var image by remember(page.id) { mutableStateOf(previews.cached(page)) }
    LaunchedEffect(page.id, page.editedAt) {
        previews.load(lessonId, page)?.let { image = it }
    }
    Box(modifier.background(Theme.colors.paper)) {
        image?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Medium, modifier = Modifier.fillMaxSize())
        }
    }
}
