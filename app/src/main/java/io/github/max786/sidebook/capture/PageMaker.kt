package io.github.max786.sidebook.capture

import android.graphics.Bitmap
import android.util.Log
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.Element
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.LONGEST_NAME
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.VideoSource
import io.github.max786.sidebook.data.isNumberedLesson
import io.github.max786.sidebook.data.isSameVideo
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.data.nextLessonName
import io.github.max786.sidebook.data.notebookForNew
import io.github.max786.sidebook.data.oneLesson
import io.github.max786.sidebook.data.sectionForNew
import io.github.max786.sidebook.data.shortened
import io.github.max786.sidebook.data.writeJpeg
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

    suspend fun addEmpty(target: CaptureTarget, moment: Moment?): NewPage {
        val (lesson, isNew) = lessonFor(target, moment)
        val time = now()
        val (width, height) = PageGeometry.emptyPage(settings().layout)
        val page = Page(newId(), width, height, settings().paper, moment = target.linked(moment), createdAt = time, editedAt = time)
        put(lesson, page)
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
        val page = Page(newId(), pageWidth, pageHeight, settings().paper, listOf(content), moment = target.linked(moment), createdAt = time, editedAt = time)
        put(lesson, page)
        return NewPage(lesson, page, (content as? Clip)?.id, isNew)
    }

    /** Adds the link that was shared, unless another name tells that the next video is on by now. */
    private fun CaptureTarget.linked(moment: Moment?): Moment? {
        val shared = (this as? CaptureTarget.Into)?.video
        val link = shared?.url ?: return moment
        val isNext = shared.title != null && moment?.video?.let(shared::isNamed) == false
        return if (isNext) moment else (moment ?: Moment()).copy(url = link)
    }

    /** A lesson made by hand starts with an empty page. A capture takes its place while nothing is on it. */
    private fun put(lesson: Lesson, page: Page) = notes.updateLesson(lesson.id) {
        it.copy(pages = if (it.pages.singleOrNull()?.isUntouched == true) listOf(page) else it.pages + page)
    }

    private suspend fun save(lesson: Lesson, picture: Bitmap): String = withContext(Dispatchers.IO) {
        val file: File = notes.newMediaFile(lesson.id, "jpg")
        picture.writeJpeg(file, QUALITY)
        onSaved(file, picture)
        file.name
    }

    /**
     * The lesson for a capture, and whether it had to be made. All notes on a video stay together: when
     * another one plays than the lesson is about, they go to the lesson of that video, next to this one.
     * Unless the user chose otherwise.
     */
    private suspend fun lessonFor(target: CaptureTarget, moment: Moment?): Pair<Lesson, Boolean> {
        // The tab can be used right after a start, while a large library is still being read.
        val library = notes.ready()
        val title = moment?.video
        val lesson = (target as? CaptureTarget.Into)?.let { library.lesson(it.lessonId) }
        if (lesson == null) {
            val place = target as? CaptureTarget.NewLesson
            val chosen = place?.let { library.notebook(it.notebookId) }
            val notebook = chosen ?: library.notebookForNew(settings().lastNotebookId) ?: notes.addNotebook("Notes", Cover.Green)
            if (place?.isChosen != true) library.lessonOn(title, notebook.id)?.let { return it to false }
            val section = if (chosen != null) chosen.section(place.sectionId) else notebook.sectionForNew()
            return newLesson(library, notebook.id, section?.id, title, moment) to true
        }
        val known = lesson.source
        if (title == null || (known?.isNamed(title) == true && known.app != null)) return lesson to false
        val takesAll = settings().oneLesson(library) != null
        val isOpen = when {
            known?.isKnown != true || known.isNamed(title) -> true
            // Once there are notes on several videos, the next one need not be the video that the lesson began with.
            lesson.hasOthers(target.video?.url) -> false
            else -> lesson.pages.isEmpty() || known.title == null || (!takesAll && known.app == null)
        }
        if (isOpen) {
            // The first capture tells which video the lesson is about. Its player may use another name than the link did.
            val isUnnamed = known != null && !known.isKnown && isNumberedLesson(lesson.title)
            // When the last name came from a player, too, this is another video, and the link does not lead to it.
            val link = known?.url.takeIf { known?.app == null || known.isNamed(title) }
            notes.updateLesson(lesson.id, Touch.Details) {
                it.copy(
                    title = if (isUnnamed) title.shortened(LONGEST_NAME) else it.title,
                    source = VideoSource(link, title, moment.app),
                )
            }
            return (notes.lesson(lesson.id) ?: lesson) to false
        }
        // One page is enough to say that this video belongs here, too. Even one that was deleted again.
        if (takesAll || target.isChosen || lesson.withRemoved().hasNotesOn(title)) return lesson to false
        library.lessonOn(title, lesson.notebookId)?.let { return it to false }
        return newLesson(library, lesson.notebookId, lesson.sectionId, title, moment) to true
    }

    /** True with notes on another video than the one it began with. [link] leads to the one that plays now, if it was shared. */
    private fun Lesson.hasOthers(link: String?): Boolean {
        val own = source?.url?.let(VideoLinks::clean)
        return (link ?: own) != own || pages.any { it.moment?.video != null || (it.moment?.url ?: own) != own }
    }

    private fun Lesson.hasNotesOn(video: String): Boolean = pages.any { page -> page.moment?.video?.let { isSameVideo(it, video) } == true }

    private fun Library.lessonOn(video: String?, notebookId: String): Lesson? {
        if (video == null || settings().oneLesson(this) != null) return null
        val inNotebook = lessons.filter { it.notebookId == notebookId }
        return inNotebook.filter { it.source?.isNamed(video) == true }
            .ifEmpty { inNotebook.filter { it.hasNotesOn(video) } }
            .maxByOrNull { it.editedAt }
    }

    private fun newLesson(library: Library, notebookId: String, sectionId: String?, title: String?, moment: Moment?): Lesson {
        // Without a name for now, which sets it apart from a lesson that the user made and named.
        val source = VideoSource(title = title, app = title?.let { moment?.app })
        return notes.addLesson(notebookId, title?.shortened(LONGEST_NAME) ?: library.nextLessonName(notebookId), source, sectionId)
    }

    private companion object {
        const val QUALITY = 92
    }
}
