package io.github.namanwtf.valence.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import io.github.namanwtf.valence.data.ACCENT_PRESETS
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The accent roles are built so their on-colour always reads on them, whatever hue the user picks. We check every preset
 * (and a few awkward extra hues) against WCAG AA for normal text (4.5:1), in both light and dark themes.
 */
class AccentTest {
    private val seeds = ACCENT_PRESETS.map { it.second } + listOf(
        0xFFFFFF00.toInt(), // pure yellow — the classic "white text fails on it" case
        0xFF00FF00.toInt(), // pure green
        0xFF00FFFF.toInt(), // cyan
        0xFF000000.toInt(), // black seed
        0xFFFFFFFF.toInt(), // white seed
    )

    @Test
    fun everyAccentRoleKeepsItsTextReadable() {
        for (dark in listOf(false, true)) {
            val base = if (dark) darkColorScheme() else lightColorScheme()
            for (seed in seeds) {
                val s = Accent.apply(base, seed, dark)
                fun check(label: String, bg: Color, on: Color) {
                    val ratio = Accent.contrast(bg, on)
                    assertTrue(ratio >= 4.5f, "accent $label contrast $ratio < 4.5 (seed=${Integer.toHexString(seed)}, dark=$dark)")
                }
                check("primary", s.primary, s.onPrimary)
                check("primaryContainer", s.primaryContainer, s.onPrimaryContainer)
                check("secondary", s.secondary, s.onSecondary)
                check("secondaryContainer", s.secondaryContainer, s.onSecondaryContainer)
                check("tertiary", s.tertiary, s.onTertiary)
                check("tertiaryContainer", s.tertiaryContainer, s.onTertiaryContainer)
                // the accent is also used as a foreground tint on the surface (icons, emphasis): it must read there too,
                // even for a pale hue like amber, so the picked colour is darkened/lightened until it does
                check("primary-on-surface", s.surface, s.primary)
                check("tertiary-on-surface", s.surface, s.tertiary)
            }
        }
    }

    @Test
    fun contrastRatioIsSane() {
        assertTrue(Accent.contrast(Color.White, Color.Black) > 20f, "white on black is ~21:1")
        assertTrue(Accent.contrast(Color.White, Color.White) < 1.01f, "a colour on itself is ~1:1")
    }

    @Test
    fun applyOnlyTouchesAccentRoles() {
        val base = lightColorScheme()
        val s = Accent.apply(base, 0xFF1A73E8.toInt(), dark = false)
        // surfaces, background and error are left as the base gave them
        assertTrue(s.surface == base.surface && s.background == base.background && s.error == base.error)
        assertTrue(s.primary != base.primary, "the accent actually changed the primary")
    }
}
