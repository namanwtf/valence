package io.github.namanwtf.valence.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.SystemActions

/**
 * An open folder: a card over a dimmed home screen, its name at the top (tap it to rename). A tap outside closes it. It
 * stays open across a fold or unfold.
 */
@Composable
fun FolderSheet(vm: HomeViewModel, folder: FolderItem, screen: ScreenClass, byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>) {
    val context = LocalContext.current
    val view = LocalView.current
    val apps = folder.apps.mapNotNull { byKey[it] }
    val columns = if (screen == ScreenClass.INNER) 4 else 3
    // a locked home screen: apps stay in the folder (it can still be renamed)
    val locked = LocalIcons.current.look.lockLayout
    // an app picked up here is carried out onto the home screen: the folder closes under it, the drag goes on (the home
    // screen's root follows the finger)
    val drag = LocalDrag.current
    val folderId by rememberUpdatedState(folder.id)
    LaunchedEffect(drag) {
        if (drag != null) snapshotFlow { drag.source }.collect { if (it is DragSource.FolderApp && it.folderId == folderId) vm.openFolder(null) }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { vm.openFolder(null) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 360.dp)
                .padding(24.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(16.dp),
        ) {
            FolderTitle(
                title = folder.title,
                onRename = { name -> vm.edit { d -> vm.edits.renameFolder(d, folder.id, name) } },
                modifier = Modifier.padding(bottom = 12.dp).align(Alignment.CenterHorizontally),
            )
            val labelStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            for (row in apps.chunked(columns)) {
                Row {
                    for (app in row) {
                        Tile(
                            label = app.label, showLabel = true, labelStyle = labelStyle,
                            onOpen = { vm.launch(app, view, it) },
                            dragSource = if (locked) null else DragSource.FolderApp(folder.id, app),
                            shortcuts = rememberShortcutMenu(vm, app),
                            hasNotifications = hasDot(app),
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
private fun FolderTitle(title: String, onRename: (String) -> Unit, modifier: Modifier) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val style = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
    if (!editing) {
        Text(
            title.ifEmpty { "Folder" },
            style = style,
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = "Rename folder") { editing = true }
                .heightIn(min = 48.dp)
                .wrapContentHeight()
                .padding(horizontal = 12.dp, vertical = 6.dp),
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
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .heightIn(min = 48.dp)
            .wrapContentHeight()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .focusRequester(focus)
            .onFocusChanged { if (it.isFocused) focused = true else if (focused) done() }
            .semantics { contentDescription = "Folder name" },
    )
}

private const val MAX_TITLE = 40
