package io.github.namanwtf.valence.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import io.github.namanwtf.valence.core.WidgetItem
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
    val drag = LocalDrag.current
    val haptics = LocalHapticFeedback.current
    var menuOpen by remember { mutableStateOf(false) }
    // a locked home screen: the widget is not picked up, resized or removed
    val locked by rememberUpdatedState(LocalIcons.current.look.lockLayout)
    val placed = remember { WidgetPlaced() }
    val w by rememberUpdatedState((width - WidgetInset * 2).coerceAtLeast(0.dp))
    val h by rememberUpdatedState((height - WidgetInset * 2).coerceAtLeast(0.dp))
    val label = info?.let { remember(it) { it.loadLabel(vm.getApplication<android.app.Application>().packageManager) } } ?: "Widget"

    Box(
        modifier
            .padding(WidgetInset)
            .onGloballyPositioned { placed.coordinates = it }
            .pointerInput(item.id, drag) {
                awaitEachGesture {
                    // watched before the widget sees it, and left to the widget unless it becomes a long press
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
                    menuOpen = true
                    // the rest of this touch is Valence's: the widget is told it was cancelled
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        c.consume()
                        val coords = placed.coordinates
                        if (!locked && drag != null && coords != null && coords.isAttached && (c.position - down.position).getDistance() > slop) {
                            menuOpen = false
                            val sizePx = Offset(w.toPx(), h.toPx())
                            drag.start(
                                DragSource.HomeItem(item.id), c.id, coords.localToRoot(c.position), coords.positionInRoot(),
                                sizePx.x, heightPx = sizePx.y,
                            ) { WidgetGhost(Modifier.fillMaxSize()) }
                            if (!c.pressed) drag.drop()
                            break
                        }
                        if (!c.pressed) break
                    }
                }
            }
            .semantics {
                contentDescription = label
                onLongClick { menuOpen = true; true }
            },
    ) {
        if (info == null) {
            Unavailable(Modifier.fillMaxSize())
        } else {
            // a new view when the widget is first shown, or once its provider can be read again (say, its app was updated)
            key(item.appWidgetId, info.provider) {
                AndroidView(
                    factory = { ctx -> vm.widgets.viewFor(ctx, item.appWidgetId, info) ?: android.view.View(ctx) },
                    update = { view -> if (view is AppWidgetHostView) Widgets.reportSize(view, w.value, h.value) },
                    modifier = Modifier.fillMaxSize().clip(WidgetShape),
                )
            }
        }
        if (menuOpen) {
            DropdownMenu(expanded = true, onDismissRequest = { menuOpen = false }, shape = RoundedCornerShape(20.dp)) {
                if (locked) DropdownMenuItem(text = { Text("Home screen locked") }, enabled = false, onClick = {})
                if (!locked && info != null && resizes(info)) DropdownMenuItem(text = { Text("Resize") }, onClick = {
                    menuOpen = false
                    vm.startResize(item.id)
                })
                if (info != null && reconfigurable(info)) DropdownMenuItem(text = { Text("Widget settings") }, onClick = {
                    menuOpen = false
                    vm.reconfigure(item.appWidgetId)
                })
                if (!locked) DropdownMenuItem(text = { Text("Remove") }, onClick = {
                    menuOpen = false
                    vm.removeFromHome(item.id)
                })
            }
        }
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
