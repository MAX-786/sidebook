package io.github.max786.sidebook.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Hit
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.PagePreview
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal val CardShape = RoundedCornerShape(10.dp)

/** Cards show lessons as sheets of A4 on their side. */
internal const val PAGE_SHAPE = 1.414f

/** What the menu of a lesson can do. */
internal class LessonActions(
    val onCapture: (Lesson) -> Unit,
    val onRename: (Lesson) -> Unit,
    val onMove: (Lesson) -> Unit,
    /** Starts choosing several lessons, with this one. */
    val onChoose: (Lesson) -> Unit,
    val onShare: (Lesson) -> Unit,
    val onDelete: (Lesson) -> Unit,
)

@Composable
internal fun LessonCard(
    lesson: Lesson,
    actions: LessonActions,
    menu: Boolean,
    onMenu: (Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** Null while no lessons are being chosen. */
    chosen: Boolean? = null,
    detail: String = "${countOf(lesson.pages.size, "page")}, ${relativeDay(lesson.editedAt)}",
) {
    val colors = Theme.colors
    Column(modifier) {
        Box {
            PageCard(lesson.id, lesson.pages.firstOrNull(), onOpen)
            if (chosen != null) ChosenMark(chosen)
        }
        Row(Modifier.padding(top = 10.dp)) {
            Column(Modifier.weight(1f).padding(start = 1.dp)) {
                Text(lesson.title, style = Type.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    detail,
                    style = Type.meta,
                    color = colors.inkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
            Box {
                SbIconButton(Icons.More, "More for ${lesson.title}", { onMenu(true) }, size = 40.dp, iconSize = 20.dp, tint = colors.inkSoft)
                Popover(menu, onDismiss = { onMenu(false) }) {
                    fun then(action: (Lesson) -> Unit): () -> Unit = {
                        onMenu(false)
                        action(lesson)
                    }
                    MenuItem("Capture into this lesson", then(actions.onCapture), icon = Icons.Capture)
                    MenuItem("Rename", then(actions.onRename), icon = Icons.Write)
                    MenuItem("Move", then(actions.onMove), icon = Icons.Move)
                    MenuItem("Choose several", then(actions.onChoose), icon = Icons.Check)
                    MenuItem("Share, print or save", then(actions.onShare), icon = Icons.Share)
                    MenuItem("Delete", then(actions.onDelete), icon = Icons.Trash)
                }
            }
        }
    }
}

/** Shows on a card whether the lesson is among the chosen ones. */
@Composable
private fun BoxScope.ChosenMark(chosen: Boolean) {
    val colors = Theme.colors
    if (chosen) Box(Modifier.matchParentSize().border(3.dp, colors.ink, CardShape))
    Box(
        Modifier
            .align(Alignment.TopStart)
            .padding(10.dp)
            .size(28.dp)
            .background(if (chosen) colors.ink else colors.sheet, CircleShape)
            .border(1.5.dp, if (chosen) colors.ink else colors.inkFaint, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (chosen) Icon(Icons.Check, "Chosen", tint = colors.sheet, modifier = Modifier.size(18.dp))
    }
}

/** A page lying on the desk. Upright pages show their upper half. */
@Composable
internal fun PageCard(lessonId: String, page: Page?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(PAGE_SHAPE)
            .shadow(if (colors.isDark) 0.dp else 2.dp, CardShape)
            .pressable(CardShape, onClick = onClick)
            .background(colors.paper)
            .clipToBounds(),
    ) {
        if (page != null) PagePreview(lessonId, page, Modifier.fillMaxWidth().aspectRatio(page.width / page.height))
        Box(Modifier.matchParentSize().border(1.dp, colors.ink.copy(alpha = 0.1f), CardShape))
    }
}

/** A page that contains what was searched for. */
@Composable
internal fun PageHit(hit: Hit.OnPage, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        PageCard(hit.lesson.id, hit.page, onOpen)
        Text(hit.snippet, style = Type.name, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        Text(
            "Page ${hit.number} of ${hit.lesson.title}",
            style = Type.meta,
            color = Theme.colors.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Shown on the button while the tab is on the screen. */
@Composable
internal fun LiveDot() {
    Box(Modifier.size(9.dp).background(Theme.colors.signal, CircleShape))
}

private val weekday = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val dayOfYear = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val fullDate = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

internal fun relativeDay(ms: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    return when (val ago = ChronoUnit.DAYS.between(day, today)) {
        0L -> "edited today"
        1L -> "yesterday"
        in 2L..6L -> day.format(weekday)
        else -> day.format(if (ago in 7..300) dayOfYear else fullDate)
    }
}
