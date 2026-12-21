package io.github.namanwtf.valence.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.namanwtf.valence.core.StackWidget
import io.github.namanwtf.valence.core.WidgetItem
import io.github.namanwtf.valence.core.WidgetStackItem
import io.github.namanwtf.valence.data.Widgets
import io.github.namanwtf.valence.home.HomeViewModel

/** The corner radius of widgets on the home screen, close to the system's own for widget backgrounds. */
val WidgetShape = RoundedCornerShape(22.dp)

/** The space around a widget inside its cells. */
private val WidgetInset = 4.dp

/**
 * A widget on the home screen, over cells [width] by [height] dp; it is drawn inside them, [WidgetInset] in from each side,
 * and told that inner size. Touches go to the widget, except a long press: that opens the widget's menu (resize, its own
 * settings, remove), and moving the finger after it picks the widget up like an icon.
 */
@Composable
fun WidgetCell(vm: HomeViewModel, item: WidgetItem, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    val info = rememberWidgetInfo(vm, item.appWidgetId)
    var menuOpen by remember { mutableStateOf(false) }
    val locked by rememberUpdatedState(LocalIcons.current.look.lockLayout)
    val w by rememberUpdatedState((width - WidgetInset * 2).coerceAtLeast(0.dp))
    val h by rememberUpdatedState((height - WidgetInset * 2).coerceAtLeast(0.dp))
    val label = info?.let { remember(it) { it.loadLabel(vm.getApplication<android.app.Application>().packageManager) } } ?: "Widget"

    Box(
        modifier
            .padding(WidgetInset)
            .pickUpWidget(item.id, width, height) { menuOpen = it }
            .semantics {
                contentDescription = label
                onLongClick { menuOpen = true; true }
            },
    ) {
        WidgetView(vm, item.appWidgetId, info, w, h, Modifier.fillMaxSize())
        if (menuOpen) {
            WidgetMenu(vm, locked, info, item.id, item.appWidgetId, onDismiss = { menuOpen = false })
        }
    }
}

/**
 * A stack of widgets in one cell: the shown widget is hosted, and a horizontal swipe moves to the next, a row of dots marking
 * which one is up (Pixel's widget stacks). The whole stack is picked up, resized and removed as one; its menu also removes the
 * widget that is showing. A stack is made by dropping one home widget onto another (see Drops).
 */
@Composable
fun WidgetStackCell(vm: HomeViewModel, item: WidgetStackItem, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    val stack = item.stack
    var menuOpen by remember { mutableStateOf(false) }
    val locked by rememberUpdatedState(LocalIcons.current.look.lockLayout)
    val w by rememberUpdatedState((width - WidgetInset * 2).coerceAtLeast(0.dp))
    val h by rememberUpdatedState((height - WidgetInset * 2).coerceAtLeast(0.dp))
    val pager = rememberPagerState(initialPage = stack.currentIndex) { stack.size }
    // read live inside the settle effect below: that effect is launched once and would otherwise compare against the shown
    // index from first composition, so swiping back to the widget the screen opened on would not be remembered
    val shownIndex by rememberUpdatedState(stack.currentIndex)

    // the model may move the shown widget from elsewhere (another screen shares this stack, a reorder): follow it
    LaunchedEffect(stack.current, stack.size) {
        val target = stack.currentIndex
        if (pager.currentPage != target && !pager.isScrollInProgress) pager.scrollToPage(target)
    }
    // once a swipe settles, remember which widget is up
    LaunchedEffect(pager, item.id) {
        snapshotFlow { pager.settledPage }.collect { if (it != shownIndex) vm.showInStack(item.id, it) }
    }

    Box(
        modifier
            .padding(WidgetInset)
            .pickUpWidget(item.id, width, height) { menuOpen = it }
            .semantics {
                contentDescription = "Widget stack, ${stack.size} widgets"
                onLongClick { menuOpen = true; true }
            },
    ) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val member = stack.widgets.getOrNull(page)
            if (member == null) {
                Unavailable(Modifier.fillMaxSize())
            } else {
                val info = rememberWidgetInfo(vm, member.appWidgetId)
                WidgetView(vm, member.appWidgetId, info, w, h, Modifier.fillMaxSize())
            }
        }
        if (stack.size > 1) {
            StackDots(stack.size, pager.currentPage, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
        }
        if (menuOpen) {
            val current = stack.currentWidget
            val info = current?.let { rememberWidgetInfo(vm, it.appWidgetId) }
            WidgetStackMenu(vm, locked, info, item.id, current, onDismiss = { menuOpen = false })
        }
    }
}

/** A small row of dots over a stack, the showing widget's dot larger and brighter, on a faint scrim so it reads on any wallpaper. */
@Composable
private fun StackDots(count: Int, current: Int, modifier: Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.35f))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(count) { i ->
                val here = i == current
                Box(
                    Modifier
                        .size(if (here) 7.dp else 5.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (here) 0.9f else 0.4f)),
                )
            }
        }
    }
}

/**
 * The long-press gesture a home widget or stack shares: a press held still opens its menu ([setMenu]); moving the finger after
 * that picks the whole thing up like an icon, [width] by [height] the cells it covers. Watched on the initial pass so the
 * hosted widget sees ordinary taps and scrolls, and a quick swipe still reaches a stack's pager.
 */
@Composable
private fun Modifier.pickUpWidget(itemId: String, width: Dp, height: Dp, setMenu: (Boolean) -> Unit): Modifier {
    val drag = LocalDrag.current
    val haptics = LocalHapticFeedback.current
    val locked by rememberUpdatedState(LocalIcons.current.look.lockLayout)
    val placed = remember { WidgetPlaced() }
    val w by rememberUpdatedState((width - WidgetInset * 2).coerceAtLeast(0.dp))
    val h by rememberUpdatedState((height - WidgetInset * 2).coerceAtLeast(0.dp))
    return this
        .onGloballyPositioned { placed.coordinates = it }
        .pointerInput(itemId, drag) {
            awaitEachGesture {
                // watched before the widget sees it, and left to the widget (or a stack's pager) unless it becomes a long press
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val slop = viewConfiguration.touchSlop
                val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val c = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                        if (!c.pressed || c.isConsumed || (c.position - down.position).getDistance() > slop) return@withTimeoutOrNull false
                    }
                    @Suppress("UNREACHABLE_CODE")
                    false
                } ?: true
                if (!held) return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                setMenu(true)
                // the rest of this touch is Valence's: the widget is told it was cancelled
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    c.consume()
                    val coords = placed.coordinates
                    if (!locked && drag != null && coords != null && coords.isAttached && (c.position - down.position).getDistance() > slop) {
                        setMenu(false)
                        val sizePx = Offset(w.toPx(), h.toPx())
                        drag.start(
                            DragSource.HomeItem(itemId), c.id, coords.localToRoot(c.position), coords.positionInRoot(),
                            sizePx.x, heightPx = sizePx.y,
                        ) { WidgetGhost(Modifier.fillMaxSize()) }
                        if (!c.pressed) drag.drop()
                        break
                    }
                    if (!c.pressed) break
                }
            }
        }
}

/** Hosts the widget [appWidgetId] (a new view when the id changes or its provider can be read again); [w] by [h] its drawn size. */
@Composable
private fun WidgetView(vm: HomeViewModel, appWidgetId: Int, info: AppWidgetProviderInfo?, w: Dp, h: Dp, modifier: Modifier) {
    if (info == null) {
        Unavailable(modifier)
    } else {
        key(appWidgetId, info.provider) {
            AndroidView(
                factory = { ctx -> vm.widgets.viewFor(ctx, appWidgetId, info) ?: android.view.View(ctx) },
                update = { view -> if (view is AppWidgetHostView) Widgets.reportSize(view, w.value, h.value) },
                modifier = modifier.clip(WidgetShape),
            )
        }
    }
}

@Composable
private fun WidgetMenu(vm: HomeViewModel, locked: Boolean, info: AppWidgetProviderInfo?, itemId: String, appWidgetId: Int, onDismiss: () -> Unit) {
    DropdownMenu(expanded = true, onDismissRequest = onDismiss, shape = RoundedCornerShape(20.dp)) {
        if (locked) DropdownMenuItem(text = { Text("Home screen locked") }, enabled = false, onClick = {})
        if (!locked && info != null && resizes(info)) DropdownMenuItem(text = { Text("Resize") }, onClick = {
            onDismiss()
            vm.startResize(itemId)
        })
        if (info != null && reconfigurable(info)) DropdownMenuItem(text = { Text("Widget settings") }, onClick = {
            onDismiss()
            vm.reconfigure(appWidgetId)
        })
        if (!locked) DropdownMenuItem(text = { Text("Remove") }, onClick = {
            onDismiss()
            vm.removeFromHome(itemId)
        })
    }
}

@Composable
private fun WidgetStackMenu(vm: HomeViewModel, locked: Boolean, info: AppWidgetProviderInfo?, stackId: String, current: StackWidget?, onDismiss: () -> Unit) {
    DropdownMenu(expanded = true, onDismissRequest = onDismiss, shape = RoundedCornerShape(20.dp)) {
        if (locked) DropdownMenuItem(text = { Text("Home screen locked") }, enabled = false, onClick = {})
        if (!locked && info != null && resizes(info)) DropdownMenuItem(text = { Text("Resize") }, onClick = {
            onDismiss()
            vm.startResize(stackId)
        })
        if (info != null && current != null && reconfigurable(info)) DropdownMenuItem(text = { Text("Widget settings") }, onClick = {
            onDismiss()
            vm.reconfigure(current.appWidgetId)
        })
        if (!locked && current != null) DropdownMenuItem(text = { Text("Remove this widget") }, onClick = {
            onDismiss()
            vm.removeFromStack(stackId, current.appWidgetId)
        })
        if (!locked) DropdownMenuItem(text = { Text("Remove stack") }, onClick = {
            onDismiss()
            vm.removeFromHome(stackId)
        })
    }
}

/**
 * What the provider of [appWidgetId] says about it: a binder call to the widget service, made again when the id changes and
 * when the installed providers may have changed, so a widget whose app comes back shows its content again.
 */
@Composable
fun rememberWidgetInfo(vm: HomeViewModel, appWidgetId: Int): AppWidgetProviderInfo? {
    val providers by vm.widgets.providers.collectAsState()
    return remember(appWidgetId, providers) { vm.widgets.info(appWidgetId) }
}

private class WidgetPlaced {
    var coordinates: LayoutCoordinates? = null
}

fun resizes(info: AppWidgetProviderInfo) = info.resizeMode and (AppWidgetProviderInfo.RESIZE_HORIZONTAL or AppWidgetProviderInfo.RESIZE_VERTICAL) != 0

private fun reconfigurable(info: AppWidgetProviderInfo) =
    info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0

/** What a widget looks like while it is carried: a frosted card of its size. */
@Composable
fun WidgetGhost(modifier: Modifier) {
    Box(modifier.clip(WidgetShape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)))
}

/** A widget that is not set up here (restored from another phone, or its app was reinstalled): it can only be removed. */
@Composable
private fun Unavailable(modifier: Modifier) {
    Box(
        modifier.clip(WidgetShape).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (LocalIcons.current.look.lockLayout) "This widget is not set up on this phone. Unlock the home screen in Settings to remove it and add it again." else "This widget is not set up on this phone. Hold it to remove it, then add it again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
