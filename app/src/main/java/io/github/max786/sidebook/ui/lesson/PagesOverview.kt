package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import io.github.max786.sidebook.data.formatTime
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.PagePreview
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.countOf
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.kit.ring
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

private val Side = 28.dp

/** All pages of a lesson. Tap to open one, hold and drag to change the order. */
@Composable
internal fun PagesOverview(
    title: String,
    pages: List<PageRef>,
    currentPageId: String?,
    canReorder: Boolean,
    onOpen: (String) -> Unit,
    onMove: (pageId: String, toIndex: Int) -> Unit,
    onClose: () -> Unit,
) {
    val colors = Theme.colors
    val order = remember { mutableStateListOf<PageRef>() }
    var dragged by remember { mutableStateOf<String?>(null) }
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var draggedBy by remember { mutableStateOf(Offset.Zero) }
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = pages.indexOfFirst { it.id == currentPageId }.coerceAtLeast(0))
    val haptics = LocalHapticFeedback.current
    val present by rememberUpdatedState(pages)
    LaunchedEffect(pages) {
        if (dragged == null) {
            order.clear()
            order += pages
        }
    }
    val shown = if (order.isEmpty()) pages else order

    Column(Modifier.fillMaxSize().background(colors.desk).pointerInput(Unit) {}.safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = Side, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (canReorder && pages.size > 1) "Hold a page and drag it to change the order" else countOf(pages.size, "page"),
                    style = Type.meta,
                    color = colors.inkSoft,
                )
            }
            SbIconButton(Icons.Close, "Close", onClose)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(190.dp),
            state = grid,
            contentPadding = PaddingValues(start = Side, end = Side, top = 20.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (!canReorder) Modifier else Modifier.pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { position ->
                                // The grid tells the places of its items without the empty space around all of them.
                                val inside = position + Offset(-Side.toPx(), grid.layoutInfo.viewportStartOffset.toFloat())
                                val item = grid.layoutInfo.visibleItemsInfo.firstOrNull {
                                    Rect(it.offset.toOffset(), Size(it.size.width.toFloat(), it.size.height.toFloat())).contains(inside)
                                } ?: return@detectDragGesturesAfterLongPress
                                dragged = item.key as? String
                                dragStart = item.offset.toOffset()
                                draggedBy = Offset.Zero
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                val id = dragged ?: return@detectDragGesturesAfterLongPress
                                draggedBy += amount
                                val items = grid.layoutInfo.visibleItemsInfo
                                val own = items.firstOrNull { it.key == id } ?: return@detectDragGesturesAfterLongPress
                                val center = dragStart + draggedBy + Offset(own.size.width / 2f, own.size.height / 2f)
                                val over = items.firstOrNull {
                                    it.key != id && Rect(it.offset.toOffset(), Size(it.size.width.toFloat(), it.size.height.toFloat())).contains(center)
                                }
                                if (over != null) {
                                    val from = order.indexOfFirst { it.id == id }
                                    if (from < 0 || over.index !in order.indices) return@detectDragGesturesAfterLongPress
                                    // Or the grid would scroll after the page in its first row when that one is moved.
                                    grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
                                    order.add(over.index, order.removeAt(from))
                                }
                            },
                            onDragEnd = {
                                val id = dragged
                                dragged = null
                                if (id != null) onMove(id, order.indexOfFirst { it.id == id })
                            },
                            onDragCancel = {
                                dragged = null
                                order.clear()
                                order += present
                            },
                        )
                    },
                ),
        ) {
            itemsIndexed(shown, key = { _, ref -> ref.id }) { index, ref ->
                val isDragged = ref.id == dragged
                Column(
                    Modifier
                        .zIndex(if (isDragged) 1f else 0f)
                        .then(
                            if (isDragged) Modifier.graphicsLayer {
                                val slot = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == ref.id }?.offset?.toOffset() ?: dragStart
                                translationX = dragStart.x + draggedBy.x - slot.x
                                translationY = dragStart.y + draggedBy.y - slot.y
                                scaleX = 1.04f
                                scaleY = 1.04f
                            } else Modifier.animateItem(),
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val shape = RoundedCornerShape(8.dp)
                    val isCurrent = ref.id == currentPageId
                    Box(Modifier.fillMaxWidth().aspectRatio(1.3f), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .semantics { contentDescription = "Page ${index + 1}" }
                                .aspectRatio(ref.page.width / ref.page.height, matchHeightConstraintsFirst = !ref.page.isLandscape)
                                .ring(isCurrent, corner = 8.dp)
                                .shadow(if (isDragged) 16.dp else 3.dp, shape)
                                .pressable(shape) { onOpen(ref.id) }
                                .border(1.dp, colors.line, shape),
                        ) {
                            PagePreview(ref.lessonId, ref.page, Modifier.fillMaxSize().clip(shape))
                        }
                    }
                    Row(
                        // It would lie on the numbers of the pages below.
                        Modifier.alpha(if (isDragged) 0f else 1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (ref.page.flagged) Icon(Icons.FlagOn, "Marked for practice", tint = colors.ink, modifier = Modifier.size(14.dp))
                        Text("${index + 1}", style = Type.labelSmall)
                        ref.page.moment?.positionMs?.let { Text(formatTime(it), style = Type.meta, color = colors.inkSoft) }
                    }
                }
            }
        }
    }
}
