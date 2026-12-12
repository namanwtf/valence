package io.github.namanwtf.valence.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.namanwtf.valence.core.AppKey
import io.github.namanwtf.valence.core.ShortcutItem
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.data.AppShortcut
import io.github.namanwtf.valence.home.HomeViewModel

/** The entries an app's menu shows for its shortcuts: each opens it, and its plus puts it on the home screen. */
@Composable
fun rememberShortcutMenu(vm: HomeViewModel, app: AppInfo): suspend () -> List<MenuShortcut> {
    val view = LocalView.current
    val context = LocalContext.current
    val current by rememberUpdatedState(app)
    // a locked home screen takes no new shortcuts: the plus is not shown (D26)
    val locked by rememberUpdatedState(LocalIcons.current.look.lockLayout)
    return remember(vm) {
        suspend {
            vm.shortcutsOf(current).map { s ->
                MenuShortcut(
                    label = s.label,
                    icon = { ShortcutIcon(vm, s, 24.dp) },
                    open = { bounds ->
                        if (!vm.openShortcut(s.packageName, s.id, s.serial, view, bounds)) notAvailable(context, null)
                    },
                    pin = if (locked) null else {
                        {
                            vm.pinShortcut(s)
                            Toast.makeText(context, "Added to the home screen", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
    }
}

/** A shortcut's icon as its app drew it, in the icons' shape; the space is kept while it is drawn. */
@Composable
fun ShortcutIcon(vm: HomeViewModel, shortcut: AppShortcut, size: Dp, modifier: Modifier = Modifier) {
    val env = LocalIcons.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val look = env.lookFor(px)
    val bitmap: ImageBitmap? by produceState(env.cache.peek(shortcut, look), shortcut.packageName, shortcut.id, shortcut.serial, shortcut.info.lastChangedTimestamp, look) {
        value = env.cache.peek(shortcut, look) ?: env.cache.icon(shortcut, look) { vm.shortcuts.iconOf(shortcut) }
    }
    Box(modifier.size(size)) {
        // a paused work app's shortcuts are grey, like its icon (D32)
        val grey = shortcut.serial in env.pausedUsers
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.size(size), alpha = if (grey) PAUSED_ALPHA else 1f, colorFilter = if (grey) Greyed else null) }
    }
}

/** What a pinned shortcut is now: still being read, there (maybe disabled by its app), or gone. */
private sealed interface Pinned {
    data object Reading : Pinned
    data class There(val shortcut: AppShortcut) : Pinned
    data object Gone : Pinned
}

/**
 * A shortcut on the home screen or in the dock: its own icon with its app's icon small at the corner. One its app disabled
 * or removed is drawn faded and says why when tapped; it stays until the person removes it.
 */
@Composable
fun ShortcutTile(
    vm: HomeViewModel,
    item: ShortcutItem,
    owner: AppInfo?,
    showLabel: Boolean,
    menu: () -> List<MenuAction>,
    dragSource: DragSource?,
    actions: List<androidx.compose.ui.semantics.CustomAccessibilityAction> = emptyList(),
    place: String? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val version by vm.shortcuts.version.collectAsStateWithLifecycle()
    val pinned by produceState<Pinned>(Pinned.Reading, item.packageName, item.shortcutId, item.user, version) {
        value = vm.shortcuts.pinned(item.packageName, item.user, listOf(item.shortcutId))[item.shortcutId]
            ?.let { Pinned.There(it) } ?: Pinned.Gone
    }
    val there = (pinned as? Pinned.There)?.shortcut
    val usable = pinned is Pinned.Reading || there?.enabled == true
    val label = there?.label?.takeIf { it.isNotEmpty() } ?: item.label.ifEmpty { owner?.label.orEmpty() }
    Tile(
        label = label, showLabel = showLabel, labelStyle = wallpaperLabel, actions = actions, place = place,
        onOpen = { bounds ->
            // a disabled shortcut is not tried; one that read as gone is (its profile may be back, its app updated)
            val ok = there?.enabled != false && vm.openShortcut(item.packageName, item.shortcutId, item.user, view, bounds)
            if (!ok) notAvailable(context, there?.disabledMessage)
        },
        dragSource = dragSource,
        menu = menu,
    ) {
        val base = LocalIcons.current.baseSize
        Box(Modifier.size(base).alpha(if (usable) 1f else 0.45f)) {
            when {
                there != null -> ShortcutIcon(vm, there, base)
                owner != null -> AppIcon(owner, size = base)
                // neither the shortcut nor its app can be read: a plain tile in the icons' place, with the label below
                else -> Box(
                    Modifier
                        .size(base)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(base * 0.3f))
                        .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)),
                )
            }
            // the app it belongs to, small at the corner, so two apps' "New message" are told apart
            if (there != null && owner != null) AppIcon(owner, Modifier.align(Alignment.BottomEnd), size = base * 0.4f)
        }
    }
}

/** The owner app of a pinned shortcut, if it is installed (its launcher activity in the app list). */
fun ownerOf(item: ShortcutItem, byKey: Map<AppKey, AppInfo>): AppInfo? =
    byKey.values.firstOrNull { it.component.packageName == item.packageName && it.key.user == item.user }

private fun notAvailable(context: android.content.Context, message: String?) {
    Toast.makeText(context, message?.takeIf { it.isNotBlank() } ?: "This shortcut is not available now", Toast.LENGTH_SHORT).show()
}
