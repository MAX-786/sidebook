package io.github.max786.sidebook.ui.clip

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.PenSettings
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.ink.InkLayers
import io.github.max786.sidebook.ink.InkStroke
import io.github.max786.sidebook.ink.erasePart
import io.github.max786.sidebook.ink.isTouchedAt
import io.github.max786.sidebook.ink.isTouchedBy
import io.github.max786.sidebook.ink.rect
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

enum class ClipTool { Pen, Eraser, Text }

/** Text being typed on a clip. [markId] is null until the first words make a new note. */
@Immutable
data class ClipText(val markId: String?, val atMs: Long, val box: TextBox, val field: TextFieldState) {
    /** With the words typed so far. */
    val now: TextBox get() = box.copy(text = this.field.text.toString())
}

/**
 * The notes on one clip. Each note, called a mark, belongs to a few seconds of the clip or to all
 * of it, and holds ink and typed text.
 */
@Stable
class ClipModel(
    private val notes: NotesRepository,
    private val lessonId: String,
    private val pageId: String,
    private val clipId: String,
    private val pen: () -> PenSettings,
    /** How much room the words of a text take once it is broken into lines. */
    private val sizeOf: (TextBox) -> Size,
    startsHidden: Boolean = false,
) : ViewModel() {
    private val done = mutableStateListOf<Edit>()
    private val undone = mutableStateListOf<Edit>()
    private var gestureStart: Content? = null

    /** What the ink file holds. */
    private var savedInk: InkLayers? = null

    /** Null while it is being read. */
    var ink by mutableStateOf<InkLayers?>(null)
        private set
    var tool by mutableStateOf(ClipTool.Pen)
        private set
    var selectedId by mutableStateOf<String?>(null)
        private set
    var editing by mutableStateOf<ClipText?>(null)
        private set
    var notesHidden by mutableStateOf(startsHidden)

    val canUndo: Boolean get() = done.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()

    init {
        viewModelScope.launch { read() }
    }

    private suspend fun read() {
        val layers = notes.ink(lessonId, clipId)
        if (ink != null) return
        savedInk = layers
        ink = layers
    }

    fun clip(library: Library = notes.library.value): Clip? =
        library.lesson(lessonId)?.pages?.firstOrNull { it.id == pageId }?.elements?.firstOrNull { it.id == clipId } as? Clip

    fun pick(tool: ClipTool) {
        finishText()
        this.tool = tool
        notesHidden = false
    }

    fun select(markId: String?) {
        // A new text belongs to no note yet, so it also ends where nothing was selected.
        if (markId == null || markId != selectedId) finishText()
        selectedId = markId
    }

    /** Hides all notes, also the one that is just being typed, or shows them again. */
    fun toggleNotes() {
        finishText()
        notesHidden = !notesHidden
    }

    /** Notes that belong to this place in the clip. */
    fun shown(clip: Clip, positionMs: Long): List<Mark> = clip.marks.filter { it.isShownAt(positionMs) }

    // Writing

    /** Adds strokes to the selected note while it is visible, or starts a new one here. */
    fun write(strokes: List<InkStroke>, atMs: Long) {
        if (strokes.isEmpty()) return
        if (ink == null) {
            // Never write a file that lacks the ink that is still being read.
            viewModelScope.launch {
                read()
                write(strokes, atMs)
            }
            return
        }
        val clip = clip() ?: return
        val mark = target(clip, atMs)
        edit { content ->
            Content(
                marks = if (content.marks.any { it.id == mark.id }) content.marks else content.marks + mark,
                ink = content.ink + (mark.id to content.ink[mark.id].orEmpty() + strokes),
            )
        }
        selectedId = mark.id
    }

    private fun target(clip: Clip, atMs: Long): Mark =
        clip.marks.firstOrNull { it.id == selectedId && it.isShownAt(atMs) } ?: newMark(clip, atMs)

    private fun newMark(clip: Clip, atMs: Long): Mark {
        // A note at the very end would be gone too soon, so it starts a little earlier.
        val start = atMs.coerceIn(0, (clip.durationMs - LAST_NOTE_MS).coerceAtLeast(0))
        return Mark(newId(), start, (start + NOTE_MS).coerceAtMost(clip.durationMs))
    }

    /** Until [endGesture], everything that is moved or erased is undone as one. Ends what the other hand is doing. */
    fun beginGesture() {
        endGesture()
        gestureStart = content()
    }

    fun erase(atMs: Long, from: Offset, to: Offset, radius: Float, whole: Boolean) {
        val layers = ink ?: return
        val clip = clip() ?: return
        // When the other hand lets go of a note, that ends this sweep too.
        if (gestureStart == null) beginGesture()
        var changed = false
        val after = layers.toMutableMap()
        for (mark in shown(clip, atMs)) {
            val before = layers[mark.id] ?: continue
            val rest = if (whole) before.filterNot { it.isTouchedBy(from, to, radius) } else before.flatMap { it.erasePart(from, to, radius) }
            if (rest.size != before.size || rest.indices.any { rest[it] !== before[it] }) {
                after[mark.id] = rest
                changed = true
            }
        }
        if (changed) ink = after
    }

    /** The finger that erases was only the first of two, or the hand that holds the pen. */
    fun cancelErasing() {
        ink = gestureStart?.ink ?: return
        gestureStart = null
    }

    /** Ends a sweep of the eraser, or the dragging of a note along the timeline. */
    fun endGesture() {
        val before = gestureStart ?: return
        gestureStart = null
        val now = content() ?: return
        // A note with nothing left on it goes away.
        val after = now.copy(marks = now.marks.filterNot { mark ->
            mark.texts.isEmpty() && now.ink[mark.id].isNullOrEmpty() && !before.ink[mark.id].isNullOrEmpty()
        })
        if (after == before) return
        apply(after)
        remember(Edit(before, after))
    }

    // Notes in time

    fun setWhole(markId: String, whole: Boolean) = editMark(markId) { it.copy(whole = whole) }

    /** Shows a note at the times that [mark] has now. Part of a gesture: call [beginGesture] first. */
    fun dragMark(mark: Mark) {
        val content = content() ?: return
        apply(content.copy(marks = content.marks.map { if (it.id == mark.id) it.copy(startMs = mark.startMs, endMs = mark.endMs) else it }))
    }

    fun deleteMark(markId: String) {
        // What is being typed goes with its note, and comes back with it.
        finishText()
        edit { content -> content.copy(marks = content.marks.filterNot { it.id == markId }) }
    }

    private fun editMark(markId: String, change: (Mark) -> Mark) =
        edit { content -> content.copy(marks = content.marks.map { if (it.id == markId) change(it) else it }) }

    // Text

    /** The text at [point] and the note it belongs to. The last one lies on top of the others. */
    fun textAt(point: Offset, atMs: Long): Pair<Mark, TextBox>? {
        val clip = clip() ?: return null
        return shown(clip, atMs).asReversed().firstNotNullOfOrNull { mark ->
            mark.texts.lastOrNull { wordsOf(it).isTouchedAt(point, around = clip.unit * 8, behind = it.size) }
                ?.let { mark to it }
        }
    }

    /** Its frame goes on behind the words, for what is still to be typed. */
    private fun wordsOf(box: TextBox): Rect = Rect(box.frame.rect.topLeft, sizeOf(box))

    /** Puts a text somewhere else on the picture. Part of a gesture: call [beginGesture] first. */
    fun dragText(box: TextBox, by: Offset) {
        val clip = clip() ?: return
        val content = content() ?: return
        val moved = asTypedHere(clip, moved(clip, box, by))
        apply(content.copy(marks = content.marks.map { mark ->
            if (mark.texts.none { it.id == box.id }) mark else mark.copy(texts = mark.texts.map { if (it.id == box.id) moved else it })
        }))
    }

    /** Enough of it stays on the picture to take hold of it again. */
    private fun moved(clip: Clip, box: TextBox, by: Offset): TextBox {
        val rest = clip.unit * 32
        fun place(at: Float, length: Float, room: Int): Float {
            val first = minOf(0f, rest - length)
            return at.coerceIn(first, (room - rest).coerceAtLeast(first))
        }
        val words = sizeOf(box)
        val x = place(box.frame.x + by.x, words.width, clip.videoWidth)
        val y = place(box.frame.y + by.y, words.height, clip.videoHeight)
        return box.copy(frame = box.frame.copy(x = x, y = y))
    }

    /** After a text was moved, it can go on as far as one that is typed in its new place. If it fills its lines, it keeps them. */
    private fun asTypedHere(clip: Clip, box: TextBox): TextBox {
        val words = wordsOf(box)
        if (words.width >= box.frame.width.roundToInt()) return box
        return box.copy(frame = box.frame.copy(width = maxOf(words.width, clip.lineEnd - words.left, minOf(clip.unit * NARROWEST_TEXT, clip.lineEnd))))
    }

    /** Text reaches almost to the right side. */
    private val Clip.lineEnd: Float get() = videoWidth - unit * 12

    /** Moves the text being typed. */
    fun moveText(by: Offset) {
        val clip = clip() ?: return
        editing = editing?.let { it.copy(box = moved(clip, it.now, by)) }
    }

    /** Lets go of the text being typed. */
    fun dropText() {
        val clip = clip() ?: return
        editing = editing?.let { it.copy(box = asTypedHere(clip, it.now)) }
    }

    /** Starts typing at [point], or in the text that is already there. */
    fun editTextAt(point: Offset, atMs: Long) {
        notesHidden = false
        val typed = editing?.box?.id
        if (typed != null) finishText()
        val clip = clip() ?: return
        val present = textAt(point, atMs)
        // The first tap outside only ends typing.
        if (typed != null && (present == null || present.second.id == typed)) return
        if (present != null) {
            selectedId = present.first.id
            editing = ClipText(present.first.id, atMs, present.second, TextFieldState(present.second.text))
            return
        }
        val pen = pen()
        val size = clip.unit * TEXT_SIZE
        val height = size * 1.4f
        // A picture can be narrower than a text, or lower than its line.
        val x = point.x.coerceIn(0f, minOf(clip.videoWidth * 0.8f, clip.lineEnd - clip.unit * NARROWEST_TEXT).coerceAtLeast(0f))
        val y = (point.y - size * 0.7f).coerceIn(0f, (clip.videoHeight - height).coerceAtLeast(0f))
        val box = TextBox(newId(), Frame(x, y, clip.lineEnd - x, height), text = "", size = size, color = pen.clipColor, hand = pen.textHand)
        editing = ClipText(selectedId?.takeIf { id -> shown(clip, atMs).any { it.id == id } }, atMs, box, TextFieldState())
    }

    fun colorText(color: Int) {
        editing = editing?.let { it.copy(box = it.box.copy(color = color)) }
    }

    fun widenText(by: Float) {
        val clip = clip() ?: return
        editing = editing?.let { typed ->
            val frame = typed.box.frame
            val most = clip.videoWidth - frame.x
            val width = (frame.width + by).coerceIn(minOf(clip.unit * NARROWEST_TEXT, most), most)
            typed.copy(box = moved(clip, typed.now.copy(frame = frame.copy(width = width)), by = Offset.Zero))
        }
    }

    fun finishText() {
        val typed = editing ?: return
        editing = null
        val clip = clip() ?: return
        val text = typed.field.text.toString().trimEnd()
        val box = typed.box.copy(text = text).let { it.copy(frame = it.frame.copy(height = sizeOf(it).height)) }
        if (typed.markId == null) {
            if (text.isBlank()) return
            val mark = newMark(clip, typed.atMs).copy(texts = listOf(box))
            edit { it.copy(marks = it.marks + mark) }
            selectedId = mark.id
            return
        }
        edit { content ->
            val marks = content.marks.map { mark ->
                if (mark.id != typed.markId) return@map mark
                val others = mark.texts.filterNot { it.id == box.id }
                mark.copy(texts = if (text.isBlank()) others else if (others.size == mark.texts.size) others + box else mark.texts.map { if (it.id == box.id) box else it })
            }
            content.copy(marks = marks.filterNot { it.id == typed.markId && it.texts.isEmpty() && content.ink[it.id].isNullOrEmpty() })
        }
    }

    // Playing

    fun update(change: (Clip) -> Clip) {
        notes.updatePage(lessonId, pageId) { page ->
            page.copy(elements = page.elements.map { if (it.id == clipId && it is Clip) change(it) else it })
        }
    }

    // Undo

    fun undo() {
        if (editing != null) {
            finishText()
            return
        }
        val edit = done.removeLastOrNull() ?: return
        undone += edit
        restore(edit.after, edit.before)
    }

    fun redo() {
        finishText()
        val edit = undone.removeLastOrNull() ?: return
        done += edit
        restore(edit.before, edit.after)
    }

    /** Selects the note that comes back or changes, so that whoever writes on does so in the same note. */
    private fun restore(from: Content, to: Content) {
        apply(to)
        selectedId = to.marks.firstOrNull { it !in from.marks || to.ink[it.id] != from.ink[it.id] }?.id
    }

    private fun content(): Content? = clip()?.let { Content(it.marks, ink ?: return null) }

    private fun edit(change: (Content) -> Content) {
        // The other hand may still be moving a note.
        endGesture()
        val before = content() ?: return
        val after = change(before)
        if (after == before) return
        apply(after)
        remember(Edit(before, after))
    }

    private fun apply(content: Content) {
        ink = content.ink
        val kept = content.marks.mapTo(HashSet()) { it.id }
        if (selectedId !in kept) selectedId = null
        val layers = content.ink.filterKeys { it in kept }
        if (layers != savedInk) {
            savedInk = layers
            notes.saveInk(lessonId, clipId, layers)
        }
        update { it.copy(marks = content.marks) }
    }

    private fun remember(edit: Edit) {
        undone.clear()
        done += edit
        if (done.size > MAX_HISTORY) done.removeAt(0)
    }

    override fun onCleared() = finishText()

    private data class Content(val marks: List<Mark>, val ink: InkLayers)

    private class Edit(val before: Content, val after: Content)

    private companion object {
        const val NOTE_MS = 3_000L
        const val LAST_NOTE_MS = 1_500L
        const val TEXT_SIZE = 42f
        const val NARROWEST_TEXT = 80
        const val MAX_HISTORY = 100
    }
}

/** A thousandth of the clip's longer side. Pen and text sizes are given in it, so they look the same on every clip. */
val Clip.unit: Float get() = max(videoWidth, videoHeight) / 1000f
