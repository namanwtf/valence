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
import androidx.compose.foundation.layout.tappableElement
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import io.github.namanwtf.valence.search.Contacts
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import io.github.namanwtf.valence.now.MemoryHits
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight

/**
 * Every app, alphabetical, with search on top: first a row of the apps opened most often lately (counted on this phone
 * only), and a letter rail at the side for a long list. A search also looks through shortcuts, settings pages and, when
 * Engram allows it, your memories. The list keeps its scroll position and the search its text across a fold or unfold: the
 * number of columns changes, the first app shown does not. Pulling down at the top closes it.
 */
@Composable
fun Drawer(
    vm: HomeViewModel,
    apps: List<AppInfo>,
    query: String,
    focusSearch: Boolean,
    gridState: LazyGridState,
    columns: Int,
    /** The drawer background's opacity, 0..100; 100 is the solid surface. */
    backgroundOpacity: Int,
    /** Apps are in A–Z order (so the letter rail means something); false under another sort. */
    alphabetical: Boolean,
    /** Draw the apps under category headings (Games, Social, …) instead of one flat list. */
    grouped: Boolean,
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
    // the Work tab, as on Pixel phones: a button pauses the work apps, and while they are paused a line says so (D32)
    val workPaused = vm.pausedWorkUsers.collectAsStateWithLifecycle().value.isNotEmpty()
    val workTab = hasWork && work && !searching
    val pauseWork: (Boolean) -> Unit = { paused ->
        vm.pauseWork(paused) { result ->
            val text = if (result == io.github.namanwtf.valence.data.WorkApps.PauseResult.REFUSED) {
                "Android lets only the home app do this. Make Valence your home app first."
            } else {
                "Android can't pause these apps."
            }
            android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    // the apps' shortcuts are read when a search starts, and let go when it ends
    val shortcutIndex by produceState(io.github.namanwtf.valence.search.ShortcutIndex.EMPTY, searching, index) {
        value = if (searching) vm.shortcutIndex() else io.github.namanwtf.valence.search.ShortcutIndex.EMPTY
    }
    val shortcutHits = remember(shortcutIndex, query) { shortcutIndex.find(query) }
    // memories are asked for once the words stop changing, and only for three letters or more
    val memoryQuery = query.trim()
    // the last answer stays until the next one comes, so the rows do not blink at each letter
    val memories by produceState(MemoryHits.NONE, memoryQuery) {
        if (memoryQuery.length < MEMORY_MIN_CHARS) {
            value = MemoryHits.NONE
            return@produceState
        }
        delay(MEMORY_DEBOUNCE_MS)
        value = vm.searchMemory(memoryQuery)
    }
    // worked out once each time the drawer opens (it is composed only while open), per tab, so the row does not change
    // under a finger when the app list is read again; an app removed meanwhile simply drops out
    val suggestedKeys = remember(work, hasWork, columns, browsing.isEmpty()) { vm.suggestions(browsing, columns).map { it.key } }
    val suggested = remember(suggestedKeys, browsing) {
        val byKey = browsing.associateBy { it.key }
        suggestedKeys.mapNotNull { byKey[it] }
    }
    val letters = remember(browsing) { DrawerRules.letters(browsing.map { it.label }) }
    val rail = !searching && alphabetical && DrawerRules.showRail(browsing.size, columns)
    // the apps under their category headings, worked out off the tiles; empty unless the drawer is grouped
    val sections = remember(browsing, grouped) {
        if (grouped) io.github.namanwtf.valence.core.AppCategories.group(browsing) { it.category } else emptyList()
    }
    val scope = rememberCoroutineScope()
    // people, when turned on and allowed: read from the phone's contacts as the words change
    val look by vm.prefs.look.collectAsStateWithLifecycle()
    // the people found stay until the next answer, so the list does not jump with each letter typed
    val people by produceState(emptyList<Contacts.Person>(), memoryQuery, look.contactSearch) {
        if (!look.contactSearch || memoryQuery.length < 2) {
            value = emptyList()
            return@produceState
        }
        delay(CONTACTS_DEBOUNCE_MS)
        value = withContext(Dispatchers.IO) { Contacts.find(context, memoryQuery) }
    }
    // a sum typed into search is worked out here, on the phone
    val sum = remember(query) { if (searching) io.github.namanwtf.valence.core.search.Calculator.evaluate(query) else null }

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
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = (backgroundOpacity / 100f).coerceIn(0f, 1f)))
            // every touch on the drawer is the drawer's, its margins and bars included: none reaches the home screen below
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.tappableElement).union(WindowInsets.ime))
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
        @Composable
        fun AppTile(app: AppInfo, ranges: List<IntRange>, modifier: Modifier = Modifier) = Tile(
            modifier = modifier,
            // names always show while searching, so a result is never a nameless icon; otherwise the person's choice
            label = app.label, showLabel = look.drawerLabels || searching, labelStyle = labelStyle, highlight = ranges,
            onOpen = { vm.launch(app, view, it) },
            // a locked home screen takes no new apps: nothing is carried out of the drawer, and Add to home is not offered
            dragSource = if (look.lockLayout) null else DragSource.DrawerApp(app),
            shortcuts = rememberShortcutMenu(vm, app),
            hasNotifications = hasDot(app),
            notifications = notePreviews(app),
            menu = {
                buildList {
                    if (!look.lockLayout) add(MenuAction("Add to home") { vm.addToHome(app) })
                    if (!look.lockLayout) add(MenuAction("Rename") { vm.startRename(app) })
                    if (!look.lockLayout) add(MenuAction("Change icon") { vm.startIconChoice(app) })
                    add(MenuAction("App info") { SystemActions.appInfo(context, app, it) })
                    add(MenuAction("Hide") { vm.setHidden(app, true) })
                    if (SystemActions.canUninstall(app)) add(MenuAction("Uninstall") { SystemActions.uninstall(context, app) })
                }
            },
        ) { AppIconWithDot(app) }
        // drawer icons glide to their new places as the list filters while you type, or re-sorts, the way a Pixel does; off
        // when the person has turned animations off system-wide
        val reduce = reducedMotion()
        val showSuggested = !searching && suggested.isNotEmpty()
        // the list's first app comes after the suggested row and its divider: the heading, the tiles, the divider
        val firstApp = if (showSuggested) suggested.size + 2 else 0
        // above the list, not in it: an item put in front of the first one shown would be scrolled out of sight
        if (workTab && workPaused) WorkPaused { pauseWork(false) }
        val pauseButton = workTab && !workPaused
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.fillMaxSize().nestedScroll(pull),
            // room under the last row for the pause button
            contentPadding = PaddingValues(start = 12.dp, end = if (rail) RAIL_WIDTH else 12.dp, top = 8.dp, bottom = if (pauseButton) 88.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (sum != null) {
                item(key = "sum", span = { GridItemSpan(maxLineSpan) }, contentType = 6) {
                    SumRow(query.trim(), sum) {
                        val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                        clip?.setPrimaryClip(android.content.ClipData.newPlainText("Result", sum))
                        // Android 13 and later say so themselves
                        if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, "Copied $sum", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
            if (showSuggested) {
                item(key = "suggested-title", span = { GridItemSpan(maxLineSpan) }, contentType = 2) { SectionLabel("Suggested") }
                items(suggested, key = { "suggested:" + it.key }, contentType = { 0 }) { app -> AppTile(app, emptyList(), if (reduce) Modifier else Modifier.animateItem()) }
                item(key = "suggested-end", span = { GridItemSpan(maxLineSpan) }, contentType = 5) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            if (grouped && !searching) {
                // one heading per category, then its apps; a category with no apps is already left out by the grouping
                for (section in sections) {
                    item(key = "cat-title:${section.category}", span = { GridItemSpan(maxLineSpan) }, contentType = 2) { SectionLabel(section.label) }
                    items(section.items, key = { "cat:${section.category}:${it.key}" }, contentType = { 0 }) { app -> AppTile(app, emptyList(), if (reduce) Modifier else Modifier.animateItem()) }
                }
            } else {
                val shownApps = if (searching) results.apps else browsing.map { Found(it, emptyList()) }
                items(shownApps, key = { it.value.key.toString() }, contentType = { 0 }) { found -> AppTile(found.value, found.ranges, if (reduce) Modifier else Modifier.animateItem()) }
            }
            if (searching) {
                if (results.apps.isEmpty() && sum == null) {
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
                // people and memories come last: they arrive a moment after typing stops, and must not push the rows above
                // away. People first, as they come sooner (the phone's own contacts, not another app)
                if (people.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = 2) { SectionLabel("People") }
                    items(people, key = { "person:" + it.id }, span = { GridItemSpan(maxLineSpan) }, contentType = { 4 }) { p ->
                        ResultRow(
                            leading = { PersonPhoto(p) },
                            label = AnnotatedString(p.name),
                            detail = "Contact",
                        ) { SystemActions.start(context, Contacts.intent(p)) }
                    }
                }
                if (memories.items.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = 2) { SectionLabel("From Engram") }
                    items(memories.items, key = { "memory:" + it.id }, span = { GridItemSpan(maxLineSpan) }, contentType = { 4 }) { item ->
                        ResultRow(
                            leading = {
                                Icon(painterResource(R.drawable.ic_sparkle), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(3.dp).size(22.dp))
                            },
                            label = AnnotatedString(item.title.ifBlank { item.snippet ?: item.text }.trim().ifEmpty { "Memory" }),
                            detail = kindLabel(item.kind) + " · " + android.text.format.DateUtils.getRelativeTimeSpanString(item.createdAt, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS),
                        ) {
                            // Engram has no link to one memory yet: it opens where you can find it
                            memories.provider?.let { pkg -> context.packageManager.getLaunchIntentForPackage(pkg)?.let { SystemActions.start(context, it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                        }
                    }
                }
            }
        }
        if (rail) {
            LetterRail(
                letters,
                onLetter = { index -> scope.launch { gridState.scrollToItem(firstApp + index) } },
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 8.dp),
            )
        }
        if (pauseButton) {
            androidx.compose.material3.ExtendedFloatingActionButton(
                onClick = { pauseWork(true) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = if (rail) RAIL_WIDTH + 8.dp else 16.dp, bottom = 16.dp),
            ) {
                Icon(painterResource(R.drawable.ic_pause), contentDescription = null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
                Text("Pause work apps")
            }
        }
        }
    }
}

/** A sum's result, large, with the sum under it; a tap copies the result. */
@Composable
private fun SumRow(sum: String, result: String, onCopy: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClickLabel = "Copy the result", onClick = onCopy)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Text("= $result", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sum, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The letters down the side of a long list: touch or slide along it to jump, with the letter shown large beside the rail.
 * When there are more letters than fit (a large font, or many scripts), every few is shown, each at its place, and a touch
 * still picks the letter under the finger. TalkBack users scroll the list itself, so the rail is not read out.
 */
@Composable
private fun LetterRail(letters: List<Pair<String, Int>>, onLetter: (Int) -> Unit, modifier: Modifier) {
    val view = LocalView.current
    var current by remember { mutableStateOf<String?>(null) }
    var height by remember { mutableIntStateOf(1) }
    val latest by rememberUpdatedState(onLetter)
    fun pick(y: Float) {
        if (letters.isEmpty()) return
        val (letter, index) = letters[(y / height * letters.size).toInt().coerceIn(0, letters.lastIndex)]
        if (letter != current) {
            current = letter
            latest(index)
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    val density = LocalDensity.current
    Box(
        modifier
            .width(RAIL_WIDTH)
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            // the rail sits where the back gesture starts: touches on it are the rail's
            .systemGestureExclusion()
            .pointerInput(letters) {
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown()
                        down.consume()
                        pick(down.position.y)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            pick(change.position.y)
                        }
                    } finally {
                        current = null
                    }
                }
            }
            .clearAndSetSemantics {},
    ) {
        val slot = with(density) { (LETTER_SLOT * density.fontScale).toPx() }
        val fit = (height / slot).toInt().coerceAtLeast(1)
        val every = (letters.size + fit - 1) / fit
        letters.forEachIndexed { i, (letter, _) ->
            if (i % every.coerceAtLeast(1) != 0) return@forEachIndexed
            val y = with(density) { ((i + 0.5f) / letters.size * height - slot / 2).toDp() }
            Text(
                letter,
                style = MaterialTheme.typography.labelSmall,
                color = if (letter == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().offset(y = y),
            )
        }
        current?.let { letter ->
            Box(
                Modifier
                    .align(Alignment.Center)
                    .offset(x = (-64).dp)
                    .requiredSize(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(letter, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1)
            }
        }
    }
}

/** A contact's own small photo if it has one, else the first letter of the name in a circle. */
@Composable
private fun PersonPhoto(p: Contacts.Person) {
    val context = LocalContext.current
    val photo by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, p.photo) {
        value = p.photo?.let { uri ->
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        val image = photo
        if (image != null) {
            androidx.compose.foundation.Image(image, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(28.dp))
        } else {
            Text(p.name.take(1).uppercase(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

private val RAIL_WIDTH = 28.dp
private val LETTER_SLOT = 16.dp
private const val CONTACTS_DEBOUNCE_MS = 150L
private const val MEMORY_MIN_CHARS = 3
private const val MEMORY_DEBOUNCE_MS = 350L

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
            // the same bar as on the home screen: as tall, as round, the search icon in the accent colour
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 20.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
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
private fun SectionLabel(text: String, heading: Boolean = true) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp).then(if (heading) Modifier.semantics { heading() } else Modifier),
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

/** The Work tab while the work apps are paused: what that means, and the way back. */
@Composable
private fun WorkPaused(onTurnOn: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
    ) {
        Text("Work apps are paused", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, modifier = Modifier.semantics { heading() })
        Text(
            "They can't run or send notifications until you turn them on. Opening one asks first.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, end = 8.dp),
        )
        androidx.compose.material3.FilledTonalButton(onClick = onTurnOn, modifier = Modifier.align(Alignment.End).padding(top = 8.dp)) { Text("Turn on work apps") }
    }
}
