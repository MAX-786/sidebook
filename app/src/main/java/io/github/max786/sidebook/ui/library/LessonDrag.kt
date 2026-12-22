package io.github.max786.sidebook.ui.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import io.github.max786.sidebook.ui.kit.PagePreview
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlin.math.abs

/** A place where lessons can be put. */
internal sealed interface Drop {
    /** The end of a section, or of the lessons of a notebook that are in none. */
    data class Into(val notebookId: String, val sectionId: String?) : Drop

    /** Next to another lesson. */
    data class Beside(val lessonId: String, val after: Boolean) : Drop
}

/**
 * Lessons on their way to another place. Holding a lesson lifts it, and it stays where it is let
 * go. All places report where they are on the screen, so a lesson can travel from the pages to the
 * tabs at the side, and on into a notebook that opens meanwhile.
 */
@Stable
internal class LessonDrag {
    /** Empty while nothing is being moved. */
    var lessonIds by mutableStateOf<List<String>>(emptyList())
        private set
    var finger by mutableStateOf(Offset.Zero)
        private set

    /** The finger has moved. Until then the lesson may only have been held for its menu. */
    var isUnderway by mutableStateOf(false)
        private set
    var target by mutableStateOf<Drop?>(null)
        private set

    /** The gap between two lessons that [target] stands for. */
    var gap by mutableStateOf<Rect?>(null)
        private set

    /** Where the lifted lesson lay. */
    var from by mutableStateOf(Rect.Zero)
        private set

    /** Where the lessons of the open notebook are on the screen. */
    var area = Rect.Zero

    /** Something lies over them here. What is under it is out of reach. */
    var cover = Rect.Zero

    /** One column, so lessons follow each other downwards. */
    var stacked = false
    private val cards = HashMap<Any, Pair<String, Rect>>()
    private val places = HashMap<Any, Pair<Drop.Into, Rect>>()

    fun isMoving(lessonId: String): Boolean = lessonId in lessonIds

    fun cardAt(position: Offset): String? =
        if (position in cover) null else cards.values.firstOrNull { position in it.second && position in area }?.first

    fun lift(ids: List<String>, held: String, position: Offset) {
        from = cards.values.firstOrNull { it.first == held }?.second ?: Rect(position, 1f)
        lessonIds = ids
        finger = position
    }

    fun moveTo(position: Offset) {
        finger = position
        isUnderway = true
        look()
    }

    /** Finds the place under the finger. Also needed when the places move and the finger does not. */
    fun look() {
        val isCovered = finger in cover
        val place = if (isCovered) null else places.values.firstOrNull { finger in it.second }
        val card = if (isCovered || place != null || finger !in area) null else nearestCard()
        gap = null
        target = when {
            place != null -> place.first
            card == null || card.first in lessonIds -> null
            else -> {
                val (id, bounds) = card
                val after = if (stacked) finger.y > bounds.center.y else finger.x > bounds.center.x
                gap = when {
                    stacked && after -> Rect(bounds.left, bounds.bottom, bounds.right, bounds.bottom)
                    stacked -> Rect(bounds.left, bounds.top, bounds.right, bounds.top)
                    after -> Rect(bounds.right, bounds.top, bounds.right, bounds.top + bounds.width / PAGE_SHAPE)
                    else -> Rect(bounds.left, bounds.top, bounds.left, bounds.top + bounds.width / PAGE_SHAPE)
                }
                Drop.Beside(id, after)
            }
        }
    }

    fun end() {
        lessonIds = emptyList()
        isUnderway = false
        target = null
        gap = null
    }

    /** The end of a row is empty when its last lesson is not in the last column. */
    private fun nearestCard(): Pair<String, Rect>? = cards.values
        // The room between two rows belongs to both of them. The line is drawn in its middle.
        .filter { (_, bounds) -> !bounds.isEmpty && finger.y in bounds.top - bounds.width / 20..bounds.bottom + bounds.width / 20 }
        .minByOrNull { (_, bounds) -> if (finger.x in bounds.left..bounds.right) 0f else minOf(abs(finger.x - bounds.left), abs(finger.x - bounds.right)) }

    fun putCard(key: Any, lessonId: String, bounds: Rect) {
        cards[key] = lessonId to bounds
    }

    fun putPlace(key: Any, place: Drop.Into, bounds: Rect) {
        places[key] = place to bounds
    }

    fun forget(key: Any) {
        cards.remove(key)
        places.remove(key)
    }
}

/** This lesson can be lifted, and others can be put next to it. */
@Composable
internal fun Modifier.liftable(drag: LessonDrag, lessonId: String): Modifier {
    val key = remember { Any() }
    DisposableEffect(drag, key) { onDispose { drag.forget(key) } }
    return onGloballyPositioned { drag.putCard(key, lessonId, it.boundsInRoot()) }
        .graphicsLayer { alpha = if (drag.isMoving(lessonId)) 0.3f else 1f }
}

/** Lessons can be dropped on this. */
@Composable
internal fun Modifier.dropPlace(drag: LessonDrag, place: Drop.Into): Modifier {
    val key = remember { Any() }
    DisposableEffect(drag, key) { onDispose { drag.forget(key) } }
    return onGloballyPositioned { drag.putPlace(key, place, it.boundsInRoot()) }
}

/** Lies over the lessons and keeps all touches to itself. */
@Composable
internal fun Modifier.coversLessons(drag: LessonDrag): Modifier {
    DisposableEffect(drag) { onDispose { drag.cover = Rect.Zero } }
    return onGloballyPositioned { drag.cover = it.boundsInRoot() }.pointerInput(Unit) { }
}

/**
 * Goes around everything lessons can be moved between. A touch that does not hold still on a
 * lesson is left to whatever is under it.
 */
@Composable
internal fun Modifier.movesLessons(
    drag: LessonDrag,
    enabled: Boolean,
    /** The lessons that move along with the one that is held. */
    together: (lessonId: String) -> List<String>,
    /** It was held, but let go without moving it. */
    onHeld: (lessonId: String) -> Unit,
    onDrop: (lessonIds: List<String>, Drop) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val currentTogether by rememberUpdatedState(together)
    val currentOnHeld by rememberUpdatedState(onHeld)
    val currentOnDrop by rememberUpdatedState(onDrop)
    if (!enabled) return this
    return pointerInput(drag) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val held = drag.cardAt(down.position) ?: return@awaitEachGesture
            if (!staysPut(down)) return@awaitEachGesture
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            drag.lift(currentTogether(held), held, down.position)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    // A touch that Android takes back, for a pen or a call, arrives lifted and consumed already.
                    val isLost = change == null || !change.pressed && change.isConsumed
                    // Taken here first, so the lesson is not opened and the list does not scroll.
                    event.changes.forEach { it.consume() }
                    if (isLost) return@awaitEachGesture
                    if (!change.pressed) break
                    val hasMoved = (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    if (hasMoved || drag.isUnderway) drag.moveTo(change.position)
                }
                val target = drag.target
                if (!drag.isUnderway) currentOnHeld(held) else if (target != null) currentOnDrop(drag.lessonIds, target)
            } finally {
                drag.end()
            }
        }
    }
}

/** True once the finger has rested for the time of a long press. */
private suspend fun AwaitPointerEventScope.staysPut(down: PointerInputChange): Boolean =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val changes = awaitPointerEvent(PointerEventPass.Initial).changes
            val change = changes.firstOrNull { it.id == down.id }
            if (change == null || !change.pressed || changes.size > 1) break
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
        }
    } == null

/** Scrolls the lessons while one is moved near the top or the bottom edge. */
@Composable
internal fun ScrollAtEdges(drag: LessonDrag, grid: LazyGridState) {
    val edge = with(LocalDensity.current) { 84.dp.toPx() }
    LaunchedEffect(drag.isUnderway, grid) {
        while (drag.isUnderway) {
            withFrameNanos { }
            val y = drag.finger.y
            if (drag.finger !in drag.area) continue
            val pull = when {
                y < drag.area.top + edge -> (y - drag.area.top) / edge - 1f
                y > drag.area.bottom - edge -> 1f - (drag.area.bottom - y) / edge
                else -> 0f
            }
            if (pull != 0f && grid.scrollBy(pull.coerceIn(-1f, 1f) * edge / 5f) != 0f) drag.look()
        }
    }
}

/** The lifted lesson under the finger, and the line that shows where it would go. */
@Composable
internal fun LiftedLessons(drag: LessonDrag, library: Library) {
    val lesson = drag.lessonIds.firstNotNullOfOrNull(library::lesson) ?: return
    val colors = Theme.colors
    val density = LocalDensity.current
    val reducedMotion = LocalReducedMotion.current
    val lift = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) { lift.animateTo(1f, tween(180, easing = EaseOutStrong)) }

    Canvas(Modifier.fillMaxSize()) {
        val gap = drag.gap ?: return@Canvas
        val away = 12.dp.toPx()
        val half = 1.5.dp.toPx()
        val before = (drag.target as? Drop.Beside)?.after == false
        val shift = if (before) -away else away
        val bar = if (gap.width == 0f) Rect(gap.left + shift - half, gap.top, gap.left + shift + half, gap.bottom)
        else Rect(gap.left, gap.top + shift - half, gap.right, gap.top + shift + half)
        drawRoundRect(colors.ink, bar.topLeft, bar.size, CornerRadius(half))
    }

    // Beside the finger over the tabs, whose names it would cover.
    val aside by animateFloatAsState(if (drag.finger in drag.area) 0f else 1f, tween(160, easing = EaseOutStrong))
    val width = LIFTED_WIDTH
    val widthPx = with(density) { width.toPx() }
    Box(
        Modifier
            .width(width)
            .graphicsLayer {
                // It shrinks towards the finger, so what lies under it can be seen.
                val scale = lerp(1f, 0.62f, aside)
                val small = drag.finger - Offset(size.width * scale * lerp(0.5f, -0.18f, aside), size.height * scale * lerp(0.62f, 0.4f, aside))
                val at = lerp(drag.from.topLeft, small, lift.value)
                translationX = at.x
                translationY = at.y
                scaleX = lerp(drag.from.width / widthPx, scale, lift.value)
                scaleY = scaleX
                transformOrigin = TransformOrigin(0f, 0f)
            },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(PAGE_SHAPE)
                .shadow(18.dp, CardShape)
                .clip(CardShape)
                .background(colors.paper),
        ) {
            lesson.pages.firstOrNull()?.let { PagePreview(lesson.id, it, Modifier.fillMaxWidth().aspectRatio(it.width / it.height)) }
            Box(Modifier.matchParentSize().border(1.dp, colors.ink.copy(alpha = 0.16f), CardShape))
        }
        if (drag.lessonIds.size > 1) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(9.dp, (-9).dp)
                    .defaultMinSize(28.dp, 28.dp)
                    .background(colors.ink, CircleShape)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("${drag.lessonIds.size}", style = Type.labelSmall, color = colors.sheet)
            }
        }
    }
}

private val LIFTED_WIDTH = 172.dp
