package io.github.max786.sidebook.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import io.github.max786.sidebook.ui.kit.ring
import io.github.max786.sidebook.ui.theme.LightColors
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
    detail: String,
) {
    val colors = Theme.colors
    val touches = remember { MutableInteractionSource() }
    Column(modifier) {
        Box(Modifier.ring(chosen == true, corner = 10.dp)) {
            PageCard(lesson.id, lesson.pages.firstOrNull(), touches, onOpen)
            if (chosen != null) ChosenMark(chosen)
        }
        Row {
            Column(
                Modifier
                    .weight(1f)
                    .semantics { if (chosen != null) selected = chosen }
                    .nameOf(touches, onOpen)
                    .padding(start = 1.dp, top = 10.dp),
            ) {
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
            Box(Modifier.padding(top = 10.dp)) {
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

/** Shows on a card whether the lesson is among the chosen ones. It lies on paper, which is light in both themes. */
@Composable
private fun BoxScope.ChosenMark(chosen: Boolean) {
    val colors = LightColors
    Box(
        Modifier
            .align(Alignment.TopStart)
            .padding(10.dp)
            .size(28.dp)
            .background(if (chosen) colors.ink else colors.sheet, CircleShape)
            .border(1.5.dp, if (chosen) colors.ink else colors.inkFaint, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (chosen) Icon(Icons.Check, contentDescription = null, tint = colors.sheet, modifier = Modifier.size(18.dp))
    }
}

/** The name below a card. Touching it is the same as touching the card, and screen readers read it instead. */
private fun Modifier.nameOf(card: MutableInteractionSource, onOpen: () -> Unit): Modifier =
    focusProperties { canFocus = false }.clickable(card, indication = null, role = Role.Button, onClick = onOpen)

/** A page lying on the desk. Upright pages show their upper half. */
@Composable
private fun PageCard(lessonId: String, page: Page?, touches: MutableInteractionSource, onOpen: () -> Unit) {
    val colors = Theme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(PAGE_SHAPE)
            .shadow(if (colors.isDark) 0.dp else 2.dp, CardShape)
            .clearAndSetSemantics { }
            .pressable(CardShape, interactions = touches, onClick = onOpen)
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
    val touches = remember { MutableInteractionSource() }
    Column(modifier) {
        PageCard(hit.lesson.id, hit.page, touches, onOpen)
        Column(Modifier.fillMaxWidth().nameOf(touches, onOpen).padding(start = 1.dp, top = 10.dp)) {
            Text(hit.snippet, style = Type.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "Page ${hit.number} of ${hit.lesson.title}",
                style = Type.meta,
                color = Theme.colors.inkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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

/** "6 pages, edited today". Two cards beside each other on a phone have no room for "edited". */
internal fun sizeAndDay(lesson: Lesson, isNarrow: Boolean): String =
    "${countOf(lesson.pages.size, "page")}, ${if (isNarrow) "" else "edited "}${dayOf(lesson.editedAt)}"

/** For example "yesterday", "Monday" or "3 Oct". */
internal fun dayOf(ms: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    return when (val ago = ChronoUnit.DAYS.between(day, today)) {
        0L -> "today"
        1L -> "yesterday"
        in 2L..6L -> day.format(weekday)
        else -> day.format(if (ago in 7..300) dayOfYear else fullDate)
    }
}
