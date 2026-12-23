package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.Popover
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.kit.Segmented
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlin.math.abs

/** Opens the overview, turns and adds pages. On the side of a wide window it is a tab, in an upright one it lies at the bottom. */
@Composable
internal fun PagePill(
    number: Int,
    count: Int,
    atSide: Boolean,
    /** False for pages that lie one below the other. They are not turned. */
    hasArrows: Boolean,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onOverview: () -> Unit,
    paper: Paper?,
    onAdd: ((before: Boolean, Paper) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val shape = if (atSide) RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp) else RoundedCornerShape(16.dp)
    val items: @Composable () -> Unit = {
        if (hasArrows) SbIconButton(Icons.Back, "Previous page", onPrevious ?: {}, enabled = onPrevious != null, size = 44.dp, iconSize = 21.dp)
        Box(
            Modifier
                .semantics { contentDescription = "Page $number of $count. All pages" }
                .pressable(RoundedCornerShape(12.dp), onClick = onOverview)
                .size(width = if (atSide) 44.dp else 58.dp, height = 44.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Many pages and large letters need more room than there is. A number that is cut off would be a wrong one.
            val largest = Type.labelSmall.fontSize
            Text(
                "$number/$count",
                style = Type.labelSmall.copy(fontFeatureSettings = "tnum"),
                autoSize = TextAutoSize.StepBased(minFontSize = largest * 0.4f, maxFontSize = largest),
                maxLines = 1,
            )
        }
        if (hasArrows) SbIconButton(Icons.Forward, "Next page", onNext ?: {}, enabled = onNext != null, size = 44.dp, iconSize = 21.dp)
        if (onAdd != null) {
            Box(
                (if (atSide) Modifier.padding(vertical = 3.dp).size(24.dp, 1.dp) else Modifier.padding(horizontal = 3.dp).size(1.dp, 24.dp))
                    .background(Theme.colors.line),
            )
            var adding by remember { mutableStateOf(false) }
            Box {
                SbIconButton(Icons.Plus, "Add a page", { adding = true }, size = 44.dp, iconSize = 22.dp)
                Popover(adding, onDismiss = { adding = false }) {
                    AddPage(paper) { before, picked ->
                        adding = false
                        onAdd(before, picked)
                    }
                }
            }
        }
    }
    // It can lie on a page. Paper is as white as this, and a pen that lands between two buttons does not write there.
    val base = modifier.background(Theme.colors.sheet, shape).border(1.dp, Theme.colors.line, shape).pointerInput(Unit) { }
    if (atSide) {
        Column(base.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) { items() }
    } else {
        Row(base.padding(3.dp), verticalAlignment = Alignment.CenterVertically) { items() }
    }
}

@Composable
private fun AddPage(paper: Paper?, onAdd: (before: Boolean, Paper) -> Unit) {
    var before by remember { mutableStateOf(false) }
    Column(Modifier.width(312.dp).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Add a page", style = Type.name, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
        Segmented(
            options = listOf(true, false),
            selected = before,
            onSelect = { before = it },
            label = { if (it) "Before this one" else "After this one" },
            modifier = Modifier.fillMaxWidth(),
        )
        PaperPicker(selected = paper, onPick = { onAdd(before, it) })
    }
}

/** Numbered tabs along the edge of the window, like those of an index. */
@Composable
internal fun IndexTabs(
    numbers: List<Int>,
    current: Int,
    flagged: Set<Int>,
    cover: Color,
    height: Dp,
    onOpen: (Int) -> Unit,
    onOverview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (numbers.size < 2) return
    val colors = Theme.colors
    val tab = 52.dp
    val gap = 7.dp
    val room = ((height + gap) / (tab + gap)).toInt().coerceAtLeast(2)
    val shape = RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp)
    val pale = lerp(colors.desk, cover, if (colors.isDark) 0.42f else 0.2f)
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(gap)) {
        for (i in indexTabs(numbers.size, current, room)) {
            val isCurrent = i == current
            Box(
                Modifier
                    .semantics {
                        contentDescription = "Page ${numbers[i]}"
                        selected = isCurrent
                    }
                    .pressable(shape, pressedScale = 0.94f) { if (isCurrent) onOverview() else onOpen(i) }
                    .background(if (isCurrent) cover else pale, shape)
                    .size(width = if (isCurrent) 42.dp else 36.dp, height = tab),
                contentAlignment = Alignment.Center,
            ) {
                val tint = if (isCurrent) Color.White else if (colors.isDark) colors.ink else cover
                Text(numbers[i].toString(), style = Type.labelSmall, color = tint)
                if (i in flagged) {
                    Icon(Icons.FlagOn, "Marked for practice", tint = tint, modifier = Modifier.align(Alignment.TopCenter).padding(top = 5.dp).size(11.dp))
                }
            }
        }
    }
}

/** Which of [count] tabs to show when only [room] fit: spread evenly, always with the current one. */
internal fun indexTabs(count: Int, current: Int, room: Int): List<Int> {
    if (count <= room) return List(count) { it }
    val picked = List(room) { it * (count - 1) / (room - 1) }.toMutableList()
    if (current !in picked && current in 0 until count) {
        val nearest = picked.indices.minBy { abs(picked[it] - current) }
        picked[nearest] = current
    }
    return picked
}
