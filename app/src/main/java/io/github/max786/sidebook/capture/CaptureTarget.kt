package io.github.max786.sidebook.capture

import io.github.max786.sidebook.data.Library
import kotlinx.serialization.Serializable

/** Where captured pages go. */
@Serializable
sealed interface CaptureTarget {
    @Serializable
    data class Into(val lessonId: String) : CaptureTarget

    /** The lesson is made with the first capture, so changing one's mind leaves nothing behind. */
    @Serializable
    data class NewLesson(val notebookId: String, val sectionId: String? = null) : CaptureTarget
}

/** The name of the lesson that captures go to, or of the notebook that gets a new one. */
internal fun Library.nameOf(target: CaptureTarget?): String? = when (target) {
    is CaptureTarget.Into -> lesson(target.lessonId)?.title
    is CaptureTarget.NewLesson -> notebook(target.notebookId)?.name
    null -> null
}
