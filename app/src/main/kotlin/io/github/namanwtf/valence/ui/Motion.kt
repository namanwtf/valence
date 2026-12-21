package io.github.namanwtf.valence.ui

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Whether the person has turned animations off system-wide (Developer options, or the accessibility "Remove animations"
 * switch, set the global animator duration scale to 0). Valence's own added motion stands down when they have. Read once for
 * the composition that asks; the setting changes rarely enough that picking it up on the next recomposition is enough.
 */
@Composable
fun reducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
