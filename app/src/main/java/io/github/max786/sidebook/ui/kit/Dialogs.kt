package io.github.max786.sidebook.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type

/** A question or a short form in the middle of the screen. */
@Composable
fun SbDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 460.dp,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val reducedMotion = LocalReducedMotion.current
        val appear = remember { Animatable(0f) }
        LaunchedEffect(Unit) { appear.animateTo(1f, tween(190, easing = EaseOutStrong)) }
        Column(
            modifier
                .imePadding()
                .padding(16.dp)
                .graphicsLayer {
                    alpha = appear.value
                    if (!reducedMotion) {
                        scaleX = 0.96f + 0.04f * appear.value
                        scaleY = scaleX
                    }
                }
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .background(Theme.colors.sheet, RoundedCornerShape(26.dp))
                .padding(26.dp),
        ) {
            Text(title, style = Type.title, modifier = Modifier.semantics { heading() })
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .padding(top = 14.dp)
                    .verticalScroll(rememberScrollState()),
                content = content,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, androidx.compose.ui.Alignment.End),
            ) { actions() }
        }
    }
}

/** Asks before something that cannot be taken back. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    SbDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            SbButton("Cancel", onDismiss, kind = ButtonKind.Quiet)
            SbButton(confirm, onConfirm)
        },
    ) {
        Text(text, style = Type.body, color = Theme.colors.inkSoft)
    }
}
