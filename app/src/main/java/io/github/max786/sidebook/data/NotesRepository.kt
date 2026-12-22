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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * All notes, kept in plain files so that nothing but this folder is needed to restore them:
 *
 * ```
 * library.json                  the notebooks
 * lessons/<id>/lesson.json      a lesson and its pages
 * lessons/<id>/ink/<id>.ink     ink of one page, or of the marks on one clip
 * lessons/<id>/media/           screenshots and clips
 * trash/<id>/                   deleted lessons, removed for good after a while
 * ```
 *
 * The library is held in memory. Changes appear in [library] at once and are written to disk
 * shortly after, on one background thread, always the newest state of a file.
 */
class NotesRepository(
    private val root: File,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val state = MutableStateFlow(Library())
    private val writes = WriteQueue(scope)
    private val inkCache = object : LinkedHashMap<String, InkLayers>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, InkLayers>) = size > INK_CACHE_SIZE
    }

    val library: StateFlow<Library> = state.asStateFlow()

    /** Set while changes cannot be written, for example because the storage is full. */
    val saveFailed: StateFlow<Boolean> get() = writes.failing

    init {
        scope.launch(Dispatchers.IO) {
            val loaded = read()
            // Nothing can have been added yet: every change waits for ready().
            state.value = loaded
            cleanUp(loaded)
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

    /** Adds a section at the end. New lessons go there from now on. */
    fun addSection(notebookId: String, name: String): Section {
        val section = Section(id = newId(), name = name.trim())
        updateNotebook(notebookId) { it.copy(sections = it.sections + section, currentSectionId = section.id) }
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
        updateNotebook(notebookId) { it.copy(sections = it.sections - section, currentSectionId = it.currentSectionId.takeIf { id -> id != sectionId }) }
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
        val library = state.value
        val lessons = library.lessons.filter { it.notebookId == id }
        val deleted = Deleted(library.notebook(id), library.notebooks.indexOfFirst { it.id == id }, lessons)
        state.update { current ->
            current.copy(
                notebooks = current.notebooks.filterNot { it.id == id },
                lessons = current.lessons.filterNot { it.notebookId == id },
            )
        }
        saveNotebooks()
        lessons.forEach { moveToTrash(it, deleted.notebook) }
        return deleted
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

    /** Pass the result to [restore] to undo this. */
    fun deleteLessons(ids: List<String>): Deleted {
        val lessons = ids.mapNotNull(::lesson)
        state.update { library -> library.copy(lessons = library.lessons.filterNot { it.id in ids }) }
        lessons.forEach { moveToTrash(it, notebook(it.notebookId)) }
        return Deleted(null, -1, lessons)
    }

    /** The deleted lessons that can still be put back, the last one first. */
    suspend fun deletedLessons(): List<DeletedLesson> {
        flush()
        return withContext(Dispatchers.IO) {
            trash.listFiles().orEmpty().mapNotNull { folder ->
                val file = File(folder, DELETED_FILE)
                try {
                    if (file.exists()) json.decodeFromString(DeletedLesson.serializer(), file.readText()) else null
                } catch (failure: Exception) {
                    Log.e(TAG, "Could not read what was deleted in ${folder.name}", failure)
                    null
                }
            }
                // One that came back with a file from another device is not gone.
                .filter { lesson(it.lesson.id) == null }
                .sortedByDescending { it.deletedAt }
        }
    }

    /** Puts a deleted lesson back, together with its notebook if that is gone too. */
    fun restore(deleted: DeletedLesson) =
        restore(Deleted(deleted.notebook, state.value.notebooks.size, listOf(deleted.lesson)))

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
        writes.put("empty trash") { trash.listFiles()?.forEach { it.deleteRecursively() } }
    }

    fun restore(deleted: Deleted) {
        val ids = deleted.lessons.map { it.id }
        synchronized(inkCache) { ids.forEach { id -> inkCache.keys.removeAll { it.startsWith(lessonFolder(inTrash(id)).path) } } }
        // Queued after the move to the trash, so the folders are there to be moved back.
        writes.put("restore ${ids.joinToString()}") {
            ids.forEach { id ->
                val from = File(trash, id)
                if (from.exists() && !from.renameTo(lessonFolder(id))) throw IOException("Cannot restore $id")
                File(lessonFolder(id), DELETED_FILE).delete()
            }
        }
        state.update { library ->
            val notebooks = library.notebooks.toMutableList()
            if (deleted.notebook != null && library.notebook(deleted.notebook.id) == null) {
                notebooks.add(deleted.notebookIndex.coerceIn(0, notebooks.size), deleted.notebook)
            }
            library.copy(notebooks = notebooks, lessons = library.lessons.filterNot { it.id in ids } + deleted.lessons)
        }
        saveNotebooks()
        ids.forEach(::saveLesson)
    }

    /**
     * Takes in a lesson that came from a file. Its ink and media are ready in [folder], which is
     * moved into place. When the lesson is here already, the version it replaces goes to the trash.
     * Pages in [Lesson.removed] are those deleted on this device, so their files are here.
     */
    suspend fun adopt(lesson: Lesson, folder: File) {
        val target = lessonFolder(lesson.id)
        val removed = lesson.copy(pages = lesson.removed.map { it.page })
        val kept = removed.mediaNames().map { "media/$it" } + removed.inkOwners().map { "ink/$it.ink" }
        writes.exclusively {
            target.parentFile?.mkdirs()
            for (name in kept) {
                val file = File(target, name)
                if (file.exists() && !File(folder, name).exists()) file.copyTo(File(folder, name))
            }
            if (target.exists()) {
                trash.mkdirs()
                val old = File(trash, "${lesson.id}-${now()}")
                if (!target.renameTo(old)) throw IOException("Cannot move ${lesson.id} to the trash")
                old.setLastModified(now())
            }
            if (!folder.renameTo(target)) throw IOException("Cannot move ${lesson.id} into place")
        }
        synchronized(inkCache) { inkCache.keys.removeAll { it.startsWith(target.path) } }
        putLesson(lesson)
        flush()
    }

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
    class Deleted(val notebook: Notebook?, val notebookIndex: Int, val lessons: List<Lesson>)

    // Media and ink

    fun lessonFolder(lessonId: String): File = File(root, "lessons/$lessonId")

    fun mediaFile(lessonId: String, name: String): File = File(lessonFolder(lessonId), "media/$name")

    fun inkFile(lessonId: String, ownerId: String): File = File(lessonFolder(lessonId), "ink/$ownerId.ink")

    /** A new, empty place for a screenshot or a clip. */
    fun newMediaFile(lessonId: String, extension: String): File {
        val file = mediaFile(lessonId, "${newId()}.$extension")
        file.parentFile?.mkdirs()
        return file
    }

    /** The ink of a page or a clip. Empty when nothing was written on it. */
    suspend fun ink(lessonId: String, ownerId: String): InkLayers {
        val file = inkFile(lessonId, ownerId)
        synchronized(inkCache) { inkCache[file.path] }?.let { return it }
        return withContext(Dispatchers.IO) {
            val layers = try {
                if (file.exists()) file.inputStream().buffered().use(InkCodec::read) else emptyMap()
            } catch (failure: IOException) {
                // Set aside, so writing on this page again does not replace what might be rescued.
                Log.e(TAG, "Could not read ink of $ownerId", failure)
                file.renameTo(File(file.path + ".damaged"))
                emptyMap()
            }
            synchronized(inkCache) { inkCache.getOrPut(file.path) { layers } }
        }
    }

    fun saveInk(lessonId: String, ownerId: String, layers: InkLayers) {
        val file = inkFile(lessonId, ownerId)
        val content = layers.filterValues { it.isNotEmpty() }
        synchronized(inkCache) { inkCache[file.path] = content }
        writes.put(file.path) {
            when {
                // The lesson was moved to the trash in the meantime.
                !lessonFolder(lessonId).exists() -> Unit
                content.isEmpty() -> file.delete()
                else -> file.writeAtomically { InkCodec.write(it, content) }
            }
        }
    }

    /** Returns when everything changed so far is on disk. */
    suspend fun flush() = writes.flush()

    // Reading and writing

    private val trash get() = File(root, "trash")

    private fun saveNotebooks() = writes.put("notebooks") {
        val index = NotebookIndex(notebooks = state.value.notebooks)
        File(root, "library.json").writeTextAtomically(json.encodeToString(NotebookIndex.serializer(), index))
    }

    private fun saveLesson(id: String) = writes.put("lesson $id") {
        val lesson = state.value.lesson(id)
        if (lesson != null) {
            File(lessonFolder(id), LESSON_FILE).writeTextAtomically(json.encodeToString(Lesson.serializer(), lesson))
        }
    }

    private fun moveToTrash(lesson: Lesson, notebook: Notebook?) {
        val note = DeletedLesson(lesson, notebook, now())
        writes.put("trash ${lesson.id}") {
            val folder = lessonFolder(lesson.id)
            // Nobody will look for a lesson that was never used.
            if (lesson.pages.any { !it.isUntouched }) {
                File(folder, DELETED_FILE).writeTextAtomically(json.encodeToString(DeletedLesson.serializer(), note))
            }
            if (folder.exists()) {
                trash.mkdirs()
                val target = File(trash, lesson.id)
                target.deleteRecursively()
                if (!folder.renameTo(target)) throw IOException("Cannot move ${lesson.id} to the trash")
                target.setLastModified(note.deletedAt)
            }
        }
    }

    private fun read(): Library {
        val lessons = File(root, "lessons").listFiles().orEmpty().mapNotNull { folder ->
            val file = File(folder, LESSON_FILE)
            try {
                if (file.exists()) json.decodeFromString(Lesson.serializer(), file.readText()).withoutOldPages() else null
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
            NotebookIndex()
        }
        // Lessons are never lost with the list of notebooks: they come back under a new one.
        val known = index.notebooks.mapTo(HashSet()) { it.id }
        val missing = lessons.map { it.notebookId }.distinct().filterNot(known::contains)
            .map { Notebook(id = it, name = "Recovered notes", cover = Cover.Slate) }
        return Library(loaded = true, notebooks = index.notebooks + missing, lessons = lessons)
    }

    private fun Lesson.withoutOldPages(): Lesson {
        val old = now() - KEEP_DELETED_MS
        return if (removed.any { it.deletedAt < old }) copy(removed = removed.filter { it.deletedAt >= old }) else this
    }

    /** Removes files no page uses any more. Recent ones stay, an undo may still need them. */
    private fun cleanUp(library: Library) {
        val old = now() - KEEP_UNUSED_MS
        trash.listFiles()
            ?.filter { it.lastModified() < if (File(it, DELETED_FILE).exists()) now() - KEEP_DELETED_MS else old }
            ?.forEach { it.deleteRecursively() }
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
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val KEEP_UNUSED_MS = 3 * DAY_MS
        private const val DELETED_FILE = "deleted.json"

        /** For how many days deleted lessons and pages can be put back. */
        const val KEEP_DELETED_DAYS = 30
        private const val KEEP_DELETED_MS = KEEP_DELETED_DAYS * DAY_MS

        /** Stands for the id of a deleted lesson where only its files are read, to show its pages. */
        fun inTrash(lessonId: String) = "../trash/$lessonId"

        const val LESSON_FILE = "lesson.json"

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = false
            classDiscriminator = "kind"
        }
    }
}
