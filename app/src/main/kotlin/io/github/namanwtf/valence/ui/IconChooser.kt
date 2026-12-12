package io.github.namanwtf.valence.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.data.IconChoice
import io.github.namanwtf.valence.data.IconPackInfo
import io.github.namanwtf.valence.data.LoadedPack
import io.github.namanwtf.valence.home.HomeViewModel

/**
 * Chooses one app's icon from an installed icon pack (D31): the pack's icons that look like the app first, a search over
 * the rest, and the app's own icon back. Packs and icons are read off the main thread, icons as they come into view.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconChooser(vm: HomeViewModel, app: AppInfo) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val look = LocalIcons.current.look
    val current = look.iconChoices[app.key.toString()]?.let(IconChoice::parse)
    val packs by produceState<List<IconPackInfo>?>(null) { value = vm.installedIconPacks() }
    // the pack shown: the one the current choice is from, else the home screen's pack, else the first
    var chosenPack by rememberSaveable(app.key.toString()) { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = vm::endIconChoice, sheetState = sheet) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Icon for ${app.label}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (current != null) TextButton(onClick = { vm.setIcon(app, null) }) { Text("Use app's own") }
            }
            Spacer(Modifier.height(8.dp))
            val list = packs
            when {
                list == null -> Box(Modifier.fillMaxWidth().height(200.dp))
                list.isEmpty() -> Text(
                    "No icon pack is installed. Icon packs are apps of their own; once one is installed, its icons can be chosen here, one app at a time.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
                else -> {
                    val shown = chosenPack?.takeIf { p -> list.any { it.packageName == p } }
                        ?: current?.pack?.takeIf { p -> list.any { it.packageName == p } }
                        ?: look.iconPack?.takeIf { p -> list.any { it.packageName == p } }
                        ?: list.first().packageName
                    if (list.size > 1) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list, key = { it.packageName }) { p ->
                                FilterChip(selected = p.packageName == shown, onClick = { chosenPack = p.packageName }, label = { Text(p.label) })
                            }
                        }
                    }
                    PackIcons(vm, app, shown, current)
                }
            }
        }
    }
}

@Composable
private fun PackIcons(vm: HomeViewModel, app: AppInfo, pack: String, current: IconChoice?) {
    val loaded by produceState<Pair<LoadedPack, List<String>>?>(null, pack) { value = vm.iconNamesOf(pack) }
    val query = rememberTextFieldState()
    OutlinedTextField(
        state = query,
        lineLimits = TextFieldLineLimits.SingleLine,
        placeholder = { Text("Search icons") },
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
    val l = loaded
    if (l == null) {
        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
        return
    }
    val (lp, names) = l
    val q = query.text.toString()
    val ranked = remember(names, q, app.key) { IconRanking.rank(names, app.label, app.key.packageName, q) }
    if (ranked.isEmpty()) {
        Text(
            if (names.isEmpty()) "This pack lists no icons to choose from." else "No icon matches.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(72.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
    ) {
        items(ranked, key = { it }) { name ->
            PackIconCell(vm, lp, name, selected = current?.pack == pack && current.drawable == name) {
                vm.setIcon(app, IconChoice(pack, name))
            }
        }
    }
}

@Composable
private fun PackIconCell(vm: HomeViewModel, pack: LoadedPack, name: String, selected: Boolean, onPick: () -> Unit) {
    val env = LocalIcons.current
    val px = with(LocalDensity.current) { 48.dp.roundToPx() }
    val look = env.lookFor(px)
    val bitmap by produceState<ImageBitmap?>(null, pack, name, look) { value = vm.icons.preview(pack, name, look) }
    val readable = name.replace('_', ' ')
    Box(
        Modifier
            .aspectRatio(1f)
            .padding(4.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .clickable(onClickLabel = "Use this icon", onClick = onPick)
            .semantics { contentDescription = if (selected) "$readable, chosen" else readable },
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.size(48.dp)) }
    }
}
