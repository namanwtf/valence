package io.github.namanwtf.valence.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.namanwtf.valence.R

/**
 * Valence's type: DM Sans (SIL Open Font License, in assets/licences), one variable font. Its optical size axis is set
 * for where the text is read: [Display] for large headings, [Text] for everything at reading size.
 */
@OptIn(ExperimentalTextApi::class)
object ValenceFonts {
    private fun family(opticalSize: Float) = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
            Font(
                R.font.dm_sans,
                weight = w,
                variationSettings = FontVariation.Settings(FontVariation.weight(w.weight), FontVariation.Setting("opsz", opticalSize)),
            )
        },
    )

    val Display = family(32f)
    val Text = family(14f)
}

private val base = Typography()

/**
 * Material's type scale in DM Sans; headings a little tighter, as large geometric type reads best, and Material's wide
 * tracking narrowed for it. Four weights, each read only when something uses it (Bold marks the letters a search matched).
 */
val ValenceTypography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = ValenceFonts.Display, letterSpacing = (-0.5).sp),
    displayMedium = base.displayMedium.copy(fontFamily = ValenceFonts.Display, letterSpacing = (-0.4).sp),
    displaySmall = base.displaySmall.copy(fontFamily = ValenceFonts.Display, letterSpacing = (-0.3).sp),
    headlineLarge = base.headlineLarge.copy(fontFamily = ValenceFonts.Display, letterSpacing = (-0.3).sp),
    headlineMedium = base.headlineMedium.copy(fontFamily = ValenceFonts.Display, letterSpacing = (-0.2).sp),
    headlineSmall = base.headlineSmall.copy(fontFamily = ValenceFonts.Display),
    titleLarge = base.titleLarge.copy(fontFamily = ValenceFonts.Display),
    titleMedium = base.titleMedium.copy(fontFamily = ValenceFonts.Text, fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontFamily = ValenceFonts.Text, fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontFamily = ValenceFonts.Text, letterSpacing = 0.15.sp),
    bodyMedium = base.bodyMedium.copy(fontFamily = ValenceFonts.Text),
    bodySmall = base.bodySmall.copy(fontFamily = ValenceFonts.Text),
    labelLarge = base.labelLarge.copy(fontFamily = ValenceFonts.Text, fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontFamily = ValenceFonts.Text, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    labelSmall = base.labelSmall.copy(fontFamily = ValenceFonts.Text, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
)

/** The same type scale, in the phone's own system font: Valence's sizes, weights and spacing, with the default family. */
private fun androidx.compose.ui.text.TextStyle.systemFamily() = copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Default)

val SystemTypography = Typography(
    displayLarge = ValenceTypography.displayLarge.systemFamily(),
    displayMedium = ValenceTypography.displayMedium.systemFamily(),
    displaySmall = ValenceTypography.displaySmall.systemFamily(),
    headlineLarge = ValenceTypography.headlineLarge.systemFamily(),
    headlineMedium = ValenceTypography.headlineMedium.systemFamily(),
    headlineSmall = ValenceTypography.headlineSmall.systemFamily(),
    titleLarge = ValenceTypography.titleLarge.systemFamily(),
    titleMedium = ValenceTypography.titleMedium.systemFamily(),
    titleSmall = ValenceTypography.titleSmall.systemFamily(),
    bodyLarge = ValenceTypography.bodyLarge.systemFamily(),
    bodyMedium = ValenceTypography.bodyMedium.systemFamily(),
    bodySmall = ValenceTypography.bodySmall.systemFamily(),
    labelLarge = ValenceTypography.labelLarge.systemFamily(),
    labelMedium = ValenceTypography.labelMedium.systemFamily(),
    labelSmall = ValenceTypography.labelSmall.systemFamily(),
)
