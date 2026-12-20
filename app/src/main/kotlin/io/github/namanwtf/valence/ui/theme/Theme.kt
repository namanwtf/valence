package io.github.namanwtf.valence.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.namanwtf.valence.data.AppFont
import io.github.namanwtf.valence.data.Look
import io.github.namanwtf.valence.data.ThemeMode

/**
 * Material You: the colours come from the wallpaper (Android 12+, which is Valence's minimum). [look] chooses light, dark
 * or black (a true-black dark for OLED screens) over the system default, and the typeface. Callers that have no settings
 * yet (previews, test shots) get Valence's defaults.
 */
@Composable
fun ValenceTheme(look: Look = Look(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (look.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.BLACK -> true
    }
    var colors = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    // a chosen accent recolours the accent roles over the wallpaper scheme; the surfaces below still go black in Black mode
    look.accentColor?.let { colors = Accent.apply(colors, it, dark) }
    if (look.themeMode == ThemeMode.BLACK) {
        // the empty areas go pure black for an OLED screen; cards (surfaceBright) keep their dark tone so they still stand out.
        // surfaceContainer is what paints the app drawer, the Settings page and the dock panel, so it must go black too for
        // Black to actually look black where it matters.
        colors = colors.copy(
            background = Color.Black,
            onBackground = colors.onSurface,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainer = Color.Black,
        )
    }
    val typography = if (look.appFont == AppFont.SYSTEM) SystemTypography else ValenceTypography
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
