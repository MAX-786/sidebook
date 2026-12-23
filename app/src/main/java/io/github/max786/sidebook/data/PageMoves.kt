package io.github.max786.sidebook.data

import io.github.max786.sidebook.data.NotesRepository.Touch

/**
 * Puts the pages of these lessons, one after the other, into the first of them. The others go to the trash. Returns a
 * function that undoes it. What cannot be moved, because the storage is full, stays where it is, and the failure goes
 * to the caller.
 */
suspend fun NotesRepository.combineLessons(ids: List<String>): () -> Unit {
    val first = lesson(ids.first()) ?: return {}
    val added = ArrayList<Page>()
    val deleted = ArrayList<NotesRepository.Deleted>()
    for (id in ids.drop(1)) {
        val next = lesson(id) ?: continue
        added += copyAll(id, first.id, { it.withLinkOf(next.source) }) { it.pages }.values
        deleted += deleteLessons(listOf(id))
        updateLesson(first.id, Touch.Details) {
            it.copy(
                // A number says less than any name.
                title = if (isNumberedLesson(it.title)) next.title.takeUnless(::isNumberedLesson) ?: it.title else it.title,
                source = it.source.with(next.source),
            )
        }
    }
    val combined = lesson(first.id)
    return {
        deleted.asReversed().forEach { restore(it) }
        for (page in added) {
            // What was written on it since then is not in the lesson that comes back.
            val isChanged = lesson(first.id)?.pages?.any { it.id == page.id && it != page } == true
            deletePage(first.id, page.id, keep = isChanged)
        }
        updateLesson(first.id, Touch.Details) {
            it.copy(
                title = if (it.title == combined?.title) first.title else it.title,
                source = if (it.source == combined?.source) first.source else it.source,
            )
        }
    }
}

/** A lesson that was made of the pages of another one. */
class SplitOff(val lesson: Lesson, val undo: () -> Unit)

/** Makes a lesson of its own from a page and all that follow it, right behind the one they were in. */
suspend fun NotesRepository.splitLesson(lessonId: String, fromPageId: String): SplitOff? {
    fun Lesson.moving() = pages.dropWhile { it.id != fromPageId }
    val before = lesson(lessonId) ?: return null
    if (before.moving().size.let { it == 0 || it == before.pages.size }) return null
    val group = library.value.groupsIn(before.notebookId).first { group -> group.lessons.any { it.id == lessonId } }
    val next = group.lessons.dropWhile { it.id != lessonId }.getOrNull(1)
    // Its pages may say which video they are about. Otherwise it gets that name as soon as it is known, like any other.
    val about = before.moving().firstNotNullOfOrNull { page -> page.moment?.takeIf { it.video != null } }
    val source = before.source?.let { old ->
        VideoSource(about?.url ?: old.url?.takeIf { about?.video?.let(old::isNamed) == true }, about?.video, about?.app)
    }
    val lesson = addLesson(before.notebookId, library.value.nextLessonName(before.notebookId), source, group.section?.id)
    val ids = try {
        // Without a name, nobody knows whether they are about the same video. Most likely they are not.
        copyAll(lessonId, lesson.id, { if (it.moment?.video == null) it else it.withLinkOf(before.source) }) { it.moving() }.keys
    } catch (failure: Exception) {
        deleteLessons(listOf(lesson.id))
        throw failure
    }
    if (next != null) fileLessons(listOf(lesson.id), before.notebookId, group.section?.id, before = next.id)
    val moved = lesson(lessonId)?.pages.orEmpty().filter { it.id in ids }
    updateLesson(lessonId) { old -> old.copy(pages = old.pages.filterNot { it.id in ids }) }
    return SplitOff(lesson(lesson.id) ?: lesson) {
        // Back first, so that the pages are never gone.
        updateLesson(lessonId) { old -> old.copy(pages = old.pages + moved.filter { page -> old.pages.none { it.id == page.id } }) }
        deleteLessons(listOf(lesson.id))
    }
}

/**
 * Copies [pages] of a lesson to the end of another one. One that arrives from the tab in the meantime goes along, too.
 * Returns the new pages by the ids of the old ones.
 */
private suspend fun NotesRepository.copyAll(fromId: String, toId: String, change: (Page) -> Page, pages: (Lesson) -> List<Page>): Map<String, Page> {
    val copies = LinkedHashMap<String, Page>()
    while (true) {
        val rest = lesson(fromId)?.let(pages).orEmpty().map { it.id }.filter { it !in copies }
        if (rest.isEmpty()) return copies
        copies += rest.zip(copyPages(fromId, rest.toSet(), toId, change))
    }
}

/** In another lesson, the page still leads to the video that it is about. */
private fun Page.withLinkOf(source: VideoSource?): Page {
    val title = moment?.title
    val isAbout = moment?.url == null && (title == null || source?.title == null || source.isNamed(title))
    val link = source?.url?.takeIf { isAbout && !isUntouched } ?: return this
    return copy(moment = (moment ?: Moment()).copy(url = link))
}

/** What two lessons that become one know about their video. A lesson begun with the tab often knows nothing. */
private fun VideoSource?.with(other: VideoSource?): VideoSource? = when {
    this == null || !isKnown -> other ?: this
    other == null || (title != null && other.title != null && !isSameVideo(title, other.title)) -> this
    url != null && other.url != null && url != other.url -> this
    else -> VideoSource(url ?: other.url, title ?: other.title, app ?: other.app)
}
