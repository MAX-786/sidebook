package io.github.max786.sidebook.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.util.UUID

/** A subject, for example "Piano". Shown as an index tab in the library. */
@Serializable
data class Notebook(
    val id: String,
    val name: String,
    val cover: Cover = Cover.Green,
    val createdAt: Long = 0,
    /** In the order they are shown. */
    val sections: List<Section> = emptyList(),
    /** The section used last. New lessons go there unless another one is chosen. */
    val currentSectionId: String? = null,
) {
    fun section(id: String?): Section? = sections.firstOrNull { it.id == id }
}

/** A group of lessons inside a notebook, for example one unit of a course. */
@Serializable
data class Section(
    val id: String,
    val name: String,
    /** Only its heading is shown. */
    val folded: Boolean = false,
)

@Serializable
enum class Cover { Green, Brick, Navy, Mustard, Slate, Teal, Plum, Brown }

/** The notes for one video. */
@Serializable
data class Lesson(
    val id: String,
    val notebookId: String,
    val title: String,
    val createdAt: Long = 0,
    /** The last change to a page. */
    val editedAt: Long = 0,
    /** The last change of any kind, a new name for example. Tells versions of a lesson apart. */
    val changedAt: Long = 0,
    val openedAt: Long = 0,
    /** Versions of this lesson that were sent to another device or came from one, by [changedAt]. */
    val shared: List<Long> = emptyList(),
    val source: VideoSource? = null,
    val pages: List<Page> = emptyList(),
    /** The page that was open last, so reopening a lesson returns to it. */
    val lastPageId: String? = null,
    /** Null, or a section that was removed, means the lesson is in the notebook but in no section. */
    val sectionId: String? = null,
    /** Its place among the lessons around it, on the scale of [createdAt]. Null until it is moved. */
    val position: Double? = null,
    /** When it was last put into another place. */
    val filedAt: Long = 0,
    /** Pages the user deleted. They are kept for a while and never sent to another device. */
    val removed: List<RemovedPage> = emptyList(),
) {
    /** Lessons come in the order they were made until the user moves them. */
    val order: Double get() = position ?: createdAt.toDouble()

    /** Tells which lesson the user was at last. Captures also count when the page was not opened. */
    val usedAt: Long get() = maxOf(editedAt, openedAt)

    /** There is something in it that can be missed. Pages that were deleted lately count, too. */
    val isUsed: Boolean get() = removed.isNotEmpty() || pages.any { !it.isUntouched }

    /** Names of the pictures, clips and stills on the pages. */
    fun mediaNames(): Set<String> = pages.flatMapTo(LinkedHashSet()) { page ->
        page.pictureNames() + page.elements.filterIsInstance<Clip>().map { it.file }
    }

    /** Everything that can have ink of its own: the pages, and the clips on them. */
    fun inkOwners(): Set<String> = pages.flatMapTo(LinkedHashSet()) { page ->
        page.elements.filterIsInstance<Clip>().map { it.id } + page.id
    }

    /** With the deleted pages among the others, to find all files that are still needed. */
    fun withRemoved(): Lesson = copy(pages = pages + removed.map { it.page })
}

@Serializable
data class RemovedPage(val page: Page, val index: Int, val deletedAt: Long)

/** What is written down about a deleted lesson, so that it can be put back into its place. */
@Serializable
data class DeletedLesson(
    val lesson: Lesson,
    /** Null when nobody knows it any more. */
    val notebook: Notebook?,
    val deletedAt: Long,
    /** Name of the folder in the trash that holds its files. */
    @Transient val folder: String = "",
)

@Serializable
data class VideoSource(
    val url: String? = null,
    val title: String? = null,
    /** Package name of the app the video was playing in. */
    val app: String? = null,
) {
    val isKnown: Boolean get() = url != null || title != null

    fun isNamed(name: String): Boolean = title != null && isSameVideo(title, name)
}

/** Players and share menus do not always write a name in quite the same way. */
fun isSameVideo(one: String, other: String): Boolean = plain(one) == plain(other)

private fun plain(name: String) = name.removeSuffix(" - YouTube").trim().replace(spaces, " ").lowercase()

private val spaces = Regex("\\s+")

/**
 * One sheet of paper. All positions on a page are in points (1/72 inch) from its top left corner,
 * so a page looks the same on every screen and in print.
 */
@Serializable
data class Page(
    val id: String,
    val width: Float = A4_LONG,
    val height: Float = A4_SHORT,
    val paper: Paper = Paper.Ruled,
    val elements: List<Element> = emptyList(),
    /** Marked by the user as worth practising. */
    val flagged: Boolean = false,
    /** Where the video was when this page was captured. */
    val moment: Moment? = null,
    val createdAt: Long = 0,
    /** Changes with every edit, ink included. Page previews are cached under it. */
    val editedAt: Long = 0,
) {
    val isLandscape: Boolean get() = width > height

    /** An empty page that was laid out for the user and has not been used. */
    val isUntouched: Boolean get() = elements.isEmpty() && moment == null && !flagged && editedAt == createdAt

    /** The images to read before this page can be drawn. A clip is drawn as its still. */
    fun pictureNames(): List<String> = elements.mapNotNull { element ->
        when (element) {
            is Picture -> element.file
            is Clip -> element.poster
            is TextBox -> null
        }
    }

    companion object {
        const val A4_LONG = 842f
        const val A4_SHORT = 595f
    }
}

@Serializable
enum class Paper { Plain, Ruled, Grid, Dots, Staff }

/** A point in a video that a page belongs to. */
@Serializable
data class Moment(
    val positionMs: Long? = null,
    val title: String? = null,
    val url: String? = null,
    val app: String? = null,
) {
    /** The name of the video. Without a position it can be the name of an advertisement, which must not get into the notes. */
    val video: String? get() = title?.takeIf { positionMs != null }
}

@Serializable
data class Frame(val x: Float, val y: Float, val width: Float, val height: Float) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height

    fun contains(px: Float, py: Float): Boolean = px in x..right && py in y..bottom

    fun offset(dx: Float, dy: Float): Frame = copy(x = x + dx, y = y + dy)
}

/** Something placed on a page. Ink is not an element: it is stored in its own file. */
@Serializable
sealed interface Element {
    val id: String
    val frame: Frame

    fun withFrame(frame: Frame): Element
}

/** A screenshot, or an image the user added. */
@Serializable
@SerialName("picture")
data class Picture(
    override val id: String,
    override val frame: Frame,
    /** Name of the image in the lesson's media folder. */
    val file: String,
) : Element {
    override fun withFrame(frame: Frame) = copy(frame = frame)
}

/** A short recording that can be played, slowed down and written on. */
@Serializable
@SerialName("clip")
data class Clip(
    override val id: String,
    override val frame: Frame,
    val file: String,
    /** A still from the clip, shown until it plays. */
    val poster: String,
    val durationMs: Long,
    /** Size of the video in pixels. Marks and their ink use these coordinates. */
    val videoWidth: Int,
    val videoHeight: Int,
    val hasSound: Boolean = false,
    val marks: List<Mark> = emptyList(),
    /** The part that repeats. Null while the clip simply plays to its end. */
    val loop: Loop? = null,
    val speed: Float = 1f,
) : Element {
    override fun withFrame(frame: Frame) = copy(frame = frame)
}

@Serializable
data class Loop(val startMs: Long, val endMs: Long)

/**
 * A note written on a clip, shown while the clip plays through [startMs]..[endMs].
 * Its ink is stored in the clip's ink file, in the layer named after [id].
 */
@Serializable
data class Mark(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    /** Shown for the whole clip. The times are kept in case this is switched off again. */
    val whole: Boolean = false,
    val texts: List<TextBox> = emptyList(),
) {
    fun isShownAt(positionMs: Long): Boolean = whole || positionMs in startMs until endMs
}

/** Typed text. The height of [frame] follows from the text; it is stored so layout can use it. */
@Serializable
@SerialName("text")
data class TextBox(
    override val id: String,
    override val frame: Frame,
    val text: String,
    val size: Float = 18f,
    val color: Int,
    val hand: Boolean = false,
) : Element {
    override fun withFrame(frame: Frame) = copy(frame = frame)
}

/** For example 0:09.4, for places inside a clip. */
fun formatTenths(ms: Long): String = "${formatTime(ms)}.${ms / 100 % 10}"

/** For example 4:07 or 1:02:03. */
fun formatTime(ms: Long): String {
    val seconds = ms / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}

fun newId(): String = UUID.randomUUID().toString()

/** Everything the app knows, except ink and media, which are read when they are needed. */
data class Library(
    val loaded: Boolean = false,
    val notebooks: List<Notebook> = emptyList(),
    val lessons: List<Lesson> = emptyList(),
) {
    fun notebook(id: String): Notebook? = notebooks.firstOrNull { it.id == id }

    fun lesson(id: String): Lesson? = lessons.firstOrNull { it.id == id }

    /** The lessons of a notebook in the order of a book, section by section. */
    fun lessonsIn(notebookId: String): List<Lesson> = groupsIn(notebookId).flatMap { it.lessons }

    /** First the lessons that are in no section, then every section, empty ones too. */
    fun groupsIn(notebookId: String): List<LessonGroup> {
        val sections = notebook(notebookId)?.sections.orEmpty()
        val bySection = lessons.filter { it.notebookId == notebookId }
            .sortedWith(compareBy({ it.order }, { it.createdAt }, { it.id }))
            .groupBy { lesson -> lesson.sectionId.takeIf { id -> sections.any { it.id == id } } }
        return listOf(LessonGroup(null, bySection[null].orEmpty())) + sections.map { LessonGroup(it, bySection[it.id].orEmpty()) }
    }
}

class LessonGroup(val section: Section?, val lessons: List<Lesson>)
