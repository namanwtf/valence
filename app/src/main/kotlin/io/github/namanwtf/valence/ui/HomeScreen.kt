package io.github.namanwtf.valence.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.BroadcastReceiver
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.namanwtf.valence.R
import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.Item
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.core.ScreenLayout
import io.github.namanwtf.valence.core.ShortcutItem
import io.github.namanwtf.valence.core.UnknownItem
import io.github.namanwtf.valence.core.WidgetItem
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.home.HomeUi
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.SystemActions

/**
 * The home pages, the dock and the search pill. On a wide inner screen two pages show side by side and a swipe turns
 * both; on the cover screen one page shows at a time. A swipe up opens the drawer, a swipe down the notifications.
 */
@Composable
fun HomeScreen(vm: HomeViewModel, doc: HomeDoc, ui: HomeUi, apps: List<AppInfo>, spread: Boolean, drawerProgress: Float, onDrag: (Float) -> Unit, onDragEnd: (Float) -> Unit) {
    val latestDrag by rememberUpdatedState(onDrag)
    val latestDragEnd by rememberUpdatedState(onDragEnd)
    val context = LocalContext.current
    val layout = doc.screen(ui.screen)
    val perView = if (spread) 2 else 1
    val pagerPages = (layout.pages + perView - 1) / perView
    val byKey = remember(apps) { apps.associateBy { it.key } }
    val look = LocalIcons.current.look

    val pageCount by rememberUpdatedState(pagerPages)
    val pager = remember(ui.screen, spread) { PagerState(currentPage = (ui.page() / perView).coerceIn(0, pagerPages - 1)) { pageCount } }
    LaunchedEffect(pager, pager.settledPage) { vm.setPage(pager.settledPage * perView) }
    LaunchedEffect(pager, ui.page()) {
        val want = (ui.page() / perView).coerceIn(0, pagerPages - 1)
        if (want != pager.currentPage && !pager.isScrollInProgress) pager.animateScrollToPage(want)
    }

    val density = LocalDensity.current
    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                // the home recedes a little as the drawer comes up
                val p = drawerProgress
                alpha = 1f - 0.6f * p
                scaleX = 1f - 0.04f * p
                scaleY = 1f - 0.04f * p
            }
            .pointerInput(look.swipeDownForNotifications) {
                // the gesture outlives compositions: always call the latest callbacks, not the first ones
                var total = 0f
                val tracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = {
                        total = 0f
                        tracker.resetTracking()
                    },
                    onVerticalDrag = { change, dy ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        total += dy
                        if (total < 0) {
                            change.consume()
                            latestDrag(dy)
                        }
                    },
                    onDragEnd = {
                        if (total > with(density) { 48.dp.toPx() } && look.swipeDownForNotifications) {
                            SystemActions.expandNotifications(context)
                        }
                        latestDragEnd(if (total < 0) -tracker.calculateVelocity().y else 0f)
                    },
                    onDragCancel = { latestDragEnd(0f) },
                )
            }
            .windowInsetsPadding(WindowInsets.statusBars)
            .semantics { contentDescription = "Valence home" },
    ) {
        Glance(Modifier.padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 8.dp), onTap = { SystemActions.openCalendar(context) })
        HorizontalPager(pager, modifier = Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1, key = { it }) { index ->
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                for (i in 0 until perView) {
                    val page = index * perView + i
                    if (i > 0) Spacer(Modifier.width(24.dp))
                    if (page < layout.pages) {
                        HomePage(vm, doc, layout, page, byKey, Modifier.weight(1f).fillMaxSize())
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        PageDots(pagerPages, pager.currentPage, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp))
        SearchPill(
            onTap = { vm.openDrawer(focusSearch = true) },
            Modifier.padding(horizontal = 24.dp).fillMaxWidth(),
        )
        Dock(vm, doc, layout, byKey, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
        Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
    }
}

@Composable
private fun HomePage(vm: HomeViewModel, doc: HomeDoc, layout: ScreenLayout, page: Int, byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val cw = maxWidth / layout.grid.columns
        val ch = maxHeight / layout.grid.rows
        for (p in layout.placedOn(page)) {
            val item = doc.items[p.itemId] ?: continue
            Box(
                Modifier
                    .offset(cw * p.cell.col, ch * p.cell.row)
                    .size(cw * p.span.cols, ch * p.span.rows),
                contentAlignment = Alignment.Center,
            ) {
                ItemView(vm, item, byKey, showLabel = LocalIcons.current.look.showLabels)
            }
        }
    }
}

@Composable
private fun Dock(vm: HomeViewModel, doc: HomeDoc, layout: ScreenLayout, byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>, modifier: Modifier) {
    if (layout.dockSlots == 0) return
    Row(modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        for (id in layout.dock) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val item = id?.let { doc.items[it] }
                if (item != null) ItemView(vm, item, byKey, showLabel = false)
                else Spacer(Modifier.size(LocalIcons.current.baseSize))
            }
        }
    }
}

@Composable
private fun ItemView(vm: HomeViewModel, item: Item, byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>, showLabel: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    when (item) {
        is AppItem -> {
            val app = byKey[item.app] ?: return
            Tile(
                label = app.label, showLabel = showLabel, labelStyle = wallpaperLabel,
                onOpen = { vm.launch(app, view, it) },
                menu = {
                    buildList {
                        add(MenuAction("App info") { SystemActions.appInfo(context, app, it) })
                        add(MenuAction("Remove from home") { vm.removeFromHome(item.id) })
                        if (SystemActions.canUninstall(app)) add(MenuAction("Uninstall") { SystemActions.uninstall(context, app) })
                    }
                },
            ) { AppIcon(app) }
        }
        is FolderItem -> {
            val inside = item.apps.mapNotNull { byKey[it] }
            Tile(
                label = item.title.ifEmpty { "Folder" }, showLabel = showLabel, labelStyle = wallpaperLabel,
                onOpen = { vm.openFolder(item.id) },
                menu = { listOf(MenuAction("Remove from home") { vm.removeFromHome(item.id) }) },
            ) { FolderFace(inside, LocalIcons.current.baseSize) }
        }
        // shortcuts and widgets come with the editing and widget work; until then they keep their place
        // shortcuts and widgets are drawn once the edit mode can add them; an item from a newer version is kept, not shown
        is ShortcutItem, is WidgetItem, is UnknownItem -> Unit
    }
}

@Composable
private fun PageDots(count: Int, current: Int, modifier: Modifier) {
    if (count <= 1) {
        Spacer(modifier.height(6.dp))
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            val on = i == current
            Box(
                Modifier
                    .size(width = if (on) 16.dp else 6.dp, height = 6.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (on) 0.95f else 0.45f)),
            )
        }
    }
}

@Composable
private fun SearchPill(onTap: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f))
            .clickable(onClick = onTap)
            .semantics { contentDescription = "Open search" }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text("Search", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

/** The date, large and quiet, at the top of the home screen. It changes at midnight and when the time zone does. */
@Composable
private fun Glance(modifier: Modifier, onTap: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        // listens only while the home screen is started; on each start the date is read again
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { now = System.currentTimeMillis() }
        }
        var registered = false
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> {
                    now = System.currentTimeMillis()
                    val f = IntentFilter().apply {
                        addAction(Intent.ACTION_DATE_CHANGED)
                        addAction(Intent.ACTION_TIMEZONE_CHANGED)
                        addAction(Intent.ACTION_TIME_CHANGED)
                    }
                    context.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
                    registered = true
                }
                Lifecycle.Event.ON_STOP -> if (registered) {
                    context.unregisterReceiver(receiver)
                    registered = false
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (registered) context.unregisterReceiver(receiver)
        }
    }
    val text = remember(now) {
        android.text.format.DateFormat.format(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEMMMMd"), now).toString()
    }
    Text(
        text,
        modifier = modifier.clickable(onClick = onTap, indication = null, interactionSource = null),
        style = wallpaperLabel.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Normal, textAlign = androidx.compose.ui.text.style.TextAlign.Start),
    )
}
