package io.github.max786.sidebook.capture

import android.content.Intent
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.isSameVideo

/** What another app sent with "Share": the link to a video, and its name if there is one. */
data class SharedVideo(val url: String?, val title: String?) {
    /** The lesson that was made for this video before. */
    fun lessonIn(library: Library): Lesson? {
        val link = url?.let(VideoLinks::clean)
        val about = library.lessons.filter { lesson ->
            val source = lesson.source ?: return@filter false
            // Lessons that were started from the tab know the name of their video, but not the link.
            if (link != null && source.url != null) VideoLinks.clean(source.url) == link else title != null && source.isNamed(title)
        }
        // One with notes on several videos knows the others from its pages.
        fun hasPagesOnIt(lesson: Lesson): Boolean {
            // If its own video is named like this one, that has another link, so it is not the same.
            val name = title?.takeUnless { lesson.source?.isNamed(it) == true }
            return lesson.pages.any { page ->
                (link != null && page.moment?.url == link) || (name != null && page.moment?.video?.let { isSameVideo(it, name) } == true)
            }
        }
        return about.ifEmpty { library.lessons.filter(::hasPagesOnIt) }.maxByOrNull { it.editedAt }
    }

    /** False when the notes in [lesson] are on another video, as far as one can know. */
    fun canBeIn(lesson: Lesson): Boolean {
        val source = lesson.source ?: return true
        return (url == null || source.url == null) && (title == null || source.title == null)
    }

    companion object {
        /** Some versions of YouTube write: Watch "Name of the video" on YouTube. In every language in its own words. */
        private val watchOnYouTube = Regex("""^[^"“„«]*["“„«](.+)["”“»][^"”“»]*$""")

        fun of(text: String?, subject: String?): SharedVideo {
            val url = text?.let(VideoLinks::find)
            // Without a subject, the name often stands before the link.
            val name = (subject ?: text?.let { if (url == null) it else it.substringBefore(url) })
                ?.replace(Regex("""\s+"""), " ")?.trim()?.removeSuffix(" - YouTube")
            val inner = name?.let(watchOnYouTube::find)
            // Quotation marks can also be part of the name itself.
            val isWrapped = inner != null && "YouTube" in name.removeRange(inner.groups[1]!!.range)
            return SharedVideo(url, (if (isWrapped) inner.groupValues[1] else name)?.trim(' ', ':', '-', '|')?.takeIf { it.isNotEmpty() }?.take(120))
        }

        fun from(intent: Intent): SharedVideo? {
            if (intent.action != Intent.ACTION_SEND) return null
            return of(
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
                (intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT) ?: intent.getCharSequenceExtra(Intent.EXTRA_TITLE))?.toString(),
            )
        }
    }
}
