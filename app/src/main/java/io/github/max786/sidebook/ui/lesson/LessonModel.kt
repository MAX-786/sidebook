package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Element
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.PAGE_LAYER
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ink.bounds
import io.github.max786.sidebook.ink.erasePart
import io.github.max786.sidebook.ink.isInside
import io.github.max786.sidebook.ink.isTouchedAt
import io.github.max786.sidebook.ink.isTouchedBy
import io.github.max786.sidebook.ink.rect
import io.github.max786.sidebook.ink.surrounds
import io.github.max786.sidebook.ui.canvas.Viewport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

enum class Tool { Pen, Highlighter, Eraser, Text, Select }

/** Which pages are open: a whole lesson, or the pages of a notebook marked for practice. */
sealed interface PageSource {
    data class OfLesson(val lessonId: String) : PageSource

    data class Practice(val notebookId: String, val sectionId: String? = null) : PageSource
}

/** What the select tool has picked, and how far it has been moved or resized so far. */
@Immutable
data class Selection(
    val pageId: String,
    val strokes: Set<InkStroke>,
    val elementIds: Set<String>,
    val bounds: Rect,
    val scale: Float = 1f,
    val shift: Offset = Offset.Zero,
) {
    /** Bounds with the pending move and resize applied. */
    val shown: Rect
        get() = Rect(
            bounds.left + shift.x,
            bounds.top + shift.y,
            bounds.left + shift.x + bounds.width * scale,
            bounds.top + shift.y + bounds.height * scale,
        )
}

/** Text being typed. */
@Immutable
data class TextEdit(val pageId: String, val box: TextBox, val field: TextFieldState) {
    /** With the words typed so far. */
    val now: TextBox get() = box.copy(text = this.field.text.toString())
}

/**
 * The open pages and everything done to them. Ink is kept here while pages are open. Every change goes to
 * the repository at once, only text waits until typing pauses or ends: see [saveText] and [finishText].
 */
@Stable
class LessonModel(
    private val notes: NotesRepository,
    private val settings: () -> Settings,
    /** Goes on when the screen closes, so that no ink is lost that still waits for its page to be read. */
    private val appScope: CoroutineScope,
    /** How much room the words of a text take once it is broken into lines. */
    private val sizeOf: (box: TextBox, ruled: Boolean) -> Size,
    val source: PageSource,
    openAt: String?,
    startWriting: Boolean,
) : ViewModel() {
    private val ink = HashMap<String, MutableState<List<InkStroke>?>>()
    private val undone = mutableStateListOf<Step>()
    private val done = mutableStateListOf<Step>()
    private var gestureStart: Pair<String, Content>? = null

    /** What the page held when typing began. */
    private var beforeTyping: List<Element> = emptyList()

    /** The clips of the pages that were changed here, each as it was last seen, even when it is on no page now. */
    private val clips = HashMap<String, Clip>()

    var tool by mutableStateOf(Tool.Pen)
        private set
    var writing by mutableStateOf(startWriting)
        private set

    /** Hides ink and typed text, to test what one still remembers. */
    var notesHidden by mutableStateOf(false)
    var selection by mutableStateOf<Selection?>(null)
        private set
    var editing by mutableStateOf<TextEdit?>(null)
        private set

    /** What to practise. A page whose mark is removed stays until this is closed, so that it can be marked again. */
    private val marked: Set<String> = when (source) {
        is PageSource.OfLesson -> emptySet()
        is PageSource.Practice -> toPractise(notes.library.value, source).filter { it.page.flagged }.mapTo(HashSet()) { it.id }
    }

    /** The open page, or the one that is being turned to. This and [behindLast] decide what the screen shows. */
    var currentPageId by mutableStateOf(startAt(openAt))
        private set

    /** True when the finger went on past the last page, to where a page can be added. */
    var behindLast by mutableStateOf(false)
        private set

    /** Goes up when the screen has to go to [currentPageId] by itself, because it was not a finger that turned the page. */
    var jumps by mutableIntStateOf(0)
        private set

    /** True when that is only necessary as long as the page cannot be seen. */
    var jumpsToSee = false
        private set

    /** What there is to see on that page. Null when it is all of it. */
    var partToSee: Rect? = null
        private set

    /** Where the pages are on the screen. Kept here for the way back from a clip. */
    var viewport: Viewport? = null

    val canUndo: Boolean get() = done.any(::canTakeBack)
    val canRedo: Boolean get() = undone.any(::canRepeat)

    // What is open

    fun pages(library: Library): List<PageRef> = when (source) {
        is PageSource.OfLesson -> library.lesson(source.lessonId)?.let { lesson ->
            lesson.pages.map { PageRef(lesson.id, it) }
        }.orEmpty()
        is PageSource.Practice -> toPractise(library, source).filter { it.page.flagged || it.id in marked }
    }

    private fun toPractise(library: Library, source: PageSource.Practice): List<PageRef> = library.lessonsIn(source.notebookId)
        .filter { source.sectionId == null || it.sectionId == source.sectionId }
        .flatMap { lesson -> lesson.pages.map { PageRef(lesson.id, it) } }

    /** The page asked for, else the one that was open last, else the first. */
    private fun startAt(pageId: String?): String? {
        val pages = pages(notes.library.value)
        return listOf(pageId, lessonOf(null)?.lastPageId).firstOrNull { id -> id != null && pages.any { it.id == id } }
            ?: pages.firstOrNull()?.id
    }

    fun lessonOf(pageId: String?): Lesson? {
        val library = notes.library.value
        if (source is PageSource.OfLesson) return library.lesson(source.lessonId)
        return library.lessons.firstOrNull { lesson -> lesson.pages.any { it.id == pageId } }
    }

    private fun find(pageId: String): PageRef? {
        val lesson = lessonOf(pageId) ?: return null
        return lesson.pages.firstOrNull { it.id == pageId }?.let { PageRef(lesson.id, it) }
    }

    /** Null while the ink is being read. */
    fun inkOf(pageId: String): List<InkStroke>? = inkState(pageId).value

    /** One for each page, so that a stroke on one page does not draw the ink of the others again. */
    private fun inkState(pageId: String): MutableState<List<InkStroke>?> = ink.getOrPut(pageId) { mutableStateOf(null) }

    suspend fun loadInk(ref: PageRef) {
        val state = inkState(ref.id)
        if (state.value != null) return
        val loaded = notes.ink(ref.lessonId, ref.id)[PAGE_LAYER].orEmpty()
        // Somebody else may have read it in the meantime, and more been written since.
        if (state.value != null) return
        // Drawing the page made this state a moment ago. Compose keeps quiet about changes to what is as new as
        // that, and the page would go on being shown without its ink.
        Snapshot.notifyObjectsInitialized()
        state.value = loaded
    }

    /** From now on the page counts as used, so that a capture does not take its place. */
    fun use(pageId: String) {
        val ref = find(pageId) ?: return
        if (ref.page.isUntouched) notes.updatePage(ref.lessonId, pageId) { it }
    }

    /** Remembers the page, to go on there next time. */
    fun opened(pageId: String) {
        val lesson = lessonOf(pageId) ?: return
        notes.updateLesson(lesson.id, Touch.Nothing) {
            it.copy(lastPageId = pageId, openedAt = System.currentTimeMillis())
        }
    }

    /** Of pages that can be seen together, the one touched last is the current one. Typing goes on. */
    fun touched(pageId: String) {
        currentPageId = pageId
    }

    /** Goes to a page, or a [part] of it. The screen follows, or only when that is not [toSee] there already. */
    fun show(pageId: String, toSee: Boolean = false, part: Rect? = null) {
        turnedTo(pageId)
        jumpsToSee = toSee
        partToSee = part
        jumps++
    }

    /** A finger turns to this page, or past the last one. */
    fun turnedTo(pageId: String?) {
        behindLast = pageId == null
        if (pageId == currentPageId) return
        finishText()
        selection = null
        if (pageId != null) currentPageId = pageId
    }

    // Tools

    fun pick(tool: Tool) {
        finishText()
        if (tool != Tool.Select) selection = null
        this.tool = tool
        notesHidden = false
    }

    fun startWriting() {
        writing = true
        notesHidden = false
    }

    fun stopWriting() {
        finishText()
        selection = null
        writing = false
    }

    // Ink

    fun addStrokes(pageId: String, strokes: List<InkStroke>) {
        if (strokes.isEmpty()) return
        val add = { edit(pageId) { it.copy(ink = it.ink.orEmpty() + strokes) } }
        if (inkOf(pageId) != null) return add()
        // The page's ink is still being read. Never write a file that lacks it.
        appScope.launch {
            loadInk(find(pageId) ?: return@launch)
            add()
        }
    }

    /** Several small changes that undo as one, such as one sweep of the eraser. */
    fun beginGesture(pageId: String) {
        val ref = find(pageId) ?: return
        // Nothing can be erased while the ink is still being read.
        if (inkOf(pageId) != null) gestureStart = pageId to contentOf(ref.page)
    }

    fun erase(pageId: String, from: Offset, to: Offset, radius: Float, whole: Boolean) {
        if (gestureStart?.first != pageId) return
        val before = inkOf(pageId) ?: return
        val after = if (whole) {
            before.filterNot { it.isTouchedBy(from, to, radius) }
        } else {
            before.flatMap { it.erasePart(from, to, radius) }
        }
        if (after.size != before.size || after.indices.any { after[it] !== before[it] }) inkState(pageId).value = after
    }

    /** The finger was only the first of two, or the hand that holds the pen. */
    fun cancelGesture() {
        val (pageId, before) = gestureStart ?: return
        gestureStart = null
        inkState(pageId).value = before.ink
    }

    fun endGesture() {
        val (pageId, before) = gestureStart ?: return
        gestureStart = null
        val ref = find(pageId) ?: return
        val after = contentOf(ref.page)
        if (after == before) return
        notes.saveInk(ref.lessonId, pageId, mapOf(PAGE_LAYER to after.ink.orEmpty()))
        notes.updatePage(ref.lessonId, pageId) { it }
        remember(Edit(pageId, before, after))
    }

    // Selecting

    fun selectInside(placed: PlacedPage, loop: List<Offset>, bounds: Rect) {
        val page = placed.ref.page
        val strokes = inkOf(page.id).orEmpty().filter { it.isInside(loop, bounds) }
        val elements = page.elements.filter { element ->
            val area = areaOf(element, page)
            // Notes around a picture often loop across it. Pictures are picked by surrounding them fully.
            if (element is TextBox) bounds.contains(area.center) && loop.surrounds(area.center.x, area.center.y)
            else bounds.contains(area.topLeft) && bounds.contains(area.bottomRight)
        }
        select(page, strokes, elements)
    }

    /** What can be seen of an element. The frame of a text goes on behind its words, for what is still to be typed. */
    private fun areaOf(element: Element, page: Page): Rect =
        if (element is TextBox) Rect(element.frame.rect.topLeft, sizeOf(element, page.paper == Paper.Ruled)) else element.frame.rect

    /** The text at [point] on a page. Small text also answers to a touch that lands a little beside it. */
    fun textAt(placed: PlacedPage, point: Offset): TextBox? {
        val page = find(placed.ref.id)?.page ?: return null
        return page.elements.filterIsInstance<TextBox>().lastOrNull { areaOf(it, page).isTouchedAt(point, around = 6f, behind = it.size) }
    }

    /** Selects what lies under a tap: typed text, ink, then pictures. */
    fun selectAt(placed: PlacedPage, point: Offset, reach: Float): Boolean {
        val page = placed.ref.page
        val text = textAt(placed, point)
        if (text != null) return select(page, emptyList(), listOf(text))
        val stroke = inkOf(page.id).orEmpty().lastOrNull { it.isTouchedBy(point, point, reach) }
        if (stroke != null) return select(page, listOf(stroke), emptyList())
        val picture = page.elements.lastOrNull { it !is TextBox && it.frame.contains(point.x, point.y) }
        if (picture != null) {
            // What was written on a picture moves with it.
            val frame = picture.frame
            val onIt = inkOf(page.id).orEmpty().filter { frame.contains(it.bounds.center.x, it.bounds.center.y) }
            return select(page, onIt, listOf(picture))
        }
        selection = null
        return false
    }

    private fun select(page: Page, strokes: List<InkStroke>, elements: List<Element>): Boolean {
        val rects = strokes.map { it.bounds } + elements.map { areaOf(it, page) }
        selection = if (rects.isEmpty()) null else Selection(
            pageId = page.id,
            strokes = strokes.toSet(),
            elementIds = elements.mapTo(HashSet()) { it.id },
            bounds = Rect(rects.minOf { it.left }, rects.minOf { it.top }, rects.maxOf { it.right }, rects.maxOf { it.bottom }),
        )
        return selection != null
    }

    fun clearSelection() {
        selection = null
    }

    fun dragSelection(scale: Float, shift: Offset) {
        selection = selection?.copy(scale = scale, shift = shift)
    }

    /** Puts the selection down where it was dragged to. */
    fun dropSelection() {
        val picked = selection ?: return
        if (picked.scale == 1f && picked.shift == Offset.Zero) return
        val page = find(picked.pageId)?.page ?: return
        val scale = picked.scale
        val back = PageGeometry.backOnPage(Rect(picked.bounds.topLeft + picked.shift, picked.bounds.size * scale), page)
        // Resizing keeps the top left corner in place.
        val dx = picked.bounds.left * (1 - scale) + picked.shift.x + back.x
        val dy = picked.bounds.top * (1 - scale) + picked.shift.y + back.y
        val moved = HashMap<InkStroke, InkStroke>()
        picked.strokes.forEach { moved[it] = it.transformed(scale, dx, dy) }
        val ruled = page.paper == Paper.Ruled
        val snaps = ruled && picked.strokes.isEmpty() && picked.elementIds.size == 1
        edit(picked.pageId) { content ->
            content.copy(
                elements = content.elements.map { element ->
                    if (element.id !in picked.elementIds) return@map element
                    val frame = Frame(
                        element.frame.x * scale + dx,
                        element.frame.y * scale + dy,
                        element.frame.width * scale,
                        element.frame.height * scale,
                    )
                    if (element !is TextBox) return@map element.withFrame(frame)
                    val box = element.copy(frame = frame, size = element.size * scale)
                    asTypedHere(fitText(if (snaps) onRule(box, page) else box, ruled), page)
                },
                ink = content.ink?.map { moved[it] ?: it },
            )
        }
        selectAgain(picked.copy(strokes = moved.values.toSet()))
    }

    /** Selects the same things after they changed, with their new bounds. */
    private fun selectAgain(picked: Selection) {
        val page = find(picked.pageId)?.page ?: return
        select(page, picked.strokes.toList(), page.elements.filter { it.id in picked.elementIds })
    }

    fun deleteSelection() {
        val picked = selection ?: return
        edit(picked.pageId) { content ->
            content.copy(
                elements = content.elements.filterNot { it.id in picked.elementIds },
                ink = content.ink?.filterNot { it in picked.strokes },
            )
        }
        selection = null
    }

    fun duplicateSelection() {
        val picked = selection ?: return
        val ref = find(picked.pageId) ?: return
        val strokes = inkOf(ref.id).orEmpty().filter { it in picked.strokes }.map { it.transformed(1f, 14f, 14f) }
        val originals = ref.page.elements.filter { it.id in picked.elementIds }
        val copies = originals.map { copyOf(it).withFrame(it.frame.offset(14f, 14f)) }
        viewModelScope.launch {
            copyInkOfClips(ref.lessonId, originals, copies)
            edit(ref.id) { it.copy(elements = it.elements + copies, ink = it.ink?.plus(strokes)) }
            select(ref.page, strokes, copies)
        }
    }

    /** Marks on a clip live in a file named after the clip, so a copied clip needs its own. */
    private suspend fun copyInkOfClips(lessonId: String, originals: List<Element>, copies: List<Element>) {
        originals.zip(copies).forEach { (from, to) ->
            if (from is Clip) notes.saveInk(lessonId, to.id, notes.ink(lessonId, from.id))
        }
    }

    fun recolorSelection(color: Int) {
        val picked = selection ?: return
        val changed = HashMap<InkStroke, InkStroke>()
        picked.strokes.forEach { changed[it] = it.recolored(color) }
        edit(picked.pageId) { content ->
            content.copy(
                elements = content.elements.map { if (it is TextBox && it.id in picked.elementIds) it.copy(color = color) else it },
                ink = content.ink?.map { changed[it] ?: it },
            )
        }
        selection = picked.copy(strokes = changed.values.toSet())
    }

    /** The picture, clip or text that is selected, if there is exactly one. */
    fun selectedElement(): Element? {
        val picked = selection ?: return null
        if (picked.elementIds.size != 1) return null
        return find(picked.pageId)?.page?.elements?.firstOrNull { it.id in picked.elementIds }
    }

    // Text

    /** Starts typing at [point], or in the text that is already there. */
    fun editTextAt(placed: PlacedPage, point: Offset) {
        val page = placed.ref.page
        val typed = editing?.box?.id
        finishText()
        val present = textAt(placed, point)
        // The first tap outside only ends typing.
        if (typed != null && (present == null || present.id == typed)) return
        if (present != null) return startTyping(page.id, present)
        val pen = settings().pen
        val ruled = page.paper == Paper.Ruled
        val lineHeight = PageGeometry.lineHeight(ruled, pen.textSize)
        val x = point.x.coerceIn(PageGeometry.MARGIN / 2, page.width - 80f)
        val top = if (ruled) PageGeometry.snapToRules(point.y, lineHeight, page)
        else (point.y - lineHeight / 2).coerceAtMost(page.height - lineHeight).coerceAtLeast(0f)
        val box = TextBox(
            id = newId(),
            frame = Frame(x, top, roomFor(page, x, point.y), lineHeight),
            text = "",
            size = pen.textSize,
            color = pen.color,
            hand = pen.textHand,
        )
        startTyping(page.id, box)
    }

    /** How long a line can get that begins at [x]. Beside a picture it stops at the margin, to the left of one at the picture. */
    private fun roomFor(page: Page, x: Float, y: Float): Float {
        val end = page.elements
            .filter { (it is Picture || it is Clip) && it.frame.x > x && y in it.frame.y..it.frame.bottom }
            .minOfOrNull { it.frame.x - 12f } ?: (page.width - PageGeometry.MARGIN)
        return (end - x).coerceAtLeast(80f)
    }

    /** After a text was moved, it can go on as far as one that is typed in its new place. If it fills its lines, it keeps them. */
    private fun asTypedHere(box: TextBox, page: Page): TextBox {
        val words = areaOf(box, page)
        if (words.width >= box.frame.width.roundToInt()) return box
        return box.copy(frame = box.frame.copy(width = max(words.width, roomFor(page, words.left, words.center.y))))
    }

    private fun startTyping(pageId: String, box: TextBox) {
        use(pageId)
        selection = null
        beforeTyping = find(pageId)?.page?.elements ?: return
        editing = TextEdit(pageId, box, TextFieldState(box.text))
    }

    /** Changes the look or the width of the text being typed. */
    fun styleText(change: (TextBox) -> TextBox) {
        editing = editing?.let { it.copy(box = change(it.box)) }
    }

    /** Moves the text being typed. */
    fun moveText(by: Offset) {
        val typed = editing ?: return
        val page = find(typed.pageId)?.page ?: return
        val back = PageGeometry.backOnPage(areaOf(typed.now, page).translate(by), page)
        editing = typed.copy(box = typed.box.copy(frame = typed.box.frame.offset(by.x + back.x, by.y + back.y)))
    }

    /** Lets go of the text being typed. On ruled paper it settles on a line. */
    fun dropText() {
        val typed = editing ?: return
        val page = find(typed.pageId)?.page ?: return
        editing = typed.copy(box = asTypedHere(if (page.paper == Paper.Ruled) onRule(typed.now, page) else typed.now, page))
    }

    private fun onRule(box: TextBox, page: Page): TextBox {
        val lineHeight = PageGeometry.lineHeight(true, box.size)
        val y = PageGeometry.snapToRules(box.frame.y + lineHeight - PageGeometry.RULE * 0.4f, lineHeight, page)
        return box.copy(frame = box.frame.copy(y = y))
    }

    fun editSelectedText() {
        val box = selectedElement() as? TextBox ?: return
        val pageId = selection?.pageId ?: return
        tool = Tool.Text
        startTyping(pageId, box)
    }

    /** Puts what was typed so far on the page, so that it is safe whatever happens to the app. Typing goes on. */
    fun saveText() {
        val typed = editing ?: return
        val ref = find(typed.pageId) ?: return
        val present = ref.page.elements
        val box = fitText(typed.now.let { it.copy(text = it.text.trimEnd()) }, ref.page.paper == Paper.Ruled)
        val elements = when {
            box.text.isBlank() -> present.filterNot { it.id == box.id }
            present.any { it.id == box.id } -> present.map { if (it.id == box.id) box else it }
            else -> present + box
        }
        if (elements != present) apply(ref, contentOf(ref.page).copy(elements = elements))
    }

    /** Ends typing. For Undo it is one step, however often the text was saved on the way. */
    fun finishText() {
        val typed = editing ?: return
        saveText()
        editing = null
        val after = contentOf(find(typed.pageId)?.page ?: return)
        val before = after.copy(elements = beforeTyping)
        if (after != before) remember(Edit(typed.pageId, before, after))
    }

    private fun fitText(box: TextBox, ruled: Boolean): TextBox = box.copy(frame = box.frame.copy(height = sizeOf(box, ruled).height))

    // Pages

    fun addPage(after: String?, before: Boolean = false, paper: Paper? = null): String? {
        val lesson = lessonOf(after) ?: return null
        val model = lesson.pages.firstOrNull { it.id == after } ?: lesson.pages.lastOrNull()
        val time = System.currentTimeMillis()
        val (width, height) = PageGeometry.emptyPage(settings().layout)
        val page = Page(
            id = newId(),
            width = model?.width ?: width,
            height = model?.height ?: height,
            paper = paper ?: model?.paper ?: settings().paper,
            // It is about the same video, but not about the same second.
            moment = model?.moment?.let { Moment(title = it.video, url = it.url, app = it.app) }?.takeIf { it.title != null || it.url != null },
            createdAt = time,
            editedAt = time,
        )
        inkState(page.id).value = emptyList()
        val index = lesson.pages.indexOfFirst { it.id == after }
        if (before && index == 0) {
            notes.updateLesson(lesson.id) { it.copy(pages = listOf(page) + it.pages) }
        } else {
            notes.addPage(lesson.id, page, if (before) lesson.pages.getOrNull(index - 1)?.id else after)
        }
        remember(PageStep(lesson.id, page, isDeletion = false, openBefore = currentPageId))
        show(page.id)
        return page.id
    }

    fun duplicatePage(pageId: String) {
        finishText()
        val ref = find(pageId) ?: return
        viewModelScope.launch {
            loadInk(ref)
            val strokes = inkOf(pageId).orEmpty()
            val time = System.currentTimeMillis()
            val copy = ref.page.copy(
                id = newId(),
                elements = ref.page.elements.map { copyOf(it) },
                flagged = false,
                createdAt = time,
                // When there is only ink on a page, nothing but these times tells that it was used.
                editedAt = if (strokes.isEmpty()) time else time + 1,
            )
            copyInkOfClips(ref.lessonId, ref.page.elements, copy.elements)
            inkState(copy.id).value = strokes
            notes.addPage(ref.lessonId, copy, pageId)
            notes.saveInk(ref.lessonId, copy.id, mapOf(PAGE_LAYER to strokes))
            remember(PageStep(ref.lessonId, copy, isDeletion = false, openBefore = pageId))
            show(copy.id)
        }
    }

    /** Removes a page and returns a function that brings it back. */
    fun deletePage(pageId: String): (() -> Unit)? {
        // First of all, so that the text comes back with the page.
        finishText()
        val ref = find(pageId) ?: return null
        val step = PageStep(ref.lessonId, ref.page, isDeletion = true)
        remember(step)
        takeOut(step)
        // Undo may have brought it back already.
        return { if (done.remove(step)) putBack(step) }
    }

    private fun takeOut(step: PageStep) {
        val pages = notes.lesson(step.lessonId)?.pages ?: return
        val index = pages.indexOfFirst { it.id == step.page.id }
        val page = pages.getOrNull(index) ?: return
        step.page = page
        step.index = index
        val next = pages.firstOrNull { it.id == step.openBefore } ?: pages.getOrNull(index + 1) ?: pages.getOrNull(index - 1)
        selection = null
        if (next != null) show(next.id) else currentPageId = null
        // An empty page is not worth keeping.
        notes.deletePage(step.lessonId, page.id, keep = page.elements.isNotEmpty() || inkOf(page.id)?.isEmpty() != true)
    }

    private fun putBack(step: PageStep) {
        notes.restorePage(step.lessonId, step.page, step.index)
        show(step.page.id)
    }

    fun movePage(pageId: String, toIndex: Int) {
        val lesson = lessonOf(pageId) ?: return
        notes.updateLesson(lesson.id) { current ->
            val page = current.pages.firstOrNull { it.id == pageId } ?: return@updateLesson current
            val rest = current.pages - page
            val index = toIndex.coerceIn(0, rest.size)
            current.copy(pages = rest.take(index) + page + rest.drop(index))
        }
    }

    fun toggleFlag(pageId: String) {
        val ref = find(pageId) ?: return
        notes.updateLesson(ref.lessonId, Touch.Details) { lesson ->
            lesson.copy(pages = lesson.pages.map { if (it.id == pageId) it.copy(flagged = !it.flagged) else it })
        }
    }

    fun setPaper(pageId: String, paper: Paper) {
        finishText()
        val page = find(pageId)?.page ?: return
        if (paper == page.paper) return
        val ruled = paper == Paper.Ruled
        edit(pageId) { content ->
            // The lines of typed text are as far apart as those of the paper, and stand on them.
            val elements = content.elements.map { if (it is TextBox) fitText(if (ruled) onRule(it, page) else it, ruled) else it }
            content.copy(elements = elements, paper = paper)
        }
        selection?.let(::selectAgain)
    }

    fun turnPage(pageId: String) {
        finishText()
        val page = find(pageId)?.page ?: return
        val turned = page.copy(width = page.height, height = page.width)
        edit(pageId) { content ->
            val elements = content.elements.map { if (it is TextBox) asTypedHere(it, turned) else it }
            content.copy(width = turned.width, height = turned.height, elements = elements)
        }
    }

    /** Adds an image from the user's photos. */
    fun addPicture(pageId: String, file: File, size: IntSize) {
        finishText()
        val ref = find(pageId) ?: return
        val picture = Picture(newId(), PageGeometry.place(ref.page, size.width, size.height), file.name)
        show(pageId, toSee = true, part = picture.frame.rect)
        edit(pageId) { it.copy(elements = it.elements + picture) }
        tool = Tool.Select
        select(ref.page, emptyList(), listOf(picture))
    }

    fun clearInk(pageId: String) = edit(pageId) { content -> content.copy(ink = content.ink?.let { emptyList() }) }

    fun hasInk(pageId: String): Boolean = !inkOf(pageId).isNullOrEmpty()

    // Undo

    fun undo() {
        // What was typed stays until this is asked for once more.
        if (editing != null) return finishText()
        val step = done.takeLast(::canTakeBack) ?: return
        undone += step
        when (step) {
            is Edit -> restore(step.pageId, step.before)
            is PageStep -> if (step.isDeletion) putBack(step) else takeOut(step)
        }
    }

    fun redo() {
        finishText()
        val step = undone.takeLast(::canRepeat) ?: return
        done += step
        when (step) {
            is Edit -> restore(step.pageId, step.after)
            is PageStep -> if (step.isDeletion) takeOut(step) else putBack(step)
        }
    }

    // A page can also come and go another way, for example with a file that is opened. Steps that make no sense
    // without it stay where they are.

    private fun canTakeBack(step: Step): Boolean = when (step) {
        is Edit -> find(step.pageId) != null
        is PageStep -> isThere(step) != step.isDeletion
    }

    private fun canRepeat(step: Step): Boolean = when (step) {
        is Edit -> find(step.pageId) != null
        is PageStep -> isThere(step) == step.isDeletion
    }

    private fun isThere(step: PageStep): Boolean = find(step.page.id) != null

    private fun MutableList<Step>.takeLast(isPossible: (Step) -> Boolean): Step? {
        val index = indexOfLast(isPossible)
        return if (index < 0) null else removeAt(index)
    }

    private fun restore(pageId: String, content: Content) {
        val ref = find(pageId) ?: return
        selection = null
        // Nothing changes behind the user's back.
        val part = differenceOf(contentOf(ref.page), content, ref.page)
        if (behindLast || currentPageId != pageId || part != null) show(pageId, toSee = true, part)
        apply(ref, content)
    }

    /** The part of a page that is not the same in two states of it. Null when that is all of it. */
    private fun differenceOf(one: Content, other: Content, page: Page): Rect? {
        fun <T> differing(a: Collection<T>, b: Collection<T>) = (a - b.toSet()) + (b - a.toSet())
        val rects = differing(one.ink.orEmpty(), other.ink.orEmpty()).map { it.bounds } +
            differing(one.elements, other.elements).map { areaOf(it, page) }
        return rects.reduceOrNull { all, rect ->
            Rect(minOf(all.left, rect.left), minOf(all.top, rect.top), maxOf(all.right, rect.right), maxOf(all.bottom, rect.bottom))
        }
    }

    private fun contentOf(page: Page) = Content(page.elements, page.paper, page.width, page.height, inkOf(page.id))

    private fun edit(pageId: String, change: (Content) -> Content) {
        val ref = find(pageId) ?: return
        val before = contentOf(ref.page)
        val after = change(before)
        if (after == before) return
        apply(ref, after)
        remember(Edit(pageId, before, after))
    }

    private fun apply(ref: PageRef, content: Content) {
        if (content.ink != null && content.ink != inkOf(ref.id)) {
            inkState(ref.id).value = content.ink
            notes.saveInk(ref.lessonId, ref.id, mapOf(PAGE_LAYER to content.ink))
        }
        // The notes on a clip, its loop and its speed are changed on a screen of its own, and are not taken back here.
        ref.page.elements.forEach { if (it is Clip) clips[it.id] = it }
        val elements = content.elements.map { if (it is Clip) (clips[it.id] ?: it).withFrame(it.frame) else it }
        notes.updatePage(ref.lessonId, ref.id) {
            it.copy(elements = elements, paper = content.paper, width = content.width, height = content.height)
        }
    }

    private fun remember(step: Step) {
        undone.clear()
        done += step
        if (done.size > MAX_HISTORY) done.removeAt(0)
    }

    override fun onCleared() {
        finishText()
    }

    private fun copyOf(element: Element): Element = when (element) {
        is Picture -> element.copy(id = newId())
        is Clip -> element.copy(id = newId())
        is TextBox -> element.copy(id = newId())
    }

    /** What can be changed on a page. The ink is null while it is being read: then it is not part of the change. */
    private data class Content(
        val elements: List<Element>,
        val paper: Paper,
        val width: Float,
        val height: Float,
        val ink: List<InkStroke>?,
    )

    private sealed interface Step

    private class Edit(val pageId: String, val before: Content, val after: Content) : Step

    /** A page that was added, or deleted. [page] and [index] are what it was like when it was taken out last. */
    private class PageStep(
        val lessonId: String,
        var page: Page,
        val isDeletion: Boolean,
        /** The page to go back to when this one is taken out. */
        val openBefore: String? = null,
        var index: Int = 0,
    ) : Step

    private companion object {
        const val MAX_HISTORY = 100
    }
}
