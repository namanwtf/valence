package io.github.namanwtf.valence.ui

import androidx.compose.foundation.background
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
    val shown = remember(apps, query, work, hasWork) {
        val profile = if (hasWork) apps.filter { it.isWork == work } else apps
        vm.search(if (query.isBlank()) profile else apps, query)
    }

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
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.ime))
            .semantics { contentDescription = "App drawer" },
    ) {
        SearchField(
            query = query,
            focus = focusSearch,
            onChange = vm::setQuery,
            onGo = { shown.firstOrNull()?.let { vm.launch(it, view, null) } },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth(),
        )
        if (hasWork && query.isBlank()) {
            SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                SegmentedButton(selected = !work, onClick = { work = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Personal") }
                SegmentedButton(selected = work, onClick = { work = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Work") }
            }
        }
        if (shown.isEmpty() && query.isNotBlank()) {
            Text(
                "No apps match “$query”",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(28.dp),
            )
        }
        val labelStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.weight(1f).fillMaxWidth().nestedScroll(pull),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(shown, key = { it.key.toString() }, contentType = { 0 }) { app ->
                Tile(
                    label = app.label, showLabel = true, labelStyle = labelStyle,
                    onOpen = { vm.launch(app, view, it) },
                    menu = {
                        buildList {
                            add(MenuAction("Add to home") { vm.addToHome(app) })
                            add(MenuAction("App info") { SystemActions.appInfo(context, app, it) })
                            add(MenuAction("Hide") { vm.setHidden(app, true) })
                            if (SystemActions.canUninstall(app)) add(MenuAction("Uninstall") { SystemActions.uninstall(context, app) })
                        }
                    },
                ) { AppIcon(app) }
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
