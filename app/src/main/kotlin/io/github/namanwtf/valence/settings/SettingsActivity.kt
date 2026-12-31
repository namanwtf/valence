package io.github.namanwtf.valence.settings

import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.platform.LocalLayoutDirection
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextField
import io.github.namanwtf.valence.data.action
import io.github.namanwtf.valence.data.gesturesNeedService
import io.github.namanwtf.valence.ui.label
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.namanwtf.valence.dots.Dots
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.namanwtf.valence.BuildConfig
import io.github.namanwtf.valence.ui.calendarAllowed
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.core.backup.Backup
import io.github.namanwtf.valence.core.backup.BackupRead
import io.github.namanwtf.valence.data.Backups
import io.github.namanwtf.valence.data.DRAWER_COLUMNS
import io.github.namanwtf.valence.data.DrawerSort
import io.github.namanwtf.valence.data.FOLDER_COLUMNS
import io.github.namanwtf.valence.data.FolderPreview
import io.github.namanwtf.valence.data.FolderTint
import io.github.namanwtf.valence.data.MIN_FOLDER_OPACITY
import io.github.namanwtf.valence.data.IconPackInfo
import io.github.namanwtf.valence.data.AppFont
import io.github.namanwtf.valence.data.IconShape
import io.github.namanwtf.valence.data.ACCENT_PRESETS
import io.github.namanwtf.valence.data.SearchBarStyle
import io.github.namanwtf.valence.data.ThemeMode
import io.github.namanwtf.valence.data.MIN_DRAWER_OPACITY
import io.github.namanwtf.valence.data.SwipeDown
import androidx.compose.foundation.layout.FlowRow
import io.github.namanwtf.valence.core.compat.Compat
import io.github.namanwtf.valence.graph
import io.github.namanwtf.valence.home.PhoneCheck
import io.github.namanwtf.valence.ui.CompatLines
import io.github.namanwtf.valence.ui.theme.ValenceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * Valence's settings: how the home screen looks (icon pack included), what the gestures do, hidden apps, the Now page, backups
 * made by hand, and what Valence never does.
 */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val look by graph.prefs.look.collectAsStateWithLifecycle()
            ValenceTheme(look) { SettingsScreen(onBack = ::finish) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val graph = context.graph
    val look by graph.prefs.look.collectAsStateWithLifecycle()
    val doc by graph.home.doc.collectAsStateWithLifecycle()
    val apps by graph.catalog.apps.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    fun update(change: (io.github.namanwtf.valence.data.Look) -> io.github.namanwtf.valence.data.Look) = graph.prefs.update(change)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    // icon packs, read off the main thread when the settings open
    val iconPx = with(LocalDensity.current) { 40.dp.roundToPx() }
    val packs by produceState<List<PackChoice>?>(null) {
        value = withContext(Dispatchers.IO) {
            graph.iconPacks.installed().map { info ->
                PackChoice(info, runCatching { graph.iconPacks.iconOf(info.packageName)?.toBitmap(iconPx, iconPx)?.asImageBitmap() }.getOrNull())
            }
        }
    }
    var choosingPack by remember { mutableStateOf(false) }

    // backups: a file the person picks, written and read on IO
    var pending by remember { mutableStateOf<Backup?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    // kept across a rotation or a fold, so the question is still there
    var linking by rememberSaveable { mutableStateOf(false) }
    var sizing by rememberSaveable { mutableStateOf<ScreenClass?>(null) }
    var contactsRefused by remember { mutableStateOf(false) }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        contactsRefused = !granted
        if (granted) update { it.copy(contactSearch = true) }
    }
    var calendarRefused by remember { mutableStateOf(false) }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        calendarRefused = !granted
        if (granted) update { it.copy(glanceCalendar = true) }
    }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val saved = Backups.save(context, graph, uri)
            snackbar.showSnackbar(if (saved) "Backup saved" else "Couldn't save the backup. Try another place.")
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            when (val read = Backups.read(context, uri)) {
                is BackupRead.Ok -> pending = read.backup
                null -> problem = "That file couldn't be opened. Nothing was changed."
                BackupRead.TooLarge -> problem = "That file is too large to be a Valence backup. Nothing was changed."
                BackupRead.NotABackup -> problem = "That file isn't a Valence backup, or it's damaged. Nothing was changed."
                is BackupRead.NewerVersion -> problem = "This backup was made by a newer version of Valence. Update Valence, then try again. Nothing was changed."
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        // a tinted page with each group of settings on a card of its own
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            LargeTopAppBar(
                title = { Text("Home settings") },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val dir = LocalLayoutDirection.current
        LazyColumn(
            Modifier.fillMaxSize(),
            // the side insets too: in landscape a navigation bar or a camera cutout can be at the side
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(dir),
                end = padding.calculateEndPadding(dir),
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item { Section("Theme", first = true) }
            row {
                ChoiceRow(
                    "Colours",
                    listOf(
                        ThemeMode.SYSTEM to "System",
                        ThemeMode.LIGHT to "Light",
                        ThemeMode.DARK to "Dark",
                        ThemeMode.BLACK to "Black",
                    ),
                    look.themeMode,
                ) { mode -> update { it.copy(themeMode = mode) } }
            }
            row {
                ChoiceRow(
                    "Font",
                    listOf(AppFont.DM_SANS to "Valence", AppFont.SYSTEM to "Phone's"),
                    look.appFont,
                ) { font -> update { it.copy(appFont = font) } }
            }
            row { AccentRow(look.accentColor) { c -> update { it.copy(accentColor = c) } } }

            item { Section("Icons") }
            row {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Shape", style = MaterialTheme.typography.bodyLarge)
                    // each choice shows its own shape; one chosen at a time, as radio buttons
                    Row(Modifier.padding(top = 8.dp).fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((shape, name) in listOf(IconShape.SYSTEM to "Phone's", IconShape.CIRCLE to "Circle", IconShape.SQUIRCLE to "Squircle", IconShape.ROUNDED_SQUARE to "Square")) {
                            ShapeChoice(shape, name, selected = look.iconShape == shape, Modifier.weight(1f)) { update { it.copy(iconShape = shape) } }
                        }
                    }
                }
            }
            row {
                val current = packs?.firstOrNull { it.info.packageName == look.iconPack }
                Action(
                    "Icon pack",
                    when {
                        look.iconPack == null -> "None: each app's own icon"
                        current != null -> current.info.label
                        packs == null -> "Loading…"
                        else -> "None: each app's own icon"
                    },
                ) { choosingPack = true }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                row {
                    Toggle("Themed icons", "Icons in the wallpaper's colours, for apps that offer it", look.themedIcons) { v -> update { it.copy(themedIcons = v) } }
                }
            }
            row { Toggle("Labels on the home screen", null, look.showLabels) { v -> update { it.copy(showLabels = v) } } }
            row { Toggle("Labels in the dock", null, look.dockLabels) { v -> update { it.copy(dockLabels = v) } } }
            row { Toggle("Labels in the app drawer", null, look.drawerLabels) { v -> update { it.copy(drawerLabels = v) } } }
            row { Toggle("Two-line labels", "A long name wraps to a second line instead of being cut off.", look.twoLineLabels) { v -> update { it.copy(twoLineLabels = v) } } }
            row {
                var label by remember(look.labelSizePercent) { mutableFloatStateOf(look.labelSizePercent.toFloat()) }
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Label size: ${label.toInt()}%", style = MaterialTheme.typography.bodyLarge)
                    Slider(
                        value = label, onValueChange = { label = it }, valueRange = 80f..120f, steps = 7,
                        onValueChangeFinished = { update { it.copy(labelSizePercent = label.toInt()) } },
                    )
                }
            }
            row {
                var size by remember(look.iconSizePercent) { mutableFloatStateOf(look.iconSizePercent.toFloat()) }
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Icon size: ${size.toInt()}%", style = MaterialTheme.typography.bodyLarge)
                    Slider(
                        value = size, onValueChange = { size = it }, valueRange = 80f..120f, steps = 7,
                        onValueChangeFinished = { update { it.copy(iconSizePercent = size.toInt()) } },
                    )
                }
            }

            item { Section("Layout") }
            row {
                Toggle(
                    "Same layout on both screens",
                    "Folded and unfolded follow each other: what you change on one appears on the other. Off, each screen has its own.",
                    doc.linked,
                ) { v ->
                    when {
                        !v -> graph.home.edit { d -> graph.home.edits.setLinked(d, false) }
                        // linking makes one screen follow the other: say first what the other would lose, and let the user choose
                        onlyOn(doc, ScreenClass.COVER) + onlyOn(doc, ScreenClass.INNER) == 0 ->
                            graph.home.edit { d -> graph.home.edits.setLinked(d, true, source = ScreenClass.COVER) }
                        else -> linking = true
                    }
                }
            }

            for (screen in listOf(ScreenClass.COVER, ScreenClass.INNER)) {
                row {
                    val layout = doc.screen(screen)
                    Action(
                        if (screen == ScreenClass.COVER) "Grid when folded" else "Grid when unfolded",
                        "${layout.grid.columns} × ${layout.grid.rows}, ${layout.dockSlots} in the dock",
                    ) { sizing = screen }
                }
            }
            row {
                Toggle(
                    "Lock home screen",
                    "Nothing on the home screens can be moved, removed, resized or added by accident. Apps, folders and widgets still open.",
                    look.lockLayout,
                ) { v -> update { it.copy(lockLayout = v) } }
            }
            row {
                Toggle("Wallpaper scrolls with pages", "The wallpaper moves a little as you swipe between home pages.", look.wallpaperScroll) { v ->
                    update { it.copy(wallpaperScroll = v) }
                }
            }
            row {
                Column {
                    Toggle("Infinite scroll", "Swiping past the last home page wraps around to the first, and back.", look.infiniteScroll) { v ->
                        update { it.copy(infiniteScroll = v) }
                    }
                    if (look.infiniteScroll) Note("Needs at least two pages, and is off while the page left of home is on. With it on, drag an app to the edge to wrap; make a new page with it turned off.")
                }
            }
            row {
                Column {
                    Toggle("Search bar", "The search bar on the home screen. Off, the drawer still has its own search.", look.searchBar) { v ->
                        update { it.copy(searchBar = v) }
                    }
                    if (look.searchBar) {
                        ChoiceRow(
                            "Style",
                            listOf(
                                SearchBarStyle.PILL to "Pill",
                                SearchBarStyle.RECTANGLE to "Rectangle",
                                SearchBarStyle.OUTLINE to "Outline",
                            ),
                            look.searchStyle,
                        ) { s -> update { it.copy(searchStyle = s) } }
                    }
                }
            }
            row {
                Toggle("Hide the status bar", "Give the home screen the whole screen. A swipe down still slides the status bar back.", look.hideStatusBar) { v ->
                    update { it.copy(hideStatusBar = v) }
                }
            }
            row {
                Column {
                    Toggle("Dock background", "A rounded panel behind the dock.", look.dockBackground) { v ->
                        update { it.copy(dockBackground = v) }
                    }
                    if (look.dockBackground) {
                        var dock by remember(look.dockOpacity) { mutableFloatStateOf(look.dockOpacity.toFloat()) }
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Text("Dock opacity: ${dock.toInt()}%", style = MaterialTheme.typography.bodyLarge)
                            Slider(
                                value = dock, onValueChange = { dock = it }, valueRange = 0f..100f, steps = 9,
                                onValueChangeFinished = { update { it.copy(dockOpacity = dock.toInt()) } },
                            )
                        }
                    }
                }
            }
            row {
                Toggle(
                    "Predicted apps in the dock",
                    "Empty dock slots show the apps you open most, the way a Pixel does. Counted on this phone only; nothing leaves it.",
                    look.dockPredictions,
                ) { v -> update { it.copy(dockPredictions = v) } }
            }
            row {
                Toggle(
                    "Add new apps to home screen",
                    "An app you install gets an icon on the home screen, after the first page when there are more. Not while the home screen is locked, nor when many arrive at once.",
                    look.addNewApps,
                ) { v -> update { it.copy(addNewApps = v) } }
            }

            item { Section("App drawer") }
            row {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Order", style = MaterialTheme.typography.bodyLarge)
                    Column(Modifier.selectableGroup()) {
                        DrawerSortRow("A to Z", look.drawerSort == DrawerSort.AZ) { update { it.copy(drawerSort = DrawerSort.AZ) } }
                        DrawerSortRow("Most used", look.drawerSort == DrawerSort.MOST_USED) { update { it.copy(drawerSort = DrawerSort.MOST_USED) } }
                        DrawerSortRow("Newest first", look.drawerSort == DrawerSort.NEWEST) { update { it.copy(drawerSort = DrawerSort.NEWEST) } }
                        DrawerSortRow("By category", look.drawerSort == DrawerSort.BY_CATEGORY) { update { it.copy(drawerSort = DrawerSort.BY_CATEGORY) } }
                    }
                    if (look.drawerSort == DrawerSort.MOST_USED) Note("Counted on this phone only, and only while suggested apps are on.")
                    if (look.drawerSort == DrawerSort.BY_CATEGORY) Note("Grouped by the category each app gives itself; apps that give none fall under “Other”.")
                }
            }
            row {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    DrawerColumnsRow(look.drawerColumns) { next -> update { it.copy(drawerColumns = next) } }
                    if (look.drawerColumns == 0) Note("Auto fits more columns on a wide or unfolded screen, fewer when folded.")
                }
            }
            row {
                var opacity by remember(look.drawerOpacity) { mutableFloatStateOf(look.drawerOpacity.toFloat()) }
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Background opacity: ${opacity.toInt()}%", style = MaterialTheme.typography.bodyLarge)
                    Slider(
                        value = opacity, onValueChange = { opacity = it }, valueRange = MIN_DRAWER_OPACITY.toFloat()..100f, steps = 5,
                        onValueChangeFinished = { update { it.copy(drawerOpacity = opacity.toInt()) } },
                    )
                }
            }
            row {
                Toggle("Suggested apps", "A row of the apps you open most, counted on this phone only. Off, the count is forgotten.", look.suggestions) { v ->
                    update { it.copy(suggestions = v) }
                }
            }
            row {
                // contacts access can be given or taken back in App info while Settings is open: read again on return
                var contactsAllowed by remember { mutableStateOf(io.github.namanwtf.valence.search.Contacts.allowed(context)) }
                LifecycleResumeEffect(Unit) {
                    contactsAllowed = io.github.namanwtf.valence.search.Contacts.allowed(context)
                    if (contactsAllowed) contactsRefused = false
                    onPauseOrDispose { }
                }
                Column {
                    Toggle(
                        "Contacts in search",
                        "Drawer search also finds people in your contacts. Valence asks for contacts access when you turn this on; names stay on this phone.",
                        look.contactSearch && contactsAllowed,
                    ) { v ->
                        if (!v) update { it.copy(contactSearch = false) }
                        else if (io.github.namanwtf.valence.search.Contacts.allowed(context)) {
                            contactsAllowed = true
                            contactsRefused = false
                            update { it.copy(contactSearch = true) }
                        } else askContacts.launch(android.Manifest.permission.READ_CONTACTS)
                    }
                    if (contactsRefused) Note("Contacts access was not given, so no people are found. You can allow it in Valence's App info.")
                }
            }
            row {
                Toggle("Search your memories", "Drawer search also looks in Engram, when it lets Valence. Nothing is sent anywhere else.", look.memorySearch) { v ->
                    update { it.copy(memorySearch = v) }
                }
            }

            item { Section("Folders") }
            row {
                ChoiceRow(
                    "Preview",
                    listOf(FolderPreview.GRID to "Grid", FolderPreview.STACK to "Stack"),
                    look.folderPreview,
                ) { p -> update { it.copy(folderPreview = p) } }
            }
            row {
                ChoiceRow(
                    "Background",
                    listOf(
                        FolderTint.THEME to "Theme",
                        FolderTint.PRIMARY to "Primary",
                        FolderTint.SECONDARY to "Second",
                        FolderTint.TERTIARY to "Third",
                    ),
                    look.folderTint,
                ) { t -> update { it.copy(folderTint = t) } }
            }
            row {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    FolderColumnsRow(look.folderColumns) { next -> update { it.copy(folderColumns = next) } }
                    if (look.folderColumns == 0) Note("Auto shows four columns unfolded, three folded.")
                }
            }
            row {
                var opacity by remember(look.folderOpacity) { mutableFloatStateOf(look.folderOpacity.toFloat()) }
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Background opacity: ${opacity.toInt()}%", style = MaterialTheme.typography.bodyLarge)
                    Slider(
                        value = opacity, onValueChange = { opacity = it }, valueRange = MIN_FOLDER_OPACITY.toFloat()..100f, steps = 4,
                        onValueChangeFinished = { update { it.copy(folderOpacity = opacity.toInt()) } },
                    )
                }
            }

            item { Section("Notifications") }
            row {
                val context = LocalContext.current
                var on by remember { mutableStateOf(Dots.isOn(context)) }
                var allowed by remember { mutableStateOf(Dots.isAllowed(context)) }
                // Android 13 and newer may restrict notification access for an app installed from a file, also after it
                // was later updated from elsewhere, and no public API tells whether it does now: the steps are always shown
                val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                LifecycleResumeEffect(Unit) {
                    on = Dots.isOn(context)
                    allowed = Dots.isAllowed(context)
                    onPauseOrDispose { }
                }
                Column {
                    Toggle(
                        "Notification dots",
                        when {
                            // turning dots off does not take back Android's permission: say so, and where to remove it
                            !on && allowed -> "Off, and Valence hears of no notifications. Access stays allowed in Android until you remove it there."
                            !on -> "A dot on apps with new notifications. You allow it once in Android; Valence only learns which app, never what a notification says."
                            allowed -> "On. Valence keeps only which apps have notifications, in memory."
                            else -> "Not allowed in Android yet, so no dots show."
                        },
                        on,
                    ) { v ->
                        Dots.setOn(context, v)
                        on = v
                        if (v && !Dots.isAllowed(context)) openDotsSettings(context)
                    }
                    if (on && !allowed) {
                        Action("Allow in Android", "Opens Android's page for Valence's notification access") { openDotsSettings(context) }
                        if (restricted) {
                            Note(
                                "If Android says this setting is restricted (Valence was installed from a file), open Valence's " +
                                    "App info, tap ⋮, choose Allow restricted settings and try again.",
                            )
                        }
                    }
                    if (!on && allowed) Action("Remove access in Android", "Opens Android's page for Valence's notification access") { openDotsSettings(context) }
                    if (on && allowed) {
                        Toggle("Show the count", "The dot shows how many notifications the app has, as a small number.", look.dotCount) { v -> update { it.copy(dotCount = v) } }
                        Toggle("Use the app's colour", "The dot takes the colour the app set on its notification, instead of the theme's accent.", look.dotColor) { v -> update { it.copy(dotColor = v) } }
                        Toggle(
                            "Show previews in the menu",
                            "An app's long-press menu shows its notifications' title and text. Kept only in memory, never saved or sent anywhere.",
                            look.notifPreviews,
                        ) { v ->
                            Dots.setPreviewsOn(v)
                            update { it.copy(notifPreviews = v) }
                        }
                    }
                }
            }

            item { Section("Gestures") }
            row {
                Column {
                    for (g in io.github.namanwtf.valence.core.Gesture.entries) {
                        GestureRow(g, look.action(g), apps) { a -> update { it.copy(gestures = it.gestures + (g to a)) } }
                    }
                    if (look.gesturesNeedService) {
                        var ok by remember { mutableStateOf(io.github.namanwtf.valence.lock.ScreenLock.isAllowed(context)) }
                        LifecycleResumeEffect(Unit) { ok = io.github.namanwtf.valence.lock.ScreenLock.isAllowed(context); onPauseOrDispose { } }
                        if (!ok) {
                            Note(
                                "Lock the phone, recent apps, screenshot and the power menu need Valence's accessibility service. " +
                                    "Android asks you to allow it once; Valence's service only does those four things and reads nothing on screen.",
                            )
                            Action("Allow in Android", "Opens Android's accessibility settings: choose Valence, then turn it on") { openLockSettings(context) }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                Note(
                                    "If Android says this setting is restricted (Valence was installed from a file), open Valence's " +
                                        "App info, tap ⋮, choose Allow restricted settings and try again.",
                                )
                            }
                        }
                    }
                }
            }
            item { Section("At a Glance") }
            row {
                Note("The date, your next alarm and the battery while charging, at the top of the home screen and the Now page. Read only while you look at them.")
            }
            row {
                Column {
                    Toggle(
                        "Next calendar event",
                        "Shows the event under way or coming up next. Asks for calendar access; the calendar is read on this phone only.",
                        look.glanceCalendar && calendarAllowed(context),
                    ) { v ->
                        if (!v) update { it.copy(glanceCalendar = false) }
                        else if (calendarAllowed(context)) {
                            calendarRefused = false
                            update { it.copy(glanceCalendar = true) }
                        }
                        else askCalendar.launch(android.Manifest.permission.READ_CALENDAR)
                    }
                    if (calendarRefused) Note("Calendar access was not given, so no event is shown. You can allow it in Valence's App info.")
                }
            }

            item { Section("Now") }
            row {
                Toggle(
                    "Now page",
                    "A page left of home with what needs you and the things you saved, like a Discover feed. It needs Engram, the Cosmos memory app; Valence reads none of your messages for it.",
                    look.nowPage,
                ) { v -> update { it.copy(nowPage = v) } }
            }
            if (BuildConfig.BUILD_TYPE != "release") {
                row { Toggle("Sample cards and memories (test build)", "Shows made-up cards and memories, to try the Now page without Engram", look.demoCards) { v -> update { it.copy(demoCards = v) } } }
            }

            val hidden = apps.filter { it.key.toString() in look.hiddenApps }
            item { Section("Hidden apps") }
            if (hidden.isEmpty()) {
                row { Note("None. Long-press an app in the drawer to hide it.") }
            } else {
                rows(hidden, key = { it.key.toString() }) { app ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(app.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = { update { it.copy(hiddenApps = it.hiddenApps - app.key.toString()) } }) { Text("Show") }
                    }
                }
            }

            item { Section("Backup") }
            row {
                Action("Save a backup", "Your home screen, hidden apps and these settings, in a file you choose") {
                    createBackup.launch(Backups.defaultName())
                }
            }
            row {
                Action("Restore", "Bring back a home screen and settings from a backup file") {
                    openBackup.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                }
            }
            row { Note("Backups are made only when you ask, and go only where you put them. Valence never backs up to the cloud.") }

            item { Section("This phone") }
            row {
                val facts by PhoneCheck.facts.collectAsStateWithLifecycle()
                val f = facts
                if (f == null) Note("Open the home screen once, then come back: the check reads what the home screen sees.")
                else CompatLines(Compat.report(f), Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            row {
                Action(
                    "Copy diagnostics",
                    "A snapshot of what this phone reports about the home-app role and Cosmos providers. Nothing leaves the phone until you paste it somewhere.",
                ) {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { io.github.namanwtf.valence.diag.Diagnostics.report(context) }
                        val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                        clip?.setPrimaryClip(android.content.ClipData.newPlainText("Valence diagnostics", text))
                        snackbar.showSnackbar("Diagnostics copied to the clipboard")
                    }
                }
            }

            item { Section("Privacy") }
            row {
                Note(
                    "Valence has no internet permission: nothing it knows can leave the phone. It shows no ads, has no analytics and " +
                        "no crash reporting, and does no work while you are not looking at it, except keeping notification dots up to date " +
                        "when you turn them on. Double-tap to lock, when on, can only lock the screen. Version ${BuildConfig.VERSION_NAME}.",
                )
            }
            item { CardEnd() }
        }
    }

    if (choosingPack) {
        IconPackDialog(packs, look.iconPack, onDismiss = { choosingPack = false }) { chosen ->
            choosingPack = false
            if (chosen != look.iconPack) {
                update { it.copy(iconPack = chosen) }
                graph.icons.clear()
            }
        }
    }

    pending?.let { backup ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Restore this backup?") },
            text = {
                val made = backup.created?.let(::readableDay)?.let { " from $it" }.orEmpty()
                Text(
                    "Your home screen, hidden apps, and icon, label and gesture settings will be replaced with the ones in this " +
                        "backup$made. Apps from the backup that aren't on this phone keep their place and appear once you install them.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        Backups.restore(graph, backup)
                        snackbar.showSnackbar("Backup restored")
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }

    sizing?.let { screen ->
        GridDialog(
            screen,
            doc.screen(screen).grid,
            doc.screen(screen).dockSlots,
            onDismiss = { sizing = null },
        ) { grid, dock ->
            sizing = null
            // Apply with nothing changed leaves both screens as they are (a resize also re-packs a linked screen)
            val now = doc.screen(screen)
            if (grid != now.grid || dock != now.dockSlots) graph.home.edit { d -> graph.home.edits.resizeGrid(d, screen, grid, dock) }
        }
    }

    if (linking) {
        val coverOnly = onlyOn(doc, ScreenClass.COVER)
        val innerOnly = onlyOn(doc, ScreenClass.INNER)
        AlertDialog(
            onDismissRequest = { linking = false },
            title = { Text("Use one layout on both screens?") },
            text = {
                Text(
                    "The two screens will show the same layout from now on. Choose the one to keep. " +
                        "Keeping the folded layout takes ${items(innerOnly)} off the unfolded screen; keeping the unfolded one takes " +
                        "${items(coverOnly)} off the folded screen. Apps stay installed and stay in the drawer.",
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        linking = false
                        graph.home.edit { d -> graph.home.edits.setLinked(d, true, source = ScreenClass.COVER) }
                    }) { Text("Keep the folded layout") }
                    TextButton(onClick = {
                        linking = false
                        graph.home.edit { d -> graph.home.edits.setLinked(d, true, source = ScreenClass.INNER) }
                    }) { Text("Keep the unfolded layout") }
                    TextButton(onClick = { linking = false }) { Text("Cancel") }
                }
            },
        )
    }

    problem?.let { message ->
        AlertDialog(
            onDismissRequest = { problem = null },
            title = { Text("Couldn't restore") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { problem = null }) { Text("OK") } },
        )
    }
}

/** An installed icon pack with its icon, for the picker. */
private class PackChoice(val info: IconPackInfo, val icon: ImageBitmap?)

/** Android's page for Valence's lock service, else the list of every accessibility service. */
private fun openLockSettings(context: android.content.Context) {
    val exact = io.github.namanwtf.valence.lock.ScreenLock.allowIntent(context)
    val general = android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
    for (intent in listOf(exact, general)) {
        try {
            context.startActivity(intent)
            return
        } catch (_: android.content.ActivityNotFoundException) {
        }
    }
}

/** Android's page for Valence's notification access: the one for its listener, else the list of every app with access. */
private fun openDotsSettings(context: android.content.Context) {
    val exact = Dots.allowIntent(context)
    val general = android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    for (intent in listOf(exact, general)) {
        try {
            context.startActivity(intent)
            return
        } catch (_: android.content.ActivityNotFoundException) {
        }
    }
}

/** "12 Dec 2026" for a backup's "2026-12-12", in the phone's language; null when it is not a date. */
private fun readableDay(iso: String): String? = runCatching {
    val day = LocalDate.parse(iso)
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant()))
}.getOrNull()

@Composable
private fun IconPackDialog(packs: List<PackChoice>?, selected: String?, onDismiss: () -> Unit, onChoose: (String?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Icon pack") },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                PackRow("None", null, selected == null || packs?.none { it.info.packageName == selected } == true) { onChoose(null) }
                when {
                    packs == null -> DialogNote("Looking for icon packs…")
                    packs.isEmpty() -> DialogNote("No icon packs on this phone yet. Packs made for Nova, ADW or Apex show up here once installed.")
                    else -> for (p in packs) PackRow(p.info.label, p.icon, p.info.packageName == selected) { onChoose(p.info.packageName) }
                }
                if (!packs.isNullOrEmpty()) {
                    DialogNote("Apps a pack has no icon for get the pack's background, or keep their own icon.")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Columns, rows and dock places for one screen; shrinking moves what no longer fits to the next free place. */
@Composable
private fun GridDialog(
    screen: ScreenClass,
    grid: io.github.namanwtf.valence.core.Grid,
    dock: Int,
    onDismiss: () -> Unit,
    onApply: (io.github.namanwtf.valence.core.Grid, Int) -> Unit,
) {
    var columns by rememberSaveable { mutableIntStateOf(grid.columns) }
    var rows by rememberSaveable { mutableIntStateOf(grid.rows) }
    var slots by rememberSaveable { mutableIntStateOf(dock) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (screen == ScreenClass.COVER) "Grid when folded" else "Grid when unfolded") },
        text = {
            Column {
                Stepper("Columns", columns, GRID_COLUMNS) { columns = it }
                Stepper("Rows", rows, GRID_ROWS) { rows = it }
                Stepper("Places in the dock", slots, DOCK_PLACES) { slots = it }
                DialogNote("What no longer fits moves to the next free place, on a new page if need be. Nothing is removed.")
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(io.github.namanwtf.valence.core.Grid(columns, rows), slots) }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { onChange(value - 1) }, enabled = value > range.first, modifier = Modifier.semantics { contentDescription = "$label: $value. One less" }) { Text("−") }
        Text(value.toString(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TextButton(onClick = { onChange(value + 1) }, enabled = value < range.last, modifier = Modifier.semantics { contentDescription = "$label: $value. One more" }) { Text("+") }
    }
}

private val GRID_COLUMNS = 3..7
private val GRID_ROWS = 3..9
private val DOCK_PLACES = 0..7

@Composable
private fun DialogNote(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
private fun PackRow(label: String, icon: ImageBitmap?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.size(12.dp))
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(40.dp))
            Spacer(Modifier.size(12.dp))
        } else if (label != "None") {
            Spacer(Modifier.size(52.dp))
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

/** Drawer columns: "Auto" (0), then the fixed counts [DRAWER_COLUMNS]. − steps down to Auto, + steps up from it. */
@Composable
private fun DrawerColumnsRow(value: Int, onChange: (Int) -> Unit) {
    val shown = if (value in DRAWER_COLUMNS) value.toString() else "Auto"
    val canLess = value in DRAWER_COLUMNS // 3 → 0 (Auto) is the floor
    val canMore = value != DRAWER_COLUMNS.last // Auto (0) → first, up to the last
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Columns", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { onChange(if (value == DRAWER_COLUMNS.first) 0 else value - 1) }, enabled = canLess, modifier = Modifier.semantics { contentDescription = "Drawer columns: $shown. Fewer" }) { Text("−") }
        Text(shown, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TextButton(onClick = { onChange(if (value in DRAWER_COLUMNS) value + 1 else DRAWER_COLUMNS.first) }, enabled = canMore, modifier = Modifier.semantics { contentDescription = "Drawer columns: $shown. More" }) { Text("+") }
    }
}

@Composable
private fun FolderColumnsRow(value: Int, onChange: (Int) -> Unit) {
    val shown = if (value in FOLDER_COLUMNS) value.toString() else "Auto"
    val canLess = value in FOLDER_COLUMNS // first → 0 (Auto) is the floor
    val canMore = value != FOLDER_COLUMNS.last
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Columns", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { onChange(if (value == FOLDER_COLUMNS.first) 0 else value - 1) }, enabled = canLess, modifier = Modifier.semantics { contentDescription = "Folder columns: $shown. Fewer" }) { Text("−") }
        Text(shown, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TextButton(onClick = { onChange(if (value in FOLDER_COLUMNS) value + 1 else FOLDER_COLUMNS.first) }, enabled = canMore, modifier = Modifier.semantics { contentDescription = "Folder columns: $shown. More" }) { Text("+") }
    }
}

@Composable
private fun DrawerSortRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Action(title: String, summary: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * A group's title, at the top of its card; it also closes the card before it (all but the [first]). The list's rows sit
 * between them ([row]), and [CardEnd] closes the last card.
 */
@Composable
private fun Section(title: String, first: Boolean = false) {
    Column {
        if (!first) CardEnd()
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier
                .padding(horizontal = CARD_MARGIN)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = CARD_CORNER, topEnd = CARD_CORNER))
                .background(cardColor())
                .padding(start = 20.dp, top = 20.dp, bottom = 4.dp)
                .semantics { heading() },
        )
    }
}

/** One icon shape to choose: the shape itself, filled, over its name. */
@Composable
private fun ShapeChoice(shape: IconShape, name: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val outline = remember(shape) {
        androidx.compose.foundation.shape.GenericShape { s, _ ->
            addPath(io.github.namanwtf.valence.data.IconRenderer.shapePath(shape, s.minDimension).asComposePath())
        }
    }
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) scheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(40.dp).clip(outline).background(if (selected) scheme.primary else scheme.outline))
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            maxLines = 1,
            // with very large text on a narrow cover screen, a name ends in an ellipsis rather than mid-letter
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
        )
    }
}

/** A text pill in a one-of-several choice row, chosen like a radio button. */
@Composable
private fun PillChoice(name: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) scheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

/** A labelled row of text pills for a small enum choice. */
@Composable
private fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, current: T, onChoose: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.padding(top = 8.dp).fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((value, name) in options) {
                PillChoice(name, selected = current == value, Modifier.weight(1f)) { onChoose(value) }
            }
        }
    }
}

/**
 * The accent colour picker: a "From wallpaper" swatch (the null choice, drawn in the wallpaper's own primary) then the
 * preset hues. The chosen one wears a ring; each is a radio button for TalkBack, named by its colour.
 */
@Composable
private fun AccentRow(current: Int?, onChoose: (Int?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text("Accent", style = MaterialTheme.typography.bodyLarge)
        FlowRow(
            Modifier.padding(top = 10.dp).fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Swatch("From wallpaper", scheme.primary, selected = current == null) { onChoose(null) }
            for ((name, argb) in ACCENT_PRESETS) {
                Swatch(name, Color(argb), selected = current == argb) { onChoose(argb) }
            }
        }
    }
}

/** One accent swatch: a filled circle, ringed when selected. */
@Composable
private fun Swatch(name: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        // the selected swatch gets an outer ring (a gap, then the theme outline) so it reads on any colour
        if (selected) Box(Modifier.size(48.dp).clip(CircleShape).border(2.dp, scheme.primary, CircleShape))
        Box(Modifier.size(34.dp).clip(CircleShape).background(color).border(1.dp, scheme.outlineVariant, CircleShape))
    }
}

/** The rounded foot of a card. */
@Composable
private fun CardEnd() {
    Box(
        Modifier
            .padding(horizontal = CARD_MARGIN)
            .fillMaxWidth()
            .height(CARD_CORNER)
            .clip(RoundedCornerShape(bottomStart = CARD_CORNER, bottomEnd = CARD_CORNER))
            .background(cardColor()),
    )
}

/** One row of a card: its content on the card's colour, the ripple of a tap kept inside the card. */
@Composable
private fun CardRow(content: @Composable () -> Unit) {
    Box(Modifier.padding(horizontal = CARD_MARGIN).fillMaxWidth().background(cardColor())) { content() }
}

private fun LazyListScope.row(content: @Composable () -> Unit) = item { CardRow(content) }

private fun <T : Any> LazyListScope.rows(list: List<T>, key: (T) -> Any, content: @Composable (T) -> Unit) =
    items(list, key = key) { CardRow { content(it) } }

@Composable
private fun cardColor() = MaterialTheme.colorScheme.surfaceBright

private val CARD_MARGIN = 16.dp
private val CARD_CORNER = 24.dp

@Composable
private fun Note(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}

/** How many items [screen] shows (on its pages and in its dock) that the other screen class does not. */
private fun onlyOn(doc: io.github.namanwtf.valence.core.HomeDoc, screen: ScreenClass): Int {
    val other = if (screen == ScreenClass.COVER) ScreenClass.INNER else ScreenClass.COVER
    val theirs = doc.screen(other).itemIds().toSet()
    return doc.screen(screen).itemIds().count { it !in theirs }
}

private fun items(n: Int) = if (n == 1) "1 item" else "$n items"

@Composable
private fun Toggle(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        // one control for TalkBack and Switch Access: the row is the switch
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The name of a gesture, as its row shows it. */
private fun gestureName(g: io.github.namanwtf.valence.core.Gesture): String = when (g) {
    io.github.namanwtf.valence.core.Gesture.DOUBLE_TAP -> "Double-tap"
    io.github.namanwtf.valence.core.Gesture.SWIPE_UP -> "Swipe up"
    io.github.namanwtf.valence.core.Gesture.SWIPE_DOWN -> "Swipe down"
    io.github.namanwtf.valence.core.Gesture.HOME_BUTTON -> "Home button"
}

/** One gesture and what it does, opening a chooser when tapped (D37). */
@Composable
private fun GestureRow(
    g: io.github.namanwtf.valence.core.Gesture,
    action: io.github.namanwtf.valence.core.GestureAction,
    apps: List<io.github.namanwtf.valence.data.AppInfo>,
    onChoose: (io.github.namanwtf.valence.core.GestureAction) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    val current = action.label { key -> apps.firstOrNull { it.key.toString() == key }?.label }
    Row(
        Modifier.fillMaxWidth().clickable { choosing = true }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(gestureName(g), style = MaterialTheme.typography.bodyLarge)
            Text(current, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (choosing) GestureChooser(gestureName(g), action, apps, onDismiss = { choosing = false }) { a -> onChoose(a); choosing = false }
}

private val GESTURE_KINDS = listOf(
    io.github.namanwtf.valence.core.GestureAction.Kind.NOTHING,
    io.github.namanwtf.valence.core.GestureAction.Kind.DRAWER,
    io.github.namanwtf.valence.core.GestureAction.Kind.SEARCH,
    io.github.namanwtf.valence.core.GestureAction.Kind.NOTIFICATIONS,
    io.github.namanwtf.valence.core.GestureAction.Kind.QUICK_SETTINGS,
    io.github.namanwtf.valence.core.GestureAction.Kind.NOW,
    io.github.namanwtf.valence.core.GestureAction.Kind.LOCK,
    io.github.namanwtf.valence.core.GestureAction.Kind.RECENTS,
    io.github.namanwtf.valence.core.GestureAction.Kind.SCREENSHOT,
    io.github.namanwtf.valence.core.GestureAction.Kind.POWER_MENU,
    io.github.namanwtf.valence.core.GestureAction.Kind.APP,
)

/** Pick what a gesture does: one of the actions, or an app (which then opens an app picker). */
@Composable
private fun GestureChooser(
    title: String,
    action: io.github.namanwtf.valence.core.GestureAction,
    apps: List<io.github.namanwtf.valence.data.AppInfo>,
    onDismiss: () -> Unit,
    onChoose: (io.github.namanwtf.valence.core.GestureAction) -> Unit,
) {
    var pickingApp by remember { mutableStateOf(false) }
    if (pickingApp) {
        GestureAppPicker(apps, onDismiss = onDismiss) { app -> onChoose(io.github.namanwtf.valence.core.GestureAction.app(app.key.toString())) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                for (kind in GESTURE_KINDS) {
                    val isApp = kind == io.github.namanwtf.valence.core.GestureAction.Kind.APP
                    val selected = action.kind == kind
                    val label = if (isApp) "An app…" else io.github.namanwtf.valence.core.GestureAction(kind).label { null }
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = selected, role = Role.RadioButton) {
                                if (isApp) pickingApp = true else onChoose(io.github.namanwtf.valence.core.GestureAction(kind))
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
    )
}

/** Pick an app for a gesture, with a search box. */
@Composable
private fun GestureAppPicker(
    apps: List<io.github.namanwtf.valence.data.AppInfo>,
    onDismiss: () -> Unit,
    onChoose: (io.github.namanwtf.valence.data.AppInfo) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, apps) {
        val q = query.trim()
        (if (q.isEmpty()) apps else apps.filter { it.label.contains(q, ignoreCase = true) }).sortedBy { it.label.lowercase() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose an app") },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Search apps") }, modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.key.toString() }) { app ->
                        Text(
                            app.label,
                            Modifier.fillMaxWidth().clickable { onChoose(app) }.padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
    )
}
