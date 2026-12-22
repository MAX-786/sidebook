package io.github.max786.sidebook.ui.kit

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.flow.drop

/** One choice out of a few, all visible. */
@Composable
fun <T> Segmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
) {
    val colors = Theme.colors
    Row(
        modifier
            .background(colors.selected, RoundedCornerShape(13.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .weight(1f)
                    .semantics { this.selected = isSelected }
                    .pressable(shape, role = Role.RadioButton) { onSelect(option) }
                    .background(if (isSelected) colors.ink else Color.Transparent, shape)
                    .heightIn(min = 42.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = Type.labelSmall,
                    color = if (isSelected) colors.sheet else colors.inkSoft,
                    textAlign = TextAlign.Center,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A line with a title, a short explanation and a switch. The whole line can be touched. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    val colors = Theme.colors
    Row(
        modifier
            .fillMaxWidth()
            .semantics { stateDescription = if (checked) "On" else "Off" }
            .pressable(RoundedCornerShape(12.dp), role = Role.Switch, pressedScale = 1f) { onChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 20.dp)) {
            Text(title, style = Type.name)
            if (detail != null) Text(detail, style = Type.bodySoft, color = colors.inkSoft, modifier = Modifier.padding(top = 1.dp))
        }
        SwitchMark(checked)
    }
}

@Composable
private fun SwitchMark(checked: Boolean) {
    val colors = Theme.colors
    val duration = if (LocalReducedMotion.current) 0 else 160
    val x by animateDpAsState(if (checked) 22.dp else 3.dp, tween(duration, easing = EaseOutStrong), label = "switch")
    val on by animateFloatAsState(if (checked) 1f else 0f, tween(duration), label = "switch colour")
    Box(
        Modifier
            .size(width = 50.dp, height = 31.dp)
            .background(colors.ink.copy(alpha = on), CircleShape)
            .border(1.5.dp, if (checked) colors.ink else colors.inkFaint, CircleShape),
    ) {
        Box(
            Modifier
                .offset(x = x)
                .align(Alignment.CenterStart)
                .size(25.dp)
                .padding(2.dp)
                .background(if (checked) colors.sheet else colors.inkSoft, CircleShape),
        )
    }
}

@Composable
fun SbSlider(
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    label: String,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
) {
    val colors = Theme.colors
    val state = remember(range) { SliderState(value, trackRange = range) }
    state.value = value
    Slider(
        state = state,
        onValueChange = onChange,
        onValueChangeFinished = onFinished,
        modifier = modifier.semantics { contentDescription = label },
        colors = SliderDefaults.colors(
            thumbColor = colors.ink,
            activeTrackColor = colors.ink,
            inactiveTrackColor = colors.selected,
        ),
    )
}

/**
 * A single line of text input with its label above it. The field keeps the text itself: [initial]
 * only counts when it appears.
 */
@Composable
fun SbTextField(
    initial: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    icon: ImageVector? = null,
    focusAtStart: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {},
    trailing: @Composable (() -> Unit)? = null,
) {
    val colors = Theme.colors
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // Selected as a whole, so typing replaces a suggestion.
    val field = rememberTextFieldState(initial, TextRange(0, initial.length))
    val change by rememberUpdatedState(onChange)
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.drop(1).collect { change(it) } }
    if (focusAtStart) LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        state = field,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = Type.body.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.ink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction),
        onKeyboardAction = {
            // Compose does this itself for some keys, but not for the one that searches.
            keyboard?.hide()
            onDone()
        },
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            // A screen reader says what is typed, and then the label.
            .semantics(mergeDescendants = true) { },
        decorator = { input ->
            Column {
                if (label != null) Text(label, style = Type.meta, color = colors.inkSoft, modifier = Modifier.padding(bottom = 7.dp))
                Row(
                    Modifier
                        .background(colors.selected.copy(alpha = if (colors.isDark) 0.8f else 0.6f), shape)
                        .border(2.dp, if (focused) colors.ink else Color.Transparent, shape)
                        .height(54.dp)
                        .padding(start = 16.dp, end = if (trailing != null) 4.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (icon != null) Icon(icon, null, tint = colors.inkSoft, modifier = Modifier.padding(end = 10.dp).size(20.dp))
                    Box(Modifier.weight(1f)) {
                        if (field.text.isEmpty()) {
                            Text(placeholder, style = Type.body, color = colors.inkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        input()
                    }
                    trailing?.invoke()
                }
            }
        },
    )
}

/** A thin line between things in a row of controls. */
@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.width(1.dp).height(24.dp).background(Theme.colors.line))
}
