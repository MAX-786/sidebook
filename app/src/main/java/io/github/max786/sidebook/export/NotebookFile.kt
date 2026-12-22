package io.github.max786.sidebook.export

import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.data.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * Lessons in one file, to send to another device or to keep as a backup. It is a zip file:
 *
 * ```
 * sidebook.json                 the notebooks, and which version of the format this is
 * lessons/<id>/lesson.json
 * lessons/<id>/ink/<id>.ink
 * lessons/<id>/media/<name>
 * ```
 */
class NotebookFile(private val notes: NotesRepository, private val workFolder: File) {

    /** Writes [lessonIds] with their notebooks, and the notebooks in [notebookIds] even if they are empty. */
    suspend fun write(
        lessonIds: List<String>,
        output: OutputStream,
        notebookIds: Set<String> = emptySet(),
        onProgress: (Float) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        // Remembered by both sides, to tell later which version of a lesson came from which.
        for (id in lessonIds) notes.updateLesson(id, Touch.Nothing) { it.copy(shared = (it.shared + it.changedAt).distinct().takeLast(MOST_SHARED)) }
        notes.flush()
        val library = notes.library.value
        val lessons = lessonIds.mapNotNull(library::lesson)
        val used = lessons.mapTo(HashSet()) { it.notebookId } + notebookIds
        val index = Index(
            notebooks = library.notebooks.filter { it.id in used }.map { notebook ->
                val sections = notebook.sections.filter { section -> notebook.id in notebookIds || lessons.any { it.sectionId == section.id } }
                notebook.copy(sections = sections.map { it.copy(folded = false) }, currentSectionId = null)
            },
        )
        val files = lessons.associateWith(::filesOf)
        val total = files.values.sumOf { list -> list.sumOf { it.length() } }.coerceAtLeast(1)
        var written = 0L
        ZipOutputStream(output.buffered(BUFFER)).use { zip ->
            zip.text(INDEX, NotesRepository.json.encodeToString(Index.serializer(), index))
            for ((lesson, list) in files) {
                val folder = "lessons/${lesson.id}"
                val sent = lesson.copy(removed = emptyList())
                zip.text("$folder/${NotesRepository.LESSON_FILE}", NotesRepository.json.encodeToString(Lesson.serializer(), sent))
                // Pictures, clips and ink are packed already. Packing them again only costs time.
                zip.setLevel(Deflater.NO_COMPRESSION)
                for (file in list) {
                    zip.putNextEntry(ZipEntry("$folder/${file.parentFile?.name}/${file.name}"))
                    file.inputStream().use { input ->
                        input.copyWatched(zip, coroutineContext) { count ->
                            written += count
                            onProgress(written.toFloat() / total)
                        }
                    }
                    zip.closeEntry()
                }
                zip.setLevel(Deflater.DEFAULT_COMPRESSION)
            }
        }
    }

    /** About how large the file for these lessons will be, in bytes. */
    suspend fun sizeOf(lessonIds: List<String>): Long = withContext(Dispatchers.IO) {
        lessonIds.mapNotNull(notes::lesson).sumOf { lesson -> filesOf(lesson).sumOf { it.length() } }
    }

    private fun filesOf(lesson: Lesson): List<File> =
        (lesson.mediaNames().map { notes.mediaFile(lesson.id, it) } + lesson.inkOwners().map { notes.inkFile(lesson.id, it) }).filter { it.isFile }

    /**
     * Unpacks a file and compares it with the library, without changing anything yet.
     * Throws [UnreadableFile] with a reason that can be shown.
     */
    suspend fun open(input: InputStream): Incoming = withContext(Dispatchers.IO) {
        workFolder.deleteRecursively()
        workFolder.mkdirs()
        var index: Index? = null
        val lessons = ArrayList<Lesson>()
        try {
            ZipInputStream(input.buffered(BUFFER)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    coroutineContext.ensureActive()
                    val lessonId = LESSON_ENTRY.matchEntire(entry.name)?.groupValues?.get(1)
                    when {
                        entry.name == INDEX -> {
                            index = NotesRepository.json.decodeFromString(Index.serializer(), zip.readText())
                            if (index.version > VERSION) throw UnreadableFile("This file was made by a newer version of Sidebook. Update the app, then open it again.")
                        }
                        lessonId != null -> {
                            val lesson = NotesRepository.json.decodeFromString(Lesson.serializer(), zip.readText()).copy(removed = emptyList())
                            if (lesson.id == lessonId && lesson.isSafe()) lessons += lesson
                        }
                        // The pattern leaves no room for names that point outside the work folder.
                        FILE_ENTRY.matches(entry.name) -> {
                            val file = File(workFolder, entry.name)
                            file.parentFile?.mkdirs()
                            file.outputStream().use { zip.copyWatched(it, coroutineContext) { checkSpace() } }
                        }
                    }
                }
            }
        } catch (failure: Exception) {
            workFolder.deleteRecursively()
            throw when (failure) {
                is SerializationException, is IllegalArgumentException -> UnreadableFile("This file is damaged and cannot be opened.")
                is EOFException, is ZipException -> UnreadableFile("This file is incomplete. Send it again.")
                else -> failure
            }
        }
        val found = index ?: throw UnreadableFile("This is not a Sidebook file.")
        val library = notes.ready()
        Incoming(found.notebooks, lessons.map { Item(it, compare(library, found.notebooks, it)) })
    }

    /** Adds what [open] found. Returns the id of the notebook to show. */
    suspend fun add(incoming: Incoming): String? {
        for (item in incoming.items) {
            val theirs = item.lesson
            val notebook = incoming.notebooks.firstOrNull { it.id == theirs.notebookId }
            val folder = File(workFolder, "lessons/${theirs.id}")
            withContext(Dispatchers.IO) { folder.mkdirs() }
            val mine = notes.lesson(theirs.id)
            when (item.change) {
                Change.Same, Change.Older -> Unit
                Change.New -> notes.adopt(theirs.placedBy(notebook).copy(shared = theirs.shared + theirs.changedAt), folder)
                Change.Moved -> {
                    val placed = theirs.placedBy(notebook)
                    notes.updateLesson(theirs.id, Touch.Nothing) { it.placedLike(placed) }
                }
                Change.Newer -> if (mine != null) {
                    val place = if (isMoved(notes.library.value, incoming.notebooks, mine, theirs)) theirs.placedBy(notebook) else mine
                    val lastPageId = mine.lastPageId?.takeIf { id -> theirs.pages.any { it.id == id } } ?: theirs.lastPageId
                    // When it was open last, on which page, and what was deleted is a matter of this device.
                    val lesson = theirs.placedLike(place)
                        .copy(openedAt = mine.openedAt, lastPageId = lastPageId, removed = mine.removed, shared = theirs.shared + theirs.changedAt)
                    notes.adopt(lesson, folder)
                }
                Change.Both -> if (mine != null) {
                    val copy = separate(theirs, folder).placedLike(mine)
                    notes.adopt(copy, folder)
                    putBehind(mine, copy)
                }
            }
        }
        // Notebooks and sections without lessons are only in a file when they were meant to be, in a backup.
        for (theirs in incoming.notebooks) {
            val lessons = incoming.items.map { it.lesson }.filter { it.notebookId == theirs.id }
            val empty = theirs.sections.filter { section -> lessons.none { it.sectionId == section.id } }
            if (lessons.isEmpty() || empty.isNotEmpty()) {
                val notebook = meet(theirs)
                empty.forEach { meet(it, theirs, notebook.id) }
            }
        }
        withContext(Dispatchers.IO) { workFolder.deleteRecursively() }
        val shown = incoming.items.firstOrNull()?.let { notes.lesson(it.lesson.id)?.notebookId }
        return shown ?: incoming.notebooks.firstNotNullOfOrNull { notes.library.value.like(it)?.id }
    }

    private fun putBehind(lesson: Lesson, copy: Lesson) {
        val group = notes.library.value.groupsIn(lesson.notebookId).firstOrNull { group -> group.lessons.any { it.id == lesson.id } } ?: return
        val next = group.lessons.filter { it.id != copy.id }.run { getOrNull(indexOfFirst { it.id == lesson.id } + 1) }
        notes.fileLessons(listOf(copy.id), lesson.notebookId, group.section?.id, before = next?.id)
    }

    /** A lesson from a file with its place on this device. The place is made if there is none yet. */
    private fun Lesson.placedBy(theirNotebook: Notebook?): Lesson {
        if (theirNotebook == null) return copy(sectionId = null)
        val notebook = meet(theirNotebook)
        val theirSection = theirNotebook.section(sectionId) ?: return copy(notebookId = notebook.id, sectionId = null)
        return copy(notebookId = notebook.id, sectionId = meet(theirSection, theirNotebook, notebook.id).id)
    }

    /** The notebook here that stands for theirs. */
    private fun meet(theirs: Notebook): Notebook =
        notes.library.value.like(theirs) ?: theirs.copy(sections = emptyList()).also { notes.putNotebook(it) }

    /** The section here that stands for theirs. A new one is put between the same neighbours. */
    private fun meet(section: Section, theirs: Notebook, notebookId: String): Section {
        val here = notes.notebook(notebookId) ?: return section
        here.like(section)?.let { return it }
        val index = theirs.sections.indexOf(section)
        fun placeOf(other: Section) = here.sections.indexOf(here.like(other)).takeIf { it >= 0 }
        val at = theirs.sections.take(index).asReversed().firstNotNullOfOrNull(::placeOf)?.plus(1)
            ?: theirs.sections.drop(index + 1).firstNotNullOfOrNull(::placeOf)
            ?: here.sections.size
        notes.updateNotebook(notebookId) { it.copy(sections = it.sections.take(at) + section + it.sections.drop(at)) }
        return section
    }

    // The same name is the same subject, even if it was made on another device.

    private fun Library.like(theirs: Notebook): Notebook? =
        notebook(theirs.id) ?: notebooks.firstOrNull { it.name.equals(theirs.name, ignoreCase = true) }

    private fun Notebook.like(theirs: Section): Section? =
        section(theirs.id) ?: sections.firstOrNull { it.name.equals(theirs.name, ignoreCase = true) }

    private fun Lesson.placedLike(other: Lesson) =
        copy(notebookId = other.notebookId, sectionId = other.sectionId, position = other.position, filedAt = other.filedAt)

    fun discard() {
        workFolder.deleteRecursively()
    }

    private fun compare(library: Library, notebooks: List<Notebook>, theirs: Lesson): Change {
        val mine = library.lesson(theirs.id)
        return when {
            mine == null -> Change.New
            mine.changedAt == theirs.changedAt -> if (isMoved(library, notebooks, mine, theirs)) Change.Moved else Change.Same
            // This device had their version before, and went on from it.
            theirs.changedAt in mine.shared -> Change.Older
            // They had the version that is here, and went on from it.
            mine.changedAt in theirs.shared -> Change.Newer
            library.lesson(copyId(theirs)) != null -> Change.Same
            else -> Change.Both
        }
    }

    /**
     * True when their lesson was put into another place after mine was, inside the same notebook.
     * Which notebook a lesson belongs to stays a decision of this device.
     */
    private fun isMoved(library: Library, notebooks: List<Notebook>, mine: Lesson, theirs: Lesson): Boolean {
        val theirNotebook = notebooks.firstOrNull { it.id == theirs.notebookId } ?: return false
        val notebook = library.like(theirNotebook)
        if (theirs.filedAt <= mine.filedAt || notebook?.id != mine.notebookId) return false
        val theirSection = theirNotebook.section(theirs.sectionId)
        val section = theirSection?.let { notebook.like(it) ?: it }
        return section?.id != notebook.section(mine.sectionId)?.id || theirs.position != mine.position
    }

    /** The other version of a lesson that was changed on both devices, as a lesson of its own. */
    private fun separate(theirs: Lesson, folder: File): Lesson {
        val ids = theirs.inkOwners().associateWith { newId() }
        for ((old, new) in ids) File(folder, "ink/$old.ink").let { if (it.exists()) it.renameTo(File(folder, "ink/$new.ink")) }
        return theirs.copy(
            id = copyId(theirs),
            title = "${theirs.title} (other device)",
            shared = emptyList(),
            lastPageId = ids[theirs.lastPageId],
            pages = theirs.pages.map { page ->
                page.copy(id = ids.getValue(page.id), elements = page.elements.map { if (it is Clip) it.copy(id = ids.getValue(it.id)) else it })
            },
        )
    }

    /** Always the same for the same version, so opening a file twice does not add it twice. */
    private fun copyId(lesson: Lesson) = UUID.nameUUIDFromBytes("${lesson.id}@${lesson.changedAt}".toByteArray()).toString()

    private fun checkSpace() {
        if (workFolder.usableSpace < RESERVE) throw UnreadableFile("There is not enough free storage to open this file.")
    }

    /** Names in the file become names of files here, so nothing but plain names is accepted. */
    private fun Lesson.isSafe(): Boolean =
        inkOwners().all(PLAIN_ID::matches) && mediaNames().all(MEDIA_NAME::matches) && PLAIN_ID.matches(id)

    enum class Change {
        New,

        /** The same version is here already. */
        Same,

        /** The same version, but they have put it into another section or order since. */
        Moved,

        /** The version here goes further. */
        Older,

        /** The version in the file goes further. */
        Newer,

        /** Changed on both devices. Both versions are kept. */
        Both,
    }

    class Item(val lesson: Lesson, val change: Change)

    class Incoming(val notebooks: List<Notebook>, val items: List<Item>) {
        val hasNews: Boolean get() = items.any { it.change != Change.Same && it.change != Change.Older }
    }

    /** [message] can be shown to the user. */
    class UnreadableFile(override val message: String) : IOException(message)

    @Serializable
    private data class Index(val version: Int = VERSION, val notebooks: List<Notebook> = emptyList())

    companion object {
        const val EXTENSION = "sidebook"
        private const val VERSION = 1
        private const val INDEX = "sidebook.json"
        private const val MOST_SHARED = 32
        private const val MOST_TEXT = 32 * 1024 * 1024
        private const val BUFFER = 64 * 1024
        private const val RESERVE = 50L * 1024 * 1024
        private val PLAIN_ID = Regex("[A-Za-z0-9-]{1,64}")
        private val MEDIA_NAME = Regex("[A-Za-z0-9-]{1,64}\\.[a-z0-9]{2,5}")
        private val LESSON_ENTRY = Regex("lessons/([A-Za-z0-9-]{1,64})/lesson\\.json")
        private val FILE_ENTRY = Regex("lessons/[A-Za-z0-9-]{1,64}/(ink|media)/[A-Za-z0-9-]{1,64}\\.[a-z0-9]{2,5}")

        private fun ZipOutputStream.text(name: String, content: String) {
            putNextEntry(ZipEntry(name))
            write(content.toByteArray())
            closeEntry()
        }

        private fun InputStream.readText(): String {
            val bytes = readNBytesCompat(MOST_TEXT + 1)
            if (bytes.size > MOST_TEXT) throw UnreadableFile("This file is damaged and cannot be opened.")
            return bytes.decodeToString()
        }

        /** Like readNBytes, which Android only has from version 13. */
        private fun InputStream.readNBytesCompat(most: Int): ByteArray {
            val result = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER)
            while (result.size() < most) {
                val count = read(buffer, 0, minOf(buffer.size, most - result.size()))
                if (count < 0) break
                result.write(buffer, 0, count)
            }
            return result.toByteArray()
        }

        private fun InputStream.copyWatched(output: OutputStream, context: CoroutineContext, onCopied: (Int) -> Unit) {
            val buffer = ByteArray(BUFFER)
            while (true) {
                val count = read(buffer)
                if (count < 0) return
                output.write(buffer, 0, count)
                context.ensureActive()
                onCopied(count)
            }
        }
    }
}
