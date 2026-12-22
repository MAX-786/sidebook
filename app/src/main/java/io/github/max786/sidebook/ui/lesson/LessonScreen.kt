package io.github.max786.sidebook.ui.lesson

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import io.github.max786.sidebook.capture.Access
import io.github.max786.sidebook.capture.VideoLinks
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.PenSettings
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.canvas.Viewport
import io.github.max786.sidebook.ui.canvas.fit
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.Fade
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.KeepNoticesAbove
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.kit.SbTextField
import io.github.max786.sidebook.ui.kit.drawnToTheEdge
import io.github.max786.sidebook.ui.kit.staysOn
import io.github.max786.sidebook.ui.kit.steadyInsets
import io.github.max786.sidebook.ui.overlay.AccessSwitch
import io.github.max786.sidebook.ui.overlay.AskForAccess
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.ui.theme.color
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A lesson as a book: read it, or write in it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LessonScreen(
    source: PageSource,
    pageId: String?,
    write: Boolean,
    onBack: () -> Unit,
    onOpenClip: (PageRef, Clip, notesHidden: Boolean) -> Unit,
    onShare: (lessonId: String) -> Unit,
    onOpenLesson: (lessonId: String, pageId: String?) -> Unit,
    onCapture: (lessonId: String) -> Unit,
    /** Set when the page was opened from the tab over a video. Done then goes back to the video. */
    onReturnToVideo: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val graph = context.graph
    val library by graph.notes.library.collectAsStateWithLifecycle()
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val colors = Theme.colors
    val isGone = library.loaded && source is PageSource.OfLesson && library.lesson(source.lessonId) == null
    if (!library.loaded || isGone) {
        Box(Modifier.fillMaxSize().background(colors.desk))
        // An old notification can lead to a lesson that was deleted in the meantime.
        if (isGone) LaunchedEffect(Unit) { onBack() }
        return
    }
    // Android may end the app while it is in the background. Then it opens at the same page again.
    var openAt by rememberSaveable { mutableStateOf(pageId) }
    val model = viewModel { LessonModel(graph.notes, { graph.settings.value }, graph.scope, graph.painter::sizeOf, source, openAt, write) }

    val notices = LocalNotices.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val pages = model.pages(library)
    val lesson = model.lessonOf(model.currentPageId)
    val notebook = lesson?.let { library.notebook(it.notebookId) }
    val practising = source is PageSource.Practice
    LaunchedEffect(model.currentPageId) {
        openAt = model.currentPageId
        // Not while the page is still turning.
        delay(300)
        model.currentPageId?.let(model::opened)
    }

    var overview by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var asksForVideo by rememberSaveable { mutableStateOf(false) }
    var chrome by rememberSaveable { mutableStateOf(true) }
    val viewport = remember { Viewport() }
    val focus = remember { FocusRequester() }

    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val at = model.currentPageId
        val into = model.lessonOf(at)
        if (uri != null && at != null && into != null) scope.launch {
            val file = graph.notes.newMediaFile(into.id, "jpg")
            val size = graph.images.import(context, uri, file)
            if (size == null) notices.show("That picture could not be opened") else {
                model.startWriting()
                model.addPicture(at, file, size)
            }
        }
    }

    // Whoever came from a video goes back to it. When that is beside this screen, the page stays, to read.
    fun done() {
        model.stopWriting()
        onReturnToVideo?.invoke()
    }
    // Back leaves the writing first, unless there was nothing before it.
    BackHandler(enabled = model.editing != null || model.selection != null || (model.writing && (!write || onReturnToVideo != null))) {
        when {
            model.editing != null -> model.finishText()
            model.selection != null -> model.clearSelection()
            else -> done()
        }
    }
    // Android may end the app from now on. Whoever comes back types on where they were.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { model.saveText() }

    LaunchedEffect(onReturnToVideo != null) {
        val shown = settings.hintsSeen.count { it.startsWith(VIDEO_HINT) }
        if (onReturnToVideo == null || shown >= 3 || Access.canFindVideo(context) || !Access.hasVideoSwitch(context)) return@LaunchedEffect
        // First let the user see the page, and whatever else there is to say about it.
        lifecycle.withResumed { }
        delay(4_000)
        notices.awaitSilence()
        val offer = lifecycle.withResumed {
            graph.settings.update { it.copy(hintsSeen = it.hintsSeen + "$VIDEO_HINT $shown") }
            notices.show("Sidebook can add the time and the name of the video", "Allow", forMs = 12_000) { asksForVideo = true }
        }
        try {
            awaitCancellation()
        } finally {
            // Another screen could not do anything with the answer.
            notices.takeBack(offer)
        }
    }
    if (asksForVideo) AskForAccess(AccessSwitch.Video) { asksForVideo = false }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(colors.desk)
            .staysOn()
            .windowInsetsPadding(steadyInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        val width = maxWidth
        val wide = maxWidth > maxHeight
        val toolsBelow = model.writing && width < ToolsInBar
        KeepNoticesAbove((if (toolsBelow) 62.dp else 0.dp) + if (wide) 0.dp else 62.dp)
        val density = LocalDensity.current
        // The page stays where it is when the bar is hidden for a finger that draws.
        val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()

        // The page stays clear of all controls, and in the same place when they come and go.
        val side = if (wide) 68.dp else 14.dp
        val forTools = if (width < ToolsInBar) 56.dp else 0.dp
        val below = bottomInset + forTools + if (wide) 18.dp else 72.dp
        val area = with(density) {
            val top = (BarHeight + 6.dp).toPx()
            Rect(side.toPx(), top, (width - side).toPx(), (maxHeight - below).toPx().coerceAtLeast(top + 60f))
        }
        SideEffect { viewport.area = area }

        val screen = Size(area.width, area.height)
        val pairs = min(maxWidth, maxHeight) >= 560.dp
        val spreads = remember(pages, screen, pairs) { spreadsFor(pages, screen, pairs) }
        // Where the model is. Pages are turned to and from there, so that they can be turned quickly.
        val open = if (model.behindLast) spreads.size else spreads.indexOfFirst { spread -> spread.pages.any { it.ref.id == model.currentPageId } }
        val pagesToTurn by rememberUpdatedState(spreads.size + 1)
        val pager = remember { PagerState(currentPage = open.coerceAtLeast(0)) { pagesToTurn } }
        val reducedMotion = LocalReducedMotion.current

        // The screen follows the model, for example to a page that was just added.
        val arrangement = remember(spreads) { spreads.map { spread -> spread.pages.map { it.ref.id } } }
        var followed by remember { mutableIntStateOf(model.jumps) }
        LaunchedEffect(model.jumps, arrangement) {
            if (followed == model.jumps) return@LaunchedEffect
            // Where pages were added or removed, the pager first follows the page it was on.
            withFrameNanos { }
            if (open < 0) return@LaunchedEffect
            if (reducedMotion) pager.scrollToPage(open) else pager.animateScrollToPage(open, animationSpec = tween(280))
            followed = model.jumps
        }
        // The same page stays open when pages are put together in another way: on a turned tablet, or
        // after a page was made upright. Left alone, the pager looks for the first page of the old pair.
        DisposableEffect(arrangement) {
            if (followed == model.jumps && open >= 0) pager.requestScrollToPage(open)
            onDispose { }
        }
        if (open < 0 && spreads.isNotEmpty()) {
            val closest = spreads[pager.currentPage.coerceAtMost(spreads.lastIndex)]
            SideEffect { model.show(closest.pages.first().ref.id) }
        }

        fun turn(by: Int) {
            spreads.getOrNull((open + by).coerceIn(0, spreads.lastIndex.coerceAtLeast(0)))?.let { model.show(it.pages.first().ref.id) }
        }

        fun addPage() {
            model.addPage(after = pages.lastOrNull()?.id ?: (source as? PageSource.OfLesson)?.lessonId)
        }

        val current = if (model.behindLast) null else pages.firstOrNull { it.id == model.currentPageId }
        val openMoment: (PageRef) -> Unit = { ref ->
            val from = library.lesson(ref.lessonId)?.source
            if (!VideoLinks.open(context, from, ref.page.moment)) {
                notices.show("There is no link to this video yet. In the video app, share it to Sidebook to add one.")
            }
        }
        val actions = object : CanvasActions {
            override fun onPenSeen() {
                if (settings.penSeen) return
                graph.settings.update { it.copy(penSeen = true) }
                if (settings.fingerDraws == null) notices.show("The pen writes now. Fingers turn pages and zoom.")
            }

            override fun onOpenClip(ref: PageRef, clip: Clip) = onOpenClip(ref, clip, model.notesHidden)

            override fun onOpenMoment(ref: PageRef) = openMoment(ref)

            override fun onPageTapped() {
                if (!model.writing) chrome = !chrome
            }

            override fun onEndTapped() {
                if (practising) return
                addPage()
                model.startWriting()
            }
        }

        LaunchedEffect(model.writing, settings.drawWithFinger) {
            if (model.writing && settings.drawWithFinger && FINGER_HINT !in settings.hintsSeen) {
                // What a capture has to say comes first.
                notices.awaitSilence()
                notices.show("Draw with one finger. Two fingers move, zoom and turn pages.")
                graph.settings.update { it.copy(hintsSeen = it.hintsSeen + FINGER_HINT) }
            }
        }
        LaunchedEffect(model.editing == null, overview, renaming) { if (model.editing == null) focus.requestFocus() }

        // On a small phone the name of the lesson needs the room. Once the notes are hidden, the button says so.
        val hidesInMenu = width < HideInBar && !model.notesHidden
        val onHideNotes = { model.notesHidden = !model.notesHidden }
        val menuActions = PageMenuActions(
            onPaper = { paper -> model.currentPageId?.let { model.setPaper(it, paper) } },
            onAddPicture = { pickPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onTurn = { model.currentPageId?.let(model::turnPage) },
            // While practising, the copy would not be seen: it is not marked.
            onDuplicate = if (practising) null else ({ model.currentPageId?.let(model::duplicatePage) }),
            onDelete = {
                val undo = model.currentPageId?.let(model::deletePage)
                if (undo != null) notices.show("Page deleted", "Undo", onAction = undo)
            },
            onOverview = { overview = true },
            onOpenVideo = if (current != null && lesson?.source?.isKnown == true) ({ openMoment(current) }) else null,
            onHideNotes = if (hidesInMenu) onHideNotes else null,
            onCapture = if (practising || width >= CaptureInBar) null else lesson?.let { { onCapture(it.id) } },
            onShare = lesson?.let { { onShare(it.id) } },
            onFingerDraws = { on -> graph.settings.update { it.copy(fingerDraws = on) } },
        )
        val onPen: ((PenSettings) -> PenSettings) -> Unit = graph.settings::updatePen
        val title = if (practising) "Practice" else lesson?.title.orEmpty()
        val subtitle = if (practising) lesson?.title.orEmpty() else notebook?.name.orEmpty()

        // A page that is zoomed in runs under the bar, and up to the top when the bar is hidden.
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(focus)
                .focusable()
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || model.editing != null) return@onKeyEvent false
                    // Bluetooth pedals for sheet music send these keys.
                    val turns = when (event.key) {
                        Key.PageDown, Key.DirectionRight, Key.DirectionDown, Key.Spacebar -> 1
                        Key.PageUp, Key.DirectionLeft, Key.DirectionUp -> -1
                        else -> 0
                    }
                    when {
                        event.isCtrlPressed && event.key == Key.Z -> if (event.isShiftPressed) model.redo() else model.undo()
                        event.isCtrlPressed && event.key == Key.Y -> model.redo()
                        // Held down, it still turns only one page.
                        turns != 0 -> if (event.nativeKeyEvent.repeatCount == 0) turn(turns)
                        event.key == Key.Delete && model.selection != null -> model.deleteSelection()
                        else -> return@onKeyEvent false
                    }
                    true
                },
        ) {
            LessonCanvas(
                model, spreads, pager, viewport, settings, actions,
                Modifier.drawnToTheEdge(model.writing && settings.drawWithFinger),
            ) {
                AfterLastPage(viewport, spreads.lastOrNull()?.size ?: Size(842f, 595f), practising, empty = spreads.isEmpty())
            }

            val atEnd = pager.currentPage >= spreads.size
            val spreadSize = (spreads.getOrNull(pager.currentPage) ?: spreads.lastOrNull())?.size
            val base = spreadSize?.let { fit(it, area) }
            val number = pages.indexOfFirst { it.id == model.currentPageId } + 1
            val showsTabs = wide && !model.writing && width >= 700.dp
            if (!showsTabs && pages.isNotEmpty()) {
                val left = base?.origin?.x ?: area.left
                val pillWidth = with(density) { 52.dp.toPx() }
                Fade(
                    (chrome || model.writing) && !viewport.isZoomed,
                    modifier = if (wide) {
                        Modifier
                            .align(Alignment.TopStart)
                            .offset { IntOffset((left - pillWidth - 16.dp.toPx()).coerceAtLeast(8.dp.toPx()).roundToInt(), area.top.roundToInt()) }
                            .height(with(density) { area.height.toDp() })
                            // In a low window it is taller than the page. Its last button would be squeezed to nothing.
                            .wrapContentSize(Alignment.Center, unbounded = true)
                    } else {
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = bottomInset + if (toolsBelow) 72.dp else 12.dp)
                    },
                ) {
                    PagePill(
                        number = number.coerceAtLeast(1),
                        count = pages.size,
                        vertical = wide,
                        onPrevious = if (pager.currentPage > 0) ({ turn(-1) }) else null,
                        onNext = if (pager.currentPage < spreads.lastIndex) ({ turn(1) }) else null,
                        onOverview = {
                            model.finishText()
                            overview = true
                        },
                        paper = (current ?: pages.lastOrNull())?.page?.paper,
                        onAdd = if (model.writing && !practising) { before, paper ->
                            val beside = if (model.behindLast) pages.lastOrNull()?.id else model.currentPageId
                            model.addPage(after = beside, before = before && !model.behindLast, paper = paper)
                        } else null,
                    )
                }
            }
            if (showsTabs && base != null) {
                Fade(
                    chrome && !viewport.isZoomed,
                    modifier = Modifier.offset {
                        IntOffset((base.origin.x + spreadSize.width * base.scale).roundToInt(), (base.origin.y + 22.dp.toPx()).roundToInt())
                    },
                ) {
                    IndexTabs(
                        numbers = spreads.map { spread -> pages.indexOfFirst { it.id == spread.key } + 1 },
                        current = pager.currentPage,
                        flagged = spreads.indices.filterTo(HashSet()) { i -> spreads[i].pages.any { it.ref.page.flagged } },
                        cover = (notebook?.cover ?: Cover.Slate).color,
                        height = with(density) { (spreadSize.height * base.scale).toDp() } - 44.dp,
                        onOpen = { i -> model.show(spreads[i].pages.first().ref.id) },
                        onOverview = { overview = true },
                    )
                }
            }
            // The notebook reads on like a book.
            val next = remember(library, lesson?.id) {
                if (lesson == null || practising) null
                else library.lessonsIn(lesson.notebookId).let { all -> all.getOrNull(all.indexOfFirst { it.id == lesson.id } + 1) }
            }
            if (next != null) {
                Fade(
                    atEnd && !model.writing && !pager.isScrollInProgress,
                    modifier = Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (area.center.y + 62.dp.toPx()).roundToInt()) },
                ) {
                    SbButton("Next: ${next.title}", { onOpenLesson(next.id, next.pages.firstOrNull()?.id) }, Modifier.widthIn(max = 360.dp))
                }
            }
            if (toolsBelow) {
                ToolGroup(
                    model, settings.pen, onPen,
                    compact = true,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 10.dp),
                )
            }
            Box(Modifier.height(BarHeight)) {
                // The page below is neither seen nor written on here.
                val cover = Modifier.background(colors.desk).pointerInput(Unit) { }
                if (model.writing) Box(cover) {
                    WriteBar(
                        model, title, subtitle, width, settings.pen, onPen,
                        onBack = {
                            model.finishText()
                            onBack()
                        },
                        onTitle = if (practising) null else ({ renaming = true }),
                        onDone = ::done,
                    ) { close -> PageMenu(current?.page, settings.drawWithFinger, writing = true, menuActions, close) }
                } else {
                    Fade(chrome) {
                        Box(cover) {
                            ReadBar(
                                title, subtitle, width, current?.page, pages.isNotEmpty(), model.notesHidden,
                                onBack = onBack,
                                onTitle = if (practising) null else ({ renaming = true }),
                                onOpenMoment = { current?.let(openMoment) },
                                onFlag = { current?.let { model.toggleFlag(it.id) } },
                                onHideNotes = if (hidesInMenu) null else onHideNotes,
                                onCapture = if (practising || width < CaptureInBar) null else lesson?.let { { onCapture(it.id) } },
                                onWrite = model::startWriting,
                            ) { close -> PageMenu(current?.page, settings.drawWithFinger, writing = false, menuActions, close) }
                        }
                    }
                }
            }
        }
    }

    Fade(overview) {
        BackHandler { overview = false }
        PagesOverview(
            title = if (practising) "Marked for practice" else lesson?.title.orEmpty(),
            pages = pages,
            currentPageId = model.currentPageId,
            canReorder = !practising,
            onOpen = {
                model.show(it)
                overview = false
            },
            onMove = model::movePage,
            onClose = { overview = false },
        )
    }

    if (renaming && lesson != null) {
        RenameDialog("Lesson name", lesson.title, onDismiss = { renaming = false }) { name ->
            graph.notes.updateLesson(lesson.id, Touch.Details) { it.copy(title = name) }
            renaming = false
        }
    }
}

private const val FINGER_HINT = "finger"
private const val VIDEO_HINT = "find video"
private val HideInBar = 400.dp
private val CaptureInBar = 600.dp

@Composable
fun RenameDialog(title: String, name: String, confirm: String = "Save", onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    val save = { if (text.isNotBlank()) onSave(text.trim()) }
    SbDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            SbButton("Cancel", onDismiss, kind = ButtonKind.Quiet)
            SbButton(confirm, save, enabled = text.isNotBlank())
        },
    ) {
        SbTextField(text, { text = it }, focusAtStart = true, onDone = save)
    }
}

/** Where the next page will be. */
@Composable
private fun AfterLastPage(viewport: Viewport, size: Size, practising: Boolean, empty: Boolean) {
    val density = LocalDensity.current
    val colors = Theme.colors
    val placement = fit(size, viewport.area)
    Box(
        Modifier
            .fillMaxSize()
            .wrapContentSize(Alignment.TopStart)
            .offset { IntOffset(placement.origin.x.roundToInt(), placement.origin.y.roundToInt()) }
            .size(with(density) { (size * placement.scale).toDpSize() })
            .drawBehind {
                if (practising) return@drawBehind
                drawRoundRect(
                    colors.inkFaint,
                    topLeft = Offset(1f, 1f),
                    size = Size(this.size.width - 2f, this.size.height - 2f),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 7.dp.toPx()))),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (practising) {
                Icon(Icons.Check, null, tint = colors.inkSoft)
                Text(if (empty) "No page is marked for practice" else "That was the last marked page", style = Type.name, color = colors.inkSoft)
            } else {
                Icon(Icons.Plus, null, tint = colors.inkSoft)
                Text("Tap to add a page", style = Type.name, color = colors.inkSoft)
            }
        }
    }
}
