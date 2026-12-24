package io.github.max786.sidebook.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.ButtonShape
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.kit.TwoButtons
import io.github.max786.sidebook.ui.kit.pressable
import io.github.max786.sidebook.ui.theme.LocalReducedMotion
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import io.github.max786.sidebook.update.Origin
import io.github.max786.sidebook.update.SupportAsk

/** The only pink in the app. It belongs to the thanks, and to nothing else. */
private class Pinks(val card: Brush, val edge: Color, val ink: Color, val inkSoft: Color, val heart: Color)

private val LightPinks = Pinks(
    Brush.linearGradient(listOf(Color(0xFFFFF1F6), Color(0xFFFFD9E6))),
    edge = Color(0xFFF7BED2), ink = Color(0xFF4A1730), inkSoft = Color(0xFF7A3A55), heart = Color(0xFFD6347A),
)

private val DarkPinks = Pinks(
    Brush.linearGradient(listOf(Color(0xFF431F31), Color(0xFF2A1720))),
    edge = Color(0xFF643149), ink = Color(0xFFFFE4ED), inkSoft = Color(0xFFE3B4C6), heart = Color(0xFFFF7FAE),
)

/** Dark enough for white text in both themes. */
private val pill = Brush.linearGradient(listOf(Color(0xFFD6347A), Color(0xFFB8256B)))

private val pinks @Composable get() = if (Theme.colors.isDark) DarkPinks else LightPinks

// Google Play lets no app lead to a payment that is not its own, so that build asks for other help.
private val action = if (Origin.IS_PLAY) "See how to help" else "Sponsor Sidebook"

/** At the end of the settings, for everybody who looks for a way to say thanks. */
@Composable
fun SupportCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val notices = LocalNotices.current
    val pinks = pinks
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier
            .widthIn(max = 620.dp)
            .fillMaxWidth()
            .pressable(shape) { context.openLink(Links.SUPPORT, notices) }
            .background(pinks.card, shape)
            .border(1.dp, pinks.edge, shape),
    ) {
        Icon(
            Icons.HeartFull, contentDescription = null, tint = pinks.heart.copy(alpha = 0.12f),
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 34.dp, y = 38.dp).size(170.dp).graphicsLayer { rotationZ = -16f },
        )
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                HeartBadge(44.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("One developer. Zero ads.", style = Type.title, color = pinks.ink)
                    Text(
                        "Sidebook is made by one person in their free time. If it helps you learn, you can help keep it going.",
                        style = Type.bodySoft, color = pinks.inkSoft,
                    )
                }
            }
            // The whole card is the button. This only shows it.
            Pill(action)
        }
    }
}

/** Asked rarely, see [SupportAsk]. */
@Composable
fun SupportDialog(ask: SupportAsk) {
    val context = LocalContext.current
    val notices = LocalNotices.current
    SbDialog(
        title = "One developer. Zero ads.",
        onDismiss = ask::later,
        maxWidth = 420.dp,
        above = { HeartBadge(56.dp, beats = true, Modifier.padding(bottom = 16.dp)) },
        actions = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(
                    action,
                    Modifier.fillMaxWidth().pressable(ButtonShape) {
                        ask.opened()
                        context.openLink(Links.SUPPORT, notices)
                    },
                )
                TwoButtons {
                    SbButton("Don't ask again", ask::never, kind = ButtonKind.Quiet)
                    SbButton("Later", ask::later, kind = ButtonKind.Quiet)
                }
            }
        },
    ) {
        Text(
            "No tracking and no company either. Just one person who builds Sidebook in their free time.\n\n" +
                "Has it helped you learn something? Then you can help keep it going.",
            style = Type.body, color = Theme.colors.inkSoft,
        )
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier = Modifier) = Row(
    modifier.background(pill, ButtonShape).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.HeartFull, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
    Text(text, style = Type.label, color = Color.White)
}

/** A heart in a circle. When it [beats], it does so twice and is quiet again. */
@Composable
private fun HeartBadge(size: Dp, beats: Boolean = false, modifier: Modifier = Modifier) {
    val scale = remember { Animatable(1f) }
    val moves = beats && !LocalReducedMotion.current
    LaunchedEffect(moves) {
        if (!moves) return@LaunchedEffect
        scale.animateTo(1f, keyframes {
            durationMillis = 1500
            1f at 350
            1.22f at 480
            1f at 680
            1.16f at 820
            1f at 1080
        })
    }
    Box(modifier.size(size).background(pill, CircleShape), contentAlignment = Alignment.Center) {
        Icon(
            Icons.HeartFull, contentDescription = null, tint = Color.White,
            modifier = Modifier.size(size * 0.54f).graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        )
    }
}
