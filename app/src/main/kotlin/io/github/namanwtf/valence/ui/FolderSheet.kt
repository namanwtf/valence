package io.github.namanwtf.valence.ui

import androidx.compose.ui.semantics.clearAndSetSemantics

import androidx.compose.ui.layout.boundsInRoot

import androidx.compose.ui.layout.onGloballyPositioned

import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.ui.geometry.Rect

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.SystemActions

/**
 * An open folder: a tonal card over a dimmed home screen, its name as the heading at its start (tap it to rename). A tap
 * outside closes it. It stays open across a fold or unfold.
 */
@Composable
fun FolderSheet(
    vm: HomeViewModel,
    folder: FolderItem,
    screen: ScreenClass,
    byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>,
    progress: () -> Float = { 1f },
    origin: Rect? = null,
    open: Boolean = true,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val apps = folder.apps.mapNotNull { byKey[it] }
    val look = LocalIcons.current.look
    // the chosen fixed count, or by the screen (4 unfolded, 3 folded) when left on Auto
    val columns = look.folderColumns.takeIf { it in io.github.namanwtf.valence.data.FOLDER_COLUMNS }
        ?: if (screen == ScreenClass.INNER) 4 else 3
    val (folderBg, folderOn) = folderColors(look.folderTint)
    // a locked home screen: apps stay in the folder (it can still be renamed)
    val locked = look.lockLayout
    // an app picked up here is carried out onto the home screen: the folder closes under it, the drag goes on (the home
    // screen's root follows the finger)
    val drag = LocalDrag.current
    val folderId by rememberUpdatedState(folder.id)
    LaunchedEffect(drag) {
        if (drag != null) snapshotFlow { drag.source }.collect { if (it is DragSource.FolderApp && it.folderId == folderId) vm.openFolder(null) }
    }
    // where the card sits when fully open, so it can start at the folder's icon and grow to there
    var card by remember { mutableStateOf<Rect?>(null) }
    Box(
        Modifier
            .fillMaxSize()
            // while it shrinks away it no longer takes touches: the home screen under it is live again
            .then(if (open) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { vm.openFolder(null) } else Modifier)
            .then(if (open) Modifier else Modifier.clearAndSetSemantics {}),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = progress().coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = 0.4f)))
        Column(
            Modifier
                .widthIn(max = if (columns > 3) 440.dp else 360.dp)
                .padding(24.dp)
                .onGloballyPositioned { card = it.boundsInRoot() }
                .graphicsLayer {
                    val p = progress()
                    val from = origin
                    val to = card
                    if (from != null && to == null) {
                        // not measured yet (its first frame): hidden, rather than drawn in the middle and then thrown
                        alpha = 0f
                        return@graphicsLayer
                    }
                    if (from != null && to != null && to.width > 0f) {
                        // from the icon's size and place to the card's (a spring, overshooting just past full size)
                        val start = (from.width / to.width).coerceIn(0.05f, 1f)
                        val scale = start + (1f - start) * p
                        scaleX = scale
                        scaleY = scale
                        translationX = (from.center.x - to.center.x) * (1f - p)
                        translationY = (from.center.y - to.center.y) * (1f - p)
                    } else {
                        val scale = 0.9f + 0.1f * p
                        scaleX = scale
                        scaleY = scale
                    }
                    alpha = (p * 2.5f).coerceIn(0f, 1f)
                }
                .clip(RoundedCornerShape(32.dp))
                // the folder tile's own colour (see folderColors) at the chosen opacity, so the open folder reads as the same thing grown
                .background(folderBg.copy(alpha = (look.folderOpacity / 100f).coerceIn(0f, 1f)))
                // a tap on the card stays on it (not the dim around it, which closes the folder); not a button for TalkBack
                .pointerInput(Unit) { detectTapGestures { } }
                // while it shrinks away nothing in it can be tapped or picked up
                .then(if (open) Modifier else Modifier.pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                })
                .semantics { paneTitle = folder.title.ifEmpty { "Folder" } }
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 20.dp),
        ) {
            FolderTitle(
                title = folder.title,
                closing = !open,
                color = folderOn,
                onRename = { name -> vm.edit { d -> vm.edits.renameFolder(d, folder.id, name) } },
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
            val labelStyle = MaterialTheme.typography.labelMedium.copy(color = folderOn, textAlign = TextAlign.Center)
            for ((i, row) in apps.chunked(columns).withIndex()) {
                Row(Modifier.padding(top = if (i == 0) 0.dp else 12.dp)) {
                    for (app in row) {
                        Tile(
                            label = app.label, showLabel = true, labelStyle = labelStyle,
                            onOpen = { vm.launch(app, view, it) },
                            dragSource = if (locked) null else DragSource.FolderApp(folder.id, app),
                            shortcuts = rememberShortcutMenu(vm, app),
                            hasNotifications = hasDot(app),
                            notifications = notePreviews(app),
                            menu = {
                                buildList {
                                    if (!locked) add(MenuAction("Take out of folder") { vm.takeOutOfFolder(screen, folder.id, app.key) })
                                    if (!locked) add(MenuAction("Rename") { vm.startRename(app) })
                                    if (!locked) add(MenuAction("Change icon") { vm.startIconChoice(app) })
                                    add(MenuAction("App info") { SystemActions.appInfo(context, app, it) })
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { AppIconWithDot(app) }
                    }
                    repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The folder's name: tap to edit it in place; Done, or leaving the field, keeps it. An empty name shows as "Folder". */
@Composable
private fun FolderTitle(title: String, closing: Boolean, color: Color, onRename: (String) -> Unit, modifier: Modifier) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // the folder's name as its heading, in the display face, at the card's start
    val style = MaterialTheme.typography.titleLarge.copy(
        fontFamily = io.github.namanwtf.valence.ui.theme.ValenceFonts.Display,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
        color = color,
        textAlign = TextAlign.Start,
    )
    if (!editing) {
        Text(
            title.ifEmpty { "Folder" },
            style = style,
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = "Rename folder") { editing = true }
                .heightIn(min = 48.dp)
                .wrapContentHeight()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .semantics { heading() },
        )
        return
    }
    val state = rememberTextFieldState(title)
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    fun done() {
        if (!editing) return
        editing = false
        val name = state.text.toString().trim()
        if (name != title) onRename(name)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // the sheet closed while the name was being typed (a tap outside, Home, Back): what was typed is kept
    val latest by rememberUpdatedState(::done)
    DisposableEffect(Unit) { onDispose { latest() } }
    // and as soon as it starts to close, so the keyboard goes with it rather than after it
    LaunchedEffect(closing) {
        if (closing) {
            done()
            focusManager.clearFocus()
        }
    }
    BasicTextField(
        state = state,
        lineLimits = TextFieldLineLimits.SingleLine,
        inputTransformation = InputTransformation.maxLength(MAX_TITLE),
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Words),
        onKeyboardAction = { done() },
        modifier = modifier
            .widthIn(min = 120.dp)
            .clip(RoundedCornerShape(12.dp))
            // a tint of the text colour over the card, so the field shows on a folder's colour in either theme
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            .heightIn(min = 48.dp)
            .wrapContentHeight()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .focusRequester(focus)
            .onFocusChanged { if (it.isFocused) focused = true else if (focused) done() }
            .semantics { contentDescription = "Folder name" },
    )
}

private const val MAX_TITLE = 40
