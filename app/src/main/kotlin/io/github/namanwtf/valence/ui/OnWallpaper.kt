package io.github.namanwtf.valence.ui

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How text and small icons look straight on the wallpaper (D33): light with a soft dark shadow, or, on a wallpaper Android
 * says is light enough for dark text, dark with a faint light one, as on Pixel phones.
 */
@Immutable
class OnWallpaper(val dark: Boolean) {
    val color: Color = if (dark) Color(0xFF1B1B1F) else Color.White
    val label = TextStyle(
        color = color,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontFamily = io.github.namanwtf.valence.ui.theme.ValenceFonts.Text,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
        textAlign = TextAlign.Center,
        // a soft shadow keeps the text readable on a busy wallpaper without the heavy outline of older home screens
        shadow = if (dark) Shadow(Color.White.copy(alpha = 0.3f), blurRadius = 8f)
        else Shadow(Color.Black.copy(alpha = 0.55f), offset = androidx.compose.ui.geometry.Offset(0f, 1f), blurRadius = 8f),
    )

    companion object {
        val Light = OnWallpaper(false)
        val Dark = OnWallpaper(true)
    }
}

val LocalOnWallpaper = staticCompositionLocalOf { OnWallpaper.Light }

/** How labels look over the wallpaper; see [OnWallpaper]. */
val wallpaperLabel: TextStyle
    @Composable @ReadOnlyComposable get() = LocalOnWallpaper.current.label

/** The colour of small icons drawn straight on the wallpaper. */
val wallpaperContent: Color
    @Composable @ReadOnlyComposable get() = LocalOnWallpaper.current.color

/**
 * Whether the home screen's wallpaper wants dark text; null until it is known. Android works the wallpaper's colours out
 * and says when they change; nothing is read from the picture itself, and nothing is polled.
 */
@Composable
fun rememberWallpaperWantsDarkText(): Boolean? {
    val context = LocalContext.current
    var dark by remember { mutableStateOf<Boolean?>(null) }
    // a change Android reported wins over the first read, if that read comes back later
    var told by remember { mutableStateOf(false) }
    val manager = remember(context) { runCatching { WallpaperManager.getInstance(context) }.getOrNull() }
    DisposableEffect(manager) {
        if (manager == null) return@DisposableEffect onDispose { }
        val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0) {
                told = true
                dark = wantsDarkText(colors)
            }
        }
        runCatching { manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { manager.removeOnColorsChangedListener(listener) } }
    }
    androidx.compose.runtime.LaunchedEffect(manager) {
        // a call into the system: off the main thread
        val read = if (manager == null) false else withContext(Dispatchers.IO) { wantsDarkText(runCatching { manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()) }
        if (!told) dark = read
    }
    return dark
}

private fun wantsDarkText(colors: WallpaperColors?): Boolean =
    colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
