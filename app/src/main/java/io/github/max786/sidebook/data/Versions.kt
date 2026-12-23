package io.github.max786.sidebook.data

import java.io.File
import java.util.UUID

// A lesson can exist in several versions: here and on another device, or here and in the trash.

/** True when this version has everything that is in [other]: it is the same one, or it went on from there. */
internal fun Lesson.includes(other: Lesson): Boolean {
    val pages = withRemoved().pages.mapTo(HashSet()) { it.id }
    // Pages that were deleted on one device are never sent, so the same version can lack them.
    return (changedAt == other.changedAt || other.changedAt in shared) && other.removed.all { it.page.id in pages }
}

/** The id under which a version is kept beside another one. Always the same, so nothing is added twice. */
internal fun copyId(lessonId: String, changedAt: Long): String =
    UUID.nameUUIDFromBytes("$lessonId@$changedAt".toByteArray()).toString()

/**
 * A version of a lesson that becomes a lesson of its own, beside the one that is there. Ink is stored
 * under the ids of pages and clips, so these get new ones.
 */
internal class SecondVersion private constructor(val lesson: Lesson, private val ids: Map<String, String>) {
    /** Gives the ink in [folder] the new names, too. It also keeps the old ones, in case this ends half way. */
    fun copyInk(folder: File, to: File = folder) {
        for ((old, new) in ids) {
            val ink = File(folder, "ink/$old.ink")
            if (ink.exists()) ink.copyTo(File(to, "ink/$new.ink"), overwrite = true)
        }
    }

    /** Calls [action] with the old and the new id of everything that can have ink. */
    fun forEachInk(action: (old: String, new: String) -> Unit) = ids.forEach { (old, new) -> action(old, new) }

    companion object {
        fun of(lesson: Lesson, id: String, title: String): SecondVersion {
            val ids = lesson.withRemoved().inkOwners().associateWith { newId() }
            fun Page.renamed() = copy(id = ids.getValue(this.id), elements = elements.map { if (it is Clip) it.copy(id = ids.getValue(it.id)) else it })
            return SecondVersion(
                lesson.copy(
                    id = id,
                    title = title,
                    shared = emptyList(),
                    lastPageId = ids[lesson.lastPageId],
                    pages = lesson.pages.map { it.renamed() },
                    removed = lesson.removed.map { it.copy(page = it.page.renamed()) },
                ),
                ids,
            )
        }
    }
}
