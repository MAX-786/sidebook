package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.PageFlow
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.data.PenSettings
import io.github.max786.sidebook.data.Settings
import io.github.max786.sidebook.data.formatTime
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.MenuDivider
import io.github.max786.sidebook.ui.kit.MenuItem
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

internal val BarHeight = 64.dp

/** In a window that is less wide, the tools lie below the page instead of in the bar. */
internal val ToolsInBar = 640.dp

/** What they take there. */
internal val ToolsHeight = 62.dp

/** Above the page while writing. */
@Composable
internal fun WriteBar(
    model: LessonModel,
    title: String,
    subtitle: String,
    width: Dp,
    pen: PenSettings,
    onPen: ((PenSettings) -> PenSettings) -> Unit,
    /** The page that is open, when others can be in sight as well. */
    number: Int?,
    onBack: () -> Unit,
    onTitle: (() -> Unit)?,
    onDone: () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    // With little room, the tools move to the left to keep clear of the buttons on the right.
    val center = width >= 1000.dp
    Box(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 10.dp)) {
        if (center) ToolGroup(model, pen, onPen, number, compact = false, modifier = Modifier.align(Alignment.Center))
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            SbIconButton(Icons.Back, "Back", onBack)
            BoxWithConstraints(Modifier.weight(1f)) {
                when {
                    width < ToolsInBar -> if (maxWidth >= 56.dp) Title(title, subtitle, onTitle)
                    // All tools with all colours need this much.
                    !center -> ToolGroup(model, pen, onPen, number, compact = maxWidth < 460.dp, modifier = Modifier.padding(start = 4.dp))
                    width >= 1040.dp -> Title(title, subtitle, onTitle, Modifier.widthIn(max = min(250.dp, width / 2 - 290.dp)))
                }
            }
            SbIconButton(Icons.Undo, "Undo", model::undo, enabled = model.canUndo || model.editing != null)
            SbIconButton(Icons.Redo, "Redo", model::redo, enabled = model.canRedo)
            // Everything in the menu is about pages with all their text.
            MoreButton(onOpen = model::finishText, menu)
            SbButton("Done", onDone, Modifier.padding(start = 6.dp))
        }
    }
}

/** Above the page while reading. A tap on the page hides it. */
@Composable
internal fun ReadBar(
    title: String,
    subtitle: String,
    width: Dp,
    /** Null behind the last page. */
    page: Page?,
    hasPages: Boolean,
    notesHidden: Boolean,
    onBack: () -> Unit,
    onTitle: (() -> Unit)?,
    onOpenMoment: () -> Unit,
    onFlag: () -> Unit,
    onHideNotes: (() -> Unit)?,
    onCapture: (() -> Unit)?,
    onWrite: () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SbIconButton(Icons.Back, "Back", onBack)
        Box(Modifier.weight(1f)) { Title(title, subtitle, onTitle) }
        if (page != null) {
            val position = page.moment?.positionMs
            if (position != null && width >= 720.dp) {
                SbButton("Video at ${formatTime(position)}", onOpenMoment, kind = ButtonKind.Quiet, icon = Icons.OpenVideo, modifier = Modifier.padding(end = 6.dp))
            }
            SbIconButton(
                if (page.flagged) Icons.FlagOn else Icons.Flag,
                if (page.flagged) "Marked for practice. Remove mark" else "Mark for practice",
                onFlag,
            )
            if (onHideNotes != null) {
                SbIconButton(
                    if (notesHidden) Icons.EyeOff else Icons.Eye,
                    if (notesHidden) "Show my notes" else "Hide my notes to test yourself",
                    onHideNotes,
                )
            }
        }
        if (hasPages) MoreButton(menu = menu)
        if (onCapture != null) SbIconButton(Icons.Capture, "Capture more from the video", onCapture, tint = Theme.colors.signal)
        if (page != null) SbButton("Write", onWrite, Modifier.padding(start = 6.dp), icon = if (width >= 480.dp) Icons.Write else null)
    }
}

@Composable
private fun Title(title: String, subtitle: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressable(shape, label = "Rename", pressedScale = 0.985f, onClick = onClick) else Modifier)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(title, style = Type.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        // Large letters leave room for the name only.
        val hasRoom = with(LocalDensity.current) {
            Type.name.lineHeight.toDp() + Type.meta.lineHeight.toDp() + 8.dp <= BarHeight
        }
        if (subtitle.isNotEmpty() && hasRoom) {
            Text(subtitle, style = Type.meta, color = Theme.colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MoreButton(onOpen: () -> Unit = {}, menu: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SbIconButton(
            Icons.More, "More",
            onClick = {
                onOpen()
                open = true
            },
        )
        Popover(open, onDismiss = { open = false }) { menu { open = false } }
    }
}

internal class PageMenuActions(
    val onPaper: (Paper) -> Unit,
    val onAddPicture: () -> Unit,
    val onTurn: () -> Unit,
    val onDuplicate: (() -> Unit)?,
    val onDelete: () -> Unit,
    val onOverview: () -> Unit,
    val onOpenVideo: (() -> Unit)?,
    /** Null when there is a button for it already. */
    val onHideNotes: (() -> Unit)?,
    /** Null when there is a button for it already. */
    val onCapture: (() -> Unit)?,
    val onShare: (() -> Unit)?,
    /** Starts a new lesson with this page. Null when it is the first one, or not in a lesson. */
    val onSplit: (() -> Unit)?,
    val onFlow: (PageFlow) -> Unit,
    val onFingerDraws: (Boolean) -> Unit,
)

@Composable
internal fun PageMenu(
    page: Page?,
    /** When other pages can be in sight as well, it says which one it is about. */
    number: Int?,
    settings: Settings,
    writing: Boolean,
    actions: PageMenuActions,
    close: () -> Unit,
) {
    fun then(action: () -> Unit): () -> Unit = {
        close()
        action()
    }
    Column(verticalArrangement = Arrangement.Top) {
        if (page != null) {
            val named = if (number == null) "this page" else "page $number"
            val short = if (number == null) "page" else "page $number"
            PaperSection(if (number == null) "Paper" else "Paper of page $number", page.paper) { actions.onPaper(it) }
            MenuDivider()
            MenuItem("Add a picture", then(actions.onAddPicture), icon = Icons.Image)
            MenuItem(if (page.isLandscape) "Make $named upright" else "Make $named wide", then(actions.onTurn), icon = Icons.Page)
            if (actions.onDuplicate != null) MenuItem("Duplicate $short", then(actions.onDuplicate), icon = Icons.Copy)
            if (actions.onSplit != null) MenuItem("Start a new lesson at $named", then(actions.onSplit), icon = Icons.Split)
            MenuItem("Delete $short", then(actions.onDelete), icon = Icons.Trash)
            MenuDivider()
        }
        MenuItem("All pages", then(actions.onOverview), icon = Icons.Contents)
        val scrolls = settings.flow == PageFlow.Down
        MenuItem(
            "Continuous scroll",
            then { actions.onFlow(if (scrolls) PageFlow.Sideways else PageFlow.Down) },
            icon = Icons.Scroll,
            checked = scrolls,
        )
        if (!writing && page != null && actions.onHideNotes != null) MenuItem("Hide my notes", then(actions.onHideNotes), icon = Icons.Eye)
        if (actions.onOpenVideo != null) MenuItem("Open the video", then(actions.onOpenVideo), icon = Icons.OpenVideo)
        if (!writing && actions.onCapture != null) MenuItem("Capture more from the video", then(actions.onCapture), icon = Icons.Capture)
        if (actions.onShare != null) MenuItem("Share, print or save", then(actions.onShare), icon = Icons.Share)
        if (writing) {
            val draws = settings.drawWithFinger
            MenuItem("Draw with a finger", { actions.onFingerDraws(!draws) }, icon = Icons.Hand, checked = draws)
        }
    }
}
