package io.github.max786.sidebook.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.max

/** How long it takes to notice some words and to read them. */
internal fun timeToRead(text: String): Long = 2_500L + text.length * 45

/** Says briefly what just happened and, where possible, offers to undo it. */
@Stable
class Notices {
    internal var current by mutableStateOf<Notice?>(null)

    /** The window that shows them. When Android makes it anew, the next one is there before this one goes. */
    internal var window: Any? = null

    /** Stays until it is taken away again. The others come in front of it. */
    var standing by mutableStateOf<String?>(null)

    /** What the app is doing at the moment that must not be disturbed. Nothing can be touched until it is done. */
    var busy by mutableStateOf<String?>(null)
        private set

    suspend fun <T> whileBusy(words: String, work: suspend () -> T): T {
        busy = words
        return try {
            work()
        } finally {
            busy = null
        }
    }

    /** How far the controls at the bottom reach up, for each screen that has some. Two screens overlap while one follows the other. */
    private val controls = mutableStateMapOf<Any, Dp>()
    internal val above: Dp get() = controls.values.maxOrNull() ?: 0.dp

    fun show(
        text: String,
        action: String? = null,
        forMs: Long = max(timeToRead(text), if (action != null) 6_000 else 3_200),
        onAction: () -> Unit = {},
    ): Notice = Notice(text, action, forMs, onAction).also { current = it }

    /** Waits until nothing else is being said. For hints, which can come later. Two of them can wait, so it looks again. */
    suspend fun awaitSilence() {
        while (current != null) snapshotFlow { current }.first { it == null }
    }

    /** For what only makes sense on the screen it was said on. */
    internal fun takeBack(notice: Notice) {
        if (current === notice) current = null
    }

    internal fun keepAbove(screen: Any, height: Dp?) {
        if (height == null) controls -= screen else controls[screen] = height
    }
}

class Notice internal constructor(val text: String, val action: String?, internal val forMs: Long, internal val onAction: () -> Unit) {
    /** Its action happens only once. */
    internal var isUsed = false
}

val LocalNotices = staticCompositionLocalOf { Notices() }

/** Keeps messages from covering the controls at the bottom of a screen. They reach up by [height] from the bars of the system. */
@Composable
fun KeepNoticesAbove(height: Dp) {
    val notices = LocalNotices.current
    DisposableEffect(notices, height) {
        val screen = Any()
        notices.keepAbove(screen, height)
        onDispose { notices.keepAbove(screen, null) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoticeHost(notices: Notices, modifier: Modifier = Modifier) {
    val passing = notices.current
    val standing = notices.standing
    val notice = passing ?: remember(standing) { standing?.let { Notice(it, null, 0) {} } }
    val accessibility = LocalAccessibilityManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Keeps the text on screen while the notice moves out.
    val shown = remember { arrayOfNulls<Notice>(1) }
    if (notice != null) shown[0] = notice
    LaunchedEffect(passing) {
        if (passing != null) {
            // Nobody reads it while another app is in front. A backup, for example, can end then.
            lifecycle.withStarted { }
            // The time begins with the first picture of it. A screen that is only just opening can keep that waiting.
            repeat(2) { withFrameNanos { } }
            // Android knows whether the user needs more time to read it, or to reach a button.
            delay(accessibility?.calculateRecommendedTimeoutMillis(passing.forMs, containsText = true, containsControls = passing.action != null) ?: passing.forMs)
            notices.takeBack(passing)
        }
    }
    val above by animateDpAsState(notices.above, tween(200, easing = EaseOutStrong), label = "message above the controls")
    val bottom = WindowInsets.navigationBarsIgnoringVisibility.add(WindowInsets(bottom = above)).union(WindowInsets.ime)
    Box(modifier.windowInsetsPadding(bottom.only(WindowInsetsSides.Bottom))) {
        AnimatedVisibility(
            visible = notice != null,
            enter = fadeIn(tween(160)) + slideInVertically(tween(220, easing = EaseOutStrong)) { it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(160, easing = EaseOutStrong)) { it / 3 },
        ) {
            val item = shown[0] ?: return@AnimatedVisibility
            val colors = Theme.colors
            Row(
                Modifier
                    .padding(16.dp)
                    .widthIn(max = 520.dp)
                    .background(colors.ink, RoundedCornerShape(16.dp))
                    .heightIn(min = 52.dp)
                    // A tap beside the button must not reach what lies below.
                    .pointerInput(Unit) { }
                    .padding(start = 18.dp, end = if (item.action != null) 6.dp else 18.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    item.text,
                    style = Type.label,
                    color = colors.sheet,
                    modifier = Modifier.weight(1f, fill = false).padding(vertical = 12.dp),
                )
                if (item.action != null) {
                    Text(
                        item.action,
                        style = Type.label,
                        color = colors.sheet,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .pressable(RoundedCornerShape(12.dp)) {
                                // While it moves out it can still be touched, also for a second time.
                                if (!item.isUsed) {
                                    item.isUsed = true
                                    if (notices.current === item) notices.current = null
                                    item.onAction()
                                }
                            }
                            .background(colors.sheet.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                    )
                }
            }
        }
    }
}
