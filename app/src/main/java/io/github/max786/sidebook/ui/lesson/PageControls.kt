package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.background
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

/** Turns pages, opens the overview and adds pages. Upright beside a wide page, flat below a tall one. */
@Composable
internal fun PagePill(
    number: Int,
    count: Int,
    vertical: Boolean,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onOverview: () -> Unit,
    paper: Paper?,
    onAdd: ((before: Boolean, Paper) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val items: @Composable () -> Unit = {
        SbIconButton(Icons.Back, "Previous page", onPrevious ?: {}, enabled = onPrevious != null, size = 44.dp, iconSize = 21.dp)
        Box(
            Modifier
                .semantics { contentDescription = "Page $number of $count. All pages" }
                .pressable(RoundedCornerShape(12.dp), onClick = onOverview)
                .size(width = if (vertical) 46.dp else 58.dp, height = 44.dp),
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
        SbIconButton(Icons.Forward, "Next page", onNext ?: {}, enabled = onNext != null, size = 44.dp, iconSize = 21.dp)
        if (onAdd != null) {
            Box(
                (if (vertical) Modifier.padding(vertical = 3.dp).size(24.dp, 1.dp) else Modifier.padding(horizontal = 3.dp).size(1.dp, 24.dp))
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
    val base = modifier.background(Theme.colors.sheet, shape).padding(3.dp)
    if (vertical) {
        Column(base, horizontalAlignment = Alignment.CenterHorizontally) { items() }
    } else {
        Row(base, verticalAlignment = Alignment.CenterVertically) { items() }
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

/** Numbered tabs along the outer edge of an open book. */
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
    val shape = RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp)
    val pale = lerp(colors.desk, cover, if (colors.isDark) 0.42f else 0.2f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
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
                    .size(width = if (isCurrent) 46.dp else 40.dp, height = tab),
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
