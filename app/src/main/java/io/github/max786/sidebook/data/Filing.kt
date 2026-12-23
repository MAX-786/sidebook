package io.github.max786.sidebook.data

/**
 * The positions that put [ids] in front of [before], or at the end of a section. Usually only the
 * lessons that move get a new one. All others follow when there is no room left between two.
 */
internal fun Library.positionsFor(ids: List<String>, notebookId: String, sectionId: String?, before: String?, now: Long): Map<String, Double> {
    val moving = ids.filter { lesson(it) != null }
    val group = groupsIn(notebookId).firstOrNull { it.section?.id == sectionId } ?: return emptyMap()
    val staying = group.lessons.filter { it.id !in moving }
    val at = staying.indexOfFirst { it.id == before }.let { if (it < 0) staying.size else it }
    val low = staying.getOrNull(at - 1)?.order
    // A new lesson has the present time as its place. Everything that is moved comes before that.
    val high = staying.getOrNull(at)?.order ?: now.toDouble()
    val step = if (low == null) SPACING else (high - low) / (moving.size + 1)
    if (step < SMALLEST_STEP) {
        val all = staying.take(at).map { it.id } + moving + staying.drop(at).map { it.id }
        return all.withIndex().associate { (i, id) -> id to now - (all.size - i) * SPACING }
    }
    val first = if (low == null) high - step * moving.size else low + step
    return moving.withIndex().associate { (i, id) -> id to first + i * step }
}

/** The notebook a new lesson goes into when nobody chooses one: the one that was open last, whose id is [lastId]. */
fun Library.notebookForNew(lastId: String?): Notebook? = lastId?.let(::notebook) ?: notebooks.firstOrNull()

/** The section a new lesson goes into when nobody chooses one. */
fun Notebook.sectionForNew(): Section? = section(currentSectionId)

/**
 * The lessons that capturing most likely goes on with: the one that was changed last, and the one that was captured into
 * last. Only the user knows whether the same video plays on or another one, which needs a lesson of its own.
 */
fun Library.lessonsToContinue(notebookId: String, lastCaptured: String?): List<Lesson> {
    val begun = lessons.filter { it.notebookId == notebookId && it.pages.isNotEmpty() }
    return listOfNotNull(begun.maxByOrNull { it.editedAt }, begun.firstOrNull { it.id == lastCaptured }).distinct()
}

/** The user wants everything that is captured in one lesson, whatever video plays. */
data class OneLesson(
    /** Null as long as there is none yet. It is made with the next capture. */
    val lesson: Lesson?,
)

/** Null when every video gets a lesson of its own. That is so again when the one lesson for everything is deleted. */
fun Settings.oneLesson(library: Library): OneLesson? {
    if (lessonPerVideo) return null
    return OneLesson(captureLessonId?.let { library.lesson(it) ?: return null })
}

/** "Lesson 4" for the fourth lesson, or the next number that is free. */
fun Library.nextLessonName(notebookId: String): String {
    val taken = lessons.filter { it.notebookId == notebookId }.mapTo(HashSet()) { it.title }
    return generateSequence(taken.size + 1) { it + 1 }.map { "Lesson $it" }.first { it !in taken }
}

/** The first cover that no notebook has yet. */
fun Library.nextCover(): Cover = Cover.entries.firstOrNull { cover -> notebooks.none { it.cover == cover } } ?: Cover.entries.random()

/** Such a name says nothing. A better one can take its place. */
fun isNumberedLesson(name: String): Boolean = numbered.matches(name)

private val numbered = Regex("Lesson \\d+")

/** Some videos have a whole sentence as their name. */
const val LONGEST_NAME = 90

/** The beginning of a name that is too long, without half an emoji at its end. */
fun String.shortened(length: Int): String = take(length).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }

/** The same, but one can see that something is missing. */
fun String.shortenedInWords(length: Int): String = if (this.length <= length) this else shortened(length - 1).trimEnd() + "…"

/** For example "Unit 2 in Piano". */
fun Library.placeOf(lesson: Lesson): String {
    val notebook = notebook(lesson.notebookId) ?: return ""
    val section = notebook.section(lesson.sectionId) ?: return notebook.name
    return "${section.name} in ${notebook.name}"
}

private const val SPACING = 1000.0

/** Far above the rounding of doubles at the size of today's timestamps. */
private const val SMALLEST_STEP = 0.01
