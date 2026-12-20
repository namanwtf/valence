package io.github.namanwtf.valence.ui

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asComposePath

import androidx.compose.runtime.produceState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.focusable
import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.dots.NotePreview

/** One entry of a long-press menu. */
class MenuAction(val label: String, val run: (bounds: Rect?) -> Unit)

/** One of an app's shortcuts in its long-press menu: opened by a tap; [pin] puts it on the home screen. */
class MenuShortcut(val label: String, val icon: @Composable () -> Unit, val open: (bounds: Rect?) -> Unit, val pin: (() -> Unit)?)

/** Where a tile is in the window, for the launch animation and the system's app-info screen. */
class BoundsHolder {
    var rect: Rect? = null
}

/** Where a tile and its icon were last laid out. Not state: only a starting drag reads it. */
private class Placed {
    var tile: LayoutCoordinates? = null
    var icon: LayoutCoordinates? = null
}

/**
 * A pressable tile: an icon with its label below, a tap to open and a long press for its menu. Used for apps, folders and
 * shortcuts, on the home screen, in the dock and in the drawer.
 *
 * With a [dragSource], moving the finger after the long press closes the menu and picks the tile up: it follows the finger
 * until it is let go over a place on the home screen (see [DragController]). A move before the long press is not the
 * tile's: it belongs to the pager, the drawer's list or the swipe that opens the drawer.
 */
@Composable
fun Tile(
    label: String,
    showLabel: Boolean,
    labelStyle: TextStyle,
    /** How many lines the label may use before it is cut off; from the person's "two-line labels" choice by default. */
    labelLines: Int = if (LocalIcons.current.look.twoLineLabels) 2 else 1,
    onOpen: (Rect?) -> Unit,
    menu: () -> List<MenuAction>,
    modifier: Modifier = Modifier,
    iconSize: Dp = LocalIcons.current.baseSize,
    /** Characters of [label] a search matched, shown bold. */
    highlight: List<IntRange> = emptyList(),
    dragSource: DragSource? = null,
    /** The app's shortcuts, read when the menu opens; shown above [menu]'s entries. */
    shortcuts: (suspend () -> List<MenuShortcut>)? = null,
    /** The app's notification previews, shown at the very top of the menu when the person turned previews on. */
    notifications: List<NotePreview> = emptyList(),
    /** The app, or an app in the folder, has a notification dot: said after the label, as the dot is not seen. */
    hasNotifications: Boolean = false,
    /** More TalkBack actions on the tile, such as moving it a step (D34). */
    actions: List<CustomAccessibilityAction> = emptyList(),
    /** Where the tile is, said after its name (a home screen item's page, row and column). */
    place: String? = null,
    /** Its icon is gliding into place after a drop ([settles]): not clipped to the tile meanwhile, so it is seen whole. */
    settling: Boolean = false,
    icon: @Composable () -> Unit,
) {
    val bounds = remember { BoundsHolder() }
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val drag = LocalDrag.current
    val interaction = remember { MutableInteractionSource() }
    val open by rememberUpdatedState(onOpen)
    val source by rememberUpdatedState(dragSource)
    val drawIcon by rememberUpdatedState(icon)
    val currentIconSize by rememberUpdatedState(iconSize)
    // where the tile and its icon are, read when a drag starts
    val placed = remember { Placed() }
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .then(if (settling) Modifier else Modifier.clip(RoundedCornerShape(16.dp)))
                .onGloballyPositioned { placed.tile = it }
                .indication(interaction, ripple())
                .pointerInput(drag) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val press = PressInteraction.Press(down.position)
                        interaction.tryEmit(press)
                        val slop = viewConfiguration.touchSlop
                        // a tap, a long press, or a move that belongs to someone else
                        val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                                // a touch the system cancelled (a call, the screen off, palm rejection) arrives as an up
                                // that is already consumed: it opens nothing
                                if (c.isConsumed) {
                                    interaction.tryEmit(PressInteraction.Cancel(press))
                                    return@withTimeoutOrNull false
                                }
                                if (!c.pressed) {
                                    c.consume()
                                    interaction.tryEmit(PressInteraction.Release(press))
                                    open(bounds.rect)
                                    return@withTimeoutOrNull false
                                }
                                if ((c.position - down.position).getDistance() > slop) {
                                    interaction.tryEmit(PressInteraction.Cancel(press))
                                    return@withTimeoutOrNull false
                                }
                            }
                            @Suppress("UNREACHABLE_CODE")
                            false
                        } ?: true // the time ran out with the finger still down: a long press
                        if (!held) return@awaitEachGesture
                        // the long press: the menu opens; a move from here picks the tile up
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        interaction.tryEmit(PressInteraction.Release(press))
                        menuOpen = true
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            val what = source
                            val coords = placed.tile
                            if (what != null && drag != null && coords != null && coords.isAttached &&
                                (c.position - down.position).getDistance() > slop
                            ) {
                                // picked up: the menu closes, and the home screen's root follows the finger from here
                                c.consume()
                                menuOpen = false
                                val iconAt = placed.icon?.takeIf { it.isAttached }?.positionInRoot() ?: coords.positionInRoot()
                                drag.start(what, c.id, coords.localToRoot(c.position), iconAt, currentIconSize.toPx()) { drawIcon() }
                                if (!c.pressed) drag.drop()
                                break
                            }
                            if (!c.pressed) break
                        }
                    }
                }
                // a hardware keyboard or a D-pad: focus moves to the tile, Enter opens it, the menu key opens its menu
                .focusable(interactionSource = interaction)
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyUp) return@onKeyEvent false
                    when (e.key) {
                        Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> { open(bounds.rect); true }
                        Key.Menu -> { menuOpen = true; true }
                        else -> false
                    }
                }
                .semantics(mergeDescendants = true) {
                    contentDescription = if (hasNotifications) "$label, new notifications" else label
                    onClick { open(bounds.rect); true }
                    onLongClick { menuOpen = true; true }
                    if (actions.isNotEmpty()) customActions = actions
                    if (place != null) stateDescription = place
                }
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(iconSize).onGloballyPositioned {
                    placed.icon = it
                    val r = it.boundsInWindow()
                    bounds.rect = Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
                },
            ) { icon() }
            if (showLabel) {
                Spacer(Modifier.height(6.dp))
                // the person's label size scales whatever style this tile was given (home, dock or drawer)
                val pct = LocalIcons.current.look.labelSizePercent
                val style = if (pct == 100 || !labelStyle.fontSize.isSpecified) labelStyle
                    else labelStyle.copy(fontSize = labelStyle.fontSize * (pct / 100f))
                Text(
                    highlighted(label, highlight),
                    style = style,
                    maxLines = labelLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (menuOpen) {
            val entries = remember { menu() }
            val offered by produceState(emptyList<MenuShortcut>()) { value = shortcuts?.invoke().orEmpty() }
            DropdownMenu(expanded = true, onDismissRequest = { menuOpen = false }, shape = RoundedCornerShape(20.dp)) {
                if (notifications.isNotEmpty()) {
                    for (n in notifications) NotificationPreviewRow(n)
                    if (offered.isNotEmpty() || entries.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
                for (s in offered) {
                    DropdownMenuItem(
                        text = { Text(s.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Box(Modifier.size(24.dp)) { s.icon() } },
                        trailingIcon = s.pin?.let { pin ->
                            {
                                PinButton(s.label) {
                                    menuOpen = false
                                    pin()
                                }
                            }
                        },
                        onClick = {
                            menuOpen = false
                            s.open(bounds.rect)
                        },
                    )
                }
                if (offered.isNotEmpty() && entries.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                for (a in entries) {
                    DropdownMenuItem(text = { Text(a.label) }, onClick = {
                        menuOpen = false
                        a.run(bounds.rect)
                    })
                }
            }
        }
    }
}

/**
 * One notification's preview at the top of a long-press menu: its title in the menu's text style, a line of its text
 * under it, dimmer. Not an action — it is a plain row, so a tap on it does nothing and leaves the menu open (only a tap
 * outside dismisses it). The title or the text may be empty; the row is shown only when at least one is not.
 */
@Composable
private fun NotificationPreviewRow(note: NotePreview) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = listOf(note.title, note.text).filter { it.isNotEmpty() }.joinToString(". ")
            },
    ) {
        if (note.title.isNotEmpty()) {
            Text(
                note.title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (note.text.isNotEmpty()) {
            Text(
                note.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A folder's face: up to four of its apps, small, on a tonal tile shaped like the icons. */
@Composable
fun FolderFace(apps: List<AppInfo>, size: Dp) {
    // the same shape as the app icons around it, filled with a tonal surface, its first four apps in a grid inside
    val iconShape = LocalIcons.current.look.iconShape
    val outline = androidx.compose.runtime.remember(iconShape) {
        androidx.compose.foundation.shape.GenericShape { s, _ ->
            addPath(io.github.namanwtf.valence.data.IconRenderer.shapePath(iconShape, s.minDimension).asComposePath())
        }
    }
    Box(
        Modifier
            .size(size)
            .clip(outline)
            .background(folderColor().copy(alpha = 0.9f)),
        contentAlignment = Alignment.Center,
    ) {
        when (LocalIcons.current.look.folderPreview) {
            io.github.namanwtf.valence.data.FolderPreview.GRID -> {
                val small = size * 0.36f
                Column(verticalArrangement = Arrangement.spacedBy(size * 0.05f)) {
                    for (row in apps.take(4).chunked(2)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(size * 0.05f)) {
                            for (a in row) AppIcon(a, size = small)
                            if (row.size == 1) Spacer(Modifier.size(small))
                        }
                    }
                }
            }
            io.github.namanwtf.valence.data.FolderPreview.STACK -> {
                // the first few apps fanned from back to front, each a little lower and to the right
                val big = size * 0.5f
                val step = size * 0.13f
                val shown = apps.take(3)
                Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                    for ((i, a) in shown.withIndex()) {
                        val off = step * (i - (shown.size - 1) / 2f)
                        AppIcon(a, size = big, modifier = Modifier.offset(x = off, y = off))
                    }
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

/** "Add to home screen" beside a shortcut in a menu: a small plus in a ring, a 48 dp touch target. */
@Composable
private fun PinButton(name: String, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = "Add to home screen", role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (name.isBlank()) "Add to the home screen" else "Add $name to the home screen" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = 1.6.dp.toPx()
            drawCircle(color, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            val c = center
            val arm = size.minDimension * 0.22f
            drawLine(color, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), stroke, StrokeCap.Round)
            drawLine(color, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), stroke, StrokeCap.Round)
        }
    }
}

/**
 * A folder's background and the colour of text on it, for the chosen tint (its own theme tone, or an accent container).
 * In the THEME tint it is a step lighter than the other surfaces in a dark theme, so a folder is not a black hole on a
 * dark wallpaper and the dark icons in it still stand out.
 */
@Composable
fun folderColors(tint: io.github.namanwtf.valence.data.FolderTint = LocalIcons.current.look.folderTint): Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val scheme = MaterialTheme.colorScheme
    return when (tint) {
        io.github.namanwtf.valence.data.FolderTint.THEME ->
            (if (scheme.surface.luminance() < 0.5f) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh) to scheme.onSurface
        io.github.namanwtf.valence.data.FolderTint.PRIMARY -> scheme.primaryContainer to scheme.onPrimaryContainer
        io.github.namanwtf.valence.data.FolderTint.SECONDARY -> scheme.secondaryContainer to scheme.onSecondaryContainer
        io.github.namanwtf.valence.data.FolderTint.TERTIARY -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
}

/** A folder's background colour for the chosen tint (the open folder and its icon preview share it). */
@Composable
fun folderColor(tint: io.github.namanwtf.valence.data.FolderTint = LocalIcons.current.look.folderTint) = folderColors(tint).first
