package io.github.max786.sidebook.ui.clip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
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
    // The handles at its ends are close to the sides of the screen, where the Back gesture begins.
    BoxWithConstraints(modifier.fillMaxWidth().systemGestureExclusion()) {
        val width = constraints.maxWidth.toFloat()
        val cells = (maxWidth / (stripHeight * clip.videoWidth / clip.videoHeight)).roundToInt().coerceIn(4, 16)
        val perMs = width / clip.durationMs.coerceAtLeast(1)
        val narrowest = with(density) { 40.dp.toPx() }
        val lanes = remember(clip.marks, width) { lanesOf(clip.marks, (narrowest / perMs).toLong(), mostLanes) }
        // The picture above must not move under the pen. So there is always one row, and the
        // number of rows only changes while the clip plays or the timeline is used.
        val wanted = (lanes.values.maxOrNull() ?: 0) + 1
        var laneCount by remember { mutableIntStateOf(wanted) }
        LaunchedEffect(wanted, player.isPlaying) { if (player.isPlaying) laneCount = wanted }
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
                            setProgress { player.seekTo(it.toLong()); true }
                        }
                        .scrubs(player, perMs) {
                            model.select(null)
                            laneCount = wanted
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

/** The two ends of the part that repeats. */
@Composable
private fun LoopHandles(part: Loop, clip: Clip, player: ClipPlayer, model: ClipModel, perMs: Float) {
    val current by rememberUpdatedState(part)
    fun set(loop: Loop) {
        player.repeat(loop)
        player.seekTo(loop.startMs)
    }

    @Composable
    fun Handle(atMs: Long, label: String, onDrag: (Long) -> Unit) {
        var travelled = 0f
        Box(
            Modifier
                .offset { IntOffset((atMs * perMs - 22.dp.toPx()).roundToInt(), 0) }
                .width(44.dp)
                .fillMaxHeight()
                .semantics { contentDescription = "$label, ${formatTenths(atMs)}" }
                .pointerInput(perMs) {
                    var from = 0L
                    detectHorizontalDragGestures(
                        onDragStart = {
                            travelled = 0f
                            from = if (label == START) current.startMs else current.endMs
                        },
                        onDragEnd = { model.update { it.copy(loop = current) } },
                        onDragCancel = { model.update { it.copy(loop = current) } },
                    ) { change, by ->
                        change.consume()
                        travelled += by
                        onDrag(from + (travelled / perMs).toLong())
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(Color.White, CircleShape).border(1.dp, Color(0xFF17191C), CircleShape))
        }
    }
    Handle(part.startMs, START) { at -> set(current.copy(startMs = at.coerceIn(0, current.endMs - SHORTEST_LOOP_MS))) }
    Handle(part.endMs, END) { at -> set(current.copy(endMs = at.coerceIn(current.startMs + SHORTEST_LOOP_MS, clip.durationMs))) }
}

private const val START = "Start of the loop"
private const val END = "End of the loop"
private const val SHORTEST_LOOP_MS = 400L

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
        player.pause()
        model.select(current.id)
        if (!current.isShownAt(player.positionMs)) player.seekTo(current.startMs)
    }
    Box(
        Modifier
            .zIndex(if (isSelected) 1f else 0f)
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
                    contentDescription = "$label, at ${formatTenths(mark.startMs)}"
                    selected = isSelected
                    onClick { open(); true }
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
                        player.pause()
                        model.select(from.id)
                        model.beginGesture()
                        val length = from.endMs - from.startMs
                        fun move() {
                            val start = (from.startMs + (travelled / perMs).toLong()).coerceIn(0, (clip.durationMs - length).coerceAtLeast(0))
                            model.dragMark(from.id, start, start + length)
                            player.seekTo(start)
                        }
                        move()
                        horizontalDrag(drag.id) { change ->
                            travelled += change.position.x - change.previousPosition.x
                            change.consume()
                            move()
                        }
                        model.endGesture()
                    }
                }
                .padding(horizontal = 9.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val tint = if (isSelected) colors.sheet else colors.ink
            if (mark.texts.isEmpty()) {
                Scribble(model.ink?.get(mark.id).orEmpty(), tint)
            } else {
                Text(label, style = Type.meta, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (isSelected && !mark.whole) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 20.dp)
                    .width(40.dp)
                    .fillMaxHeight()
                    .semantics { contentDescription = "End of the note, ${formatTenths(mark.endMs)}" }
                    .pointerInput(mark.id, perMs) {
                        var end = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                model.beginGesture()
                                end = current.endMs.toFloat()
                            },
                            onDragEnd = { model.endGesture() },
                            onDragCancel = { model.endGesture() },
                        ) { change, by ->
                            change.consume()
                            end += by / perMs
                            val at = end.toLong().coerceIn(current.startMs + ClipModel.SHORTEST_NOTE_MS, clip.durationMs)
                            model.dragMark(current.id, current.startMs, at)
                        }
                    },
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
