package io.github.max786.sidebook.data

import java.text.Normalizer

/** One result of a search. */
sealed interface Hit {
    val lesson: Lesson

    /** The name of the lesson matches. */
    data class InTitle(override val lesson: Lesson) : Hit

    /** Typed text on a page matches. */
    data class OnPage(override val lesson: Lesson, val page: Page, val number: Int, val snippet: String) : Hit
}

/** Finds lessons by their name or section, and pages by what was typed on them. Every word has to occur. */
fun Library.search(query: String): List<Hit> {
    val words = query.simplified().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val recent = lessons.sortedByDescending { it.editedAt }
    val titles = recent.filter { lesson ->
        val notebook = notebook(lesson.notebookId)
        // The name of a notebook alone would find everything in it. It only narrows the search down.
        val own = "${lesson.title} ${notebook?.section(lesson.sectionId)?.name.orEmpty()}".simplified()
        val all = "$own ${notebook?.name.orEmpty().simplified()}"
        words.all { it in all } && words.any { it in own }
    }.map { Hit.InTitle(it) }
    val pages = recent.flatMap { lesson ->
        lesson.pages.mapIndexedNotNull { index, page ->
            val texts = page.texts()
            val all = texts.joinToString(" ").simplified()
            if (!words.all { it in all }) return@mapIndexedNotNull null
            val best = texts.firstOrNull { text -> text.simplified().let { simple -> words.any { it in simple } } }.orEmpty()
            Hit.OnPage(lesson, page, index + 1, best.lines().joinToString(" ").trim())
        }
    }
    return titles + pages
}

/** Everything typed on a page, notes on its clips included. */
fun Page.texts(): List<String> = elements.flatMap { element ->
    when (element) {
        is TextBox -> listOf(element.text)
        is Clip -> element.marks.flatMap { mark -> mark.texts.map { it.text } }
        is Picture -> emptyList()
    }
}

/** Lower case and without accents, so "etude" finds "Étude". */
private fun String.simplified(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(marks, "").lowercase()

// Accents of Latin letters only. In scripts such as Devanagari these signs are part of the word.
private val marks = Regex("[\\u0300-\\u036F]")
