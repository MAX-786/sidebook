package io.github.max786.sidebook.ui.clip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Loop
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.data.formatTenths
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.bounds
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

private val PillHeight = 30.dp
private val LaneGap = 6.dp

/** Room for a finger that takes hold of an end of the loop. */
private val HandleWidth = 44.dp

/** How far a screen reader moves something at once. */
private const val STEP_MS = 500L

/** The clip as a strip of pictures, with its notes under the seconds they belong to. */
@Composable
internal fun ClipTimeline(
    model: ClipModel,
    clip: Clip,
    player: ClipPlayer,
    file: File,
    poster: ImageBitmap?,
    stripHeight: Dp,
    mostLanes: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val reach = with(density) { (HandleWidth / 2).toPx() }
    // The handles at its ends reach to the sides of the screen, where the Back gesture begins.
    BoxWithConstraints(modifier.fillMaxWidth().systemGestureExclusion { Rect(-reach, 0f, it.size.width + reach, it.size.height.toFloat()) }) {
        val width = constraints.maxWidth.toFloat()
        val cells = (maxWidth / (stripHeight * clip.videoWidth / clip.videoHeight)).roundToInt().coerceIn(4, 16)
        val perMs = width / clip.durationMs.coerceAtLeast(1)
        val narrowest = with(density) { 40.dp.toPx() }
        val lanes = remember(clip.marks, width, mostLanes) { lanesOf(clip.marks, (narrowest / perMs).toLong(), mostLanes) }
        // The picture above must not move under the pen. So there is always one row, and the number of
        // rows only changes with the window, while the clip plays, or when the timeline is used.
        val wanted = (lanes.values.maxOrNull() ?: 0) + 1
        var laneCount by remember(width, mostLanes) { mutableIntStateOf(wanted) }
        val arrange by rememberUpdatedState { laneCount = wanted }
        LaunchedEffect(wanted, player.isPlaying) { if (player.isPlaying) arrange() }
        Column {
            Box(Modifier.fillMaxWidth().height(stripHeight)) {
                Filmstrip(
                    file, clip, poster, cells,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .drawWithContent {
                            drawContent()
                            // What a loop leaves out is dimmed.
                            player.loop?.let { part ->
                                drawRect(Outside, Offset.Zero, Size(part.startMs * perMs, size.height))
                                val end = part.endMs * perMs
                                drawRect(Outside, Offset(end, 0f), Size(size.width - end, size.height))
                            }
                        }
                        .semantics {
                            contentDescription = "Position in the clip"
                            progressBarRangeInfo = ProgressBarRangeInfo(player.positionMs.toFloat(), 0f..clip.durationMs.toFloat())
                            setProgress {
                                model.select(null)
                                player.seekTo(it.toLong())
                                true
                            }
                        }
                        .scrubs(player, perMs) {
                            model.select(null)
                            arrange()
                        },
                )
                player.loop?.let { LoopHandles(it, clip, player, model, perMs) }
            }
            Box(Modifier.fillMaxWidth().padding(top = 8.dp).height((PillHeight + LaneGap) * laneCount - LaneGap)) {
                for (mark in clip.marks) key(mark.id) {
                    MarkPill(model, clip, player, mark, perMs, narrowest, (lanes[mark.id] ?: 0).coerceAtMost(laneCount - 1))
                }
            }
        }
        Playhead(player, perMs, stripHeight)
    }
}

private val Outside = Color(0x99101214)

private fun Modifier.scrubs(player: ClipPlayer, perMs: Float, onStart: () -> Unit) = pointerInput(player, perMs) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        onStart()
        player.scrub(true)
        player.seekTo((down.position.x / perMs).toLong())
        try {
            horizontalDrag(down.id) { change ->
                change.consume()
                player.seekTo((change.position.x / perMs).toLong())
            }
        } finally {
            player.scrub(false)
        }
    }
}

@Composable
private fun Playhead(player: ClipPlayer, perMs: Float, stripHeight: Dp) {
    val color = Theme.colors.signal
    // The position is read while placing, so a playing clip does not rebuild the timeline.
    Box(Modifier.offset { IntOffset((player.positionMs * perMs - 7.dp.toPx()).roundToInt(), -5.dp.roundToPx()) }.width(14.dp).height(stripHeight + 10.dp)) {
        Box(Modifier.align(Alignment.TopCenter).width(3.dp).fillMaxHeight().background(color, CircleShape))
        Box(Modifier.align(Alignment.TopCenter).size(14.dp).background(color, CircleShape))
    }
}

/** For a handle that stands at [atMs] and can be moved along the timeline, with a finger or step by step with a screen reader. */
@Composable
private fun Modifier.movesInTime(
    label: String,
    atMs: Long,
    durationMs: Long,
    perMs: Float,
    onHold: () -> Unit,
    onMove: (toMs: Long) -> Unit,
    /** Not lifted when the handle was taken from the finger, for example because the pen has begun to write. */
    onLetGo: (lifted: Boolean) -> Unit,
): Modifier {
    val at by rememberUpdatedState(atMs)
    val hold by rememberUpdatedState(onHold)
    val move by rememberUpdatedState(onMove)
    val letGo by rememberUpdatedState(onLetGo)
    return semantics {
        contentDescription = label
        stateDescription = formatTenths(atMs)
        val steps = (durationMs / STEP_MS - 1).toInt().coerceAtLeast(0)
        progressBarRangeInfo = ProgressBarRangeInfo(atMs.toFloat(), 0f..durationMs.toFloat(), steps)
        setProgress {
            onHold()
            onMove(it.toLong())
            onLetGo(true)
            true
        }
    }.pointerInput(perMs) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var travelled = 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                travelled = over
            } ?: return@awaitEachGesture
            val from = at
            var lifted = false
            hold()
            try {
                move(from + (travelled / perMs).toLong())
                lifted = horizontalDrag(drag.id) { change ->
                    travelled += change.position.x - change.previousPosition.x
                    change.consume()
                    move(from + (travelled / perMs).toLong())
                }
            } finally {
                // Also when the handle goes away under the finger.
                letGo(lifted)
            }
        }
    }
}

/** The two ends of the part that repeats. While one is moved, the picture shows what is there. */
@Composable
private fun LoopHandles(part: Loop, clip: Clip, player: ClipPlayer, model: ClipModel, perMs: Float) {
    var goesOn by remember { mutableStateOf(false) }
    fun hold() {
        model.finishText()
        goesOn = player.wantsToPlay
        player.scrub(true)
    }

    fun letGo(lifted: Boolean) {
        player.scrub(false)
        val loop = player.loop ?: return
        model.update { it.copy(loop = loop) }
        // The picture must not move under the pen.
        if (!lifted) return
        player.seekTo(loop.startMs)
        if (goesOn) player.play()
    }

    @Composable
    fun Handle(label: String, atMs: Long, onMove: (Long) -> Unit) {
        Box(
            Modifier
                .offset { IntOffset((atMs * perMs - (HandleWidth / 2).toPx()).roundToInt(), 0) }
                .width(HandleWidth)
                .fillMaxHeight()
                .movesInTime(label, atMs, clip.durationMs, perMs, onHold = ::hold, onMove = onMove, onLetGo = ::letGo),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(Color.White, CircleShape).border(1.dp, Color(0xFF17191C), CircleShape))
        }
    }
    Handle("Start of the loop", part.startMs) { ms ->
        val loop = player.loop?.startingAt(ms) ?: return@Handle
        player.repeat(loop)
        player.seekTo(loop.startMs)
    }
    Handle("End of the loop", part.endMs) { ms ->
        val loop = player.loop?.endingAt(ms, clip.durationMs) ?: return@Handle
        player.repeat(loop)
        player.seekTo(loop.endMs)
    }
}

/** One note under the strip. A tap goes to it, dragging moves it in time, its end sets how long it stays. */
@Composable
private fun MarkPill(model: ClipModel, clip: Clip, player: ClipPlayer, mark: Mark, perMs: Float, narrowest: Float, lane: Int) {
    val colors = Theme.colors
    val density = LocalDensity.current
    val isSelected = model.selectedId == mark.id
    val current by rememberUpdatedState(mark)
    val width = if (mark.whole) clip.durationMs * perMs else ((mark.endMs - mark.startMs) * perMs).coerceAtLeast(narrowest)
    val left = if (mark.whole) 0f else (mark.startMs * perMs).coerceAtMost(clip.durationMs * perMs - width)
    val shape = RoundedCornerShape(9.dp)
    val label = mark.texts.firstOrNull()?.text ?: "Handwritten note"

    fun open() {
        player.standStill()
        model.select(current.id)
        if (!current.isShownAt(player.positionMs)) player.seekTo(current.startMs)
    }

    fun hold() {
        player.standStill()
        model.select(current.id)
        model.beginGesture()
    }

    fun move(from: Mark, byMs: Long) {
        val moved = from.startingAt(from.startMs + byMs, clip.durationMs)
        model.dragMark(moved)
        player.seekTo(moved.startMs)
    }

    fun moveOnce(byMs: Long): Boolean {
        hold()
        move(current, byMs)
        model.endGesture()
        return true
    }
    Box(
        Modifier
            // A note for the whole clip fills its row, so it lies below the others.
            .zIndex((if (mark.whole) -2f else 0f) + if (isSelected) 1f else 0f)
            .offset { IntOffset(left.roundToInt(), ((PillHeight + LaneGap) * lane).roundToPx()) }
            .width(with(density) { width.toDp() })
            .height(PillHeight)
            // Notes at the same time may lie on top of each other until the rows are arranged anew.
            .drawBehind {
                val gap = 2.dp.toPx()
                drawRoundRect(colors.sheet, Offset(-gap, -gap), Size(size.width + 2 * gap, size.height + 2 * gap), CornerRadius(11.dp.toPx()))
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(if (isSelected) colors.ink else colors.selected)
                .semantics {
                    contentDescription = if (mark.whole) "$label, for the whole clip" else "$label, at ${formatTenths(mark.startMs)}"
                    selected = isSelected
                    onClick { open(); true }
                    if (!mark.whole) {
                        customActions = listOf(
                            CustomAccessibilityAction("Earlier") { moveOnce(-STEP_MS) },
                            CustomAccessibilityAction("Later") { moveOnce(STEP_MS) },
                        )
                    }
                }
                .pointerInput(mark.id, perMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var travelled = 0f
                        val from = current
                        val drag = if (from.whole) null else awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                            change.consume()
                            travelled = over
                        }
                        if (drag == null) {
                            // Null too when the finger was simply lifted.
                            val last = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (from.whole && waitForUpOrCancellation() != null || last != null && !last.pressed && !last.isConsumed) open()
                            return@awaitEachGesture
                        }
                        hold()
                        try {
                            move(from, (travelled / perMs).toLong())
                            horizontalDrag(drag.id) { change ->
                                travelled += change.position.x - change.previousPosition.x
                                change.consume()
                                move(from, (travelled / perMs).toLong())
                            }
                        } finally {
                            model.endGesture()
                        }
                    }
                }
                .padding(horizontal = 9.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val tint = if (isSelected) colors.sheet else colors.ink
            if (mark.texts.isEmpty()) {
                Scribble(model.ink?.get(mark.id).orEmpty(), tint)
            } else {
                // Larger letters do not fit into the row.
                CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.5f))) {
                    Text(label, style = Type.meta, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (isSelected && !mark.whole) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 20.dp)
                    .width(40.dp)
                    .fillMaxHeight()
                    .movesInTime(
                        "End of the note", mark.endMs, clip.durationMs, perMs,
                        onHold = model::beginGesture,
                        onMove = { ms -> model.dragMark(current.endingAt(ms, clip.durationMs)) },
                        onLetGo = { model.endGesture() },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(6.dp).height(20.dp).background(colors.sheet, CircleShape).border(1.5.dp, colors.ink, CircleShape))
            }
        }
    }
}

/** The handwriting of a note, made small enough for its place on the timeline. */
@Composable
private fun Scribble(ink: List<InkStroke>, tint: Color) {
    val painter = LocalContext.current.graph.painter
    val argb = android.graphics.Color.argb((tint.alpha * 255).roundToInt(), (tint.red * 255).roundToInt(), (tint.green * 255).roundToInt(), (tint.blue * 255).roundToInt())
    val drawn = remember(ink, argb) { ink.map { it.recolored(argb) } }
    val bounds = remember(ink) {
        if (ink.isEmpty()) Rect.Zero else ink.map { it.bounds }.reduce { a, b -> Rect(min(a.left, b.left), min(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
    }
    Canvas(Modifier.fillMaxHeight().fillMaxWidth().padding(vertical = 5.dp)) {
        if (bounds.isEmpty) return@Canvas
        val scale = min(size.width / bounds.width, size.height / bounds.height)
        withTransform({
            scale(scale, scale, Offset.Zero)
            translate(-bounds.left, -bounds.top)
        }) {
            with(painter) { drawInk(drawn, scale) }
        }
    }
}

/** Notes that overlap go into rows of their own. Notes for the whole clip come first. */
internal fun lanesOf(marks: List<Mark>, shortestMs: Long, most: Int): Map<String, Int> {
    val lanes = HashMap<String, Int>()
    val free = ArrayList<Long>()
    val (whole, timed) = marks.partition { it.whole }
    for (mark in whole) {
        lanes[mark.id] = free.size.coerceAtMost(most - 1)
        if (free.size < most) free += Long.MAX_VALUE
    }
    for (mark in timed.sortedBy { it.startMs }) {
        val end = maxOf(mark.endMs, mark.startMs + shortestMs)
        var lane = free.indexOfFirst { it <= mark.startMs }
        if (lane < 0 && free.size < most) {
            lane = free.size
            free += end
        }
        if (lane < 0) lane = most - 1 else free[lane] = end
        lanes[mark.id] = lane
    }
    return lanes
}
