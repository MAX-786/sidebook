package io.github.max786.sidebook.ui.overlay

import android.os.SystemClock
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.capture.EdgeTab
import io.github.max786.sidebook.capture.TabLook
import io.github.max786.sidebook.data.formatTime
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.delay

/**
 * The tab as it is seen: almost nothing while the video plays, a clear button under the finger, and
 * a line at the very edge while the whole screen is recorded.
 */
@Composable
fun TabFace(look: TabLook, isHeld: Boolean, onRight: Boolean, opacity: Float) {
    val colors = Theme.colors
    val isRecording = look is TabLook.Recording
    val isSlim = look is TabLook.Recording && look.slim
    // The line must not be seen growing out of the tab in the first pictures of the clip.
    val width by animateDpAsState(
        when {
            isSlim -> EdgeTab.SLIM_DP.dp
            isHeld || isRecording -> 34.dp
            else -> 22.dp
        },
        if (isSlim) snap() else tween(170, easing = EaseOutStrong),
        label = "tab width",
    )
    val alpha by animateFloatAsState(
        if (isHeld || isRecording) 1f else opacity,
        if (isSlim) snap() else tween(170, easing = EaseOutStrong),
        label = "tab opacity",
    )
    Box(Modifier.fillMaxSize(), contentAlignment = if (onRight) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(
            Modifier
                .graphicsLayer { this.alpha = alpha }
                .width(width)
                .height(76.dp)
                .background(
                    when {
                        isSlim -> colors.signal.copy(alpha = 0.35f)
                        look is TabLook.Asleep -> Color(0xFF6B7279)
                        else -> colors.signal
                    },
                    tabShape(onRight),
                )
                .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            when {
                look is TabLook.Recording && look.slim -> TimeLeft(look)
                look is TabLook.Recording -> Running(look)
                isHeld -> Icon(Icons.Capture, null, tint = Color.White, modifier = Modifier.size(21.dp))
                else -> Box(Modifier.width(2.5.dp).height(20.dp).background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(2.dp)))
            }
        }
    }
}

/** Round towards the middle of the screen, straight along its edge. */
internal fun tabShape(onRight: Boolean): Shape =
    if (onRight) RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp) else RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp)

@Composable
private fun Running(look: TabLook.Recording) {
    val elapsed by elapsedMs(look)
    // The tab is as narrow as ever when the letters of the device are large.
    val style = with(LocalDensity.current) { Type.number.copy(fontSize = 11.5.dp.toSp(), lineHeight = 14.dp.toSp()) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Stop, null, tint = Color.White.copy(alpha = if (look.endedAtMs == null) 1f else 0.4f), modifier = Modifier.size(20.dp))
        Text(formatTime(elapsed), style = style, color = Color.White, maxLines = 1)
    }
}

/** The line gets shorter as the time runs out. */
@Composable
private fun TimeLeft(look: TabLook.Recording) {
    val elapsed by elapsedMs(look)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(1f - (elapsed.toFloat() / look.limitMs).coerceIn(0f, 1f)).background(Theme.colors.signal))
    }
}

@Composable
private fun elapsedMs(look: TabLook.Recording) = produceState(0L, look) {
    while (true) {
        value = (look.endedAtMs ?: SystemClock.elapsedRealtime()) - look.startedAtMs
        delay(200)
    }
}
