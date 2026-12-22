package io.github.max786.sidebook.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.delay

/** Says briefly what just happened and, where possible, offers to undo it. */
@Stable
class Notices {
    internal var current by mutableStateOf<Notice?>(null)

    /** Stays until it is taken away again. The others come in front of it. */
    var standing by mutableStateOf<String?>(null)

    fun show(text: String, action: String? = null, forMs: Long = if (action != null) 6_000 else 3_200, onAction: () -> Unit = {}) {
        current = Notice(text, action, forMs, onAction)
    }
}

internal class Notice(val text: String, val action: String?, val forMs: Long, val onAction: () -> Unit) {
    /** Its action happens only once. */
    var isUsed = false
}

val LocalNotices = staticCompositionLocalOf { Notices() }

@Composable
fun NoticeHost(notices: Notices, modifier: Modifier = Modifier) {
    val passing = notices.current
    val standing = notices.standing
    val notice = passing ?: remember(standing) { standing?.let { Notice(it, null, 0) {} } }
    val accessibility = LocalAccessibilityManager.current
    // Keeps the text on screen while the notice moves out.
    val shown = remember { arrayOfNulls<Notice>(1) }
    if (notice != null) shown[0] = notice
    LaunchedEffect(passing) {
        if (passing != null) {
            // Android knows whether the user needs more time to read it, or to reach a button.
            delay(accessibility?.calculateRecommendedTimeoutMillis(passing.forMs, containsText = true, containsControls = passing.action != null) ?: passing.forMs)
            if (notices.current === passing) notices.current = null
        }
    }
    Box(modifier) {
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
