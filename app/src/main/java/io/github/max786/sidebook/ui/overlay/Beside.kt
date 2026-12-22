package io.github.max786.sidebook.ui.overlay

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

/** What appears next to the tab for a few seconds. */
sealed interface Beside {
    data class Words(val text: String) : Beside

    /** A page was made, and the video goes on. [words] say what is wrong with it. */
    data class Saved(val picture: ImageBitmap?, val title: String, val detail: String, val words: String?, val onOpen: () -> Unit) : Beside
}

@Composable
fun BesideTab(content: Beside, isLeaving: Boolean, onRight: Boolean, onDismiss: () -> Unit) {
    var isIn by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { isIn = true }
    val shown by animateFloatAsState(
        if (isIn && !isLeaving) 1f else 0f,
        tween(if (isLeaving) 120 else 190, easing = EaseOutStrong),
        label = "beside",
    )
    val reducedMotion = LocalReducedMotion.current
    val colors = Theme.colors
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier
            .graphicsLayer {
                alpha = shown
                if (!reducedMotion) {
                    scaleX = 0.94f + 0.06f * shown
                    scaleY = scaleX
                }
                transformOrigin = TransformOrigin(if (onRight) 1f else 0f, 0.5f)
            }
            .semantics { liveRegion = LiveRegionMode.Polite }
            .background(colors.sheet, shape)
            .border(1.dp, colors.line, shape),
    ) {
        when (content) {
            is Beside.Words -> Text(
                content.text,
                style = Type.bodySoft,
                color = colors.ink,
                modifier = Modifier
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                    .widthIn(max = 280.dp)
                    .padding(horizontal = 16.dp, vertical = 13.dp),
            )
            is Beside.Saved -> Column(
                Modifier.width(284.dp).pressable(shape, label = "Write on this page", onClick = content.onOpen).padding(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    content.picture?.let { picture ->
                        Image(
                            picture, null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(76.dp).height(52.dp).clip(RoundedCornerShape(11.dp)),
                        )
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(content.title, style = Type.label, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(content.detail, style = Type.meta, color = colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Write, null, tint = colors.ink, modifier = Modifier.padding(end = 8.dp).size(22.dp))
                }
                content.words?.let {
                    Text(it, style = Type.meta, color = colors.inkSoft, modifier = Modifier.padding(start = 8.dp, top = 10.dp, end = 8.dp, bottom = 6.dp))
                }
            }
        }
    }
}
