package io.github.max786.sidebook.ui.clip

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withStarted
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.PenColors
import io.github.max786.sidebook.data.PenSettings
import io.github.max786.sidebook.data.formatTenths
import io.github.max786.sidebook.data.formatTime
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.canvas.Viewport
import io.github.max786.sidebook.ui.kit.ColorDot
import io.github.max786.sidebook.ui.kit.Divider
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.KeepNoticesAbove
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbChip
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.SbSlider
import io.github.max786.sidebook.ui.kit.Segmented
import io.github.max786.sidebook.ui.kit.drawnToTheEdge
import io.github.max786.sidebook.ui.kit.staysOn
import io.github.max786.sidebook.ui.kit.steadyInsets
import io.github.max786.sidebook.ui.lesson.LinePreview
import io.github.max786.sidebook.ui.lesson.Palette
import io.github.max786.sidebook.ui.lesson.ToolButton
import io.github.max786.sidebook.ui.lesson.rememberImage
import io.github.max786.sidebook.ui.lesson.replaced
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import java.io.File

/** One clip: play it slowly, repeat a part of it, and write notes on its moments. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipScreen(
    lessonId: String,
    pageId: String,
    clipId: String,
    onBack: () -> Unit,
    onShareClip: (File, String) -> Unit,
    notesHidden: Boolean = false,
    /** Set when the clip was just recorded. Done then goes back to the video. */
    onReturnToVideo: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val graph = context.graph
    val library by graph.notes.library.collectAsStateWithLifecycle()
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val model = viewModel {
        ClipModel(
            graph.notes, lessonId, pageId, clipId,
            pen = { graph.settings.value.pen },
            sizeOf = { graph.painter.sizeOf(it, ruled = false) },
            startsHidden = notesHidden,
        )
    }
    val clip = model.clip(library)
    val colors = Theme.colors
    if (clip == null) {
        // Deleted, or not read yet.
        Box(Modifier.fillMaxSize().background(colors.desk))
        if (library.loaded) LaunchedEffect(Unit) { onBack() }
        return
    }
    val lesson = library.lesson(lessonId)
    val file = remember(clip.file) { graph.notes.mediaFile(lessonId, clip.file) }
    val poster = rememberImage(graph.notes.mediaFile(lessonId, clip.poster))
    // Android may end the app while another one is in front. The clip then waits where it was left.
    var leftAt by rememberSaveable { mutableStateOf<Long?>(null) }
    val player = remember(file) {
        ClipPlayer(context, file, clip.durationMs, clip.hasSound).apply {
            setSpeed(clip.speed)
            repeat(clip.loop)
            leftAt?.let(::seekTo)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Not while another app is still in front. After a capture, this screen is made ready behind it.
    LaunchedEffect(player) { if (leftAt == null) lifecycle.withStarted { player.play() } }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player) { player.follow() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { player.recover() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        player.pause()
        leftAt = player.positionMs
        model.finishText()
    }
    // No note stays selected while the clip plays, not even the one that Undo brings back.
    LaunchedEffect(player.isPlaying, model.selectedId) { if (player.isPlaying) model.select(null) }
    val notices = LocalNotices.current
    LaunchedEffect(player.failure) { if (player.failure != null) notices.show("This clip cannot be played") }

    val focus = remember { FocusRequester() }
    LaunchedEffect(model.editing == null) { if (model.editing == null) focus.requestFocus() }

    fun returnToVideo() {
        model.finishText()
        // It can take seconds until this screen is stopped. The clip would be heard over the video, and be taken for it.
        player.pause()
        onReturnToVideo?.invoke()
    }
    BackHandler(enabled = model.editing != null || model.selectedId != null || onReturnToVideo != null) {
        when {
            model.editing != null -> model.finishText()
            model.selectedId != null -> model.select(null)
            else -> returnToVideo()
        }
    }

    val viewport = remember { Viewport() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(colors.desk)
            .staysOn()
            .windowInsetsPadding(steadyInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || model.editing != null) return@onKeyEvent false
                when {
                    event.isCtrlPressed && event.key == Key.Z -> if (event.isShiftPressed) model.redo() else model.undo()
                    event.isCtrlPressed && event.key == Key.Y -> model.redo()
                    event.key == Key.Spacebar || event.key == Key.MediaPlayPause -> player.toggle()
                    event.key == Key.DirectionRight -> player.step(1)
                    event.key == Key.DirectionLeft -> player.step(-1)
                    event.key == Key.Delete -> model.selectedId?.let(model::deleteMark)
                    else -> return@onKeyEvent false
                }
                true
            },
    ) {
        val width = maxWidth
        val short = maxHeight < 480.dp
        // A phone on its side, the way videos are watched. Its height belongs to the picture.
        // With its buttons at the side, a small one has 592 dp.
        val flat = short && width >= 580.dp
        val compact = width < 700.dp && !flat
        val density = LocalDensity.current
        // With large text, the time and the buttons for speed and loop do not fit beside each other on a phone.
        val stacked = compact && !short && width < 190.dp + 130.dp * density.fontScale
        val bottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
        val onPen: ((PenSettings) -> PenSettings) -> Unit = graph.settings::updatePen
        var controls by remember { mutableIntStateOf(0) }
        KeepNoticesAbove(with(density) { controls.toDp() } - bottom + if (compact) 60.dp else 0.dp)
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (flat) 56.dp else 64.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SbIconButton(Icons.Back, "Back", onBack)
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    if (!flat || width >= 760.dp) {
                        Text("Clip, ${formatTime(clip.durationMs + 500)}", style = Type.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(lesson?.title.orEmpty(), style = Type.meta, color = colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!compact) ClipTools(model, settings.pen, onPen)
                // The tools are in the middle where there is room for that, else the name gets shorter.
                Row(if (width >= 860.dp) Modifier.weight(1f) else Modifier, horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    SbIconButton(Icons.Undo, "Undo", model::undo, enabled = model.canUndo || model.editing != null)
                    SbIconButton(Icons.Redo, "Redo", model::redo, enabled = model.canRedo)
                    ClipMenu(model, clip) { onShareClip(file, lesson?.title.orEmpty()) }
                    if (onReturnToVideo != null) {
                        SbButton("Done", ::returnToVideo, Modifier.padding(start = 6.dp))
                    } else if (!compact) {
                        SbButton("Done", onBack, Modifier.padding(start = 6.dp))
                    }
                }
            }
            Box(
                Modifier.weight(1f).onSizeChanged {
                    with(density) {
                        val margin = 14.dp.toPx()
                        val top = margin / 2
                        val whole = (it.height - margin).coerceAtLeast(margin + 1)
                        // The picture ends above the tools, unless hardly anything would be left of it in a low window.
                        val aboveTools = (whole - 60.dp.toPx()).coerceAtLeast(minOf(whole, top + 120.dp.toPx()))
                        viewport.area = Rect(margin, top, it.width - margin, if (compact) aboveTools else whole)
                    }
                },
            ) {
                ClipStage(
                    model, clip, player, poster, settings, viewport,
                    modifier = Modifier.drawnToTheEdge(settings.drawWithFinger),
                    onPenSeen = { if (!settings.penSeen) graph.settings.update { it.copy(penSeen = true) } },
                )
                if (compact) ClipTools(model, settings.pen, onPen, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { controls = it.height }
                    .background(colors.sheet, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .padding(start = 18.dp, end = 18.dp, top = if (flat) 12.dp else 6.dp, bottom = bottom + if (short) 8.dp else 16.dp),
            ) {
                if (flat) {
                    FlatControls(model, clip, player, file, poster)
                } else {
                    PlayRow(model, clip, player, compact, stacked, namesOptions = width >= 900.dp)
                    ClipTimeline(
                        model, clip, player, file, poster,
                        stripHeight = if (short) 38.dp else 58.dp,
                        mostLanes = if (short) 1 else 3,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    // Its place is always there, because the picture above must not move under the pen.
                    if (compact) Box(Modifier.padding(top = 8.dp).height(48.dp), contentAlignment = Alignment.CenterStart) {
                        NoteOptions(model, clip, isNamed = width >= 460.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayRow(model: ClipModel, clip: Clip, player: ClipPlayer, compact: Boolean, stacked: Boolean, namesOptions: Boolean) {
    val colors = Theme.colors
    fun step(frames: Int) {
        model.finishText()
        player.step(frames)
    }
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!compact) SbIconButton(Icons.StepBack, "One frame back", { step(-1) }, tint = colors.inkSoft)
        PlayButton(player)
        if (!compact) SbIconButton(Icons.StepForward, "One frame forward", { step(1) }, tint = colors.inkSoft)
        // Where it is narrow, the buttons get their room first.
        val place = if (compact) Modifier.weight(1f, fill = false).padding(start = 6.dp, end = 8.dp) else Modifier.padding(start = 6.dp, end = 12.dp)
        Position(player, clip, place)
        if (!stacked) SpeedAndLoop(model, clip, player)
        if (!compact) Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) { NoteOptions(model, clip, namesOptions) }
    }
    if (stacked) SpeedAndLoop(model, clip, player)
}

/** Everything in one line. The options of a chosen note take the place of speed and loop, so nothing else moves. */
@Composable
private fun FlatControls(model: ClipModel, clip: Clip, player: ClipPlayer, file: File, poster: ImageBitmap?) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayButton(player)
            Position(player, clip, Modifier.padding(start = 6.dp))
        }
        ClipTimeline(model, clip, player, file, poster, stripHeight = 44.dp, mostLanes = 1, modifier = Modifier.weight(1f))
        Box(Modifier.width(248.dp).height(44.dp), contentAlignment = Alignment.CenterEnd) {
            if (clip.marks.any { it.id == model.selectedId }) {
                NoteOptions(model, clip, isNamed = false)
            } else {
                SpeedAndLoop(model, clip, player)
            }
        }
    }
}

@Composable
private fun PlayButton(player: ClipPlayer) {
    val plays = player.wantsToPlay
    SbIconButton(if (plays) Icons.Pause else Icons.Play, if (plays) "Pause" else "Play", player::toggle, size = 52.dp, iconSize = 30.dp)
}

@Composable
private fun SpeedAndLoop(model: ClipModel, clip: Clip, player: ClipPlayer) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SpeedButton(model, clip, player)
        LoopButton(model, player)
    }
}

@Composable
private fun LoopButton(model: ClipModel, player: ClipPlayer) {
    SbChip(
        "Loop",
        {
            player.toggleLoop()
            val loop = player.loop
            model.update { it.copy(loop = loop) }
        },
        selected = player.loop != null,
        icon = Icons.Loop,
    )
}

/** Where the clip is, and its length, which is left out where there is no room for it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Position(player: ClipPlayer, clip: Clip, modifier: Modifier = Modifier) {
    FlowRow(modifier, maxLines = 1) {
        Text(formatTenths(player.positionMs), style = Type.number, maxLines = 1)
        Text(" / ${formatTime(clip.durationMs + 500)}", style = Type.number, maxLines = 1)
    }
}

@Composable
private fun SpeedButton(model: ClipModel, clip: Clip, player: ClipPlayer) {
    var open by remember { mutableStateOf(false) }
    Box {
        SbChip(speedName(clip.speed), { open = true }, Modifier.semantics { contentDescription = "Speed, ${speedName(clip.speed)}" }, selected = clip.speed != 1f)
        Popover(open, onDismiss = { open = false }) {
            Column(Modifier.width(300.dp).padding(10.dp)) {
                Segmented(
                    options = listOf(0.25f, 0.5f, 0.75f, 1f),
                    selected = clip.speed,
                    onSelect = { speed ->
                        player.setSpeed(speed)
                        model.update { it.copy(speed = speed) }
                    },
                    label = ::speedName,
                )
            }
        }
    }
}

private fun speedName(speed: Float): String = if (speed == 1f) "1x" else "${speed}x"

/** How long the selected note stays on the picture. */
@Composable
private fun NoteOptions(model: ClipModel, clip: Clip, isNamed: Boolean) {
    val mark = clip.marks.firstOrNull { it.id == model.selectedId }
    val colors = Theme.colors
    if (mark == null) {
        if (clip.marks.isEmpty()) {
            Text("Stop where it matters and write on the picture", style = Type.meta, color = colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isNamed) Text("Show this note", style = Type.labelSmall, color = colors.inkSoft, maxLines = 1)
        val tenths = (mark.endMs - mark.startMs + 50) / 100
        val seconds = "${if (tenths % 10 == 0L) tenths / 10 else tenths / 10f} ${if (!isNamed) "s" else if (tenths == 10L) "second" else "seconds"}"
        Segmented(
            options = listOf(false, true),
            selected = mark.whole,
            onSelect = { model.setWhole(mark.id, it) },
            label = { whole -> if (whole) "Whole clip" else seconds },
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 236.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
            maxLines = 1,
        )
        SbIconButton(Icons.Trash, "Delete this note", { model.deleteMark(mark.id) }, tint = colors.inkSoft)
    }
}

@Composable
private fun ClipTools(model: ClipModel, pen: PenSettings, onPen: ((PenSettings) -> PenSettings) -> Unit, modifier: Modifier = Modifier) {
    var options by remember { mutableStateOf(false) }
    var palette by remember { mutableStateOf<Int?>(null) }
    Row(
        modifier.background(Theme.colors.sheet, RoundedCornerShape(16.dp)).height(52.dp).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ToolButton(Icons.Pen, "Pen", model.tool == ClipTool.Pen) { if (model.tool == ClipTool.Pen) options = true else model.pick(ClipTool.Pen) }
            Popover(options, onDismiss = { options = false }) {
                Column(Modifier.width(300.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Thickness", style = Type.meta, color = Theme.colors.inkSoft)
                    // Like a dark video. Black needs a bright one.
                    val color = Color(pen.clipColor)
                    LinePreview(color, pen.clipPenSize, paper = if (color.luminance() < 0.1f) Color(0xFFDDE1E4) else Color(0xFF17191C))
                    SbSlider(pen.clipPenSize, { size -> onPen { it.copy(clipPenSize = size) } }, 2f..14f, "Thickness")
                }
            }
        }
        ToolButton(Icons.Eraser, "Eraser", model.tool == ClipTool.Eraser) { model.pick(ClipTool.Eraser) }
        ToolButton(Icons.Text, "Text", model.tool == ClipTool.Text) { model.pick(ClipTool.Text) }
        Divider(Modifier.padding(horizontal = 6.dp))
        val usesColor = model.tool != ClipTool.Eraser
        fun pick(i: Int) {
            onPen { it.copy(clipColorIndex = i) }
            if (!usesColor) model.pick(ClipTool.Pen)
            model.colorText(pen.clipColors[i])
        }
        pen.clipColors.forEachIndexed { i, color ->
            Box {
                ColorDot(
                    color = Color(color),
                    label = PenColors.name(color),
                    selected = usesColor && i == pen.clipColorIndex,
                    onClick = { if (usesColor && i == pen.clipColorIndex) palette = i else pick(i) },
                    touch = 40.dp,
                    onLongClickLabel = "Change this colour",
                    onLongClick = {
                        pick(i)
                        palette = i
                    },
                )
                Popover(palette == i, onDismiss = { palette = null }) {
                    Palette(PenColors.forClip, selected = color) { picked ->
                        onPen { it.copy(clipColors = it.clipColors.replaced(i, picked)) }
                        model.colorText(picked)
                        palette = null
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipMenu(model: ClipModel, clip: Clip, onShare: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SbIconButton(Icons.More, "More", { open = true })
        Popover(open, onDismiss = { open = false }) {
            fun then(action: () -> Unit): () -> Unit = {
                open = false
                action()
            }
            if (clip.marks.isNotEmpty()) {
                MenuItem(
                    if (model.notesHidden) "Show notes" else "Hide notes",
                    then(model::toggleNotes),
                    icon = if (model.notesHidden) Icons.Eye else Icons.EyeOff,
                )
            }
            MenuItem("Share the video", then(onShare), icon = Icons.Share, detail = "Without your notes")
        }
    }
}
