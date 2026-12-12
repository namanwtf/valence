package io.github.namanwtf.valence.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.data.IconCache
import io.github.namanwtf.valence.data.Look
import io.github.namanwtf.valence.data.ThemedColors

/** The icon cache and how icons look, for every icon on screen. */
@Immutable
class IconEnv(
    val cache: IconCache,
    val look: Look,
    val baseSize: Dp,
    val themed: ThemedColors?,
    val legacyBackground: Int,
    /** Changes when an app's icon changed (an update): icons on screen read theirs again. */
    val version: Int = 0,
) {
    fun lookFor(sizePx: Int) = IconCache.IconLook(sizePx, look.iconShape, themed, legacyBackground, look.iconPack)
}

val LocalIcons = staticCompositionLocalOf<IconEnv> { error("no icons") }

@Composable
fun rememberIconEnv(cache: IconCache, look: Look): IconEnv {
    val scheme = MaterialTheme.colorScheme
    val themed = if (look.themedIcons) ThemedColors(scheme.secondaryContainer.toArgb(), scheme.onSecondaryContainer.toArgb()) else null
    val legacy = scheme.surfaceContainerHighest.toArgb()
    val base = (54 * look.iconSizePercent / 100).dp
    val version by cache.version.collectAsState()
    return remember(cache, look, themed, legacy, version) { IconEnv(cache, look, base, themed, legacy, version) }
}

/**
 * An app's icon. A cached icon shows in the first frame; one not rendered yet is drawn off the main thread and appears
 * when ready, with the space kept so nothing moves.
 */
@Composable
fun AppIcon(app: AppInfo, modifier: Modifier = Modifier, size: Dp = LocalIcons.current.baseSize) {
    val env = LocalIcons.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val look = env.lookFor(px)
    // a new look (shape, size, colours, pack) or an updated app draws the icon again; the old one stays until the new is ready
    val bitmap: ImageBitmap? by produceState(env.cache.peek(app, look), app.key, look, env.version) {
        value = env.cache.peek(app, look) ?: env.cache.icon(app, look)
    }
    Box(modifier.size(size)) {
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) }
    }
}
