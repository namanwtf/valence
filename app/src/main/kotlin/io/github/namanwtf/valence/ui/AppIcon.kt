package io.github.namanwtf.valence.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import io.github.namanwtf.valence.dots.Dots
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
    /** The serial numbers of the paused work profiles: their apps' icons are drawn grey (D32). */
    val pausedUsers: Set<Long> = emptySet(),
) {
    fun lookFor(sizePx: Int) = IconCache.IconLook(sizePx, look.iconShape, themed, legacyBackground, look.iconPack, look.iconChoices)
}

val LocalIcons = staticCompositionLocalOf<IconEnv> { error("no icons") }

@Composable
fun rememberIconEnv(cache: IconCache, look: Look, pausedUsers: Set<Long> = emptySet()): IconEnv {
    val scheme = MaterialTheme.colorScheme
    val themed = if (look.themedIcons) ThemedColors(scheme.secondaryContainer.toArgb(), scheme.onSecondaryContainer.toArgb()) else null
    val legacy = scheme.surfaceContainerHighest.toArgb()
    val base = (54 * look.iconSizePercent / 100).dp
    val version by cache.version.collectAsState()
    return remember(cache, look, themed, legacy, version, pausedUsers) { IconEnv(cache, look, base, themed, legacy, version, pausedUsers) }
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
        val grey = app.isWork && app.key.user in env.pausedUsers
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.size(size), alpha = if (grey) PAUSED_ALPHA else 1f, colorFilter = if (grey) Greyed else null) }
    }
}

internal const val PAUSED_ALPHA = 0.6f

internal val Greyed = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) })

private val NoDots: State<Set<String>> = mutableStateOf(emptySet())

/**
 * The apps with a notification dot ("package#profile serial"), empty while dots are off. The state itself is provided, not
 * its set: a change of the set recomposes only the icons whose dot came or went (see [hasDot]), not everything under it.
 */
val LocalDots = staticCompositionLocalOf { NoDots }

private fun dotKey(app: AppInfo) = Dots.keyOf(app.component.packageName, app.key.user)

/** Whether [app] has a notification dot now. Its caller recomposes when that answer changes, not on every change of the set. */
@Composable
fun hasDot(app: AppInfo): Boolean {
    val dots = LocalDots.current
    val key = dotKey(app)
    val has by remember(dots, key) { derivedStateOf { key in dots.value } }
    return has
}

/** Whether any of [apps] (a folder's) has a notification dot now. */
@Composable
fun anyHasDot(apps: List<AppInfo>): Boolean {
    val dots = LocalDots.current
    val keys = remember(apps) { apps.map(::dotKey) }
    val has by remember(dots, keys) { derivedStateOf { dots.value.let { set -> keys.any { it in set } } } }
    return has
}

/** An app's icon with its notification dot, when it has one. */
@Composable
fun AppIconWithDot(app: AppInfo, modifier: Modifier = Modifier, size: Dp = LocalIcons.current.baseSize) {
    Box(modifier.size(size)) {
        AppIcon(app, size = size)
        if (hasDot(app)) NotificationDot(Modifier.align(androidx.compose.ui.Alignment.TopEnd), size)
    }
}

/** The dot: small, in the theme's accent, with a thin ring so it reads on any icon. */
@Composable
fun NotificationDot(modifier: Modifier, iconSize: Dp) {
    val d = iconSize * 0.24f
    Box(
        modifier
            .size(d)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(d * 0.14f)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(MaterialTheme.colorScheme.tertiary),
    )
}
