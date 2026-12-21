package io.github.max786.sidebook.capture

/** Where captured pages go. */
sealed interface CaptureTarget {
    data class Into(val lessonId: String) : CaptureTarget

    /** The lesson is made with the first capture, so changing one's mind leaves nothing behind. */
    data class NewLesson(val notebookId: String, val sectionId: String? = null) : CaptureTarget
}
