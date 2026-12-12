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
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.SystemActions

/** An open folder: a card over a dimmed home screen. A tap outside closes it. It stays open across a fold or unfold. */
@Composable
fun FolderSheet(vm: HomeViewModel, folder: FolderItem, screen: ScreenClass, byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>) {
    val context = LocalContext.current
    val view = LocalView.current
    val apps = folder.apps.mapNotNull { byKey[it] }
    val columns = if (screen == ScreenClass.INNER) 4 else 3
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
            Text(
                folder.title.ifEmpty { "Folder" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 12.dp).align(Alignment.CenterHorizontally),
            )
            val labelStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            for (row in apps.chunked(columns)) {
                Row {
                    for (app in row) {
                        Tile(
                            label = app.label, showLabel = true, labelStyle = labelStyle,
                            onOpen = { vm.launch(app, view, it) },
                            shortcuts = rememberShortcutMenu(vm, app),
                            hasNotifications = hasDot(app),
                            menu = {
                                listOf(
                                    MenuAction("Take out of folder") { vm.edit { d -> vm.edits.takeOutOfFolder(d, screen, folder.id, app.key) } },
                                    MenuAction("App info") { SystemActions.appInfo(context, app, it) },
                                )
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
