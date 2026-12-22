package io.github.max786.sidebook.ui.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.util.lerp
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay

/**
 * The place where a captured picture belongs. [part] of the screen was kept, and the page shows it at [place], with
 * rounded [corners]. All in pixels of the screen.
 */
data class Landing(val part: Rect, val place: Rect, val corners: Float)

/** How the picture of the screen is drawn: made smaller by [scale], moved by [offset], and only inside of [frame]. */
internal class Flight(val scale: Float, val offset: Offset, val frame: Rect, val corners: Float)

/**
 * On the way from the [screen] to the page. Of the screen, only [seen] is shown at first. [lift] goes from 0 to 1 when
 * the picture comes off the screen, and [way] when it moves to where it belongs.
 */
internal fun flight(screen: Size, seen: Rect, lift: Float, landing: Landing?, way: Float): Flight {
    val lifted = 1f - LIFT * lift
    val aside = Offset(screen.width, screen.height) * ((1f - lifted) / 2)
    val landed = if (landing == null) lifted else landing.place.width / landing.part.width
    val scale = lerp(lifted, landed, way)
    val offset = if (landing == null) aside else lerp(aside, landing.place.topLeft - landing.part.topLeft * landed, way)
    // What was not kept of the screen is cut off on the way.
    val part = if (landing == null) seen else lerp(seen, landing.part, way)
    return Flight(scale, offset, Rect(offset + part.topLeft * scale, part.size * scale), (landing?.corners ?: 0f) * way)
}

/**
 * The picture of the screen that was just captured, or [seen] of it. It comes off the screen a little at once, which
 * shows that the tap was noticed, and moves to its place on the page as soon as there is one.
 */
@Composable
fun LandingPicture(
    still: ImageBitmap,
    seen: Rect,
    desk: Color,
    landing: Landing?,
    /** From here on the page has to show the picture itself. */
    onArrived: () -> Unit,
    /** Nothing of this can be seen any more. */
    onLanded: () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val lift = remember { Animatable(0f) }
    val way = remember { Animatable(0f) }
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) { if (!reducedMotion) lift.animateTo(1f, tween(LIFT_MS, easing = EaseOutStrong)) }
    LaunchedEffect(landing) {
        if (landing == null) return@LaunchedEffect
        // Android blends from its empty window to the page for about a third of a second.
        if (reducedMotion) {
            onArrived()
            delay(LAND_MS.toLong())
        } else {
            way.animateTo(1f, tween(LAND_MS, easing = Glide))
            onArrived()
        }
        delay(REST_MS)
        alpha.animateTo(0f, tween(LEAVE_MS))
        onLanded()
    }
    Canvas(Modifier.fillMaxSize()) {
        // The page shows as soon as the picture is on its way.
        val behind = if (reducedMotion) alpha.value else (1f - way.value * 2).coerceAtLeast(0f)
        if (behind > 0f) drawRect(desk, alpha = behind)
        val flight = flight(size, seen, lift.value, landing, way.value)
        val outline = Path().apply { addRoundRect(RoundRect(flight.frame, CornerRadius(flight.corners))) }
        clipPath(outline) {
            withTransform({
                translate(flight.offset.x, flight.offset.y)
                // Not made to fit the window: on Android 10 it ends at the bar with the buttons.
                scale(flight.scale, flight.scale, Offset.Zero)
            }) {
                drawImage(still, alpha = alpha.value, filterQuality = FilterQuality.Medium)
            }
        }
    }
}

/** Starts from rest and ends softly. */
private val Glide = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
private const val LIFT = 0.05f
private const val LIFT_MS = 160
private const val LAND_MS = 300
private const val REST_MS = 60L
private const val LEAVE_MS = 80
