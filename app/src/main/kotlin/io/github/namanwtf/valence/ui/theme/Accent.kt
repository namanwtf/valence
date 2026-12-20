package io.github.namanwtf.valence.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A chosen accent colour, laid over the wallpaper's own Material You scheme. The user picks one hue; from it we build the
 * primary, secondary and tertiary accent roles (a single-hue, "monochromatic" accent), leaving the surfaces, neutrals and
 * error colours as the wallpaper gave them. Off by default — then nothing here runs and the colours are the wallpaper's.
 *
 * We set each role's lightness by its Material tone, keeping the chosen hue, so the light/dark split between a role and the
 * text on it is fixed whatever the hue. That is what keeps text readable (a bright yellow and a deep blue both land at the
 * same lightness for the same tone), and it is what [AccentTest] checks: every on-colour meets WCAG AA on its own role.
 */
object Accent {
    /** Lay the [seed] accent over [base] for the given theme darkness. Only the accent roles change. */
    fun apply(base: ColorScheme, seed: Int, dark: Boolean): ColorScheme {
        val hsl = rgbToHsl(Color(seed))
        // primary is used as a foreground tint on the surface too (icons, emphasis text), so darken it in a light theme
        // (or lighten it in a dark one) until it reads on the surface — a pale hue like amber is bright at a fixed tone
        val primary = foreground(hsl, start = if (dark) 0.74f else 0.46f, on = base.surface, dark = dark)
        // tones as lightness (0..1); the on-colour of each is plain black or white, whichever reads on it
        val container = toneColor(hsl, if (dark) 0.34f else 0.88f, satScale = if (dark) 0.8f else 0.5f)
        val inverse = toneColor(hsl, if (dark) 0.46f else 0.74f, satScale = 1f)
        val onPrimary = contrasting(primary)
        val onContainer = contrasting(container)
        return base.copy(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = container,
            onPrimaryContainer = onContainer,
            inversePrimary = inverse,
            secondary = primary,
            onSecondary = onPrimary,
            secondaryContainer = container,
            onSecondaryContainer = onContainer,
            tertiary = primary,
            onTertiary = onPrimary,
            tertiaryContainer = container,
            onTertiaryContainer = onContainer,
        )
    }

    /** Black or white, whichever has more contrast on [bg]; guarantees legible text on any accent role. */
    fun contrasting(bg: Color): Color = if (contrast(bg, Color.White) >= contrast(bg, Color.Black)) Color.White else Color.Black

    /** WCAG contrast ratio between two opaque colours (1..21). */
    fun contrast(a: Color, b: Color): Float {
        val la = a.luminance() + 0.05f
        val lb = b.luminance() + 0.05f
        return if (la > lb) la / lb else lb / la
    }

    /** A colour at the seed's hue and the given lightness, its saturation scaled (lower for pale container tones). */
    private fun toneColor(hsl: Hsl, lightness: Float, satScale: Float) =
        hslToRgb(hsl.h, (hsl.s * satScale).coerceIn(0f, 1f), lightness)

    /**
     * A foreground accent at the seed's hue, dark/light enough to read on [on]: from [start] lightness, step toward black
     * (light theme) or white (dark theme) until it meets AA, or the lightness bound stops it. Fixing lightness by tone is
     * not enough on its own, because a bright hue (amber, lime) is far more luminous than a dark one at the same tone.
     */
    private fun foreground(hsl: Hsl, start: Float, on: Color, dark: Boolean): Color {
        var l = start
        val step = 0.02f
        val floor = 0.06f
        val ceil = 0.94f
        var c = hslToRgb(hsl.h, hsl.s, l)
        while (contrast(c, on) < 4.5f && l > floor && l < ceil) {
            l = (l + if (dark) step else -step).coerceIn(floor, ceil)
            c = hslToRgb(hsl.h, hsl.s, l)
        }
        return c
    }

    private data class Hsl(val h: Float, val s: Float, val l: Float)

    private fun rgbToHsl(c: Color): Hsl {
        val r = c.red; val g = c.green; val b = c.blue
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d == 0f) return Hsl(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        return Hsl(if (h < 0f) h + 360f else h, s.coerceIn(0f, 1f), l)
    }

    private fun hslToRgb(h: Float, s: Float, l: Float): Color {
        val c = (1f - abs(2f * l - 1f)) * s
        val hp = h / 60f
        val x = c * (1f - abs(hp % 2f - 1f))
        val (r1, g1, b1) = when {
            hp < 1f -> Triple(c, x, 0f)
            hp < 2f -> Triple(x, c, 0f)
            hp < 3f -> Triple(0f, c, x)
            hp < 4f -> Triple(0f, x, c)
            hp < 5f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = l - c / 2f
        return Color((r1 + m).coerceIn(0f, 1f), (g1 + m).coerceIn(0f, 1f), (b1 + m).coerceIn(0f, 1f))
    }
}
