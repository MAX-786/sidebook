package io.github.max786.sidebook.ui.library

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.R
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Notebook
import io.github.max786.sidebook.data.Section
import io.github.max786.sidebook.ui.kit.EaseOutStrong
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.countOf
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.ui.theme.color
import kotlinx.coroutines.flow.first

@Composable
fun Brand(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Logo()
        Text("Sidebook", style = Type.title.copy(fontSize = Type.title.fontSize * 0.9f))
    }
}

/** 36 x 33 dp unless told otherwise. */
@Composable
fun Logo(modifier: Modifier = Modifier) {
    Icon(
        painterResource(if (Theme.colors.isDark) R.drawable.ic_mark_dark else R.drawable.ic_mark),
        contentDescription = null,
        tint = Color.Unspecified,
        modifier = modifier,
    )
}

/** Notebooks as index tabs down the side. The open one touches its pages and lists its sections. */
@Composable
internal fun NotebookColumn(
    library: Library,
    openId: String?,
    drag: LessonDrag,
    onOpen: (Notebook) -> Unit,
    onSection: (Section) -> Unit,
    onNew: () -> Unit,
    onImport: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Theme.colors
    Column(modifier.fillMaxHeight()) {
        Brand(Modifier.padding(start = 30.dp, top = 28.dp, bottom = 22.dp))
        LazyColumn(
            Modifier.weight(1f),
            rememberTabs(library, openId, drag),
            contentPadding = PaddingValues(start = 28.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(library.notebooks, key = { it.id }) { notebook ->
                val isOpen = notebook.id == openId
                Column(Modifier.animateItem()) {
                    NotebookTab(
                        notebook,
                        lessons = library.lessons.count { it.notebookId == notebook.id },
                        isOpen = isOpen,
                        isTarget = drag.target == Drop.Into(notebook.id, null),
                        onClick = { onOpen(notebook) },
                        modifier = Modifier.dropPlace(drag, Drop.Into(notebook.id, null)),
                    )
                    // While lessons are moved nothing closes, or the tabs would slip away under the finger when another one opens.
                    val wasOpen = remember(drag.isUnderway) { booleanArrayOf(false) }
                    if (isOpen) wasOpen[0] = true
                    if ((isOpen || drag.isUnderway && wasOpen[0]) && notebook.sections.isNotEmpty()) {
                        val groups = remember(library, notebook.id) { library.groupsIn(notebook.id) }
                        Column(Modifier.padding(top = 5.dp, end = 12.dp, bottom = 3.dp)) {
                            for (group in groups) {
                                val section = group.section ?: continue
                                val place = Drop.Into(notebook.id, section.id)
                                key(section.id) {
                                    SectionLine(section, group.lessons.size, drag.target == place, { onSection(section) }, Modifier.dropPlace(drag, place))
                                }
                            }
                        }
                    }
                }
            }
            item(key = "new") {
                Row(
                    Modifier
                        .animateItem()
                        .padding(top = 4.dp, end = 22.dp)
                        .pressable(RoundedCornerShape(12.dp), onClick = onNew)
                        .fillMaxWidth()
                        .height(52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    Icon(Icons.Plus, null, tint = colors.inkSoft, modifier = Modifier.size(22.dp))
                    Text("New notebook", style = Type.label, color = colors.inkSoft)
                }
            }
        }
        Row(Modifier.padding(start = 18.dp, bottom = 14.dp, top = 6.dp)) {
            SbIconButton(Icons.Settings, "Settings", onSettings, tint = colors.inkSoft)
            SbIconButton(Icons.Import, "Open a Sidebook file", onImport, tint = colors.inkSoft)
        }
    }
}

@Composable
private fun NotebookTab(
    notebook: Notebook,
    lessons: Int,
    isOpen: Boolean,
    /** Lessons would be dropped here. */
    isTarget: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val gap by animateDpAsState(
        if (isOpen) 0.dp else 22.dp,
        tween(if (LocalReducedMotion.current) 0 else 200, easing = EaseOutStrong),
        label = "tab",
    )
    val shape = RoundedCornerShape(topStart = 9.dp, bottomStart = 9.dp, topEnd = if (isOpen) 0.dp else 3.dp, bottomEnd = if (isOpen) 0.dp else 3.dp)
    Row(
        modifier
            .padding(end = gap)
            .semantics { selected = isOpen }
            .pressable(shape, role = Role.Tab, pressedScale = 0.985f, onClick = onClick)
            .background(notebook.cover.color, shape)
            .then(if (isTarget) Modifier.border(3.dp, Theme.colors.ink, shape) else Modifier)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            // Large text makes it taller, and the line at its side reaches all the way down.
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(start = 9.dp).width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.32f)))
        Column(Modifier.padding(start = 9.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)) {
            Text(notebook.name, style = Type.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(countOf(lessons, "lesson"), style = Type.meta, color = Color.White.copy(alpha = 0.84f), maxLines = 1)
        }
    }
}

/** Where the tabs are scrolled to. The open one is kept in sight, whatever opened or moved it. */
@Composable
private fun rememberTabs(library: Library, openId: String?, drag: LessonDrag): LazyListState {
    val tabs = rememberLazyListState()
    val order = library.notebooks.map { it.id }
    val known = remember { arrayOf(order) }
    SideEffect {
        val isMoved = order != known[0] && order.toSet() == known[0].toSet()
        known[0] = order
        if (!isMoved) return@SideEffect
        // By itself the list would follow its first tab to the new place, and hide what is put in front of it.
        val open = order.indexOf(openId)
        if (open in 0..tabs.firstVisibleItemIndex) tabs.requestScrollToItem(open)
        else tabs.requestScrollToItem(tabs.firstVisibleItemIndex, tabs.firstVisibleItemScrollOffset)
    }
    LaunchedEffect(openId, openId in order) {
        val open = order.indexOf(openId)
        // A tab that lessons are held over stays under the finger.
        if (open < 0 || drag.isUnderway) return@LaunchedEffect
        val layout = snapshotFlow { tabs.layoutInfo }.first { it.totalItemsCount > open }
        val place = layout.visibleItemsInfo.firstOrNull { it.index == open }
        when {
            place == null -> tabs.scrollToItem(open)
            place.offset < layout.viewportStartOffset || place.offset + place.size > layout.viewportEndOffset -> tabs.animateScrollToItem(open)
        }
    }
    return tabs
}

/** The same tabs along the top, for narrow screens. */
@Composable
internal fun NotebookRow(
    library: Library,
    openId: String?,
    drag: LessonDrag,
    onOpen: (Notebook) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier.fillMaxWidth(),
        rememberTabs(library, openId, drag),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        items(library.notebooks, key = { it.id }) { notebook ->
            val isOpen = notebook.id == openId
            val shape = RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp)
            val place = Drop.Into(notebook.id, null)
            Box(
                Modifier
                    .dropPlace(drag, place)
                    .semantics { selected = isOpen }
                    .pressable(shape, role = Role.Tab, pressedScale = 0.985f) { onOpen(notebook) }
                    .background(notebook.cover.color.copy(alpha = if (isOpen) 1f else 0.72f), shape)
                    .then(if (drag.target == place) Modifier.border(3.dp, Theme.colors.ink, shape) else Modifier)
                    .height(if (isOpen) 48.dp else 42.dp)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    notebook.name,
                    style = Type.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
            }
        }
        item(key = "new") {
            SbIconButton(Icons.Plus, "New notebook", onNew, size = 44.dp, tint = Theme.colors.inkSoft)
        }
    }
}
