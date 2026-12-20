package io.github.namanwtf.valence.ui

import androidx.compose.runtime.SideEffect

import androidx.compose.animation.core.animateFloat

import androidx.compose.animation.core.rememberTransition

import androidx.compose.animation.core.MutableTransitionState

import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.namanwtf.valence.core.Fold
import io.github.namanwtf.valence.core.FoldPolicy
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.core.compat.Compat
import io.github.namanwtf.valence.home.Drops
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.PhoneCheck
import kotlinx.coroutines.launch

/**
 * The whole home screen: pages and dock underneath, the drawer sliding over them, an open folder on top. The screen class
 * (cover or inner) follows the window's smallest width, so a fold or unfold only lays the same state out again.
 */
@Composable
fun HomeRoot(vm: HomeViewModel, fold: Fold?, isDefaultHome: Boolean, onMakeDefault: () -> Unit) {
    val doc by vm.doc.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val apps by vm.catalog.apps.collectAsStateWithLifecycle()
    val drawerApps by vm.drawerApps.collectAsStateWithLifecycle()
    val look by vm.prefs.look.collectAsStateWithLifecycle()

    val config = LocalConfiguration.current
    val screen = FoldPolicy.screenClass(config.smallestScreenWidthDp)
    LaunchedEffect(screen) { vm.setScreen(screen) }

    val pausedUsers by vm.pausedWorkUsers.collectAsStateWithLifecycle()
    val icons = rememberIconEnv(vm.icons, look, pausedUsers)
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val drawerGrid = rememberLazyGridState()
    val progress = remember { Animatable(if (ui.drawerOpen) 1f else 0f) }
    val drag = remember { DragState() }
    // an app was just carried out of the drawer: the drawer stays hidden until it is closed, so it does not flash back
    var carriedOut by remember { mutableStateOf(false) }
    // edit mode: an icon picked up from the home screen, the dock or the drawer, and where it is let go
    // the view to give haptic feedback through when an icon is let go (the drop is decided outside composition)
    val dropView by androidx.compose.runtime.rememberUpdatedState(androidx.compose.ui.platform.LocalView.current)
    val pick = remember(vm) {
        DragController { what, where ->
            val from = when (what) {
                is DragSource.HomeItem -> Drops.What.Item(what.itemId)
                is DragSource.DrawerApp -> Drops.What.NewApp(what.app.key)
                is DragSource.FolderApp -> Drops.What.FromFolder(what.folderId, what.app.key)
            }
            val to = when (where) {
                is Hover.OnPage -> Drops.Where.OnCell(where.cell)
                is Hover.OnDock -> Drops.Where.OnDock(where.slot)
                Hover.OnRemove -> Drops.Where.Remove
                null -> null
            }
            if (to != null) vm.drop(from, to) else android.util.Log.d("ValenceUi", "drop on nothing")
            // a light tap as it lands; a firmer one as it is removed
            if (to != null) dropView.performHapticFeedback(
                if (to == Drops.Where.Remove) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.GESTURE_END,
            )
            // an app from the drawer: the drawer stays out of sight, closed
            if (what is DragSource.DrawerApp) {
                carriedOut = true
                vm.closeDrawer()
                scope.launch {
                    // in a finally: a snap cancelled by another animation must not leave the drawer hidden yet taking touches
                    try {
                        progress.snapTo(0f)
                    } finally {
                        carriedOut = false
                    }
                }
            }
        }
    }
    // the items there as an app is let go, so only the icon it becomes glides in (see Landing)
    SideEffect { pick.itemIds = { doc.items.keys.toSet() } }
    val byKey = remember(apps) { apps.associateBy { it.key } }

    // the drawer's place follows the state; a drag moves it directly and the state follows when the finger lifts
    LaunchedEffect(ui.drawerOpen) {
        val target = if (ui.drawerOpen) 1f else 0f
        if (!ui.drawerOpen) keyboard?.hide()
        if (progress.value != target) progress.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.9f))
        if (!ui.drawerOpen) drawerGrid.scrollToItem(0)
    }

    // an app carried out of the drawer: the keyboard goes with the drawer, out of the way of the home screen
    LaunchedEffect(pick.fromDrawer) { if (pick.fromDrawer) keyboard?.hide() }
    // a fold or unfold, or the home screen going away, ends a drag where it began: its targets belong to the screen that was
    LaunchedEffect(screen) { pick.cancel() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { pick.cancel() }
    val hideDrawer = pick.fromDrawer || carriedOut

    BackHandler(enabled = true) { vm.onBack() }
    // predictive back: the drawer follows the back swipe down a little, and closes when it is let go (or comes back up
    // when the swipe is given up). Registered after the plain handler, so it is asked first while it is on.
    // while it is pulled, the bars stay the drawer's: they change once, as it closes, not back and forth with the finger
    var backPulling by remember { mutableStateOf(false) }
    // which swipe this is: only the last one's way back clears backPulling, not one a new swipe has cut short
    val backSwipes = remember { intArrayOf(0) }
    PredictiveBackHandler(enabled = ui.drawerOpen && ui.openFolder == null && ui.resizing == null && ui.widgetPick == null && !pick.active) { swipe ->
        val mine = ++backSwipes[0]
        try {
            backPulling = true
            swipe.collect { e -> progress.snapTo(1f - BACK_PULL * e.progress) }
            backPulling = false
            vm.onBack()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            // given up: the swipe's own job is already cancelled, so the way back up runs on the screen's scope; the bars
            // stay the drawer's until it is back (and the drawer stays closed if something else closed it meanwhile)
            scope.launch {
                try {
                    if (vm.ui.value.drawerOpen) progress.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.9f))
                } finally {
                    if (backSwipes[0] == mine) backPulling = false
                }
            }
            throw e
        }
    }

    // the state, not its value: HomeRoot does not read the set, so a new dot recomposes only the icons it changes
    val dots = io.github.namanwtf.valence.dots.Dots.apps.collectAsStateWithLifecycle()
    // likewise for previews: empty unless the user turned them on, read only by the long-press menu
    val notes = io.github.namanwtf.valence.dots.Dots.notes.collectAsStateWithLifecycle()
    // dark text and dark status bar icons on a light wallpaper, as on Pixel phones (D33); the drawer follows the theme
    val wallpaperDark = rememberWallpaperWantsDarkText()
    val darkText = wallpaperDark == true
    // the drawer takes the bars only once it all but covers the wallpaper (as Launcher3's scrim does), and never while an
    // app carried out of it is over the bare wallpaper
    val overWallpaper by remember { derivedStateOf { pick.fromDrawer || carriedOut || (!backPulling && progress.value < 0.9f) } }
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(wallpaperDark, overWallpaper, systemDark) {
        // not known yet: left as Android set them, so the icons do not flip twice on a cold start
        if (wallpaperDark == null && overWallpaper) return@LaunchedEffect
        val window = (view.context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val lightBars = if (overWallpaper) darkText else !systemDark
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
    val folderOrigins = remember { FolderOrigins() }
    CompositionLocalProvider(
        LocalIcons provides icons, LocalDrag provides pick, LocalDots provides dots, LocalNotes provides notes, LocalFolderOrigins provides folderOrigins,
        LocalOnWallpaper provides if (darkText) OnWallpaper.Dark else OnWallpaper.Light,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().followDrags(pick)) {
            val height = with(LocalDensity.current) { maxHeight.toPx() }
            // A drag is followed here, at once; the drawer's animated position catches up a frame later. Reading the
            // animated position when the finger lifts would see a drag that is not all applied yet.
            fun dragBy(dyUp: Float) {
                val from = drag.position ?: progress.value
                val to = (from + dyUp / height).coerceIn(0f, 1f)
                drag.position = to
                scope.launch { progress.snapTo(to) }
            }
            fun settle(velocityUp: Float) {
                val at = drag.position ?: progress.value
                drag.position = null
                val open = when {
                    velocityUp > 600f -> true
                    velocityUp < -600f -> false
                    else -> at > 0.35f
                }
                Log.d("ValenceUi", "drag ended at ${"%.2f".format(at)}, ${velocityUp.toInt()} px/s up: ${if (open) "open" else "closed"}")
                if (open == ui.drawerOpen) {
                    scope.launch { progress.animateTo(if (open) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.9f)) }
                } else if (open) vm.openDrawer() else vm.closeDrawer()
            }

            val panes = remember(screen, fold, maxWidth, maxHeight) {
                paneLayout(FoldPolicy.split(screen, maxWidth.value, maxHeight.value, fold), maxWidth.value)
            }
            HomeScreen(
                vm, doc, ui, apps, panes,
                // while an app from the drawer is carried to the home screen, the home screen is shown as it is
                drawerProgress = if (hideDrawer) 0f else progress.value,
                onDrag = { dragBy(-it) },
                onDragEnd = { settle(it) },
            )

            if (progress.value > 0f || ui.drawerOpen) {
                // the person's own column count, or one chosen by width so a folded and an unfolded screen each fit well
                val columns = look.drawerColumns.takeIf { it in io.github.namanwtf.valence.data.DRAWER_COLUMNS } ?: when {
                    maxWidth >= 840.dp -> 8
                    maxWidth >= 600.dp -> 6
                    maxWidth >= 380.dp -> 5
                    else -> 4
                }
                Drawer(
                    vm, drawerApps, ui.query, ui.focusSearch, drawerGrid, columns,
                    backgroundOpacity = look.drawerOpacity,
                    alphabetical = look.drawerSort == io.github.namanwtf.valence.data.DrawerSort.AZ,
                    grouped = look.drawerSort == io.github.namanwtf.valence.data.DrawerSort.BY_CATEGORY,
                    onPull = { dragBy(-it) },
                    onPullEnd = { settle(it) },
                    modifier = Modifier.graphicsLayer {
                        translationY = (1f - progress.value) * size.height * 0.35f
                        alpha = if (hideDrawer) 0f else progress.value
                    },
                )
            }

            // the open folder: over the home screen and the drawer, under a carried icon and the widget picker
            val folder = ui.openFolder?.let { doc.items[it] } as? FolderItem
            // the folder grows out of its icon and, closed, shrinks back into it: kept on screen until it has
            val folderShown = remember { MutableTransitionState(false) }
            folderShown.targetState = folder != null
            // the folder last shown, kept while it shrinks away (a plain holder: nothing is drawn from it changing)
            val lastFolder = remember { arrayOfNulls<FolderItem>(1) }
            if (folder != null) lastFolder[0] = folder
            val opening = rememberTransition(folderShown, label = "folder")
            val folderProgress = opening.animateFloat(
                transitionSpec = {
                    if (targetState) spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                    else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)
                },
                label = "folder progress",
            ) { if (it) 1f else 0f }
            val showing = folder ?: lastFolder[0].takeIf { folderShown.targetState || !folderShown.isIdle }
            // the back swipe draws an open folder part of the way back into its icon
            val folderBack = remember { Animatable(0f) }
            PredictiveBackHandler(enabled = folder != null && ui.resizing == null && ui.widgetPick == null) { swipe ->
                try {
                    swipe.collect { e -> folderBack.snapTo(e.progress) }
                    vm.onBack()
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    // given up: the swipe's own job is already cancelled, so the way back runs on the screen's scope
                    scope.launch { folderBack.animateTo(0f) }
                    throw e
                }
            }
            // a folder opened (even while the last one, closed by a swipe, still shrinks away) starts unpulled
            LaunchedEffect(folder?.id) { if (folder != null) folderBack.snapTo(0f) }
            // keyed, so another folder opened while one shrinks away is its own sheet, with nothing typed into it
            if (showing != null) androidx.compose.runtime.key(showing.id) {
                FolderSheet(
                    vm, showing, ui.screen, byKey,
                    progress = { folderProgress.value * (1f - BACK_PULL * folderBack.value) },
                    origin = folderOrigins[showing.id],
                    open = folder?.id == showing.id,
                )
            }

            if (pick.active) DragLayer(pick)

            if (ui.widgetPick != null) WidgetPicker(vm, onDismiss = vm::closeWidgetPicker)

            val renaming by vm.renaming.collectAsStateWithLifecycle()
            renaming?.let { RenameAppDialog(vm, it) }
            val choosingIcon by vm.choosingIcon.collectAsStateWithLifecycle()
            choosingIcon?.let { IconChooser(vm, it) }

            // the first time Valence is the home app: what works on this phone, once
            val facts by PhoneCheck.facts.collectAsStateWithLifecycle()
            val f = facts
            if (isDefaultHome && !look.compatSeen && f != null && f.isDefaultHome) {
                CompatDialog(Compat.report(f)) { vm.prefs.update { it.copy(compatSeen = true) } }
            }


            if (!isDefaultHome && !ui.drawerOpen) {
                Column(
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 160.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Button(onClick = onMakeDefault) { Text("Make Valence your home app") }
                }
            }
        }
    }
}

/** How far a back swipe draws the drawer, or an open folder, toward closed before it is let go. */
private const val BACK_PULL = 0.25f

/** Where the drawer is during a drag (0 closed, 1 open), or null when no drag is going on. Not state: nothing draws it. */
private class DragState {
    var position: Float? = null
}
