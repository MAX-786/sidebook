package io.github.max786.sidebook.capture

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
