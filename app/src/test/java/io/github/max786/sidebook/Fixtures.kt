package io.github.max786.sidebook

import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Mark
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.data.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** A device of its own: a folder with notes, and a clock that never shows the same time twice. */
class Device(val root: File, private val clock: AtomicLong = AtomicLong(1_760_000_000_000)) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val notes = NotesRepository(File(root, "notes"), scope) { clock.incrementAndGet() }

    init {
        runBlocking { withTimeout(10_000) { notes.ready() } }
    }

    /** A lesson with one page that has a picture, a clip with a note, and typed text, with files for all of them. */
    fun lesson(notebookId: String, title: String, sectionId: String? = null): Lesson {
        val lesson = notes.addLesson(notebookId, title, sectionId = sectionId)
        val picture = file(lesson.id, "webp", "picture of $title")
        val poster = file(lesson.id, "webp", "still of $title")
        val video = file(lesson.id, "mp4", "video of $title")
        val frame = Frame(0f, 0f, 100f, 60f)
        val mark = Mark(newId(), 0, 3000, texts = listOf(TextBox(newId(), frame, "slower here", color = 0)))
        val clip = Clip(newId(), frame, video, poster, 5000, 1280, 720, marks = listOf(mark))
        val text = TextBox(newId(), frame, "Left hand: Étude in C", color = 0)
        val page = Page(newId(), elements = listOf(Picture(newId(), frame, picture), clip, text))
        notes.addPage(lesson.id, page)
        // The files only have to arrive unchanged. What is in them does not matter here.
        for (owner in listOf(page.id, clip.id)) notes.inkFile(lesson.id, owner).apply { parentFile?.mkdirs() }.writeText("ink of $owner")
        return notes.lesson(lesson.id)!!
    }

    fun text(lesson: Lesson, name: String): String = notes.mediaFile(lesson.id, name).readText()

    private fun file(lessonId: String, extension: String, content: String): String =
        notes.newMediaFile(lessonId, extension).apply { writeText(content) }.name

    /** The same folder, opened as after a restart of the app. */
    fun restarted(): Device {
        runBlocking { notes.flush() }
        return Device(root, clock)
    }
}
