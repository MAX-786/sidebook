package io.github.max786.sidebook.ui

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Every place in the app. */
@Serializable
sealed interface Destination : NavKey

@Serializable
data object LibraryDestination : Destination

@Serializable
data class LessonDestination(
    val lessonId: String,
    /** Opens at this page. Null returns to the page that was open last. */
    val pageId: String? = null,
    /** Opens ready to write. */
    val write: Boolean = false,
    /** Came from the tab over a video: Done returns there. */
    val fromCapture: Boolean = false,
) : Destination

/** The pages of one notebook that are marked for practice, one after the other. */
@Serializable
data class PracticeDestination(val notebookId: String, val sectionId: String? = null) : Destination

@Serializable
data class ClipDestination(
    val lessonId: String,
    val pageId: String,
    val clipId: String,
    val fromCapture: Boolean = false,
    /** As they were on the page. */
    val notesHidden: Boolean = false,
) : Destination

@Serializable
data object SettingsDestination : Destination

@Serializable
data object DeletedDestination : Destination

@Serializable
data object LicencesDestination : Destination
