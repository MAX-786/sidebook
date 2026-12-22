package io.github.max786.sidebook.ui.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuDivider
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.countOf
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

/** What the menu of a section can do. */
internal class SectionActions(
    /** Goes to where the section is in its notebook. */
    val onOpen: (notebookId: String, Section) -> Unit,
    val onCapture: (Section) -> Unit,
    val onNewLesson: (Section) -> Unit,
    val onChooseLessons: (Section) -> Unit,
    val onPractice: (Section) -> Unit,
    val onShare: (Section, List<Lesson>) -> Unit,
    val onRename: (Section) -> Unit,
    val onMove: (Section, by: Int) -> Unit,
    val onRemove: (Section) -> Unit,
    val onFold: (Section) -> Unit,
)

@Composable
internal fun SectionHeading(
    section: Section,
    lessons: List<Lesson>,
    isFirst: Boolean,
    isLast: Boolean,
    isTarget: Boolean,
    actions: SectionActions,
    modifier: Modifier = Modifier,
) {
    val colors = Theme.colors
    val shape = RoundedCornerShape(12.dp)
    val turn by animateFloatAsState(
        if (section.folded) 0f else 90f,
        tween(if (LocalReducedMotion.current) 0 else 180, easing = EaseOutStrong),
        label = "fold",
    )
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().background(if (isTarget) colors.selected else colors.sheet, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .semantics {
                    heading()
                    stateDescription = if (section.folded) "Closed" else "Open"
                }
                .pressable(shape, pressedScale = 0.99f, label = if (section.folded) "Open" else "Close") { actions.onFold(section) }
                .heightIn(min = 52.dp)
                .padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Forward, null, tint = colors.inkSoft, modifier = Modifier.size(20.dp).rotate(turn))
            // The number goes below a name that needs the whole line.
            FlowRow(
                Modifier.weight(1f).padding(start = 8.dp, top = 5.dp, bottom = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(section.name, style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(countOf(lessons.size, "lesson"), style = Type.bodySoft, color = colors.inkSoft, maxLines = 1)
            }
        }
        Box {
            SbIconButton(Icons.More, "More for ${section.name}", { menu = true }, tint = colors.inkSoft)
            Popover(menu, onDismiss = { menu = false }) {
                fun then(action: (Section) -> Unit): () -> Unit = {
                    menu = false
                    action(section)
                }
                val flagged = lessons.sumOf { lesson -> lesson.pages.count { it.flagged } }
                MenuItem("Capture a new lesson here", then(actions.onCapture), icon = Icons.Capture)
                MenuItem("New lesson here", then(actions.onNewLesson), icon = Icons.Plus)
                MenuItem("Bring lessons here", then(actions.onChooseLessons), icon = Icons.Move)
                if (lessons.isNotEmpty()) {
                    MenuDivider()
                    if (flagged > 0) MenuItem("Practise ${countOf(flagged, "marked page")}", then(actions.onPractice), icon = Icons.FlagOn)
                    MenuItem("Share, print or save", then { actions.onShare(it, lessons) }, icon = Icons.Share)
                }
                MenuDivider()
                MenuItem("Rename", then(actions.onRename), icon = Icons.Write)
                if (!isFirst) MenuItem("Move up", then { actions.onMove(it, -1) }, icon = Icons.Up)
                if (!isLast) MenuItem("Move down", then { actions.onMove(it, 1) }, icon = Icons.Down)
                MenuItem("Remove section", then(actions.onRemove), icon = Icons.Trash, detail = if (lessons.isEmpty()) null else "Its lessons stay in the notebook")
            }
        }
    }
}

/** Takes the place of the lessons in a section that has none. */
@Composable
internal fun EmptySection(
    section: Section,
    canChoose: Boolean,
    /** New lessons go here when nothing else is said. */
    isNext: Boolean,
    isTarget: Boolean,
    actions: SectionActions,
    modifier: Modifier = Modifier,
) {
    val colors = Theme.colors
    FlowRow(
        modifier
            .fillMaxWidth()
            .background(if (isTarget) colors.selected else colors.desk.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .heightIn(min = 76.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            when {
                canChoose -> "Hold a lesson and drag it here, or choose several at once."
                isNext -> "New lessons go here."
                else -> "No lessons yet."
            },
            style = Type.bodySoft,
            color = colors.inkSoft,
            // With less room for its words than this, the button goes below them.
            modifier = Modifier.weight(1f).widthIn(min = 110.dp * LocalDensity.current.fontScale),
        )
        if (canChoose) SbButton("Choose lessons", { actions.onChooseLessons(section) }, kind = ButtonKind.Quiet)
        else SbButton("New lesson", { actions.onNewLesson(section) }, kind = ButtonKind.Quiet)
    }
}

/** A section below the tab of the open notebook, like a line in a table of contents. */
@Composable
internal fun SectionLine(section: Section, lessons: Int, isTarget: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .fillMaxWidth()
            .pressable(shape, pressedScale = 0.985f, onClick = onClick)
            .background(if (isTarget) colors.sheet else colors.desk, shape)
            .height(42.dp)
            .padding(start = 19.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(section.name, style = Type.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("$lessons", style = Type.meta, color = colors.inkSoft, modifier = Modifier.padding(start = 10.dp))
    }
}
