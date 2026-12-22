package io.github.max786.sidebook.ui.lesson

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.data.Paper
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.kit.ring
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

val Paper.label: String
    get() = when (this) {
        Paper.Plain -> "Plain"
        Paper.Ruled -> "Lines"
        Paper.Grid -> "Grid"
        Paper.Dots -> "Dots"
        Paper.Staff -> "Music"
    }

/** The kinds of paper as small sheets. */
@Composable
fun PaperPicker(selected: Paper?, onPick: (Paper) -> Unit, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    // With large text they need a second row.
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (paper in Paper.entries) {
            Column(
                Modifier
                    .semantics { this.selected = paper == selected }
                    .pressable(RoundedCornerShape(10.dp), role = Role.RadioButton) { onPick(paper) }
                    .padding(horizontal = 5.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val shape = RoundedCornerShape(5.dp)
                Canvas(
                    Modifier
                        .size(width = 46.dp, height = 58.dp)
                        .ring(paper == selected, corner = 5.dp, gap = 2.dp, width = 2.dp)
                        .background(colors.paper, shape)
                        .border(1.dp, colors.line, shape)
                        .padding(6.dp),
                ) {
                    val mark = Color(0xFF8E98A3)
                    val hair = 1.dp.toPx()
                    val step = 7.5.dp.toPx()
                    when (paper) {
                        Paper.Plain -> Unit
                        Paper.Ruled -> for (i in 1..5) drawLine(mark, Offset(0f, i * step), Offset(size.width, i * step), hair)
                        Paper.Grid -> {
                            for (i in 0..5) drawLine(mark, Offset(0f, i * step), Offset(size.width, i * step), hair)
                            for (i in 0..4) drawLine(mark, Offset(i * step, 0f), Offset(i * step, size.height), hair)
                        }
                        Paper.Dots -> for (y in 0..5) for (x in 0..4) drawCircle(mark, hair, Offset(x * step + hair, y * step + hair))
                        Paper.Staff -> for (staff in 0..1) for (i in 0..4) {
                            val y = (staff * 25 + i * 4 + 2).dp.toPx()
                            drawLine(mark, Offset(0f, y), Offset(size.width, y), hair)
                        }
                    }
                }
                Text(paper.label, style = Type.meta, color = if (paper == selected) colors.ink else colors.inkSoft, maxLines = 1)
            }
        }
    }
}

/** A row of papers with a heading, for menus. */
@Composable
internal fun PaperSection(title: String, selected: Paper?, onPick: (Paper) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(6.dp)) {
        Text(title, style = Type.meta, color = Theme.colors.inkSoft, modifier = Modifier.padding(start = 6.dp, bottom = 2.dp))
        PaperPicker(selected, onPick)
    }
}
