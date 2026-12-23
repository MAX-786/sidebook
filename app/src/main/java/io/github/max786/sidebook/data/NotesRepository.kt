package io.github.max786.sidebook.data

import android.util.Log
import io.github.max786.sidebook.ink.InkCodec
import io.github.max786.sidebook.ink.InkLayers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * All notes, kept in plain files so that nothing but this folder is needed to restore them:
 *
 * ```
 * library.json                  the notebooks
 * lessons/<id>/lesson.json      a lesson and its pages
 * lessons/<id>/ink/<id>.ink     ink of one page, or of the marks on one clip
 * lessons/<id>/media/           screenshots and clips
 * trash/<id>/                   a deleted lesson, or a version that was replaced, removed for good after a while
 * ```
 *
 * The library is held in memory. Changes appear in [library] at once and are written to disk
 * shortly after, on one background thread, always the newest state of a file.
 */
class NotesRepository(
    private val root: File,
    scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val state = MutableStateFlow(Library())
    private val writes = WriteQueue(scope)
    private val inkCache = object : LinkedHashMap<String, InkLayers>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, InkLayers>) = size > INK_CACHE_SIZE
    }

    /** Ink that is not on disk yet, by the path of its file. What is there is older. */
    private val unsavedInk = ConcurrentHashMap<String, InkLayers>()

    /** Where the files of lessons are since these were deleted. Only the tasks of [writes] change it. */
    private val movedTo = ConcurrentHashMap<String, File>()

    /** Held while folders move, so that nobody looks for a file in between. */
    private val moving = Any()

    /** Goes up with every move. What was read before one can be out of date after it. */
    @Volatile
    private var moves = 0

    val library: StateFlow<Library> = state.asStateFlow()

    /** Set while changes cannot be written, for example because the storage is full. */
    val saveFailed: StateFlow<Boolean> get() = writes.failing

    init {
        // Before anything is written, or the list of notebooks could be replaced before it was read.
        writes.start {
            val loaded = read()
            writes.put("clean up") { cleanUp(loaded) }
            // The screens wait for this. A capture could still have been quicker.
            state.update { early -> loaded.withLessons(early.lessons, early.notebooks) }
        }
    }

    /** Waits until the notes have been read from disk. */
    suspend fun ready(): Library = state.first { it.loaded }

    fun notebook(id: String): Notebook? = state.value.notebook(id)

    fun lesson(id: String): Lesson? = state.value.lesson(id)

    // Notebooks

    fun addNotebook(name: String, cover: Cover): Notebook {
        val notebook = Notebook(id = newId(), name = name.trim(), cover = cover, createdAt = now())
        putNotebook(notebook)
        return notebook
    }

    fun putNotebook(notebook: Notebook) {
        state.update { library ->
            val known = library.notebooks.any { it.id == notebook.id }
            library.copy(
                notebooks = if (known) library.notebooks.map { if (it.id == notebook.id) notebook else it }
                else library.notebooks + notebook,
            )
        }
        saveNotebooks()
    }

    fun updateNotebook(id: String, change: (Notebook) -> Notebook) {
        state.update { library -> library.copy(notebooks = library.notebooks.map { if (it.id == id) change(it) else it }) }
        saveNotebooks()
    }

    /**
     * Adds a section at the end. New lessons go there from now on. But while the section that they go to is still
     * empty, it stays that one, because whoever prepares all units of a course begins with the first.
     */
    fun addSection(notebookId: String, name: String): Section {
        val section = Section(id = newId(), name = name.trim())
        updateNotebook(notebookId) { notebook ->
            val current = notebook.sectionForNew()
            val waits = current != null && library.value.lessons.none { it.sectionId == current.id }
            notebook.copy(sections = notebook.sections + section, currentSectionId = if (waits) current.id else section.id)
        }
        return section
    }

    fun updateSection(notebookId: String, sectionId: String, change: (Section) -> Section) =
        updateNotebook(notebookId) { notebook -> notebook.copy(sections = notebook.sections.map { if (it.id == sectionId) change(it) else it }) }

    fun moveSection(notebookId: String, sectionId: String, toIndex: Int) = updateNotebook(notebookId) { notebook ->
        val section = notebook.section(sectionId) ?: return@updateNotebook notebook
        val rest = notebook.sections - section
        val index = toIndex.coerceIn(0, rest.size)
        notebook.copy(sections = rest.take(index) + section + rest.drop(index))
    }

    /** Removes a section but nothing in it: its lessons stay in the notebook. Call the result to undo this. */
    fun removeSection(notebookId: String, sectionId: String): () -> Unit {
        val before = notebook(notebookId)
        val section = before?.section(sectionId) ?: return {}
        // New lessons join the ones that were in it. If there were none, they go to the section beside it.
        val isEmpty = library.value.lessons.none { it.sectionId == sectionId }
        updateNotebook(notebookId) {
            val rest = it.sections - section
            val beside = if (isEmpty) rest.getOrNull(it.sections.indexOf(section)) ?: rest.lastOrNull() else null
            it.copy(sections = rest, currentSectionId = if (it.currentSectionId == sectionId) beside?.id else it.currentSectionId)
        }
        return {
            updateNotebook(notebookId) {
                // It can be here again already, for example from a file.
                if (it.section(sectionId) != null) it else it.copy(sections = it.sections + section, currentSectionId = before.currentSectionId)
            }
            moveSection(notebookId, sectionId, before.sections.indexOf(section))
        }
    }

    fun moveNotebook(id: String, toIndex: Int) {
        state.update { library ->
            val notebook = library.notebook(id) ?: return@update library
            val rest = library.notebooks - notebook
            val index = toIndex.coerceIn(0, rest.size)
            library.copy(notebooks = rest.take(index) + notebook + rest.drop(index))
        }
        saveNotebooks()
    }

    /** Removes a notebook with everything in it. Pass the result to [restore] to undo this. */
    fun deleteNotebook(id: String): Deleted {
        val before = state.getAndUpdate { library ->
            library.copy(
                notebooks = library.notebooks.filterNot { it.id == id },
                lessons = library.lessons.filterNot { it.notebookId == id },
            )
        }
        val notebook = before.notebook(id)
        val lessons = before.lessons.filter { it.notebookId == id }.map { moveToTrash(it, notebook) }
        saveNotebooks()
        return Deleted(notebook, before.notebooks.indexOf(notebook), lessons)
    }

    // Lessons

    /** Adds a lesson at the end of a section, or of the lessons that are in none. */
    fun addLesson(notebookId: String, title: String, source: VideoSource? = null, sectionId: String? = null): Lesson {
        val time = now()
        val lesson = Lesson(
            id = newId(),
            notebookId = notebookId,
            title = title.trim(),
            createdAt = time,
            editedAt = time,
            changedAt = time,
            source = source,
            sectionId = sectionId,
        )
        putLesson(lesson)
        if (notebook(notebookId)?.currentSectionId != sectionId) updateNotebook(notebookId) { it.copy(currentSectionId = sectionId) }
        return lesson
    }

    /**
     * Puts lessons, in the order of [ids], into a section or into none, in front of the lesson
     * [before] or at the end. Call the result to undo this.
     */
    fun fileLessons(ids: List<String>, notebookId: String, sectionId: String?, before: String? = null): () -> Unit {
        val time = now()
        val changed = LinkedHashMap<String, Lesson>()
        state.update { library ->
            changed.clear()
            val positions = library.positionsFor(ids, notebookId, sectionId, before, time)
            // The lessons around them can get a new position, too.
            library.lessons.filter { it.id in positions }.associateByTo(changed) { it.id }
            library.copy(
                lessons = library.lessons.map { lesson ->
                    val position = positions[lesson.id]
                    when {
                        position == null -> lesson
                        lesson.id in ids -> lesson.copy(notebookId = notebookId, sectionId = sectionId, position = position, filedAt = time)
                        else -> lesson.copy(position = position, filedAt = time)
                    }
                },
            )
        }
        changed.keys.forEach(::saveLesson)
        return {
            state.update { library ->
                library.copy(
                    lessons = library.lessons.map { lesson ->
                        val old = changed[lesson.id] ?: return@map lesson
                        lesson.copy(notebookId = old.notebookId, sectionId = old.sectionId, position = old.position, filedAt = old.filedAt)
                    },
                )
            }
            changed.keys.forEach(::saveLesson)
        }
    }

    fun putLesson(lesson: Lesson) {
        state.update { library ->
            val known = library.lessons.any { it.id == lesson.id }
            library.copy(
                lessons = if (known) library.lessons.map { if (it.id == lesson.id) lesson else it }
                else library.lessons + lesson,
            )
        }
        saveLesson(lesson.id)
    }

    fun updateLesson(id: String, touch: Touch = Touch.Pages, change: (Lesson) -> Lesson) {
        var changed = false
        state.update { library ->
            val before = library.lesson(id) ?: return@update library.also { changed = false }
            val time = now()
            val after = change(before).let {
                when (touch) {
                    Touch.Pages -> it.copy(editedAt = time, changedAt = time)
                    Touch.Details -> if (it == before) it else it.copy(changedAt = time)
                    Touch.Nothing -> it
                }
            }
            changed = after != before
            if (changed) library.copy(lessons = library.lessons.map { if (it.id == id) after else it }) else library
        }
        if (changed) saveLesson(id)
    }

    fun updatePage(lessonId: String, pageId: String, change: (Page) -> Page) {
        updateLesson(lessonId) { lesson ->
            lesson.copy(pages = lesson.pages.map { if (it.id == pageId) change(it).copy(editedAt = now()) else it })
        }
    }

    /** Adds a page after [afterPageId], or at the end. */
    fun addPage(lessonId: String, page: Page, afterPageId: String? = null) {
        updateLesson(lessonId) { lesson ->
            val index = lesson.pages.indexOfFirst { it.id == afterPageId }
            val at = if (index < 0) lesson.pages.size else index + 1
            lesson.copy(pages = lesson.pages.take(at) + page + lesson.pages.drop(at))
        }
    }

    /** Takes a page out of its lesson. With [keep], it stays among the deleted ones for a while. */
    fun deletePage(lessonId: String, pageId: String, keep: Boolean = true) = updateLesson(lessonId) { lesson ->
        val index = lesson.pages.indexOfFirst { it.id == pageId }
        if (index < 0) return@updateLesson lesson
        val page = lesson.pages[index]
        lesson.copy(pages = lesson.pages - page, removed = if (keep) lesson.removed + RemovedPage(page, index, now()) else lesson.removed)
    }

    /** Puts a deleted page back where it was. */
    fun restorePage(lessonId: String, page: Page, index: Int) = updateLesson(lessonId) { lesson ->
        val removed = lesson.removed.filterNot { it.page.id == page.id }
        if (lesson.pages.any { it.id == page.id }) lesson.copy(removed = removed)
        else lesson.copy(pages = lesson.pages.take(index) + page + lesson.pages.drop(index), removed = removed)
    }

    /**
     * Adds copies of some pages to the end of another lesson, together with their pictures, clips and ink. They get new
     * ids, because the lesson they come from can come back from the trash with the old ones. [change] can add what they
     * would lose without that lesson. Returns the new pages, in the same order. When it fails, for example because the
     * storage is full, nothing is left of them.
     */
    suspend fun copyPages(fromId: String, pageIds: Set<String>, toId: String, change: (Page) -> Page = { it }): List<Page> {
        var copies = emptyList<Page>()
        writes.exclusively {
            val from = lesson(fromId) ?: throw IOException("$fromId is gone")
            val pages = from.pages.filter { it.id in pageIds }.map(change)
            val copied = SecondVersion.of(from.copy(pages = pages, removed = emptyList()), toId, from.title)
            synchronized(moving) {
                val source = folderOf(fromId)
                val target = folderOf(toId)
                // After a lesson was divided and combined again, the same files are there already, and in use.
                val files = copied.lesson.mediaNames().map { File(source, "media/$it") to File(target, "media/$it") }
                    .filter { (here, there) -> here.exists() && here.length() != there.length() }
                if (files.sumOf { (here, _) -> here.length() } + RESERVE > root.usableSpace) throw IOException("Not enough free storage")
                try {
                    for ((here, there) in files) here.copyTo(there, overwrite = true)
                    copied.copyInk(source, target)
                } catch (failure: IOException) {
                    for ((_, there) in files) there.delete()
                    copied.forEachInk { _, new -> File(target, "ink/$new.ink").delete() }
                    throw failure
                }
            }
            copies = copied.lesson.pages
            updateLesson(toId) { it.copy(pages = it.pages + copies) }
            // What was written since this began is in no file yet.
            copied.forEachInk { old, new -> unsavedInk(fromId, old)?.let { saveInk(toId, new, it) } }
        }
        if (!flush()) {
            val ids = copies.mapTo(HashSet()) { it.id }
            updateLesson(toId, Touch.Nothing) { lesson -> lesson.copy(pages = lesson.pages.filterNot { it.id in ids }) }
            throw IOException("The copied pages cannot be written")
        }
        return copies
    }

    /** Pass the result to [restore] to undo this. */
    fun deleteLessons(ids: List<String>): Deleted {
        val before = state.getAndUpdate { library -> library.copy(lessons = library.lessons.filterNot { it.id in ids }) }
        return Deleted(null, -1, ids.mapNotNull(before::lesson).map { moveToTrash(it, before.notebook(it.notebookId)) })
    }

    /** Undoes a deletion. A lesson that is here again already, for example from a file, stays as it is. */
    fun restore(deleted: Deleted) {
        fun missingIn(library: Library) = deleted.lessons.filter { library.lesson(it.lesson.id) == null }
        val before = state.getAndUpdate { library ->
            val missing = missingIn(library)
            library.withLessons(missing.map { it.lesson }, listOfNotNull(deleted.notebook) + missing.mapNotNull { it.notebook }, deleted.notebookIndex)
        }
        saveNotebooks()
        missingIn(before).forEach { moveBack(it.lesson.id) }
    }

    /** The deleted lessons that can still be put back, the last one first. A lesson can be there in several versions. */
    suspend fun deletedLessons(): List<DeletedLesson> {
        flush()
        return withContext(Dispatchers.IO) {
            readTrash().values.filterNotNull().worthKeeping(state.value).sortedByDescending { it.deletedAt }
        }
    }

    /**
     * Puts a deleted lesson back, together with its notebook if that is gone too. An older version of it that is
     * in the library makes room. When that one went another way, this one comes back as a lesson of its own.
     * The result is the lesson as it is now.
     */
    suspend fun restore(gone: DeletedLesson): Lesson {
        val here = lesson(gone.lesson.id)
        if (here?.includes(gone.lesson) == true) return here
        val folder = File(trash, gone.folder)
        // As it was at last. This lesson can have been deleted long before its notebook.
        val notebook = withContext(Dispatchers.IO) { readTrash() }.values.filterNotNull()
            .filter { it.notebook?.id == gone.lesson.notebookId }.maxByOrNull { it.deletedAt }?.notebook ?: gone.notebook
        if (here == null || gone.lesson.includes(here)) return gone.lesson.also { takeIn(it, folder, notebook) }
        val second = SecondVersion.of(gone.lesson, newId(), "${gone.lesson.title} (put back)")
        takeIn(second.lesson, folder, notebook) { second.copyInk(folder) }
        return second.lesson
    }

    /** Removes everything that was deleted, now and for good. */
    fun emptyTrash() {
        for (lesson in state.value.lessons) {
            if (lesson.removed.isEmpty()) continue
            val gone = lesson.copy(pages = lesson.removed.map { it.page })
            // A copy of a page uses the same files.
            val files = (gone.mediaNames() - lesson.mediaNames()).map { mediaFile(lesson.id, it) } +
                (gone.inkOwners() - lesson.inkOwners()).map { inkFile(lesson.id, it) }
            updateLesson(lesson.id, Touch.Nothing) { it.copy(removed = emptyList()) }
            writes.put("forget pages of ${lesson.id}") { files.forEach { it.delete() } }
        }
        writes.put("empty trash") {
            // The files of a lesson that was put back can still be on their way out.
            val needed = movedTo.filterKeys { lesson(it) != null }.values
            trash.listFiles()?.filterNot { it in needed }?.forEach { it.deleteRecursively() }
        }
    }

    /**
     * Takes in a lesson that came from a file. Its ink and media are ready in [folder], which is
     * moved into place. When the lesson is here already, the version it replaces goes to the trash.
     * Pages in [Lesson.removed] are those deleted on this device, so their files are here.
     */
    suspend fun adopt(lesson: Lesson, folder: File) = takeIn(lesson, folder, null)

    /** What a change to a lesson means for its dates. */
    enum class Touch {
        /** Something on the pages changed. */
        Pages,

        /** Only the name, the notebook or a flag changed. The lesson keeps its place in the list. */
        Details,

        /** Nothing worth sending to another device, for example which page was open last. */
        Nothing,
    }

    /** What [deleteLessons] and [deleteNotebook] removed. */
    class Deleted(val notebook: Notebook?, val notebookIndex: Int, val lessons: List<DeletedLesson>)

    // Media and ink

    fun lessonFolder(lessonId: String): File = File(root, "lessons/$lessonId")

    fun mediaFile(lessonId: String, name: String): File = File(lessonFolder(lessonId), "media/$name")

    fun inkFile(lessonId: String, ownerId: String): File = File(lessonFolder(lessonId), "ink/$ownerId.ink")

    /** A new, empty place for a screenshot or a clip. */
    fun newMediaFile(lessonId: String, extension: String): File {
        val file = mediaFile(lessonId, "${newId()}.$extension")
        synchronized(moving) { file.parentFile?.mkdirs() }
        return file
    }

    /** The ink of a page or a clip. Empty when nothing was written on it. */
    suspend fun ink(lessonId: String, ownerId: String): InkLayers {
        val path = inkFile(lessonId, ownerId).path
        unsavedInk(lessonId, ownerId)?.let { return it }
        synchronized(inkCache) { inkCache[path] }?.let { return it }
        return withContext(Dispatchers.IO) {
            val before = moves
            val layers = try {
                open(lessonId, "ink/$ownerId.ink")?.buffered()?.use(InkCodec::read).orEmpty()
            } catch (failure: IOException) {
                // Set aside, so writing on this page again does not replace what might be rescued.
                Log.e(TAG, "Could not read ink of $ownerId", failure)
                synchronized(moving) {
                    val file = File(folderOf(lessonId), "ink/$ownerId.ink")
                    file.renameTo(File("${file.path}.damaged"))
                }
                emptyMap()
            }
            // After a move it can belong to a version of the lesson that was replaced.
            synchronized(inkCache) { inkCache[path] ?: layers.also { if (before == moves) inkCache[path] = it } }
        }
    }

    /**
     * Opens one of the files of a lesson, for example "media/<name>". It is found where it is now, which is the
     * trash when the lesson was deleted or put back a moment ago. Null when there is none.
     */
    fun open(lessonId: String, name: String): InputStream? = synchronized(moving) {
        File(folderOf(lessonId), name).takeIf { it.isFile }?.inputStream()
    }

    fun saveInk(lessonId: String, ownerId: String, layers: InkLayers) {
        val path = inkFile(lessonId, ownerId).path
        val content = layers.filterValues { it.isNotEmpty() }
        unsavedInk[path] = content
        synchronized(inkCache) { inkCache[path] = content }
        writes.put(path) {
            val folder = folderOf(lessonId)
            // A new lesson can still be waiting behind its ink. One that is gone for good needs none, but until
            // it has been in the trash, its ink has to get there with it.
            if (folder.exists() || writeLesson(lessonId) || !movedTo.containsKey(lessonId)) {
                val file = File(folder, "ink/$ownerId.ink")
                if (content.isEmpty()) file.delete() else file.writeAtomically { InkCodec.write(it, content) }
            }
            unsavedInk.remove(path, content)
        }
    }

    /** The newest ink of a page or a clip while its file is older. */
    fun unsavedInk(lessonId: String, ownerId: String): InkLayers? = unsavedInk[inkFile(lessonId, ownerId).path]

    /** Returns when everything changed so far is on disk. False when something could not be written. */
    suspend fun flush(): Boolean = writes.flush()

    // Reading and writing

    private val trash get() = File(root, "trash")

    /** Where the files of a lesson are now, in the library or in the trash. */
    private fun folderOf(lessonId: String): File = movedTo[lessonId] ?: lessonFolder(lessonId)

    private fun saveNotebooks() = writes.put("notebooks") {
        val index = NotebookIndex(notebooks = state.value.notebooks)
        File(root, "library.json").writeTextAtomically(json.encodeToString(NotebookIndex.serializer(), index))
    }

    private fun saveLesson(id: String) = writes.put("lesson $id") { writeLesson(id) }

    /** Writes a lesson as it is now. False when it is not in the library any more. */
    private fun writeLesson(id: String): Boolean {
        val lesson = lesson(id) ?: return false
        // Its files come back first, so that nothing is in their way.
        if (movedTo.containsKey(id)) throw IOException("$id is still in the trash")
        File(lessonFolder(id), LESSON_FILE).writeLesson(lesson)
        return true
    }

    private fun File.writeLesson(lesson: Lesson) = writeTextAtomically(json.encodeToString(Lesson.serializer(), lesson))

    private fun moveToTrash(lesson: Lesson, notebook: Notebook?): DeletedLesson {
        val gone = DeletedLesson(lesson, notebook, now(), folder = newId())
        writes.put("trash ${lesson.id}") {
            // It can be back before this gets its turn.
            if (lesson(lesson.id) != null) return@put
            val from = folderOf(lesson.id)
            val target = File(trash, gone.folder)
            if (from != target) synchronized(moving) {
                if (from.exists()) putAside(from, target, gone.deletedAt)
                else if (lesson.isUsed && !target.mkdirs()) throw IOException("Cannot keep ${lesson.id}")
                movedTo[lesson.id] = target
            }
            // Last, because all but this also works when the storage is full. Nobody looks for a lesson that was never used.
            if (lesson.isUsed && target.exists()) {
                // The last changes may not have been written yet, and this is what counts when it is back.
                File(target, LESSON_FILE).writeLesson(lesson)
                File(target, DELETED_FILE).writeTextAtomically(json.encodeToString(DeletedLesson.serializer(), gone))
            }
        }
        return gone
    }

    /** Gets the files of a lesson that is in the library again. Queued after the move to the trash. */
    private fun moveBack(id: String) = writes.put("back $id") {
        // It can be deleted once more already. Then its files are taken from where they are.
        if (lesson(id) == null) return@put
        val folder = movedTo[id]
        if (folder?.exists() == true) putInPlace(folder, id)?.let { keepComing(it, id, null) } else movedTo.remove(id)
        writeLesson(id)
        File(lessonFolder(id), DELETED_FILE).delete()
    }

    /** Makes [lesson] a part of the library, with the files that [prepare] and this get ready in [folder]. */
    private suspend fun takeIn(lesson: Lesson, folder: File, notebook: Notebook?, prepare: () -> Unit = {}) {
        val removed = lesson.copy(pages = lesson.removed.map { it.page })
        val needed = lesson.withRemoved().mediaNames().map { "media/$it" } + removed.inkOwners().map { "ink/$it.ink" }
        // Everything happens in here, because this cannot be cancelled half way.
        writes.exclusively {
            if (!folder.exists()) throw IOException("The files of ${lesson.id} are gone")
            prepare()
            val target = lessonFolder(lesson.id)
            for (name in needed) {
                val file = File(target, name)
                val copy = File(folder, name)
                if (file.exists() && !copy.exists()) copy.writeAtomically { output -> file.inputStream().use { it.copyTo(output) } }
            }
            // Complete before it moves, so that it is complete whenever the app is ended.
            File(folder, LESSON_FILE).writeLesson(lesson)
            val replaced = putInPlace(folder, lesson.id)
            File(target, DELETED_FILE).delete()
            synchronized(inkCache) { inkCache.keys.removeAll { it.startsWith(target.path + File.separator) } }
            val last = state.getAndUpdate { it.withLessons(listOf(lesson), listOfNotNull(notebook)) }.lesson(lesson.id)
            saveNotebooks()
            if (replaced != null) {
                keepComing(replaced, lesson.id, last)
                // It can have been changed until now, and that is in no file yet.
                if (last != null) writes.put("lesson in ${replaced.name}") {
                    if (replaced.exists()) File(replaced, LESSON_FILE).writeLesson(last)
                }
            }
        }
        flush()
    }

    /** Moves [folder] to where the files of a lesson belong. What is there goes to the trash, and is returned. */
    private fun putInPlace(folder: File, lessonId: String): File? = synchronized(moving) {
        val target = lessonFolder(lessonId)
        val old = if (target.exists()) File(trash, newId()) else null
        // A capture that is just coming in needs it.
        File(folder, "media").mkdirs()
        if (old != null) putAside(target, old, now())
        target.parentFile?.mkdirs()
        if (!folder.renameTo(target)) {
            // What was there goes back, now or when that is possible again.
            if (old?.renameTo(target) == false && movedTo.putIfAbsent(lessonId, old) == null) moveBack(lessonId)
            throw IOException("Cannot move $lessonId into place")
        }
        movedTo.remove(lessonId)
        moves++
        old
    }

    /**
     * Takes over the pictures of captures that are just coming in. They are in the folder that was [replaced],
     * and their pages will look for them in the new one. [known] is the lesson that was replaced.
     */
    private fun keepComing(replaced: File, lessonId: String, known: Lesson?) {
        // Of a lesson that could not be read, nobody knows what belongs to it.
        if (known == null && File(replaced, LESSON_FILE).exists()) return
        val names = known?.withRemoved()?.mediaNames().orEmpty()
        File(replaced, "media").listFiles().orEmpty().filterNot { it.name in names }.forEach { it.renameTo(mediaFile(lessonId, it.name)) }
    }

    /** Moves a folder into the trash. */
    private fun putAside(folder: File, target: File, at: Long) {
        trash.mkdirs()
        // Both before it moves: they decide how long it stays there.
        File(folder, DELETED_FILE).delete()
        folder.setLastModified(at)
        if (!folder.renameTo(target)) throw IOException("Cannot move ${folder.name} to the trash")
        moves++
    }

    /** What is in the trash, by folder. Null for what cannot be read. */
    private fun readTrash(): Map<File, DeletedLesson?> = trash.listFiles().orEmpty().associateWith { folder ->
        try {
            val note = File(folder, DELETED_FILE)
            val gone = if (note.exists()) json.decodeFromString(DeletedLesson.serializer(), note.readText())
            // It could not be written, or this is a version that was replaced.
            else DeletedLesson(readLesson(folder), null, folder.lastModified())
            gone.copy(lesson = gone.lesson.withoutOldPages(), folder = folder.name)
        } catch (failure: Exception) {
            Log.e(TAG, "Could not read what was deleted in ${folder.name}", failure)
            null
        }
    }

    /** Leaves out what nobody would miss, because it was never used or because a later version has it all. */
    private fun List<DeletedLesson>.worthKeeping(library: Library): List<DeletedLesson> = filter { gone ->
        fun Lesson.hasAll() = id == gone.lesson.id && includes(gone.lesson)
        // Of the same version, the one that was deleted last is kept.
        gone.lesson.isUsed && library.lesson(gone.lesson.id)?.hasAll() != true &&
            none { it.lesson.hasAll() && (it.deletedAt > gone.deletedAt || !gone.lesson.includes(it.lesson)) && it !== gone }
    }

    private fun readLesson(folder: File): Lesson = json.decodeFromString(Lesson.serializer(), File(folder, LESSON_FILE).readText())

    private fun read(): Library {
        val lessons = File(root, "lessons").listFiles().orEmpty().mapNotNull { folder ->
            try {
                if (File(folder, LESSON_FILE).exists()) readLesson(folder).withoutOldPages() else null
            } catch (failure: Exception) {
                // Left on disk untouched, so a later version can still recover it.
                Log.e(TAG, "Could not read lesson ${folder.name}", failure)
                null
            }
        }
        val index = try {
            val file = File(root, "library.json")
            if (file.exists()) json.decodeFromString(NotebookIndex.serializer(), file.readText()) else NotebookIndex()
        } catch (failure: Exception) {
            Log.e(TAG, "Could not read the list of notebooks", failure)
            // The lessons come back without it, but the names and the sections are only in there.
            File(root, "library.json").keepDamaged()
            NotebookIndex()
        }
        return Library(loaded = true, notebooks = index.notebooks).withLessons(lessons)
    }

    /** Adds or replaces lessons, and adds those of [notebooks] that are missing, at [index] or at the end. */
    private fun Library.withLessons(lessons: List<Lesson>, notebooks: List<Notebook> = emptyList(), index: Int = -1): Library {
        val ids = lessons.mapTo(HashSet()) { it.id }
        // Lessons are never lost with their notebook: they come back under a new one.
        val recovered = lessons.map { Notebook(id = it.notebookId, name = "Recovered notes", cover = Cover.Slate) }
        val missing = (notebooks + recovered).distinctBy { it.id }.filter { notebook(it.id) == null }
        val at = if (index in this.notebooks.indices) index else this.notebooks.size
        return copy(
            notebooks = this.notebooks.take(at) + missing + this.notebooks.drop(at),
            lessons = this.lessons.filterNot { it.id in ids } + lessons,
        )
    }

    private fun Lesson.withoutOldPages(): Lesson {
        val old = now() - KEEP_DELETED_MS
        return if (removed.any { it.deletedAt < old }) copy(removed = removed.filter { it.deletedAt >= old }) else this
    }

    /**
     * Removes what nobody needs any more. Recent files stay, because they can belong to a capture or an
     * import that has just begun, and so does what cannot be read, because it might still be rescued.
     */
    private fun cleanUp(library: Library) {
        // Made in time, because this can fail when the storage is full.
        trash.mkdirs()
        val old = now() - KEEP_UNUSED_MS
        val deleted = readTrash()
        val kept = deleted.values.filterNotNull().worthKeeping(library)
        for ((folder, gone) in deleted) {
            val limit = if (gone == null || gone in kept) now() - KEEP_DELETED_MS else old
            if (folder.lastModified() < limit) folder.deleteRecursively()
        }
        for (lesson in library.lessons) {
            val all = lesson.withRemoved()
            val used = all.mediaNames() + all.inkOwners().map { "$it.ink" }
            listOf("media", "ink").forEach { kind ->
                File(lessonFolder(lesson.id), kind).listFiles()
                    ?.filter { it.name !in used && !it.name.endsWith(".damaged") && it.lastModified() < old }
                    ?.forEach { it.delete() }
            }
        }
    }

    @Serializable
    private data class NotebookIndex(val version: Int = 1, val notebooks: List<Notebook> = emptyList())

    companion object {
        private const val TAG = "Sidebook"
        private const val INK_CACHE_SIZE = 48

        /** Stays free, so that there is always room for writing. */
        private const val RESERVE = 50L * 1024 * 1024
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val KEEP_UNUSED_MS = 3 * DAY_MS
        private const val DELETED_FILE = "deleted.json"

        /** For how many days deleted lessons and pages can be put back. */
        const val KEEP_DELETED_DAYS = 30
        private const val KEEP_DELETED_MS = KEEP_DELETED_DAYS * DAY_MS

        /** Stands for the id of a deleted lesson where only its files are read, to show its pages. */
        fun inTrash(folder: String) = "../trash/$folder"

        const val LESSON_FILE = "lesson.json"

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = false
            classDiscriminator = "kind"
        }
    }
}
