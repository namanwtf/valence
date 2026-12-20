package io.github.namanwtf.valence.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.dots.DotInfo
import io.github.namanwtf.valence.dots.Dots
import io.github.namanwtf.valence.dots.NotePreview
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

private val NoDots: State<Map<String, DotInfo>> = mutableStateOf(emptyMap())

/**
 * The apps with a notification dot ("package#profile serial") and what each dot shows, empty while dots are off. The state
 * itself is provided, not its map: a change recomposes only the icons whose dot came, went or changed (see [hasDot]), not
 * everything under it.
 */
val LocalDots = staticCompositionLocalOf { NoDots }

private fun dotKey(app: AppInfo) = Dots.keyOf(app.component.packageName, app.key.user)

/** Whether [app] has a notification dot now. Its caller recomposes when that answer changes, not on every change of the map. */
@Composable
fun hasDot(app: AppInfo): Boolean {
    val dots = LocalDots.current
    val key = dotKey(app)
    val has by remember(dots, key) { derivedStateOf { key in dots.value } }
    return has
}

/** What [app]'s dot shows now (count and colour), or null when it has none. Recomposes only when its own dot changes. */
@Composable
fun dotInfo(app: AppInfo): DotInfo? {
    val dots = LocalDots.current
    val key = dotKey(app)
    val info by remember(dots, key) { derivedStateOf { dots.value[key] } }
    return info
}

private val NoNotes: State<Map<String, List<NotePreview>>> = mutableStateOf(emptyMap())

/**
 * Each app's notification previews ("package#profile serial" → its notifications' title and text), empty unless the user
 * turned previews on. Like [LocalDots] the state is provided, not the map, so only the menu reading one app's previews
 * recomposes when its notifications change.
 */
val LocalNotes = staticCompositionLocalOf { NoNotes }

/** [app]'s notification previews now, empty when it has none. Recomposes only when its own previews change. */
@Composable
fun notePreviews(app: AppInfo): List<NotePreview> {
    val notes = LocalNotes.current
    val key = dotKey(app)
    val list by remember(notes, key) { derivedStateOf { notes.value[key].orEmpty() } }
    return list
}

/** Whether any of [apps] (a folder's) has a notification dot now. */
@Composable
fun anyHasDot(apps: List<AppInfo>): Boolean {
    val dots = LocalDots.current
    val keys = remember(apps) { apps.map(::dotKey) }
    val has by remember(dots, keys) { derivedStateOf { dots.value.let { map -> keys.any { it in map } } } }
    return has
}

/** An app's icon with its notification dot, when it has one. */
@Composable
fun AppIconWithDot(app: AppInfo, modifier: Modifier = Modifier, size: Dp = LocalIcons.current.baseSize) {
    Box(modifier.size(size)) {
        AppIcon(app, size = size)
        dotInfo(app)?.let { NotificationDot(it, Modifier.align(androidx.compose.ui.Alignment.TopEnd), size) }
    }
}

/**
 * The dot, with a thin ring so it reads on any icon. In the theme's accent, or the app's own colour when the user asked
 * for that and the app set one. A plain circle, unless the user asked for the count and the app has more than one, when it
 * grows into a small pill showing the number (9+ past nine).
 */
@Composable
fun NotificationDot(info: DotInfo, modifier: Modifier, iconSize: Dp) {
    val look = LocalIcons.current.look
    val fill = if (look.dotColor && info.color != null) androidx.compose.ui.graphics.Color(info.color) else MaterialTheme.colorScheme.tertiary
    val ring = MaterialTheme.colorScheme.surface
    val d = iconSize * 0.24f
    val showCount = look.dotCount && info.count > 1
    if (!showCount) {
        Box(
            modifier
                .size(d)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(ring)
                .padding(d * 0.14f)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(fill),
        )
        return
    }
    // a pill that fits the number; its height matches the plain dot so rows do not shift
    val pill = androidx.compose.foundation.shape.RoundedCornerShape(50)
    val text = if (info.count > 9) "9+" else info.count.toString()
    val onFill = if (fill.luminance() < 0.5f) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Black
    Box(
        modifier
            .height(d)
            .defaultMinSize(minWidth = d)
            .clip(pill)
            .background(ring)
            .padding(d * 0.1f)
            .clip(pill)
            .background(fill)
            .padding(horizontal = d * 0.22f),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        val size = androidx.compose.ui.unit.TextUnit(d.value * 0.5f, androidx.compose.ui.unit.TextUnitType.Sp)
        androidx.compose.material3.Text(
            text,
            color = onFill,
            // lineHeight pinned to the glyph so the line box equals its height and centres cleanly in the capped pill
            style = MaterialTheme.typography.labelSmall.copy(fontSize = size, lineHeight = size),
            maxLines = 1,
        )
    }
}
