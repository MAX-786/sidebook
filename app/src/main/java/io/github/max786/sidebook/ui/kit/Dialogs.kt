package io.github.max786.sidebook.ui.kit

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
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
    /** A picture over the title. */
    above: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Not left to the theme, because the one for windows above a video has no dimming.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setDimAmount(0.6f)
            onDispose {}
        }
        val reducedMotion = LocalReducedMotion.current
        val appear = remember { Animatable(0f) }
        LaunchedEffect(Unit) { appear.animateTo(1f, tween(190, easing = EaseOutStrong)) }
        // With a phone on its side the keyboard leaves next to no room. Then everything scrolls together.
        val isLow = LocalWindowInfo.current.containerDpSize.height < 480.dp
        val shape = RoundedCornerShape(26.dp)
        Column(
            modifier
                .imePadding()
                .padding(if (isLow) 8.dp else 16.dp)
                .graphicsLayer {
                    alpha = appear.value
                    if (!reducedMotion) {
                        scaleX = 0.96f + 0.04f * appear.value
                        scaleY = scaleX
                    }
                }
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .background(Theme.colors.sheet, shape)
                .then(if (isLow) Modifier.clip(shape).verticalScroll(rememberScrollState()) else Modifier)
                .padding(if (isLow) 20.dp else 26.dp),
        ) {
            above()
            Text(title, style = Type.title, modifier = Modifier.semantics { heading() })
            Column(
                Modifier
                    .then(if (isLow) Modifier else Modifier.weight(1f, fill = false))
                    .padding(top = 14.dp)
                    .then(if (isLow) Modifier else Modifier.verticalScroll(rememberScrollState())),
                content = content,
            )
            // Below each other where they do not fit, as with large text.
            FlowRow(
                Modifier.fillMaxWidth().padding(top = if (isLow) 18.dp else 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
