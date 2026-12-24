package io.github.max786.sidebook.data

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import kotlin.math.abs

@Serializable
data class Settings(
    // Capture
    val tap: TapAction = TapAction.WholeScreen,
    val afterCapture: AfterCapture = AfterCapture.OpenPage,
    val pauseVideo: Boolean = true,
    val clipSound: Boolean = true,
    val clipSeconds: Int = 60,
    /** The parts of the screen that were chosen, the last one first. */
    val areas: List<ChosenArea> = emptyList(),
    /** The lesson that was captured into last. */
    val captureLessonId: String? = null,
    /**
     * Otherwise everything goes into the lesson of [captureLessonId], see [oneLesson]. The first version stored a switch
     * as "lessonPerVideo", which was only about the next video of a playlist.
     */
    @SerialName("captureByVideo")
    val lessonPerVideo: Boolean = true,

    // The tab at the edge of the screen
    val tabOpacity: Float = 0.38f,
    val tabOnRight: Boolean = true,
    /** Distance from the top as a fraction of the screen height. */
    val tabPosition: Float = 0.4f,
    /** The button for capturing is among the quick settings. Android tells this only when it changes. */
    val tileAdded: Boolean = false,

    // Pages
    val layout: CaptureLayout = CaptureLayout.NotesBeside,
    val paper: Paper = Paper.Ruled,
    val flow: PageFlow = PageFlow.Down,

    // Writing
    /** Null until the user decides: fingers draw until a pen touches the screen for the first time. */
    val fingerDraws: Boolean? = null,
    val penSeen: Boolean = false,
    val pen: PenSettings = PenSettings(),

    // App
    val theme: ThemeChoice = ThemeChoice.System,
    val lastNotebookId: String? = null,
    /** Short explanations that were shown once and need not come back. */
    val hintsSeen: Set<String> = emptySet(),

    // New versions
    val tellsNewVersions: Boolean = true,
    val versionLookedAt: Long = 0,
    /** The version that the user was told about last, and when that was. */
    val versionDeclined: Int = 0,
    val versionDeclinedAt: Long = 0,

    // Support
    val asksForSupport: Boolean = true,
    /** The time from which on the user may be asked for support. 0 until the app was opened once. */
    val supportAskAfter: Long = 0,
) {
    val drawWithFinger: Boolean get() = fingerDraws ?: !penSeen

    /** The part that was chosen while the screen, or the side of it with the video, had this size. */
    fun areaFor(width: Int, height: Int, isBelow: Boolean = false): Area? = areas.firstOrNull { it.isFor(width, height, isBelow) }?.area

    fun withArea(area: Area, width: Int, height: Int, isBelow: Boolean = false): Settings =
        copy(areas = (listOf(ChosenArea(width, height, area, isBelow)) + areas.filterNot { it.isFor(width, height, isBelow) }).take(MOST_AREAS))
}

/** Enough for a device in both directions, with the screen divided in a few ways. */
private const val MOST_AREAS = 8

@Serializable
enum class TapAction { WholeScreen, Area }

@Serializable
enum class AfterCapture { OpenPage, KeepWatching }

@Serializable
enum class CaptureLayout { NotesBeside, NotesBelow, FullPage }

/** How one gets from page to page. */
@Serializable
enum class PageFlow {
    /** The pages lie below each other, as one long strip. */
    Down,

    /** They are turned one by one, like those of a book. */
    Sideways,
}

@Serializable
enum class ThemeChoice { System, Light, Dark }

/** Fractions of a width and a height. */
@Serializable
data class Area(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** A turned device or a divided screen shows the video in another place, so an [area] counts only where it was chosen. */
@Serializable
data class ChosenArea(
    val width: Int,
    val height: Int,
    val area: Area,
    /** In the lower one of two apps. The upper one is as high, but its video begins below the status bar. */
    val isBelow: Boolean = false,
) {
    /** The line between two apps does not always stop at quite the same place. */
    fun isFor(width: Int, height: Int, isBelow: Boolean): Boolean =
        isBelow == this.isBelow && abs(width - this.width) <= this.width / 40 && abs(height - this.height) <= this.height / 40
}

@Serializable
data class PenSettings(
    /** The three colours in the toolbar. The user can replace each of them. */
    val colors: List<Int> = listOf(PenColors.Blue, PenColors.Black, PenColors.Red),
    val colorIndex: Int = 0,
    val penSize: Float = 2.2f,
    val highlighterColors: List<Int> = listOf(PenColors.Yellow, PenColors.Mint, PenColors.Sky),
    val highlighterIndex: Int = 0,
    val highlighterSize: Float = 14f,
    val eraseWholeStrokes: Boolean = true,
    val textSize: Float = 18f,
    val textHand: Boolean = false,
    val clipColors: List<Int> = listOf(PenColors.Yellow, PenColors.White, PenColors.Red),
    val clipColorIndex: Int = 0,
    val clipPenSize: Float = 5f,
) {
    val color: Int get() = colors.getOrElse(colorIndex) { PenColors.Blue }
    val highlighterColor: Int get() = highlighterColors.getOrElse(highlighterIndex) { PenColors.Yellow }
    val clipColor: Int get() = clipColors.getOrElse(clipColorIndex) { PenColors.Yellow }
}

object PenColors {
    const val Blue = 0xFF1F3FA8.toInt()
    const val Black = 0xFF17191C.toInt()
    const val Red = 0xFFD8322A.toInt()
    const val Green = 0xFF1E7A4C.toInt()
    const val Orange = 0xFFE07A10.toInt()
    const val Pink = 0xFFD0407E.toInt()
    const val Brown = 0xFF7A4B2A.toInt()
    const val Grey = 0xFF6B7279.toInt()
    const val Yellow = 0xFFFFD23F.toInt()
    const val Mint = 0xFF5CD6A2.toInt()
    const val Sky = 0xFF5BB8F5.toInt()
    const val White = 0xFFFFFFFF.toInt()

    const val Rose = 0xFFFF9EBB.toInt()
    const val Peach = 0xFFFFB061.toInt()

    val forPaper = listOf(Blue, Black, Red, Green, Orange, Pink, Brown, Grey)
    val forHighlighter = listOf(Yellow, Mint, Sky, Rose, Peach)
    val forClip = listOf(Yellow, White, Red, Mint, Sky, Orange, Pink, Black)

    fun name(color: Int): String = when (color) {
        Blue -> "Blue"
        Black -> "Black"
        Red -> "Red"
        Green -> "Green"
        Orange -> "Orange"
        Pink -> "Pink"
        Brown -> "Brown"
        Grey -> "Grey"
        Yellow -> "Yellow"
        Mint -> "Mint"
        Sky -> "Sky blue"
        White -> "White"
        Rose -> "Rose"
        Peach -> "Peach"
        else -> "Colour"
    }
}

/** Settings are small and needed for the first frame, so they are read once, at start. */
class SettingsStore(private val file: File, scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val current = MutableStateFlow(read())
    private val changed = Channel<Unit>(Channel.CONFLATED)

    val state: StateFlow<Settings> = current.asStateFlow()
    val value: Settings get() = current.value

    init {
        scope.launch(Dispatchers.IO) {
            for (change in changed) {
                try {
                    file.writeTextAtomically(json.encodeToString(Settings.serializer(), current.value))
                } catch (failure: IOException) {
                    Log.w("Sidebook", "Could not save settings", failure)
                }
            }
        }
    }

    fun update(change: (Settings) -> Settings) {
        val before = current.value
        current.update(change)
        if (current.value != before) changed.trySend(Unit)
    }

    fun updatePen(change: (PenSettings) -> PenSettings) = update { it.copy(pen = change(it.pen)) }

    private fun read(): Settings = try {
        if (file.exists()) json.decodeFromString(Settings.serializer(), file.readText()) else Settings()
    } catch (failure: Exception) {
        Log.w("Sidebook", "Could not read settings, starting with the defaults", failure)
        file.keepDamaged()
        Settings()
    }
}
