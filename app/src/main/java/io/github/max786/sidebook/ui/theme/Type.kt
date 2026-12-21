package io.github.max786.sidebook.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.max786.sidebook.R

private val Regular = FontWeight(430)
private val Medium = FontWeight(550)
private val Strong = FontWeight(630)

/** Schibsted Grotesk, one variable font file for every weight. */
@OptIn(ExperimentalTextApi::class)
val Schibsted = FontFamily(
    listOf(Regular, FontWeight.Normal, Medium, Strong, FontWeight.Bold).map { weight ->
        Font(R.font.schibstedgrotesk, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    },
)

/** For typed notes that should look like handwriting. Has Latin and Devanagari letters. */
val Kalam = FontFamily(Font(R.font.kalam))

object Type {
    private val base = TextStyle(
        fontFamily = Schibsted,
        fontWeight = Regular,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    /** Name of the open notebook. */
    val display = base.copy(fontWeight = Strong, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.03).em)
    val displaySmall = base.copy(fontWeight = Strong, fontSize = 30.sp, lineHeight = 34.sp, letterSpacing = (-0.025).em)

    /** Titles of sheets and dialogs. */
    val title = base.copy(fontWeight = Strong, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.02).em)

    /** Names of notebooks and lessons. */
    val name = base.copy(fontWeight = Strong, fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = (-0.008).em)

    /** Buttons and rows. */
    val label = base.copy(fontWeight = Strong, fontSize = 15.5.sp, lineHeight = 20.sp)
    val labelSmall = base.copy(fontWeight = Strong, fontSize = 14.sp, lineHeight = 18.sp)
    val body = base.copy(fontSize = 16.sp, lineHeight = 23.sp)
    val bodySoft = base.copy(fontSize = 15.sp, lineHeight = 21.sp)
    val meta = base.copy(fontWeight = Medium, fontSize = 13.5.sp, lineHeight = 18.sp)

    /** Numbers that change in place, such as a running time. */
    val number = label.copy(fontFeatureSettings = "tnum")
}

internal val MaterialType = Typography(
    bodyLarge = Type.body,
    bodyMedium = Type.bodySoft,
    labelLarge = Type.label,
    titleLarge = Type.title,
)
