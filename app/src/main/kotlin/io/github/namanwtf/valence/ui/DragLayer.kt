package io.github.namanwtf.valence.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.R
import kotlin.math.roundToInt

/**
 * Drawn over everything while an icon is carried: the remove zone along the top (for an item already on the home screen, or
 * an app carried out of a folder, which then only leaves the folder),
 * and the icon itself, a little larger and lifted, under the finger.
 */
@Composable
fun DragLayer(drag: DragController) {
    Box(Modifier.fillMaxSize()) {
        if (drag.source is DragSource.HomeItem || drag.source is DragSource.FolderApp) {
            val over = drag.hovering == Hover.OnRemove
            Box(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .height(88.dp)
                    .dropTarget("remove") { DropTarget.Remove(it) },
                contentAlignment = Alignment.Center,
            ) {
                val colors = MaterialTheme.colorScheme
                Row(
                    Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (over) colors.errorContainer else colors.surfaceContainerHigh.copy(alpha = 0.9f))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    val tint = if (over) colors.onErrorContainer else colors.onSurface
                    Icon(painterResource(R.drawable.ic_remove), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Remove", color = tint, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        val icon = drag.icon ?: return@Box
        // an icon is lifted a little larger; a widget, already large, only a little
        val up = if (drag.iconHeightPx > drag.iconSizePx * 1.2f || drag.iconSizePx > drag.iconHeightPx * 1.2f) 1.03f else 1.12f
        val lift by animateFloatAsState(if (drag.hovering == Hover.OnRemove) 0.85f else up, label = "lift")
        val width = with(LocalDensity.current) { drag.iconSizePx.toDp() }
        val height = with(LocalDensity.current) { drag.iconHeightPx.toDp() }
        Box(
            Modifier
                .offset { (drag.pointer + drag.grab).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                .size(width, height)
                .graphicsLayer {
                    scaleX = lift
                    scaleY = lift
                },
        ) { icon() }
    }
}
