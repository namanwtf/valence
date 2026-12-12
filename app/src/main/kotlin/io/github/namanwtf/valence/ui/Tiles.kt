package io.github.namanwtf.valence.ui

import android.graphics.Rect
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.namanwtf.valence.data.AppInfo

/** One entry of a long-press menu. */
class MenuAction(val label: String, val run: (bounds: Rect?) -> Unit)

/** Where a tile is in the window, for the launch animation and the system's app-info screen. */
class BoundsHolder {
    var rect: Rect? = null
}

/** How labels look over the wallpaper: light text with a soft shadow, readable on light and dark wallpapers. */
val wallpaperLabel = TextStyle(
    color = Color.White,
    fontSize = 12.sp,
    lineHeight = 14.sp,
    textAlign = TextAlign.Center,
    shadow = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 6f),
)

/**
 * A pressable tile: an icon with its label below, a tap to open and a long press for its menu. Used for apps, folders and
 * shortcuts, on the home screen, in the dock and in the drawer.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tile(
    label: String,
    showLabel: Boolean,
    labelStyle: TextStyle,
    onOpen: (Rect?) -> Unit,
    menu: () -> List<MenuAction>,
    modifier: Modifier = Modifier,
    iconSize: Dp = LocalIcons.current.baseSize,
    /** Characters of [label] a search matched, shown bold. */
    highlight: List<IntRange> = emptyList(),
    icon: @Composable () -> Unit,
) {
    val bounds = remember { BoundsHolder() }
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(),
                    onClick = { onOpen(bounds.rect) },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    },
                )
                .semantics { contentDescription = label }
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(iconSize).onGloballyPositioned {
                    val r = it.boundsInWindow()
                    bounds.rect = Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
                },
            ) { icon() }
            if (showLabel) {
                Spacer(Modifier.height(6.dp))
                Text(
                    highlighted(label, highlight),
                    style = labelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (menuOpen) {
            val actions = remember { menu() }
            DropdownMenu(expanded = true, onDismissRequest = { menuOpen = false }, shape = RoundedCornerShape(20.dp)) {
                for (a in actions) {
                    DropdownMenuItem(text = { Text(a.label) }, onClick = {
                        menuOpen = false
                        a.run(bounds.rect)
                    })
                }
            }
        }
    }
}

/** A folder's face: up to four of its apps, small, on a frosted tile shaped like the icons. */
@Composable
fun FolderFace(apps: List<AppInfo>, size: Dp) {
    val small = size * 0.36f
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(size * 0.06f)) {
            for (row in apps.take(4).chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(size * 0.06f)) {
                    for (a in row) AppIcon(a, size = small)
                    if (row.size == 1) Spacer(Modifier.size(small))
                }
            }
        }
    }
}

/** [text] with the characters in [ranges] (inclusive, as search reports them) in bold. */
fun highlighted(text: String, ranges: List<IntRange>): AnnotatedString {
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        for (r in ranges) {
            val start = r.first.coerceIn(0, text.length)
            val end = (r.last + 1).coerceIn(start, text.length)
            if (end > start) addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
        }
    }
}
