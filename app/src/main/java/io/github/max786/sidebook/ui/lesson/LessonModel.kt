package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.max786.sidebook.AppGraph
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Element
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.PAGE_LAYER
import io.github.max786.sidebook.ink.PageGeometry
import io.github.max786.sidebook.ink.bounds
import io.github.max786.sidebook.ink.erasePart
import io.github.max786.sidebook.ink.isInside
import io.github.max786.sidebook.ink.isTouchedBy
import io.github.max786.sidebook.ink.surrounds
import kotlinx.coroutines.launch
import java.io.File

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

/** Text being typed. It is put on the page when typing ends. */
@Immutable
data class TextEdit(val pageId: String, val box: TextBox, val field: TextFieldState)

/**
 * The open pages and everything done to them. Ink is kept here while pages are open; every change
 * goes to the repository at once, so nothing has to be saved.
 */
@Stable
class LessonModel(
    private val graph: AppGraph,
    val source: PageSource,
    openAt: String?,
    startWriting: Boolean,
) : ViewModel() {
    private val notes = graph.notes
    private val ink = mutableStateMapOf<String, List<InkStroke>>()
    private val undone = mutableStateListOf<Edit>()
    private val done = mutableStateListOf<Edit>()
    private var gestureStart: Pair<String, Content>? = null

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

    val canUndo: Boolean get() = done.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()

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
    fun inkOf(pageId: String): List<InkStroke>? = ink[pageId]

    suspend fun loadInk(ref: PageRef) {
        if (ref.id in ink) return
        val loaded = notes.ink(ref.lessonId, ref.id)[PAGE_LAYER].orEmpty()
        // Ink written while the file was being read is already in the map.
        if (ref.id !in ink) ink[ref.id] = loaded
    }

    /** Remembers the page, to go on there next time. */
    fun opened(pageId: String) {
        val lesson = lessonOf(pageId) ?: return
        notes.updateLesson(lesson.id, Touch.Nothing) {
            it.copy(lastPageId = pageId, openedAt = System.currentTimeMillis())
        }
    }

    /** Of two pages lying side by side, the one touched last is the current one. */
    fun touched(pageId: String) {
        currentPageId = pageId
    }

    /** Goes to a page. The screen follows. */
    fun show(pageId: String) {
        turnedTo(pageId)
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
        if (pageId in ink) {
            edit(pageId) { it.copy(ink = it.ink + strokes) }
        } else {
            // The page's ink is still being read. Never write a file that lacks it.
            viewModelScope.launch {
                find(pageId)?.let { loadInk(it) }
                edit(pageId) { it.copy(ink = it.ink + strokes) }
            }
        }
    }

    /** Several small changes that undo as one, such as one sweep of the eraser. */
    fun beginGesture(pageId: String) {
        val ref = find(pageId) ?: return
        gestureStart = pageId to Content(ref.page.elements, ink[pageId] ?: return)
    }

    fun erase(pageId: String, from: Offset, to: Offset, radius: Float, whole: Boolean) {
        val before = ink[pageId] ?: return
        val after = if (whole) {
            before.filterNot { it.isTouchedBy(from, to, radius) }
        } else {
            before.flatMap { it.erasePart(from, to, radius) }
        }
        if (after.size != before.size || after.indices.any { after[it] !== before[it] }) ink[pageId] = after
    }

    fun endGesture() {
        val (pageId, before) = gestureStart ?: return
        gestureStart = null
        val ref = find(pageId) ?: return
        val after = Content(ref.page.elements, ink[pageId] ?: return)
        if (after == before) return
        notes.saveInk(ref.lessonId, pageId, mapOf(PAGE_LAYER to after.ink))
        notes.updatePage(ref.lessonId, pageId) { it }
        remember(Edit(ref.lessonId, pageId, before, after))
    }

    // Selecting

    fun selectInside(placed: PlacedPage, loop: List<Offset>, bounds: Rect) {
        val page = placed.ref.page
        val strokes = ink[page.id].orEmpty().filter { it.isInside(loop, bounds) }
        val elements = page.elements.filter { element ->
            val center = Offset(element.frame.x + element.frame.width / 2, element.frame.y + element.frame.height / 2)
            // Notes around a picture often loop across it. Pictures are picked by surrounding them fully.
            if (element is TextBox) bounds.contains(center) && loop.surrounds(center.x, center.y)
            else bounds.contains(Offset(element.frame.x, element.frame.y)) && bounds.contains(Offset(element.frame.right, element.frame.bottom))
        }
        select(page.id, strokes, elements)
    }

    /** Selects what lies under a tap: typed text, ink, then pictures. */
    /** The text at [point] on a page. Small text also answers to a touch that lands a little beside it. */
    fun textAt(placed: PlacedPage, point: Offset): TextBox? =
        find(placed.ref.id)?.page?.elements.orEmpty().filterIsInstance<TextBox>().lastOrNull {
            Rect(it.frame.x, it.frame.y, it.frame.right, it.frame.bottom).inflate(6f).contains(point)
        }

    fun selectAt(placed: PlacedPage, point: Offset, reach: Float): Boolean {
        val page = placed.ref.page
        val text = textAt(placed, point)
        if (text != null) return select(page.id, emptyList(), listOf(text))
        val stroke = ink[page.id].orEmpty().lastOrNull { it.isTouchedBy(point, point, reach) }
        if (stroke != null) return select(page.id, listOf(stroke), emptyList())
        val picture = page.elements.lastOrNull { it.frame.contains(point.x, point.y) }
        if (picture != null) {
            // What was written on a picture moves with it.
            val frame = picture.frame
            val onIt = ink[page.id].orEmpty().filter { frame.contains(it.bounds.center.x, it.bounds.center.y) }
            return select(page.id, onIt, listOf(picture))
        }
        selection = null
        return false
    }

    private fun select(pageId: String, strokes: List<InkStroke>, elements: List<Element>): Boolean {
        val rects = strokes.map { it.bounds } + elements.map { Rect(it.frame.x, it.frame.y, it.frame.right, it.frame.bottom) }
        selection = if (rects.isEmpty()) null else Selection(
            pageId = pageId,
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
            Content(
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
                    fitText(if (snaps) onRule(box) else box, ruled)
                },
                ink = content.ink.map { moved[it] ?: it },
            )
        }
        selectAgain(picked.copy(strokes = moved.values.toSet()))
    }

    /** Selects the same things after they changed, with their new bounds. */
    private fun selectAgain(picked: Selection) {
        val page = find(picked.pageId)?.page ?: return
        select(picked.pageId, picked.strokes.toList(), page.elements.filter { it.id in picked.elementIds })
    }

    fun deleteSelection() {
        val picked = selection ?: return
        edit(picked.pageId) { content ->
            Content(
                elements = content.elements.filterNot { it.id in picked.elementIds },
                ink = content.ink.filterNot { it in picked.strokes },
            )
        }
        selection = null
    }

    fun duplicateSelection() {
        val picked = selection ?: return
        val page = find(picked.pageId)?.page ?: return
        val strokes = inkOf(picked.pageId).orEmpty().filter { it in picked.strokes }.map { it.transformed(1f, 14f, 14f) }
        val elements = page.elements.filter { it.id in picked.elementIds }.map { copyOf(it).let { copy -> copy.withFrame(copy.frame.offset(14f, 14f)) } }
        edit(picked.pageId) { Content(it.elements + elements, it.ink + strokes) }
        select(picked.pageId, strokes, elements)
    }

    fun recolorSelection(color: Int) {
        val picked = selection ?: return
        val changed = HashMap<InkStroke, InkStroke>()
        picked.strokes.forEach { changed[it] = it.recolored(color) }
        edit(picked.pageId) { content ->
            Content(
                elements = content.elements.map { if (it is TextBox && it.id in picked.elementIds) it.copy(color = color) else it },
                ink = content.ink.map { changed[it] ?: it },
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
        if (typed != null) finishText()
        val present = textAt(placed, point)
        // The first tap outside only ends typing.
        if (typed != null && (present == null || present.id == typed)) return
        selection = null
        if (present != null) {
            editing = TextEdit(page.id, present, TextFieldState(present.text))
            return
        }
        val pen = graph.settings.value.pen
        val ruled = page.paper == Paper.Ruled
        val lineHeight = PageGeometry.lineHeight(ruled, pen.textSize)
        val x = point.x.coerceIn(PageGeometry.MARGIN / 2, page.width - 80f)
        val top = if (ruled) PageGeometry.snapToRules(point.y, lineHeight) else (point.y - lineHeight / 2).coerceAtLeast(0f)
        // Text beside a picture stops at the margin, text to its left stops at the picture.
        val right = page.elements
            .filter { (it is Picture || it is Clip) && it.frame.x > x && point.y in it.frame.y..it.frame.bottom }
            .minOfOrNull { it.frame.x - 12f } ?: (page.width - PageGeometry.MARGIN)
        val box = TextBox(
            id = newId(),
            frame = Frame(x, top, (right - x).coerceAtLeast(80f), lineHeight),
            text = "",
            size = pen.textSize,
            color = pen.color,
            hand = pen.textHand,
        )
        editing = TextEdit(page.id, box, TextFieldState())
    }

    /** Changes the look or the width of the text being typed, or of the selected text. */
    fun styleText(change: (TextBox) -> TextBox) {
        editing?.let {
            editing = it.copy(box = change(it.box))
            return
        }
        val picked = selection ?: return
        val ruled = find(picked.pageId)?.page?.paper == Paper.Ruled
        edit(picked.pageId) { content ->
            content.copy(elements = content.elements.map {
                if (it is TextBox && it.id in picked.elementIds) fitText(change(it), ruled) else it
            })
        }
        selectAgain(picked)
    }

    /** Moves the text being typed. */
    fun moveText(by: Offset) {
        val typed = editing ?: return
        val page = find(typed.pageId)?.page ?: return
        val frame = typed.box.frame.offset(by.x, by.y)
        val back = PageGeometry.backOnPage(Rect(frame.x, frame.y, frame.right, frame.bottom), page)
        editing = typed.copy(box = typed.box.copy(frame = frame.offset(back.x, back.y)))
    }

    /** Lets go of the text being typed. On ruled paper it settles on a line. */
    fun dropText() {
        val typed = editing ?: return
        if (find(typed.pageId)?.page?.paper == Paper.Ruled) editing = typed.copy(box = onRule(typed.box))
    }

    private fun onRule(box: TextBox): TextBox {
        val lineHeight = PageGeometry.lineHeight(true, box.size)
        return box.copy(frame = box.frame.copy(y = PageGeometry.snapToRules(box.frame.y + lineHeight * 0.6f, lineHeight)))
    }

    fun editSelectedText() {
        val box = selectedElement() as? TextBox ?: return
        val pageId = selection?.pageId ?: return
        tool = Tool.Text
        selection = null
        editing = TextEdit(pageId, box, TextFieldState(box.text))
    }

    fun finishText() {
        val edit = editing ?: return
        editing = null
        val ref = find(edit.pageId) ?: return
        val box = fitText(edit.box.copy(text = edit.field.text.toString().trimEnd()), ref.page.paper == Paper.Ruled)
        edit(edit.pageId) { content ->
            val others = content.elements.filterNot { it.id == box.id }
            when {
                box.text.isBlank() -> content.copy(elements = others)
                content.elements.any { it.id == box.id } ->
                    content.copy(elements = content.elements.map { if (it.id == box.id) box else it })
                else -> content.copy(elements = others + box)
            }
        }
    }

    private fun fitText(box: TextBox, ruled: Boolean): TextBox =
        box.copy(frame = box.frame.copy(height = graph.painter.heightOf(box, ruled)))

    // Pages

    fun addPage(after: String?, before: Boolean = false, paper: Paper? = null): String? {
        val lesson = lessonOf(after) ?: return null
        val model = lesson.pages.firstOrNull { it.id == after } ?: lesson.pages.lastOrNull()
        val time = System.currentTimeMillis()
        val page = Page(
            id = newId(),
            width = model?.width ?: Page.A4_LONG,
            height = model?.height ?: Page.A4_SHORT,
            paper = paper ?: model?.paper ?: graph.settings.value.paper,
            createdAt = time,
            editedAt = time,
        )
        ink[page.id] = emptyList()
        val index = lesson.pages.indexOfFirst { it.id == after }
        if (before && index == 0) {
            notes.updateLesson(lesson.id) { it.copy(pages = listOf(page) + it.pages) }
        } else {
            notes.addPage(lesson.id, page, if (before) lesson.pages.getOrNull(index - 1)?.id else after)
        }
        show(page.id)
        return page.id
    }

    fun duplicatePage(pageId: String) {
        val ref = find(pageId) ?: return
        viewModelScope.launch {
            loadInk(ref)
            val time = System.currentTimeMillis()
            val copy = ref.page.copy(
                id = newId(),
                elements = ref.page.elements.map { copyOf(it) },
                flagged = false,
                createdAt = time,
                editedAt = time,
            )
            // Marks on a clip live in a file named after the clip, so a copied clip needs its own.
            ref.page.elements.zip(copy.elements).forEach { (from, to) ->
                if (from is Clip) notes.saveInk(ref.lessonId, to.id, notes.ink(ref.lessonId, from.id))
            }
            val strokes = ink[pageId].orEmpty()
            ink[copy.id] = strokes
            notes.addPage(ref.lessonId, copy, pageId)
            notes.saveInk(ref.lessonId, copy.id, mapOf(PAGE_LAYER to strokes))
            show(copy.id)
        }
    }

    /** Removes a page and returns a function that brings it back. */
    fun deletePage(pageId: String): (() -> Unit)? {
        val lesson = lessonOf(pageId) ?: return null
        val index = lesson.pages.indexOfFirst { it.id == pageId }
        if (index < 0) return null
        val page = lesson.pages[index]
        val next = lesson.pages.getOrNull(index + 1) ?: lesson.pages.getOrNull(index - 1)
        finishText()
        selection = null
        if (next != null) show(next.id) else currentPageId = null
        notes.updateLesson(lesson.id) { it.copy(pages = it.pages.filterNot { p -> p.id == pageId }) }
        return {
            notes.updateLesson(lesson.id) {
                if (it.pages.any { p -> p.id == pageId }) it
                else it.copy(pages = it.pages.take(index) + page + it.pages.drop(index))
            }
            show(pageId)
        }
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
        val ref = find(pageId) ?: return
        notes.updatePage(ref.lessonId, pageId) { it.copy(paper = paper) }
    }

    fun turnPage(pageId: String) {
        val ref = find(pageId) ?: return
        notes.updatePage(ref.lessonId, pageId) { it.copy(width = it.height, height = it.width) }
    }

    /** Adds an image from the user's photos. */
    fun addPicture(pageId: String, file: File, size: IntSize) {
        val ref = find(pageId) ?: return
        val picture = Picture(newId(), PageGeometry.place(ref.page, size.width, size.height), file.name)
        edit(pageId) { it.copy(elements = it.elements + picture) }
        tool = Tool.Select
        select(pageId, emptyList(), listOf(picture))
    }

    fun clearInk(pageId: String) = edit(pageId) { it.copy(ink = emptyList()) }

    fun hasInk(pageId: String): Boolean = !ink[pageId].isNullOrEmpty()

    // Undo

    fun undo() {
        finishText()
        val edit = done.removeLastOrNull() ?: return
        undone += edit
        restore(edit, edit.before)
    }

    fun redo() {
        finishText()
        val edit = undone.removeLastOrNull() ?: return
        done += edit
        restore(edit, edit.after)
    }

    private fun restore(edit: Edit, content: Content) {
        selection = null
        val ref = find(edit.pageId) ?: return
        currentPageId = edit.pageId
        apply(ref, content)
    }

    private fun edit(pageId: String, change: (Content) -> Content) {
        val ref = find(pageId) ?: return
        val before = Content(ref.page.elements, ink[pageId] ?: return)
        val after = change(before)
        if (after == before) return
        apply(ref, after)
        remember(Edit(ref.lessonId, pageId, before, after))
    }

    private fun apply(ref: PageRef, content: Content) {
        if (content.ink !== ink[ref.id]) {
            ink[ref.id] = content.ink
            notes.saveInk(ref.lessonId, ref.id, mapOf(PAGE_LAYER to content.ink))
        }
        notes.updatePage(ref.lessonId, ref.id) { it.copy(elements = content.elements) }
    }

    private fun remember(edit: Edit) {
        undone.clear()
        done += edit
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

    private data class Content(val elements: List<Element>, val ink: List<InkStroke>)

    private class Edit(val lessonId: String, val pageId: String, val before: Content, val after: Content)

    private companion object {
        const val MAX_HISTORY = 100
    }
}
