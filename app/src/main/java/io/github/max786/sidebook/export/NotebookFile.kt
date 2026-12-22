package io.github.max786.sidebook.export

import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Frame
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.NotesRepository.Touch
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.SecondVersion
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.data.TextBox
import io.github.max786.sidebook.data.copyId
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.ink.InkCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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
 * sidebook.json                 the notebooks, the ids of all lessons, and which version of the format this is
 * lessons/<id>/media/<name>
 * lessons/<id>/ink/<id>.ink
 * lessons/<id>/lesson.json      the last of a lesson, so that one that was cut off is missed
 * ```
 */
class NotebookFile(private val notes: NotesRepository, private val workFolder: File) {
    private val adding = Mutex()

    /** Writes [lessonIds] with their notebooks, and the notebooks in [notebookIds] even if they are empty. */
    suspend fun write(
        lessonIds: List<String>,
        output: OutputStream,
        notebookIds: Set<String> = emptySet(),
        onProgress: (Float) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        val lessons = lessonIds.mapNotNull(::share)
        val library = notes.library.value
        // With a full storage, some of it stays in memory only. That is read from there.
        notes.flush()
        val used = lessons.mapTo(HashSet()) { it.notebookId } + notebookIds
        val index = Index(
            notebooks = library.notebooks.filter { it.id in used }.map { notebook ->
                val sections = notebook.sections.filter { section -> notebook.id in notebookIds || lessons.any { it.sectionId == section.id } }
                // A backup goes on where it was. Whoever gets lessons from somebody else begins anew.
                val current = notebook.currentSectionId.takeIf { notebook.id in notebookIds }
                notebook.copy(sections = sections.map { it.copy(folded = false) }, currentSectionId = current)
            },
            lessons = lessons.map { it.id },
        )
        val total = lessons.sumOf(::sizeOf).coerceAtLeast(1)
        var written = 0L
        ZipOutputStream(output.buffered(BUFFER)).use { zip ->
            zip.text(INDEX, NotesRepository.json.encodeToString(Index.serializer(), index))
            for (lesson in lessons) {
                val folder = "lessons/${lesson.id}"
                // Pictures, clips and ink are packed already. Packing them again only costs time.
                zip.setLevel(Deflater.NO_COMPRESSION)
                val unsaved = lesson.inkOwners().mapNotNull { id -> notes.unsavedInk(lesson.id, id)?.let { inkName(id) to it } }.toMap()
                for (name in filesOf(lesson) - unsaved.keys) {
                    // The user can go on deleting things while a long backup runs.
                    val content = notes.open(lesson.id, name) ?: continue
                    content.use { input ->
                        zip.putNextEntry(ZipEntry("$folder/$name"))
                        input.copyWatched(zip, coroutineContext) { count ->
                            written += count
                            onProgress((written.toFloat() / total).coerceAtMost(1f))
                        }
                        zip.closeEntry()
                    }
                }
                for ((name, layers) in unsaved) {
                    if (layers.isEmpty()) continue
                    zip.putNextEntry(ZipEntry("$folder/$name"))
                    InkCodec.write(zip, layers)
                    zip.closeEntry()
                }
                zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                val sent = lesson.copy(removed = emptyList())
                zip.text("$folder/${NotesRepository.LESSON_FILE}", NotesRepository.json.encodeToString(Lesson.serializer(), sent))
            }
        }
    }

    /**
     * A lesson as it is now, to be sent. Both sides remember this version, to tell later which one came from
     * which. That happens in one step, because the user can go on writing while a file is made.
     */
    private fun share(lessonId: String): Lesson? {
        var sent: Lesson? = null
        notes.updateLesson(lessonId, Touch.Nothing) { lesson ->
            lesson.copy(shared = (lesson.shared + lesson.changedAt).distinct().takeLast(MOST_SHARED)).also { sent = it }
        }
        return sent
    }

    /** About how large the file for these lessons will be, in bytes. */
    suspend fun sizeOf(lessonIds: List<String>): Long = withContext(Dispatchers.IO) { lessonIds.mapNotNull(notes::lesson).sumOf(::sizeOf) }

    private fun sizeOf(lesson: Lesson): Long = filesOf(lesson).sumOf { File(notes.lessonFolder(lesson.id), it).length() }

    /** The names of all files that can belong to a lesson. */
    private fun filesOf(lesson: Lesson): List<String> = lesson.mediaNames().map { "media/$it" } + lesson.inkOwners().map(::inkName)

    private fun inkName(ownerId: String) = "ink/$ownerId.ink"

    /**
     * Unpacks a file and compares it with the library, without changing anything yet.
     * Throws [UnreadableFile] with a reason that can be shown.
     */
    suspend fun open(input: InputStream): Incoming = withContext(Dispatchers.IO) {
        // A folder of its own, because the file before this one can still be on its way in.
        val folder = File(workFolder, newId())
        var index: Index? = null
        val lessons = LinkedHashMap<String, Lesson>()
        val damaged = HashSet<String>()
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
                            val lesson = readLesson(lessonId, zip.readText())
                            if (lesson != null) lessons[lessonId] = lesson else damaged += lessonId
                        }
                        // The pattern leaves no room for names that point outside the work folder.
                        FILE_ENTRY.matches(entry.name) -> {
                            val file = File(folder, entry.name)
                            file.parentFile?.mkdirs()
                            file.outputStream().use { zip.copyWatched(it, coroutineContext) { checkSpace(folder) } }
                        }
                    }
                }
            }
            val found = index ?: throw UnreadableFile("This is not a Sidebook file.")
            // A file that ends between two lessons looks complete. Files made before this list existed are taken as they are.
            if (!(lessons.keys + damaged).containsAll(found.lessons.orEmpty())) throw UnreadableFile(INCOMPLETE)
            if (lessons.isEmpty() && damaged.isNotEmpty()) throw UnreadableFile(DAMAGED)
            // Also for a lesson without any files, so that a folder that is missing later is noticed.
            lessons.keys.forEach { File(folder, "lessons/$it").mkdirs() }
            val library = notes.ready()
            val hasNewPlaces = emptyIn(found.notebooks, lessons.values).any { (theirs, sections) ->
                val here = library.like(theirs, found.notebooks)
                here == null || sections.any { here.like(it, theirs) == null }
            }
            Incoming(folder, found.notebooks, lessons.values.map { Item(it, compare(library, found.notebooks, it).first) }, damaged.size, hasNewPlaces)
        } catch (failure: Exception) {
            folder.deleteRecursively()
            throw when (failure) {
                is IllegalArgumentException -> UnreadableFile(DAMAGED)
                is EOFException, is ZipException -> UnreadableFile(INCOMPLETE)
                else -> failure
            }
        }
    }

    /** Null when it is damaged. That must not keep the others in the file from being opened. */
    private fun readLesson(id: String, text: String): Lesson? = try {
        NotesRepository.json.decodeFromString(Lesson.serializer(), text).copy(removed = emptyList()).takeIf { it.id == id && it.isSafe() }
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Adds what [open] found. Returns the id of the notebook to show. One file after the other. */
    suspend fun add(incoming: Incoming): String? = adding.withLock {
        try {
            val lessons = incoming.items.map { it.lesson }
            val empty = emptyIn(incoming.notebooks, lessons)
            // First, or they would come in the order of the lessons that need them.
            incoming.notebooks
                .filter { theirs -> theirs in empty || lessons.any { it.notebookId == theirs.id && notes.lesson(it.id) == null } }
                .forEach { meet(it, incoming.notebooks) }
            lessons.forEach { add(it, incoming) }
            for ((theirs, sections) in empty) {
                val notebook = meet(theirs, incoming.notebooks)
                sections.forEach { meet(it, theirs, notebook.id) }
            }
            val shown = lessons.firstOrNull()?.let { notes.lesson(it.id)?.notebookId }
            shown ?: incoming.notebooks.firstNotNullOfOrNull { notes.library.value.like(it, incoming.notebooks)?.id }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { discard(incoming) }
        }
    }

    private suspend fun add(theirs: Lesson, incoming: Incoming) {
        val folder = File(incoming.folder, "lessons/${theirs.id}")
        val shared = theirs.shared + theirs.changedAt
        // Compared once more, because the lesson can have been changed here while the file was open.
        val (change, mine) = compare(notes.library.value, incoming.notebooks, theirs)
        when (change) {
            Change.Same, Change.Older -> Unit
            Change.New -> notes.adopt(theirs.placedBy(incoming.notebooks).copy(shared = shared), folder)
            Change.Moved -> {
                val placed = theirs.placedBy(incoming.notebooks)
                notes.updateLesson(theirs.id, Touch.Nothing) { it.placedLike(placed) }
            }
            Change.Newer -> if (mine != null) {
                if (mine.id != theirs.id) {
                    notes.adopt(separate(theirs, mine.id, folder).placedLike(mine).copy(openedAt = mine.openedAt, shared = shared), folder)
                    return
                }
                val place = if (isMoved(notes.library.value, incoming.notebooks, mine, theirs)) theirs.placedBy(incoming.notebooks) else mine
                val lastPageId = mine.lastPageId?.takeIf { id -> theirs.pages.any { it.id == id } } ?: theirs.lastPageId
                // When it was open last, on which page, and what was deleted is a matter of this device.
                val lesson = theirs.placedLike(place).copy(openedAt = mine.openedAt, lastPageId = lastPageId, removed = mine.removed, shared = shared)
                notes.adopt(lesson, folder)
            }
            Change.Both -> if (mine != null) {
                // The id is always the same for the same version, so opening a file twice does not add it twice.
                val copy = separate(theirs, copyId(theirs.id, theirs.changedAt), folder).placedLike(mine).copy(shared = shared)
                notes.adopt(copy, folder)
                putBehind(mine, copy)
            }
        }
    }

    /** The other version of a lesson that was changed on both devices, as a lesson of its own. */
    private suspend fun separate(theirs: Lesson, id: String, folder: File): Lesson {
        val second = SecondVersion.of(theirs, id, "${theirs.title} (other device)")
        withContext(Dispatchers.IO) { second.copyInk(folder) }
        return second.lesson
    }

    /**
     * The notebooks without lessons, and those with sections without lessons, together with these sections.
     * They are only in a file when they were meant to be, in a backup.
     */
    private fun emptyIn(notebooks: List<Notebook>, lessons: Collection<Lesson>): Map<Notebook, List<Section>> = notebooks
        .associateWith { notebook -> notebook.sections.filter { section -> lessons.none { it.notebookId == notebook.id && it.sectionId == section.id } } }
        .filter { (notebook, sections) -> sections.isNotEmpty() || lessons.none { it.notebookId == notebook.id } }

    private fun putBehind(lesson: Lesson, copy: Lesson) {
        val group = notes.library.value.groupsIn(lesson.notebookId).firstOrNull { group -> group.lessons.any { it.id == lesson.id } } ?: return
        val next = group.lessons.filter { it.id != copy.id }.run { getOrNull(indexOfFirst { it.id == lesson.id } + 1) }
        notes.fileLessons(listOf(copy.id), lesson.notebookId, group.section?.id, before = next?.id)
    }

    /** A lesson from a file with its place on this device. The place is made if there is none yet. */
    private fun Lesson.placedBy(notebooks: List<Notebook>): Lesson {
        val theirNotebook = notebooks.firstOrNull { it.id == notebookId } ?: return copy(sectionId = null)
        val notebook = meet(theirNotebook, notebooks)
        val theirSection = theirNotebook.section(sectionId) ?: return copy(notebookId = notebook.id, sectionId = null)
        return copy(notebookId = notebook.id, sectionId = meet(theirSection, theirNotebook, notebook.id).id)
    }

    /** The notebook here that stands for theirs, which is one of [inFile]. */
    private fun meet(theirs: Notebook, inFile: List<Notebook>): Notebook =
        notes.library.value.like(theirs, inFile) ?: theirs.copy(sections = emptyList()).also { notes.putNotebook(it) }

    /** The section here that stands for theirs. A new one is put between the same neighbours. */
    private fun meet(section: Section, theirs: Notebook, notebookId: String): Section {
        val here = notes.notebook(notebookId) ?: return section
        here.like(section, theirs)?.let { return it }
        val index = theirs.sections.indexOf(section)
        fun placeOf(other: Section) = here.sections.indexOf(here.like(other, theirs)).takeIf { it >= 0 }
        val at = theirs.sections.take(index).asReversed().firstNotNullOfOrNull(::placeOf)?.plus(1)
            ?: theirs.sections.drop(index + 1).firstNotNullOfOrNull(::placeOf)
            ?: here.sections.size
        notes.updateNotebook(notebookId) { it.copy(sections = it.sections.take(at) + section + it.sections.drop(at)) }
        return section
    }

    private fun Library.like(theirs: Notebook, inFile: List<Notebook>): Notebook? =
        notebook(theirs.id) ?: notebooks.namedLike(theirs, inFile, Notebook::id, Notebook::name)

    private fun Notebook.like(theirs: Section, inFile: Notebook): Section? =
        section(theirs.id) ?: sections.namedLike(theirs, inFile.sections, Section::id, Section::name)

    /**
     * The same name is the same subject, even if it was made on another device. But a name can also occur
     * twice on one device. So nothing that has its own id in the file stands for something else in it, and
     * only the first one with a name stands for the one here.
     */
    private fun <T> List<T>.namedLike(theirs: T, inFile: List<T>, id: (T) -> String, name: (T) -> String): T? {
        val hasName = { other: T -> name(other).equals(name(theirs), ignoreCase = true) }
        if (inFile.first(hasName) != theirs) return null
        return firstOrNull { here -> hasName(here) && inFile.none { id(it) == id(here) } }
    }

    private fun Lesson.placedLike(other: Lesson) =
        copy(notebookId = other.notebookId, sectionId = other.sectionId, position = other.position, filedAt = other.filedAt)

    /** Removes the unpacked files of [incoming] when it will not be added. */
    fun discard(incoming: Incoming) {
        incoming.folder.deleteRecursively()
    }

    /** What their version of a lesson means for this device, and the lesson here that it changes. */
    private fun compare(library: Library, notebooks: List<Notebook>, theirs: Lesson): Pair<Change, Lesson?> {
        val mine = library.lesson(theirs.id) ?: return Change.New to null
        when {
            mine.changedAt == theirs.changedAt -> return (if (isMoved(library, notebooks, mine, theirs)) Change.Moved else Change.Same) to mine
            // This device had their version before, and went on from it.
            theirs.changedAt in mine.shared -> return Change.Older to mine
            // They had the version that is here, and went on from it.
            mine.changedAt in theirs.shared -> return Change.Newer to mine
        }
        // One of their versions can be here already, as a lesson of its own.
        if (library.lesson(copyId(theirs.id, theirs.changedAt)) != null) return Change.Same to mine
        val copies = theirs.shared.mapNotNull { library.lesson(copyId(theirs.id, it)) }
        if (copies.any { theirs.changedAt == it.changedAt || theirs.changedAt in it.shared }) return Change.Same to mine
        // It takes the place of the one before it, unless that was changed here.
        copies.firstOrNull { it.changedAt in theirs.shared }?.let { return Change.Newer to it }
        return Change.Both to mine
    }

    /**
     * True when their lesson was put into another place after mine was, inside the same notebook.
     * Which notebook a lesson belongs to stays a decision of this device.
     */
    private fun isMoved(library: Library, notebooks: List<Notebook>, mine: Lesson, theirs: Lesson): Boolean {
        val theirNotebook = notebooks.firstOrNull { it.id == theirs.notebookId } ?: return false
        val notebook = library.like(theirNotebook, notebooks)
        if (theirs.filedAt <= mine.filedAt || notebook?.id != mine.notebookId) return false
        val theirSection = theirNotebook.section(theirs.sectionId)
        val section = theirSection?.let { notebook.like(it, theirNotebook) ?: it }
        return section?.id != notebook.section(mine.sectionId)?.id || theirs.position != mine.position
    }

    private fun checkSpace(folder: File) {
        if (folder.usableSpace < RESERVE) throw UnreadableFile("There is not enough free storage to open this file.")
    }

    /**
     * Names in the file become names of files here, so nothing but plain names is accepted. Its numbers
     * have to be possible ones, because a page that cannot be shown would stop the app at every start.
     */
    private fun Lesson.isSafe(): Boolean =
        inkOwners().all(PLAIN_ID::matches) && mediaNames().all(MEDIA_NAME::matches) && PLAIN_ID.matches(id) &&
            pages.haveOwn { it.id } && pages.all { it.isSafe() } && (position == null || position in -MOST_POSITION..MOST_POSITION)

    private fun Page.isSafe(): Boolean = width in PAGE_SIDE && height in PAGE_SIDE && elements.haveOwn { it.id } && elements.all { element ->
        element.frame.isSafe() && when (element) {
            is TextBox -> element.isSafe()
            is Clip -> element.isSafe()
            else -> true
        }
    }

    private fun Clip.isSafe(): Boolean {
        fun isPart(startMs: Long, endMs: Long) = startMs in 0..endMs && endMs <= LONGEST_CLIP_MS
        return durationMs in 0..LONGEST_CLIP_MS && videoWidth in VIDEO_SIDE && videoHeight in VIDEO_SIDE && speed in SPEED &&
            loop?.let { isPart(it.startMs, it.endMs) } != false && marks.haveOwn { it.id } &&
            marks.all { mark -> isPart(mark.startMs, mark.endMs) && mark.texts.all { it.isSafe() } }
    }

    private fun TextBox.isSafe(): Boolean = frame.isSafe() && size > 0f && size <= MOST_TEXT_SIZE

    private fun Frame.isSafe(): Boolean = x in -MOST_WIDTH..MOST_WIDTH && y in -MOST_HEIGHT..MOST_HEIGHT &&
        width > 0f && width <= MOST_WIDTH && height > 0f && height <= MOST_HEIGHT

    private fun <T> List<T>.haveOwn(id: (T) -> String): Boolean = distinctBy(id).size == size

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

    /** What is in a file. Its ink and media wait in [folder] until they are added or discarded. */
    class Incoming(
        internal val folder: File,
        val notebooks: List<Notebook>,
        val items: List<Item>,
        /** How many lessons are left out, because they are damaged. */
        val damaged: Int,
        private val hasNewPlaces: Boolean,
    ) {
        val hasNews: Boolean get() = hasNewPlaces || items.any { it.change != Change.Same && it.change != Change.Older }
    }

    /** [message] can be shown to the user. */
    class UnreadableFile(override val message: String) : IOException(message)

    @Serializable
    private data class Index(
        val version: Int = VERSION,
        val notebooks: List<Notebook> = emptyList(),
        /** The ids of all lessons in the file. */
        val lessons: List<String>? = null,
    )

    companion object {
        const val EXTENSION = "sidebook"
        private const val VERSION = 1
        private const val INDEX = "sidebook.json"
        private const val MOST_SHARED = 32
        private const val MOST_TEXT = 32 * 1024 * 1024
        private const val BUFFER = 64 * 1024
        private const val RESERVE = 50L * 1024 * 1024
        private const val INCOMPLETE = "This file is incomplete. Send it again."
        private const val DAMAGED = "This file is damaged and cannot be opened."
        private val PLAIN_ID = Regex("[A-Za-z0-9-]{1,64}")
        private val MEDIA_NAME = Regex("[A-Za-z0-9-]{1,64}\\.[a-z0-9]{2,5}")
        private val LESSON_ENTRY = Regex("lessons/([A-Za-z0-9-]{1,64})/lesson\\.json")
        private val FILE_ENTRY = Regex("lessons/[A-Za-z0-9-]{1,64}/(ink|media)/[A-Za-z0-9-]{1,64}\\.[a-z0-9]{2,5}")

        // Far beyond everything the app makes itself. Text that was pasted can be very long, though.
        private val PAGE_SIDE = 200f..5_000f
        private val VIDEO_SIDE = 1..20_000
        private val SPEED = 0.1f..4f
        private const val MOST_WIDTH = 20_000f
        private const val MOST_HEIGHT = 1_000_000f
        private const val MOST_TEXT_SIZE = 10_000f
        private const val MOST_POSITION = 1e15
        private const val LONGEST_CLIP_MS = 24L * 60 * 60 * 1000

        private fun ZipOutputStream.text(name: String, content: String) {
            putNextEntry(ZipEntry(name))
            write(content.toByteArray())
            closeEntry()
        }

        private fun InputStream.readText(): String {
            val bytes = readNBytesCompat(MOST_TEXT + 1)
            if (bytes.size > MOST_TEXT) throw UnreadableFile(DAMAGED)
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
    }
}

/** Copies everything unless [context] is cancelled. [onCopied] gets the number of bytes of each step. */
internal fun InputStream.copyWatched(output: OutputStream, context: CoroutineContext, onCopied: (Int) -> Unit) {
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) return
        output.write(buffer, 0, count)
        context.ensureActive()
        onCopied(count)
    }
}
