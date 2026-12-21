package io.github.max786.sidebook.capture

import android.graphics.Bitmap
import android.util.Log
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Element
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.VideoSource
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.data.nextLessonName
import io.github.max786.sidebook.ink.PageGeometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** A page that was just made, and where it is. */
class NewPage(val lesson: Lesson, val page: Page, val clipId: String? = null, val isNewLesson: Boolean = false)

/** Turns captures into pages, and finds the lesson they belong to. */
class PageMaker(
    private val notes: NotesRepository,
    private val settings: () -> Settings,
    /** Sees every picture that was saved, so it need not be read back to show it. */
    private val onSaved: (File, Bitmap) -> Unit = { _, _ -> },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Null when it could not be saved. */
    suspend fun addPicture(target: CaptureTarget, picture: Bitmap, moment: Moment?): NewPage? =
        add(target, moment, picture.width, picture.height) { lesson, frame ->
            Picture(newId(), frame, save(lesson, picture))
        }

    /** Takes over the file of the clip. */
    suspend fun addClip(target: CaptureTarget, clip: RecordedClip, moment: Moment?): NewPage? =
        add(target, moment, clip.width, clip.height) { lesson, frame ->
            val file = notes.newMediaFile(lesson.id, "mp4")
            withContext(Dispatchers.IO) {
                if (!clip.file.renameTo(file)) clip.file.copyTo(file, overwrite = true)
                clip.file.delete()
            }
            Clip(newId(), frame, file.name, save(lesson, clip.poster), clip.durationMs, clip.width, clip.height, clip.hasSound)
        }

    fun addEmpty(target: CaptureTarget, moment: Moment?): NewPage {
        val (lesson, isNew) = lessonFor(target, moment)
        val time = now()
        val page = Page(newId(), paper = settings().paper, moment = moment, createdAt = time, editedAt = time)
        notes.addPage(lesson.id, page)
        return NewPage(lesson, page, isNewLesson = isNew)
    }

    private suspend fun add(
        target: CaptureTarget,
        moment: Moment?,
        width: Int,
        height: Int,
        element: suspend (Lesson, Frame) -> Element,
    ): NewPage? {
        val (lesson, isNew) = lessonFor(target, moment)
        val (pageWidth, pageHeight, frame) = PageGeometry.captureLayout(settings().layout, width, height)
        val content = try {
            element(lesson, frame)
        } catch (failure: IOException) {
            Log.w("Sidebook", "Could not save a capture", failure)
            if (isNew) notes.deleteLessons(listOf(lesson.id))
            return null
        }
        val time = now()
        val page = Page(newId(), pageWidth, pageHeight, settings().paper, listOf(content), moment = moment, createdAt = time, editedAt = time)
        notes.addPage(lesson.id, page)
        return NewPage(lesson, page, (content as? Clip)?.id, isNew)
    }

    private suspend fun save(lesson: Lesson, picture: Bitmap): String = withContext(Dispatchers.IO) {
        val file: File = notes.newMediaFile(lesson.id, "jpg")
        file.outputStream().use { output ->
            if (!picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, output)) throw IOException("Could not write $file")
        }
        onSaved(file, picture)
        file.name
    }

    /**
     * The lesson for a capture, and whether it had to be made. When another video plays than the one
     * the lesson is about, the notes go to the lesson of that video, next to this one.
     */
    fun lessonFor(target: CaptureTarget, moment: Moment?): Pair<Lesson, Boolean> {
        val library = notes.library.value
        // Without a position it can be an advertisement. Its name must not become the name of a lesson.
        val title = moment?.title?.takeIf { moment.positionMs != null }
        val lesson = (target as? CaptureTarget.Into)?.let { library.lesson(it.lessonId) }
        if (lesson == null) {
            val place = target as? CaptureTarget.NewLesson
            val notebook = place?.let { library.notebook(it.notebookId) }
                ?: settings().lastNotebookId?.let(library::notebook)
                ?: library.notebooks.firstOrNull()
                ?: notes.addNotebook("Notes", Cover.Green)
            val section = notebook.section(place?.sectionId)?.id
            return newLesson(library, notebook.id, section, title, moment) to true
        }
        val known = lesson.source
        if (title == null || (known?.isNamed(title) == true && known.app != null)) return lesson to false
        if (known?.title == null || known.app == null || lesson.pages.isEmpty()) {
            // The first capture tells which video the lesson is about. Its player may use another name than the link did.
            notes.updateLesson(lesson.id, Touch.Details) { it.copy(source = (it.source ?: VideoSource()).copy(title = title, app = moment.app)) }
            return (notes.lesson(lesson.id) ?: lesson) to false
        }
        if (!settings().lessonPerVideo) return lesson to false
        val other = library.lessons.filter { it.notebookId == lesson.notebookId && it.source?.isNamed(title) == true }.maxByOrNull { it.editedAt }
        if (other != null) return other to false
        return newLesson(library, lesson.notebookId, lesson.sectionId, title, moment) to true
    }

    private fun newLesson(library: Library, notebookId: String, sectionId: String?, title: String?, moment: Moment?): Lesson {
        val source = title?.let { VideoSource(title = it, app = moment?.app) }
        return notes.addLesson(notebookId, title?.take(LONGEST_NAME) ?: library.nextLessonName(notebookId), source, sectionId)
    }

    private companion object {
        const val QUALITY = 92
        const val LONGEST_NAME = 90
    }
}
