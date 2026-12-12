package io.github.namanwtf.valence.ui

import androidx.compose.runtime.produceState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.namanwtf.valence.search.Atom
import io.github.namanwtf.valence.search.Found
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.R
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.SystemActions

/**
 * Every app, alphabetical, with search on top. The list keeps its scroll position and the search its text across a fold
 * or unfold: the number of columns changes, the first app shown does not. Pulling down at the top closes it.
 */
@Composable
fun Drawer(
    vm: HomeViewModel,
    apps: List<AppInfo>,
    query: String,
    focusSearch: Boolean,
    gridState: LazyGridState,
    columns: Int,
    /** The list was pulled down at its top by this many pixels (positive: down). */
    onPull: (Float) -> Unit,
    /** The pull ended with this upward velocity in pixels a second. */
    onPullEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val hasWork = remember(apps) { apps.any { it.isWork } }
    var work by rememberSaveable { mutableStateOf(false) }
    // browsing shows one profile at a time; a search looks through both
    val browsing = remember(apps, work, hasWork) { if (hasWork) apps.filter { it.isWork == work } else apps }
    val index by vm.searchIndex.collectAsStateWithLifecycle()
    val atom by vm.atom.collectAsStateWithLifecycle()
    val webSearch by vm.webSearch.collectAsStateWithLifecycle()
    val results = remember(index, query) { index.find(query) }
    val searching = query.isNotBlank()
    // the apps' shortcuts are read when a search starts, and let go when it ends
    val shortcutIndex by produceState(io.github.namanwtf.valence.search.ShortcutIndex.EMPTY, searching, index) {
        value = if (searching) vm.shortcutIndex() else io.github.namanwtf.valence.search.ShortcutIndex.EMPTY
    }
    val shortcutHits = remember(shortcutIndex, query) { shortcutIndex.find(query) }

    // a pull down at the top of the list moves the drawer instead of the list
    val latestPull by rememberUpdatedState(onPull)
    val latestPullEnd by rememberUpdatedState(onPullEnd)
    val pull = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    latestPull(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = Offset.Zero

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                latestPullEnd(-available.y)
                return available
            }
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            // every touch on the drawer is the drawer's, its margins and bars included: none reaches the home screen below
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.ime))
            .semantics { contentDescription = "App drawer" },
    ) {
        SearchField(
            query = query,
            focus = focusSearch,
            onChange = vm::setQuery,
            onGo = {
                // the keyboard's Go opens the best app, else the best settings page; the words never leave the phone on Go
                // alone, only with a tap on Atom or the web search below
                when {
                    !searching -> Unit
                    results.apps.isNotEmpty() -> vm.launch(results.apps.first().value, view, null)
                    results.settings.isNotEmpty() -> SystemActions.openSettingsPage(context, results.settings.first().value)
                }
            },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth(),
        )
        if (hasWork && query.isBlank()) {
            SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                SegmentedButton(selected = !work, onClick = { work = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Personal") }
                SegmentedButton(selected = work, onClick = { work = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Work") }
            }
        }
        val labelStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.weight(1f).fillMaxWidth().nestedScroll(pull),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val shownApps = if (searching) results.apps else browsing.map { Found(it, emptyList()) }
            items(shownApps, key = { it.value.key.toString() }, contentType = { 0 }) { found ->
                val app = found.value
                Tile(
                    label = app.label, showLabel = true, labelStyle = labelStyle, highlight = found.ranges,
                    onOpen = { vm.launch(app, view, it) },
                    dragSource = DragSource.DrawerApp(app),
                    shortcuts = rememberShortcutMenu(vm, app),
                    hasNotifications = hasDot(app),
                    menu = {
                        buildList {
                            add(MenuAction("Add to home") { vm.addToHome(app) })
                            add(MenuAction("App info") { SystemActions.appInfo(context, app, it) })
                            add(MenuAction("Hide") { vm.setHidden(app, true) })
                            if (SystemActions.canUninstall(app)) add(MenuAction("Uninstall") { SystemActions.uninstall(context, app) })
                        }
                    },
                ) { AppIconWithDot(app) }
            }
            if (searching) {
                if (results.apps.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = 1) {
                        Text(
                            "No apps match “${query.trim()}”",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                        )
                    }
                }
                if (shortcutHits.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = 2) { SectionLabel("Shortcuts") }
                    items(
                        shortcutHits,
                        key = { "shortcut:${it.value.shortcut.packageName}/${it.value.shortcut.id}#${it.value.shortcut.serial}" },
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = { 4 },
                    ) { found ->
                        val hit = found.value
                        ResultRow(
                            leading = { ShortcutIcon(vm, hit.shortcut, 28.dp) },
                            label = highlighted(hit.shortcut.label, found.ranges),
                            detail = if (hit.app.isWork) "${hit.app.label} · Work" else hit.app.label,
                        ) { bounds ->
                            if (!vm.openShortcut(hit.shortcut.packageName, hit.shortcut.id, hit.shortcut.serial, view, bounds)) {
                                android.widget.Toast.makeText(context, "This shortcut is not available now", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                if (results.settings.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = 2) { SectionLabel("Settings") }
                    items(results.settings, key = { "setting:" + it.value.action }, span = { GridItemSpan(maxLineSpan) }, contentType = { 3 }) { found ->
                        ResultRow(R.drawable.ic_settings, highlighted(found.value.label, found.ranges)) {
                            SystemActions.openSettingsPage(context, found.value)
                        }
                    }
                }
                val pkg = atom
                if (pkg != null || webSearch) item(span = { GridItemSpan(maxLineSpan) }, contentType = 2) { SectionLabel("Elsewhere") }
                if (pkg != null) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "atom", contentType = 3) {
                        ResultRow(R.drawable.ic_sparkle, AnnotatedString("Ask Atom about “${query.trim()}”")) { Atom.ask(context, pkg, query.trim()) }
                    }
                }
                if (webSearch) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "web", contentType = 3) {
                        ResultRow(R.drawable.ic_search, AnnotatedString("Search the web for “${query.trim()}”")) { SystemActions.webSearch(context, query.trim()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, focus: Boolean, onChange: (String) -> Unit, onGo: () -> Unit, modifier: Modifier) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val state = rememberTextFieldState(query)
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect(onChange) }
    LaunchedEffect(query) { if (query.isEmpty() && state.text.isNotEmpty()) state.clearText() }
    LaunchedEffect(focus) {
        if (focus) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    Row(
        modifier
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search apps", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                onKeyboardAction = { onGo() },
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).semantics { contentDescription = "Search apps" },
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
    )
}

/** A full-width result: a settings page, or a hand-off to another app. */
/** A search result with its own icon and a second line (a shortcut, with the app it is from). */
@Composable
private fun ResultRow(leading: @Composable () -> Unit, label: AnnotatedString, detail: String, onClick: (android.graphics.Rect?) -> Unit) {
    var bounds by remember { mutableStateOf<android.graphics.Rect?>(null) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .onGloballyPositioned {
                val r = it.boundsInWindow()
                bounds = android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
            }
            .clickable { onClick(bounds) }
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp)) { leading() }
        Spacer(Modifier.width(13.dp)) // text lines up with the rows that have a 22 dp symbol
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ResultRow(icon: Int, label: AnnotatedString, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
