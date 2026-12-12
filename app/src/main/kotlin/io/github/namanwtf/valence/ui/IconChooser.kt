package io.github.namanwtf.valence.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.data.IconChoice
import io.github.namanwtf.valence.data.IconPackInfo
import io.github.namanwtf.valence.data.LoadedPack
import io.github.namanwtf.valence.home.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
                list == null -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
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
                    // a pack of its own: nothing of the last one (its icons, its search, its scroll) is shown, or tapped, for this one
                    key(shown) { PackIcons(vm, app, shown, current) }
                }
            }
        }
    }
}

private sealed interface PackRead {
    data object Reading : PackRead
    data object Failed : PackRead
    class Ready(val pack: LoadedPack, val names: IconRanking.Names) : PackRead
}

@Composable
private fun PackIcons(vm: HomeViewModel, app: AppInfo, pack: String, current: IconChoice?) {
    val read by produceState<PackRead>(PackRead.Reading, pack) {
        value = vm.iconNamesOf(pack)?.let { (lp, names) -> PackRead.Ready(lp, withContext(Dispatchers.Default) { IconRanking.Names(names) }) } ?: PackRead.Failed
    }
    val query = rememberTextFieldState()
    OutlinedTextField(
        state = query,
        lineLimits = TextFieldLineLimits.SingleLine,
        placeholder = { Text("Search icons") },
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
    val r = read
    if (r !is PackRead.Ready) {
        if (r is PackRead.Failed) {
            Text(
                "This icon pack can't be read just now.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            )
        } else {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
        }
        return
    }
    val lp = r.pack
    val q = query.text.toString()
    val chosenHere = current?.drawable?.takeIf { current.pack == lp.packageName }
    // ranked off the main thread: a pack can hold thousands of icons, and this runs again as each letter is typed
    val ranked by produceState<List<String>?>(null, r, q, app.key) {
        value = withContext(Dispatchers.Default) { IconRanking.rank(r.names, app.label, app.key.packageName, q, first = chosenHere) }
    }
    val list = ranked ?: return
    if (list.isEmpty()) {
        Text(
            if (r.names.names.isEmpty()) "This pack lists no icons to choose from." else "No icon matches.",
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
        items(list, key = { it }) { name ->
            // the choice is made of the pack whose icons these are, never of another chip tapped meanwhile
            PackIconCell(vm, lp, name, selected = name == chosenHere) { vm.setIcon(app, IconChoice(lp.packageName, name)) }
        }
    }
}

private sealed interface Preview {
    data object Drawing : Preview
    data object None : Preview
    class Drawn(val bitmap: ImageBitmap) : Preview
}

@Composable
private fun PackIconCell(vm: HomeViewModel, pack: LoadedPack, name: String, selected: Boolean, onPick: () -> Unit) {
    val env = LocalIcons.current
    val px = with(LocalDensity.current) { 48.dp.roundToPx() }
    val look = env.lookFor(px)
    val preview by produceState<Preview>(Preview.Drawing, pack, name, look) {
        value = vm.icons.preview(pack, name, look)?.let { Preview.Drawn(it) } ?: Preview.None
    }
    val readable = name.replace('_', ' ')
    val p = preview
    // a name the pack lists but cannot draw is left out: an empty square that did something would only puzzle
    if (p is Preview.None) return
    Box(
        Modifier
            .aspectRatio(1f)
            .padding(4.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .selectable(selected = selected, enabled = p is Preview.Drawn, role = Role.Button, onClick = onPick)
            .semantics { contentDescription = readable },
        contentAlignment = Alignment.Center,
    ) {
        if (p is Preview.Drawn) Image(p.bitmap, contentDescription = null, modifier = Modifier.size(48.dp))
    }
}
