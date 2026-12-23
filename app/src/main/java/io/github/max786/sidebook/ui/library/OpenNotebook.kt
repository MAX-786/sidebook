package io.github.max786.sidebook.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.capture.Access
import io.github.max786.sidebook.capture.CaptureTarget
import io.github.max786.sidebook.data.Hit
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.data.lessonsToContinue
import io.github.max786.sidebook.data.oneLesson
import io.github.max786.sidebook.data.placeOf
import io.github.max786.sidebook.data.search
import io.github.max786.sidebook.data.sectionForNew
import io.github.max786.sidebook.data.shortenedInWords
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuDivider
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbChip
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.SbTextField
import io.github.max786.sidebook.ui.kit.TwoButtons
import io.github.max786.sidebook.ui.kit.countOf
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.isActive

/** What the open notebook shows, from top to bottom. */
private sealed interface Entry {
    val key: String

    /** Goes across all columns. */
    val isWide: Boolean get() = true

    data object Top : Entry {
        override val key = "top"
    }

    data object HowTo : Entry {
        override val key = "how to"
    }

    data object Shortcuts : Entry {
        override val key = "shortcuts"
    }

    data class Heading(val section: Section, val lessons: List<Lesson>) : Entry {
        override val key = "heading ${section.id}"
    }

    data class NothingIn(val section: Section) : Entry {
        override val key = "nothing in ${section.id}"
    }

    data class OfLesson(val lesson: Lesson) : Entry {
        override val key = lesson.id
        override val isWide get() = false
    }
}

@Composable
internal fun OpenNotebook(
    library: Library,
    notebook: Notebook,
    grid: LazyGridState,
    side: Dp,
    /** The notebooks are tabs in a row above this one, not a column beside it. */
    tabsAbove: Boolean,
    query: String?,
    onQuery: (String?) -> Unit,
    capturing: Boolean,
    drag: LessonDrag,
    choice: Choice?,
    onChoice: (Choice?) -> Unit,
    menuOf: String?,
    onMenu: (String?) -> Unit,
    /** The section or lesson to scroll to, once. */
    goTo: String?,
    onGone: () -> Unit,
    onDelete: () -> Unit,
    actions: LibraryActions,
    lessonActions: LessonActions,
    sectionActions: SectionActions,
    onDialog: (LibraryDialog) -> Unit,
) {
    val groups = remember(library, notebook.id) { library.groupsIn(notebook.id) }
    val lessons = remember(groups) { groups.flatMap { it.lessons } }
    val entries = remember(groups) {
        buildList {
            add(Entry.Top)
            add(Entry.Shortcuts)
            for (group in groups) {
                val section = group.section
                if (section != null) {
                    add(Entry.Heading(section, group.lessons))
                    if (section.folded) continue
                    if (group.lessons.isEmpty()) add(Entry.NothingIn(section))
                }
                group.lessons.forEach { add(Entry.OfLesson(it)) }
            }
            if (lessons.isEmpty()) add(Entry.HowTo)
        }
    }
    // An empty notebook has nothing that a lesson could be put beside, so it can be let go anywhere on its pages.
    val anywhere = if (lessons.isEmpty() && notebook.sections.isEmpty()) Modifier.dropPlace(drag, Drop.Into(notebook.id, null)) else Modifier
    BoxWithConstraints(anywhere.fillMaxSize().onGloballyPositioned { drag.area = it.boundsInRoot() }) {
        val roomy = maxWidth >= 640.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = when {
            maxWidth >= 860.dp -> 3
            maxWidth >= 500.dp -> 2
            maxWidth >= 380.dp && lessons.size > 3 -> 2
            else -> 1
        }
        val isNarrow = columns > 1 && maxWidth < 500.dp
        SideEffect { drag.stacked = columns == 1 }
        // The last results of a search can be scrolled up from behind the keyboard.
        val padding = WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)
            .add(WindowInsets(side, if (roomy) 26.dp else 18.dp, side, if (choice == null) 40.dp else 110.dp))
            .asPaddingValues()
        // A list of its own for each, so nothing moves from one notebook over to the next.
        key(grid) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = grid,
                contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (query != null) {
                    item(key = "search", span = { GridItemSpan(maxLineSpan) }) { SearchField(query, onQuery) }
                    val hits = library.search(query)
                    if (hits.isEmpty() && query.isNotBlank()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) { NothingFound(query) }
                    val sections = hits.filterIsInstance<Hit.OfSection>()
                    if (sections.isNotEmpty()) {
                        item(key = "sections", span = { GridItemSpan(maxLineSpan) }) {
                            Chips(side.takeIf { tabsAbove }) {
                                for ((of, section) in sections) {
                                    SbChip("${section.name} in ${of.name}", { sectionActions.onOpen(of.id, section) }, Modifier.widthIn(max = 360.dp), icon = Icons.Forward)
                                }
                            }
                        }
                    }
                    items(hits.filterIsInstance<Hit.InTitle>(), key = { it.lesson.id }) { hit ->
                        LessonCard(
                            hit.lesson, lessonActions, menuOf == hit.lesson.id, { onMenu(if (it) hit.lesson.id else null) },
                            onOpen = { actions.onOpenLesson(hit.lesson.id, null, false) },
                            detail = library.placeOf(hit.lesson),
                        )
                    }
                    items(hits.filterIsInstance<Hit.OnPage>(), key = { it.page.id }) { hit ->
                        PageHit(hit, onOpen = { actions.onOpenLesson(hit.lesson.id, hit.page.id, false) })
                    }
                } else {
                    items(entries, key = { it.key }, span = { GridItemSpan(if (it.isWide) maxLineSpan else 1) }, contentType = { it::class }) { entry ->
                        when (entry) {
                            Entry.Top -> Header(
                                library, notebook, lessons, roomy, tabsAbove, capturing,
                                onSearch = { onQuery("") }, onDelete, actions, onChoice, onDialog,
                            )
                            Entry.HowTo -> HowItWorks(Modifier.animateItem())
                            Entry.Shortcuts -> Shortcuts(library, notebook, lessons, side.takeIf { tabsAbove }, actions, onDialog, Modifier.animateItem())
                            is Entry.Heading -> SectionHeading(
                                entry.section,
                                entry.lessons,
                                isFirst = entry.section == notebook.sections.first(),
                                isLast = entry.section == notebook.sections.last(),
                                isTarget = drag.target == Drop.Into(notebook.id, entry.section.id),
                                sectionActions,
                                Modifier.animateItem().dropPlace(drag, Drop.Into(notebook.id, entry.section.id)),
                            )
                            is Entry.NothingIn -> EmptySection(
                                entry.section,
                                canChoose = lessons.isNotEmpty(),
                                isNext = entry.section == notebook.sectionForNew(),
                                isTarget = drag.target == Drop.Into(notebook.id, entry.section.id),
                                sectionActions,
                                Modifier.animateItem().dropPlace(drag, Drop.Into(notebook.id, entry.section.id)),
                            )
                            is Entry.OfLesson -> {
                                val lesson = entry.lesson
                                LessonCard(
                                    lesson, lessonActions, menuOf == lesson.id, { onMenu(if (it) lesson.id else null) },
                                    onOpen = { if (choice == null) actions.onOpenLesson(lesson.id, null, false) else onChoice(choice.toggle(lesson.id)) },
                                    chosen = choice?.let { lesson.id in it.lessonIds },
                                    detail = sizeAndDay(lesson, isNarrow),
                                    modifier = Modifier.animateItem().liftable(drag, lesson.id),
                                )
                            }
                        }
                    }
                }
            }
            ScrollAtEdges(drag, grid)
            LaunchedEffect(goTo, entries) {
                if (goTo == null || query != null) return@LaunchedEffect
                val index = entries.indexOfFirst { if (it is Entry.Heading) it.section.id == goTo else it.key == goTo }
                val section = notebook.section(library.lesson(goTo)?.sectionId ?: goTo)
                when {
                    // The list is about to change, and this runs again.
                    section?.folded == true -> sectionActions.onFold(section)
                    index < 0 -> return@LaunchedEffect
                    else -> try {
                        grid.animateScrollToItem(index)
                    } finally {
                        // A finger that stops the list has the last word. When only the list has changed, this starts again.
                        if (isActive) onGone()
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String?) -> Unit) {
    SbTextField(
        query,
        onQuery,
        Modifier.fillMaxWidth(),
        placeholder = "Search lessons, sections and typed notes",
        icon = Icons.Search,
        focusAtStart = query.isEmpty(),
        imeAction = ImeAction.Search,
        trailing = { SbIconButton(Icons.Close, "Close search", { onQuery(null) }) },
    )
}

@Composable
private fun NothingFound(query: String) {
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Nothing found for \"${query.trim()}\"", style = Type.name)
        Text("Search looks at the names of lessons and sections, and at typed text. It cannot read handwriting.", style = Type.bodySoft, color = Theme.colors.inkSoft)
    }
}

/** The quickest ways on from here. */
@Composable
private fun Shortcuts(
    library: Library,
    notebook: Notebook,
    lessons: List<Lesson>,
    margin: Dp?,
    actions: LibraryActions,
    onDialog: (LibraryDialog) -> Unit,
    modifier: Modifier = Modifier,
) {
    val last = remember(lessons) { lessons.filter { it.pages.isNotEmpty() }.maxByOrNull { it.usedAt }?.takeIf { lessons.size > 1 } }
    val flagged = remember(lessons) { lessons.sumOf { lesson -> lesson.pages.count { it.flagged } } }
    val settings by LocalContext.current.graph.settings.state.collectAsStateWithLifecycle()
    val one = settings.oneLesson(library)
    Chips(margin, modifier) {
        // Large letters need more room before the first letters of a name can be read.
        val longest = (if (margin == null) 360.dp else 250.dp) * LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (one != null) {
            // What was set once is easily forgotten, and it decides where the notes end up.
            val name = one.lesson?.title ?: "a new lesson"
            SbChip("Captures go to $name", { onDialog(LibraryDialog.CapturePlace) }, Modifier.widthIn(max = longest), icon = Icons.Capture)
        }
        if (last != null) {
            SbChip("Continue ${last.title}", { actions.onOpenLesson(last.id, null, false) }, Modifier.widthIn(max = longest), icon = Icons.Forward)
        }
        if (flagged > 0) SbChip("Practise ${countOf(flagged, "marked page")}", { actions.onPractice(notebook.id, null) }, icon = Icons.FlagOn)
        SbChip("New section", { onDialog(LibraryDialog.NewSection(notebook.id)) }, icon = Icons.Plus)
    }
}

/** With a [margin], as on a phone, they are one row, which scrolls across it to the edges of the screen. */
@Composable
private fun Chips(margin: Dp?, modifier: Modifier = Modifier, chips: @Composable () -> Unit) {
    val gap = Arrangement.spacedBy(9.dp)
    if (margin == null) {
        FlowRow(modifier.fillMaxWidth(), horizontalArrangement = gap, verticalArrangement = gap) { chips() }
    } else {
        Row(modifier.outTo(margin).horizontalScroll(rememberScrollState()).padding(horizontal = margin), horizontalArrangement = gap) { chips() }
    }
}

/** Wider than its place, by [margin] on both sides. */
private fun Modifier.outTo(margin: Dp) = layout { measurable, constraints ->
    val extra = margin.roundToPx()
    val content = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
    layout(constraints.maxWidth, content.height) { content.place(-extra, 0) }
}

@Composable
private fun Header(
    library: Library,
    notebook: Notebook,
    lessons: List<Lesson>,
    roomy: Boolean,
    tabsAbove: Boolean,
    capturing: Boolean,
    onSearch: () -> Unit,
    onDelete: () -> Unit,
    actions: LibraryActions,
    onChoice: (Choice) -> Unit,
    onDialog: (LibraryDialog) -> Unit,
) {
    val context = LocalContext.current
    val notes = context.graph.notes
    var menu by remember { mutableStateOf(false) }
    val section = notebook.sectionForNew()

    @Composable
    fun IconButtons() {
        SbIconButton(Icons.Search, "Search", onSearch)
        Box {
            SbIconButton(Icons.More, "More for ${notebook.name}", { menu = true })
            Popover(menu, onDismiss = { menu = false }) {
                fun then(action: () -> Unit): () -> Unit = {
                    menu = false
                    action()
                }
                val index = library.notebooks.indexOf(notebook)
                MenuItem("Name and cover", then { onDialog(LibraryDialog.EditNotebook(notebook)) }, icon = Icons.Notebook)
                if (lessons.isNotEmpty()) MenuItem("Choose lessons", then { onChoice(Choice(notebook.id)) }, icon = Icons.Check)
                if (index > 0) {
                    val text = if (tabsAbove) "Move left" else "Move up"
                    MenuItem(text, then { notes.moveNotebook(notebook.id, index - 1) }, icon = if (tabsAbove) Icons.Back else Icons.Up)
                }
                if (index < library.notebooks.lastIndex) {
                    val text = if (tabsAbove) "Move right" else "Move down"
                    MenuItem(text, then { notes.moveNotebook(notebook.id, index + 1) }, icon = if (tabsAbove) Icons.Forward else Icons.Down)
                }
                if (lessons.isNotEmpty()) {
                    MenuItem("Share, print or save", then { actions.onShare(notebook.name, lessons.map { it.id }) }, icon = Icons.Share)
                }
                MenuDivider()
                MenuItem("Delete notebook", then(onDelete), icon = Icons.Trash)
            }
        }
    }

    @Composable
    fun Buttons() {
        // Without its icon, both buttons fit beside each other on a small phone.
        SbButton("New lesson", { onDialog(LibraryDialog.NewLesson(notebook.id, section?.id)) }, kind = ButtonKind.Quiet, icon = Icons.Plus.takeUnless { tabsAbove })
        if (capturing) {
            SbButton("Stop capturing", actions.onStopCapture, kind = ButtonKind.Quiet, icon = Icons.Stop)
        } else {
            val settings by context.graph.settings.state.collectAsStateWithLifecycle()
            val begun = remember(library, notebook.id, settings.captureLessonId) { library.lessonsToContinue(notebook.id, settings.captureLessonId) }
            val one = settings.oneLesson(library)
            val kept = one?.lesson
            var asks by remember { mutableStateOf(false) }
            fun start(target: CaptureTarget) {
                asks = false
                actions.onStartCapture(target)
            }
            val another = CaptureTarget.NewLesson(notebook.id, section?.id, isChosen = true)
            val begin = {
                when {
                    // That everything goes to another notebook may be forgotten by now.
                    kept != null -> if (kept.notebookId == notebook.id) start(CaptureTarget.Into(kept.id, isChosen = true)) else asks = true
                    one != null -> start(another)
                    // With the name of the video, its lesson is found without a question.
                    begun.isEmpty() || Access.canFindVideo(context) -> start(another.copy(isChosen = false))
                    else -> asks = true
                }
            }
            Box(propagateMinConstraints = true) {
                SbButton("Start capturing", begin, kind = ButtonKind.Capture, icon = Icons.Capture)
                Popover(asks, onDismiss = { asks = false }) {
                    if (kept != null) {
                        MenuItem(
                            "Continue ${kept.title.shortenedInWords(48)}",
                            { start(CaptureTarget.Into(kept.id, isChosen = true)) },
                            icon = Icons.Capture,
                            detail = library.placeOf(kept),
                        )
                    }
                    for (lesson in begun) {
                        MenuItem(
                            "Continue ${lesson.title.shortenedInWords(48)}",
                            { start(CaptureTarget.Into(lesson.id, isChosen = true)) },
                            icon = Icons.Capture,
                            detail = listOfNotNull(notebook.section(lesson.sectionId)?.name, countOf(lesson.pages.size, "page")).joinToString(", "),
                        )
                    }
                    MenuItem("New lesson", { start(another) }, icon = Icons.Plus, detail = "For another video")
                    if (one == null) {
                        MenuDivider()
                        MenuItem(
                            "One lesson for several videos",
                            {
                                asks = false
                                onDialog(LibraryDialog.CapturePlace)
                            },
                            icon = Icons.Combine,
                            detail = "Choose where everything goes",
                        )
                    }
                }
            }
        }
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    notebook.name,
                    style = if (roomy) Type.display else Type.displaySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    if (lessons.isEmpty()) "No lessons yet" else {
                        val pages = lessons.sumOf { it.pages.size }
                        countOf(lessons.size, "lesson") + if (pages > 0) ", ${countOf(pages, "page")}" else ""
                    },
                    style = Type.bodySoft,
                    color = Theme.colors.inkSoft,
                )
            }
            IconButtons()
            if (roomy) Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) { Buttons() }
        }
        if (!roomy) TwoButtons(Modifier.padding(top = 16.dp)) { Buttons() }
    }
}

/** What to do with the chosen lessons. */
@Composable
internal fun ChoiceBar(
    choice: Choice,
    onClose: () -> Unit,
    onMove: () -> Unit,
    onBring: (Section) -> Unit,
    onCombine: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    /** Of the window. A small phone has no room for every word. */
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = Theme.colors
    val isNarrow = width < 440.dp
    val count = choice.lessonIds.size
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier
            .shadow(16.dp, shape)
            .background(colors.sheet, shape)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SbIconButton(Icons.Close, "Stop choosing", onClose)
        Text(
            when {
                choice.into != null -> "Choose lessons for ${choice.into.name}"
                count == 0 -> "Choose lessons"
                isNarrow -> "$count"
                else -> "$count chosen"
            },
            style = Type.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).padding(start = 4.dp, end = 8.dp)
                .widthIn(min = if (isNarrow && choice.into == null) 24.dp else 116.dp),
        )
        if (choice.into != null) {
            SbButton(if (count == 0) "Bring here" else "Bring $count here", { onBring(choice.into) }, enabled = count > 0)
        } else {
            if (width >= 600.dp) SbButton("Combine", onCombine, Modifier.padding(end = 6.dp), ButtonKind.Quiet, Icons.Combine, enabled = count > 1)
            // On a phone the words need its place, as long as there is nothing to combine.
            else if (!isNarrow || count > 1) SbIconButton(Icons.Combine, "Combine into one lesson", onCombine, enabled = count > 1)
            SbIconButton(Icons.Share, "Share, print or save", onShare, enabled = count > 0)
            SbIconButton(Icons.Trash, "Delete", onDelete, enabled = count > 0)
            SbButton("Move", onMove, Modifier.padding(start = 6.dp), enabled = count > 0)
        }
    }
}
