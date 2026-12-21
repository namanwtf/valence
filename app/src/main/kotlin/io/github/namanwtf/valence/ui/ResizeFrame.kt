package io.github.namanwtf.valence.ui

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.core.Grid
import io.github.namanwtf.valence.core.Placed
import io.github.namanwtf.valence.core.Span
import io.github.namanwtf.valence.data.Widgets
import io.github.namanwtf.valence.home.HomeViewModel
import kotlin.math.roundToInt

/**
 * The frame around a widget being resized, with a handle on its right edge, its bottom edge and its corner (for the
 * directions the widget allows). The size snaps to whole cells, between the widget's own smallest and largest sizes, and is
 * kept for this screen only: folded and unfolded each keep their own. A tap anywhere else, Back or Home ends it. The resize
 * bounds come from [appWidgetId] — the widget, or the widget a stack is showing — while [itemId] is what gets resized.
 */
@Composable
fun BoxScope.ResizeFrame(vm: HomeViewModel, itemId: String, appWidgetId: Int, placed: Placed, grid: Grid, cw: Dp, ch: Dp) {
    val info = rememberWidgetInfo(vm, appWidgetId)
    val density = LocalDensity.current
    val min = info?.let { Widgets.minSpan(it, cw.value, ch.value, density.density) } ?: Span()
    val max = info?.let { Widgets.maxSpan(it, cw.value, ch.value, density.density) } ?: Span()
    val across = info == null || info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0
    val down = info == null || info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0
    val room = Span(grid.columns - placed.cell.col, grid.rows - placed.cell.row)
    fun cols(n: Int) = n.coerceAtMost(if (max.cols > 0) max.cols else room.cols).coerceAtMost(room.cols).coerceAtLeast(min.cols.coerceAtMost(room.cols)).coerceAtLeast(1)
    fun rows(n: Int) = n.coerceAtMost(if (max.rows > 0) max.rows else room.rows).coerceAtMost(room.rows).coerceAtLeast(min.rows.coerceAtMost(room.rows)).coerceAtLeast(1)

    // the size while a handle is held; null shows the widget's own
    var preview by remember { mutableStateOf<Span?>(null) }
    val shown = preview ?: placed.span

    // a tap outside the frame ends resizing
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { vm.endResize() } })
    Box(
        Modifier
            .offset(cw * placed.cell.col, ch * placed.cell.row)
            .size(cw * shown.cols, ch * shown.rows)
            .border(2.dp, MaterialTheme.colorScheme.primary, WidgetShape),
    ) {
        val cwPx = with(density) { cw.toPx() }
        val chPx = with(density) { ch.toPx() }
        @Composable
        fun Handle(align: Alignment, label: String, dx: Boolean, dy: Boolean) {
            Box(
                Modifier
                    .align(align)
                    .offset(x = if (dx) 12.dp else 0.dp, y = if (dy) 12.dp else 0.dp)
                    .size(36.dp)
                    .semantics { contentDescription = label }
                    .pointerInput(placed.span) {
                        var w = 0f
                        var h = 0f
                        detectDragGestures(
                            onDragStart = {
                                w = placed.span.cols * cwPx
                                h = placed.span.rows * chPx
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                if (dx) w += amount.x
                                if (dy) h += amount.y
                                preview = Span(
                                    if (dx) cols((w / cwPx).roundToInt()) else placed.span.cols,
                                    if (dy) rows((h / chPx).roundToInt()) else placed.span.rows,
                                )
                            },
                            onDragEnd = {
                                preview?.takeIf { it != placed.span }?.let { vm.resizeWidget(itemId, it) }
                                preview = null
                            },
                            onDragCancel = { preview = null },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(16.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
        }
        if (across) Handle(Alignment.CenterEnd, "Make the widget wider or narrower", dx = true, dy = false)
        if (down) Handle(Alignment.BottomCenter, "Make the widget taller or shorter", dx = false, dy = true)
        if (across && down) Handle(Alignment.BottomEnd, "Resize the widget", dx = true, dy = true)
    }
}
