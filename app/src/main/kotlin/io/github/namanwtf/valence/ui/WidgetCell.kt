package io.github.namanwtf.valence.ui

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
import androidx.compose.runtime.getValue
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

/**
 * A widget on the home screen, at its size in dp. Touches go to the widget, except a long press: that opens the widget's
 * menu (resize, its own settings, remove), and moving the finger after it picks the widget up like an icon.
 */
@Composable
fun WidgetCell(vm: HomeViewModel, item: WidgetItem, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    // a binder call to the widget service, made again only when the id changes
    val info = remember(item.appWidgetId) { vm.widgets.info(item.appWidgetId) }
    val drag = LocalDrag.current
    val haptics = LocalHapticFeedback.current
    var menuOpen by remember { mutableStateOf(false) }
    val placed = remember { WidgetPlaced() }
    val w by rememberUpdatedState(width)
    val h by rememberUpdatedState(height)
    val label = info?.let { remember(it) { it.loadLabel(vm.getApplication<android.app.Application>().packageManager) } } ?: "Widget"

    Box(
        modifier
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
                        if (drag != null && coords != null && coords.isAttached && (c.position - down.position).getDistance() > slop) {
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
            AndroidView(
                factory = { ctx -> vm.widgets.viewFor(ctx, item.appWidgetId, info) },
                update = { view -> Widgets.reportSize(view, w.value, h.value) },
                modifier = Modifier.fillMaxSize().clip(WidgetShape),
            )
        }
        if (menuOpen) {
            DropdownMenu(expanded = true, onDismissRequest = { menuOpen = false }, shape = RoundedCornerShape(20.dp)) {
                if (info != null && resizes(info)) DropdownMenuItem(text = { Text("Resize") }, onClick = {
                    menuOpen = false
                    vm.startResize(item.id)
                })
                if (info != null && reconfigurable(info)) DropdownMenuItem(text = { Text("Widget settings") }, onClick = {
                    menuOpen = false
                    vm.reconfigure(item.appWidgetId)
                })
                DropdownMenuItem(text = { Text("Remove") }, onClick = {
                    menuOpen = false
                    vm.removeFromHome(item.id)
                })
            }
        }
    }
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
            "This widget is not set up on this phone. Hold it to remove it, then add it again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
