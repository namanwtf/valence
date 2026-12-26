package io.github.namanwtf.valence.ui

import androidx.compose.ui.layout.findRootCoordinates

import androidx.compose.ui.layout.onGloballyPositioned

import androidx.compose.ui.semantics.onLongClick
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.namanwtf.valence.R
import io.github.namanwtf.valence.search.Atom
import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.FoldPolicy
import io.github.namanwtf.valence.core.PaneSplit
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.Item
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.core.ScreenLayout
import io.github.namanwtf.valence.core.ShortcutItem
import io.github.namanwtf.valence.core.SpannedItem
import io.github.namanwtf.valence.core.UnknownItem
import io.github.namanwtf.valence.core.WidgetItem
import io.github.namanwtf.valence.core.WidgetStackItem
import io.github.namanwtf.valence.core.Nudge
import io.github.namanwtf.valence.core.GridEngine
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.data.action
import io.github.namanwtf.valence.home.HomeUi
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.SystemActions

/** How long a carried icon rests against a side edge before the page turns. */
private const val EDGE_DWELL_MS = 650L

/** Where the home screen's panes are across the window, in dp: one pane, two side by side, or two stacked (tabletop). */
class PaneLayout(val split: PaneSplit, val perView: Int, val pageRanges: List<ClosedFloatingPointRange<Float>>)

fun paneLayout(split: PaneSplit, widthDp: Float): PaneLayout {
    val gutter = FoldPolicy.DEFAULT_GUTTER_DP
    val second = split.second
    return when {
        split.sideBySide && second != null ->
            PaneLayout(split, 2, listOf(split.first.left..split.first.right, second.left..second.right))
        // tabletop on a wide inner screen: the top pane is short and wide, so two pages share it
        second != null && widthDp >= FoldPolicy.SPREAD_MIN_WIDTH_DP ->
            PaneLayout(split, 2, listOf(0f..(widthDp - gutter) / 2, (widthDp + gutter) / 2..widthDp))
        else -> PaneLayout(split, 1, listOf(0f..widthDp))
    }
}

/**
 * The home pages, the dock and the search pill, laid out for the pane split: one column on the cover screen; on the inner
 * screen two panes with the hinge between them, each with its own page and half of the dock; half open like a laptop, the
 * pages above the fold and the search and dock below it, where the fingers are. A swipe up opens the drawer, a swipe down
 * does what Settings says (D29).
 */
@Composable
fun HomeScreen(
    vm: HomeViewModel,
    doc: HomeDoc,
    ui: HomeUi,
    apps: List<AppInfo>,
    panes: PaneLayout,
    drawerProgress: Float,
    /** Pixels moved (negative: up). */
    onDrag: (Float) -> Unit,
    /** Upward velocity in pixels a second when the finger lifts. */
    onDragEnd: (Float) -> Unit,
) {
    val context = LocalContext.current
    val layout = doc.screen(ui.screen)
    val perView = panes.perView
    val drag = LocalDrag.current
    val byKey = remember(apps) { apps.associateBy { it.key } }
    val look = LocalIcons.current.look

    // the Now page, when on, is the pager's first page, left of the first home page
    val off = if (look.nowPage) 1 else 0
    val homeGroups = (layout.pages + perView - 1) / perView
    // Lawnchair's infinite scroll: the home pages wrap around. Only with two or more pages, and not alongside the Now page (a
    // distinct left-edge surface wrap has no place for). While it is on, a carried icon adds no trailing page — so the count
    // the pager sees never changes mid-gesture — and the pages wrap instead; to make a new page, turn infinite scroll off.
    val wrap = look.infiniteScroll && off == 0 && homeGroups >= 2
    // while an icon is carried (and not wrapping), one more page past the last: dropped there, it starts a new page
    val carrying = drag?.active == true
    val shownPages = layout.pages + if (carrying && !wrap) 1 else 0
    val pagerPages = (shownPages + perView - 1) / perView

    val total = if (wrap) io.github.namanwtf.valence.core.InfiniteScroll.count(pagerPages) else pagerPages + off
    // the real home-page group (0-based) a pager slot shows: the modulo of the virtual slot when wrapping, else the slot less
    // the Now page. The Now page itself is group -1 (only when not wrapping).
    fun groupOf(index: Int): Int = if (wrap) io.github.namanwtf.valence.core.InfiniteScroll.realPage(index, pagerPages) else index - off
    fun startIndex(): Int = when {
        wrap -> io.github.namanwtf.valence.core.InfiniteScroll.initial((ui.page() / perView).coerceIn(0, pagerPages - 1), pagerPages)
        ui.onNow && off == 1 -> 0
        else -> (ui.page() / perView).coerceIn(0, pagerPages - 1) + off
    }
    val pageCount by rememberUpdatedState(total)
    // The pager belongs to one screen class. In the frame a fold or unfold lands, a pager can still be made for the screen
    // that was: what it reports is for that screen, and the view model ignores it once the new screen is set.
    val pagerScreen = ui.screen
    // under wrap, a change in the page count must rebuild the virtual pager (its slots are laid out around that count); the
    // finite pager keeps its position across a page a move adds, so it is not keyed on the count (0 stands in there)
    val pager = remember(pagerScreen, perView, off, wrap, if (wrap) pagerPages else 0) { PagerState(currentPage = startIndex()) { pageCount } }
    LaunchedEffect(pager, pager.settledPage) {
        val i = pager.settledPage
        if (!wrap && off == 1 && i == 0) vm.showNow(pagerScreen) else vm.setPage(pagerScreen, groupOf(i).coerceAtLeast(0) * perView)
    }
    // pagerPages too: a page a move adds can reach the pager a frame after the page it is asked to show
    LaunchedEffect(pager, ui.page(), ui.onNow, pagerPages) {
        if (pager.isScrollInProgress) return@LaunchedEffect
        val want = if (wrap) io.github.namanwtf.valence.core.InfiniteScroll.sameBand(pager.currentPage, (ui.page() / perView).coerceIn(0, pagerPages - 1), pagerPages)
                   else startIndex()
        if (want != pager.currentPage) pager.animateScrollToPage(want)
    }
    // the home pages as the pager shows them, without the empty page an icon being carried adds: picking one up moves nothing
    WallpaperScroll(pager, off, homePages = homeGroups, on = look.wallpaperScroll, wrapPages = if (wrap) pagerPages else 0)
    // resting against a side edge while carrying an icon turns the page, never onto the Now page
    if (drag != null) {
        val edgeBand = with(LocalDensity.current) { 28.dp.toPx() }
        val width = LocalWindowInfo.current.containerSize.width.toFloat()
        LaunchedEffect(pager, drag, width) {
            // only over the pages: not along the dock or the remove zone
            snapshotFlow { if (drag.hovering is Hover.OnDock || drag.hovering == Hover.OnRemove) 0 else drag.edge(width, edgeBand) }.collectLatest { side ->
                while (side != 0) {
                    delay(EDGE_DWELL_MS)
                    val to = (pager.currentPage + side).coerceIn(off, pageCount - 1)
                    if (to == pager.currentPage) break
                    pager.animateScrollToPage(to)
                }
            }
        }
    }
    val nowUi by vm.now.ui.collectAsStateWithLifecycle()
    val atom by vm.atom.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val swipeUp = look.action(io.github.namanwtf.valence.core.Gesture.SWIPE_UP)
    val swipeDown = look.action(io.github.namanwtf.valence.core.Gesture.SWIPE_DOWN)
    val homeView = LocalView.current
    val homeButton = look.action(io.github.namanwtf.valence.core.Gesture.HOME_BUTTON)
    val homeButtonNow by rememberUpdatedState(homeButton)
    LaunchedEffect(vm) {
        vm.homePressed.collect { runGesture(homeButtonNow, context, vm, homeView) }
    }
    val gestures = Modifier
        .graphicsLayer {
            // the home recedes a little as the drawer comes up
            val p = drawerProgress
            alpha = 1f - 0.6f * p
            scaleX = 1f - 0.04f * p
            scaleY = 1f - 0.04f * p
        }
        .homeSwipes(
            onDrag = onDrag,
            onDragEnd = onDragEnd,
            // swipe up follows the finger when it opens the drawer; given anything else, it acts once it is let go (D37)
            dragUp = swipeUp.kind == io.github.namanwtf.valence.core.GestureAction.Kind.DRAWER,
            onSwipeUp = swipeUp.takeIf { it.kind != io.github.namanwtf.valence.core.GestureAction.Kind.NOTHING }?.let { a -> { runGesture(a, context, vm, homeView) } },
            onSwipeDown = swipeDown.takeIf { it.kind != io.github.namanwtf.valence.core.GestureAction.Kind.NOTHING }?.let { a -> { runGesture(a, context, vm, homeView) } },
        )
        .semantics { contentDescription = "Valence home" }
        // under the open drawer the home screen is not read out
        .then(if (ui.drawerOpen && drawerProgress >= 1f) Modifier.clearAndSetSemantics {} else Modifier)

    // How far the pager sits on the Now page: 1 on it, 0 on the first home page, part-way through the swipe between them.
    // It drives the Discover look — an opaque page rises over the wallpaper and the home's date, dock, search and dots fade
    // out — so the Now page reads as its own full page coming in from the edge, not a panel boxed into a home screen.
    val nowShade = remember(pager, off, wrap) {
        derivedStateOf { if (off == 0 || wrap) 0f else (off - (pager.currentPage + pager.currentPageOffsetFraction)).coerceIn(0f, 1f) }
    }
    // On the Now page the home's date, dock, search and dots are faded out but still laid out below the feed. Stop them
    // catching a tap on the empty part of the Discover page — an invisible dock icon or the search bar would otherwise fire.
    val inertOnNow: Modifier = if (ui.onNow) Modifier.pointerInput(Unit) {
        // Consume in the Initial pass (root -> leaf) so the taps are swallowed before the dock icons and search bar
        // underneath get them; the Main pass would run those child handlers first and fire them.
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    } else Modifier
    val glanceInfo = rememberGlance(calendar = look.glanceCalendar)
    val glance = @Composable { m: Modifier -> GlanceView(glanceInfo, m.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp)) }
    val pages = @Composable { m: Modifier ->
        HorizontalPager(pager, modifier = m, beyondViewportPageCount = 1, key = { it - off }) { index ->
            if (!wrap && index < off) {
                // The Now page is drawn as a full-screen layer over the whole scaffold (the Discover overlay, below), so it
                // slides in edge to edge like Google Discover instead of as a band-height card. This slot only holds the
                // pager's place so the horizontal swipe between home and Discover still works.
                Box(Modifier.fillMaxSize())
                return@HorizontalPager
            }
            // the home pages keep their side gutter (but not on the unfolded side-by-side posture, which never had one and
            // aligns its grid, dock and date rows at full width); the Now page (above) fills edge to edge like a Discover panel
            Panes(panes.pageRanges, Modifier.fillMaxSize().padding(horizontal = if (panes.split.sideBySide) 0.dp else 12.dp)) { i ->
                val page = groupOf(index) * perView + i
                if (page in 0 until shownPages) HomePage(vm, doc, layout, ui.screen, page, byKey, ui.resizing, Modifier.fillMaxSize())
            }
        }
    }
    val dots = @Composable { m: Modifier ->
        if (wrap) PageDots(pagerPages, groupOf(pager.currentPage), m.padding(vertical = 8.dp))
        else PageDots(total, pager.currentPage, m.padding(vertical = 8.dp))
    }
    val search = @Composable { m: Modifier -> if (look.searchBar) SearchPill(
            onTap = { vm.openDrawer(focusSearch = true) },
            // Atom, when it is installed: the sparkle at the end, or a long press anywhere on the bar
            onAtom = atom?.let { pkg -> { Atom.open(context, pkg) } },
            style = look.searchStyle,
            modifier = m.padding(horizontal = 16.dp),
        ) }
    // Pixel-style predictions for the dock's empty slots: the apps opened most often lately, none that the dock already has.
    // Worked out only when the apps, the dock or the setting change — never under a finger. Parallel to layout.dock (same size).
    val dockPredictions: List<AppInfo?> = remember(look.dockPredictions, look.hiddenApps, layout.dock, apps) {
        if (!look.dockPredictions) emptyList()
        else {
            val empties = io.github.namanwtf.valence.core.DockPredictions.emptyCount(layout.dock)
            val inDock = layout.dock.filterNotNull().mapNotNull { (doc.items[it] as? AppItem)?.app?.toString() }.toSet()
            val picks = vm.dockPredictions(apps, inDock, empties).map { it.key.toString() }
            val byKeyStr = apps.associateBy { it.key.toString() }
            io.github.namanwtf.valence.core.DockPredictions.fill(layout.dock, picks).map { k -> k?.let { byKeyStr[it] } }
        }
    }
    val dockRow = @Composable { m: Modifier ->
        if (panes.split.sideBySide && layout.dockSlots >= 2) {
            // half the dock on each side of the hinge
            val half = (layout.dockSlots + 1) / 2
            Panes(panes.pageRanges, m) { i ->
                val slots = if (i == 0) layout.dock.take(half) else layout.dock.drop(half)
                val preds = if (i == 0) dockPredictions.take(half) else dockPredictions.drop(half)
                // each half hugs the hinge (the first pane to its trailing edge, the second to its leading edge), so the two
                // together read as one centred dock across the fold instead of two clusters marooned at the panes' centres.
                // Direction-aware: Panes places panes with offset(), which mirrors under RTL, so End/Start mirror in step.
                val align = if (i == 0) Alignment.CenterEnd else Alignment.CenterStart
                Dock(vm, doc, slots, firstSlot = if (i == 0) 0 else half, byKey, Modifier.fillMaxWidth().padding(vertical = 8.dp), predictions = preds, align = align)
            }
        } else {
            Dock(vm, doc, layout.dock, firstSlot = 0, byKey, m.padding(vertical = 8.dp), predictions = dockPredictions)
        }
    }

    val split = panes.split
    val sideInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    Box(Modifier.fillMaxSize()) {
      when {
        // half open on a horizontal fold: look at the top, touch the bottom
        split.second != null && !split.sideBySide -> Column(gestures.fillMaxSize().windowInsetsPadding(sideInsets)) {
            Column(Modifier.height(split.first.height.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)) {
                glance(Modifier.graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow))
                pages(Modifier.weight(1f).fillMaxWidth())
            }
            Spacer(Modifier.height((split.gutter?.height ?: 0f).dp))
            Column(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                dots(Modifier)
                search(Modifier.widthIn(max = 520.dp).fillMaxWidth())
                dockRow(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp))
                Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.tappableElement)))
            }
        }
        // two panes side by side: date and search on top, each pane with its page and half of the dock
        split.sideBySide -> Column(gestures.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Panes(panes.pageRanges, Modifier.fillMaxWidth().windowInsetsPadding(sideInsets).graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow)) { i ->
                if (i == 0) glance(Modifier) else Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp)) { search(Modifier.fillMaxWidth()) }
            }
            pages(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(sideInsets))
            dots(Modifier.align(Alignment.CenterHorizontally).graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow))
            dockRow(Modifier.fillMaxWidth().windowInsetsPadding(sideInsets).graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow))
            Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.tappableElement)))
        }
        else -> Column(gestures.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(sideInsets)) {
            glance(Modifier.padding(horizontal = 12.dp).graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow))
            pages(Modifier.weight(1f).fillMaxWidth())
            dots(Modifier.align(Alignment.CenterHorizontally).graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow))
            search(Modifier.padding(horizontal = 12.dp).fillMaxWidth().graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow))
            dockRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp).graphicsLayer { alpha = 1f - nowShade.value }.then(inertOnNow))
            Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.tappableElement)))
        }
      }
      // Discover is its own full page: a solid surface, edge to edge and under the status and navigation bars, that slides in
      // horizontally over the whole home — date, dock and all — as the Now page comes in, the way Google's Discover feed does,
      // not a panel boxed into the middle of the screen. The empty pager slot above carries the swipe; this draws the page.
      if (off == 1) {
          val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
          // The overlay sits above the pager, so its feed would otherwise swallow the horizontal swipe back to home — the pager
          // underneath never sees the drag. Bridge a horizontal drag on the page straight to the pager: track the finger live
          // with dispatchRawDelta, then settle to the nearest page (or the flung-to one) on release. Vertical drags still scroll
          // the feed, since this claims only the horizontal axis.
          val scope = rememberCoroutineScope()
          val backDrag = rememberDraggableState { delta -> pager.dispatchRawDelta(-delta) }
          Box(
              Modifier.fillMaxSize()
                  .graphicsLayer { translationX = (if (rtl) 1f else -1f) * size.width * (1f - nowShade.value) }
                  .background(MaterialTheme.colorScheme.surface)
                  .draggable(
                      state = backDrag,
                      orientation = Orientation.Horizontal,
                      onDragStopped = { velocity ->
                          val pos = pager.currentPage + pager.currentPageOffsetFraction
                          val target = when {
                              velocity <= -600f -> kotlin.math.ceil(pos).toInt()
                              velocity >= 600f -> kotlin.math.floor(pos).toInt()
                              else -> pos.roundToInt()
                          }.coerceIn(0, pageCount - 1)
                          scope.launch { pager.animateScrollToPage(target) }
                      },
                  )
          ) {
              NowPage(vm.now, nowUi, panes.pageRanges, glanceInfo, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(sideInsets))
          }
      }
    }
}

/**
 * Lays [content] out once per range of [ranges] (window dp, left to right), each at its place across the width. The ranges
 * come from the pane split, so a pane's content ends where the hinge begins.
 */
@Composable
internal fun Panes(ranges: List<ClosedFloatingPointRange<Float>>, modifier: Modifier, content: @Composable (Int) -> Unit) {
    if (ranges.size == 1) {
        Box(modifier) { content(0) }
        return
    }
    BoxWithConstraints(modifier) {
        // the ranges are in window dp; this box may be inset (side insets), so scale them into its own width
        val total = ranges.last().endInclusive
        val scale = if (total > 0f) maxWidth.value / total else 1f
        // each pane is as tall as its content: a page fills the height it is given, the date and search row only takes
        // what it needs (filling the height there would leave the pages under it no room at all)
        for ((i, r) in ranges.withIndex()) {
            Box(Modifier.offset(x = (r.start * scale).dp).width(((r.endInclusive - r.start) * scale).dp)) { content(i) }
        }
    }
}

@Composable
private fun HomePage(
    vm: HomeViewModel,
    doc: HomeDoc,
    layout: ScreenLayout,
    screen: ScreenClass,
    page: Int,
    byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>,
    resizingId: String?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    var menuAt by remember { mutableStateOf<androidx.compose.ui.unit.DpOffset?>(null) }
    val drag = LocalDrag.current
    val grid = layout.grid
    val currentLayout by rememberUpdatedState(layout)
    // what a double tap on empty space does, as chosen in Settings (D37)
    val doubleTap = LocalIcons.current.look.action(io.github.namanwtf.valence.core.Gesture.DOUBLE_TAP)
    val doubleTapNow by rememberUpdatedState(doubleTap)
    val view = LocalView.current
    val apps by vm.catalog.apps.collectAsStateWithLifecycle()
    BoxWithConstraints(
        modifier.dropTarget("page $page") { DropTarget.Page(page, grid, it) }.pointerInput(Unit) {
            // a long press on empty space: the home screen's own menu. Icons and widgets see the same press and have their
            // own menus, so a press on a cell that holds something is theirs.
            fun emptyAt(at: androidx.compose.ui.geometry.Offset): Boolean {
                val l = currentLayout
                val col = (at.x / (size.width.toFloat() / l.grid.columns)).toInt().coerceIn(0, l.grid.columns - 1)
                val row = (at.y / (size.height.toFloat() / l.grid.rows)).toInt().coerceIn(0, l.grid.rows - 1)
                return page >= l.pages || io.github.namanwtf.valence.core.GridEngine.occupancy(l, page)[row][col] == null
            }
            detectTapGestures(
                onLongPress = { at ->
                    // this handler's own density: a fold can move to a screen of another density without a new handler
                    if (emptyAt(at)) menuAt = androidx.compose.ui.unit.DpOffset(at.x.toDp(), at.y.toDp())
                },
                // the page has no single-tap action, so listening for a second tap holds nothing back
                onDoubleTap = { at -> if (emptyAt(at)) runGesture(doubleTapNow, context, vm, view) },
            )
        }.semantics {
            contentDescription = "Home screen page ${page + 1}"
            // the same menu for TalkBack and Switch Access, which cannot long-press empty space
            onLongClick(label = "Home screen menu") {
                menuAt = androidx.compose.ui.unit.DpOffset(24.dp, 24.dp)
                true
            }
            // TalkBack's own double tap activates things: the double tap's action is offered as an action instead
            if (doubleTap.kind != io.github.namanwtf.valence.core.GestureAction.Kind.NOTHING) {
                val name = doubleTap.label { key -> apps.firstOrNull { it.key.toString() == key }?.label }
                customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction(name) { runGesture(doubleTap, context, vm, view); true })
            }
        },
    ) {
        val pageWidth = maxWidth
        val pageHeight = maxHeight
        menuAt?.let { at ->
            Box(Modifier.offset(at.x, at.y)) {
                DropdownMenu(expanded = true, onDismissRequest = { menuAt = null }, shape = RoundedCornerShape(20.dp)) {
                    // a device without app widgets offers none
                    if (vm.widgets.available && !LocalIcons.current.look.lockLayout) DropdownMenuItem(text = { Text("Widgets") }, onClick = {
                        menuAt = null
                        val col = (at.x / (pageWidth / layout.grid.columns)).toInt().coerceIn(0, layout.grid.columns - 1)
                        val row = (at.y / (pageHeight / layout.grid.rows)).toInt().coerceIn(0, layout.grid.rows - 1)
                        vm.openWidgetPicker(io.github.namanwtf.valence.core.Cell(page = page, col = col, row = row))
                    })
                    DropdownMenuItem(text = { Text("Wallpaper") }, onClick = {
                        menuAt = null
                        SystemActions.openWallpaperPicker(context)
                    })
                    DropdownMenuItem(text = { Text("Home settings") }, onClick = {
                        menuAt = null
                        SystemActions.openSettings(context)
                    })
                }
            }
        }
        val cw = maxWidth / layout.grid.columns
        val ch = maxHeight / layout.grid.rows
        LaunchedEffect(screen, cw, ch) { vm.setCellSize(screen, cw.value, ch.value) }
        val carried = (drag?.source as? DragSource.HomeItem)?.itemId
        if (carried != null || drag?.fromDrawer == true || drag?.source is DragSource.FolderApp) LandingCell(drag, layout, page, carried, cw, ch)
        for (p in layout.placedOn(page)) {
            val item = doc.items[p.itemId] ?: continue
            // by id: a moved item keeps its own node (and TalkBack's focus), not the place it had in the list
            androidx.compose.runtime.key(p.itemId) {
                Box(
                    Modifier
                        .offset(cw * p.cell.col, ch * p.cell.row)
                        .size(cw * p.span.cols, ch * p.span.rows)
                        // the carried item leaves a gap where it was, and stays composed: its gesture is still going
                        .graphicsLayer { alpha = if (item.id == carried) 0f else 1f },
                    contentAlignment = Alignment.Center,
                ) {
                    if (item is WidgetItem) {
                        WidgetCell(vm, item, cw * p.span.cols, ch * p.span.rows, Modifier.fillMaxSize())
                    } else if (item is WidgetStackItem) {
                        WidgetStackCell(vm, item, cw * p.span.cols, ch * p.span.rows, Modifier.fillMaxSize())
                    } else {
                        // TalkBack can move it a step at a time, as a drag would, and hears where it is (D34)
                        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                        val locked = LocalIcons.current.look.lockLayout
                        val perSpread = GridEngine.pagesPerSpread(screen)
                        val moves = remember(layout, item.id, rtl, locked, perSpread) {
                            if (locked) emptyList() else moveActions(vm, layout, item.id, rtl, perSpread)
                        }
                        val place = "Page ${p.cell.page + 1}, row ${p.cell.row + 1}, column ${p.cell.col + 1}"
                        ItemView(vm, item, byKey, showLabel = LocalIcons.current.look.showLabels, actions = moves, place = place)
                    }
                }
            }
        }
        val resizing = resizingId?.let { id -> layout.placedOn(page).firstOrNull { it.itemId == id } }
        val spanned = resizing?.let { doc.items[it.itemId] as? SpannedItem }
        if (resizing != null && spanned != null) {
            val appWidgetId = when (spanned) {
                is WidgetItem -> spanned.appWidgetId
                is WidgetStackItem -> spanned.stack.currentWidget?.appWidgetId ?: -1
            }
            ResizeFrame(vm, spanned.id, appWidgetId, resizing, layout.grid, cw, ch)
        }
    }
}

/**
 * Where the carried icon or widget would land on [page]: its whole span, clipped to the page. Its own composable, so a move
 * to another cell redraws this and not the page's icons.
 */
@Composable
private fun LandingCell(drag: DragController?, layout: ScreenLayout, page: Int, carried: String?, cw: androidx.compose.ui.unit.Dp, ch: androidx.compose.ui.unit.Dp) {
    val over = (drag?.hovering as? Hover.OnPage)?.cell?.takeIf { it.page == page } ?: return
    val span = carried?.let { layout.find(it)?.span } ?: io.github.namanwtf.valence.core.Span()
    val cols = span.cols.coerceAtMost(layout.grid.columns - over.col)
    val rows = span.rows.coerceAtMost(layout.grid.rows - over.row)
    Box(
        Modifier
            .offset(cw * over.col, ch * over.row)
            .size(cw * cols, ch * rows)
            .padding(4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(wallpaperContent.copy(alpha = 0.18f)),
    )
}

@Composable
private fun Dock(
    vm: HomeViewModel,
    doc: HomeDoc,
    slots: List<String?>,
    firstSlot: Int,
    byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>,
    modifier: Modifier,
    /** One app per slot to fill an empty slot with (Pixel-style prediction), or null; parallel to [slots]. */
    predictions: List<AppInfo?> = emptyList(),
    /** Where the capped row sits in the available width. Centre on a single dock; on a split dock each half hugs the hinge. */
    align: Alignment = Alignment.Center,
) {
    if (slots.isEmpty()) return
    val drag = LocalDrag.current
    val count = slots.size
    val over = (drag?.hovering as? Hover.OnDock)?.slot?.minus(firstSlot)?.takeIf { it in 0 until count }
    val carried = (drag?.source as? DragSource.HomeItem)?.itemId
    val look = LocalIcons.current.look
    val dockBg = if (look.dockBackground) {
        val panel = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = (look.dockOpacity / 100f).coerceIn(0f, 1f))
        Modifier.background(panel, RoundedCornerShape(28.dp))
    } else Modifier
    // cap the dock to a natural per-icon pitch and centre it, so the icons do not spread edge to edge on wide and
    // unfolded screens (where the row is far wider than the icons need); on a phone the cap is near the full width anyway
    val cell = LocalIcons.current.baseSize + 42.dp
    Box(modifier, contentAlignment = align) {
        Row(Modifier.widthIn(max = cell * count).fillMaxWidth().then(dockBg).dropTarget("dock $firstSlot") { DropTarget.Dock(firstSlot, count, it) }, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        for ((i, id) in slots.withIndex()) {
            Box(
                Modifier
                    .weight(1f)
                    // as tall as a tile even when empty, so each half of a split dock is a drop target all the way down
                    .heightIn(min = LocalIcons.current.baseSize + 12.dp)
                    // drawn in the shape, not clipped to it: an icon dropped here glides in from outside the slot
                    .background(if (i == over) wallpaperContent.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(20.dp))
                    .graphicsLayer { alpha = if (id != null && id == carried) 0f else 1f },
                contentAlignment = Alignment.Center,
            ) {
                val item = id?.let { doc.items[it] }
                when {
                    item != null -> ItemView(vm, item, byKey, showLabel = LocalIcons.current.look.dockLabels)
                    // an empty slot shows a prediction, but never while an icon is being carried (the slot is a drop target then)
                    drag == null -> predictions.getOrNull(i)?.let { app -> PredictedDockTile(vm, app, LocalIcons.current.look.dockLabels) }
                }
            }
        }
        }
    }
}

/** A predicted app in an empty dock slot: it opens on a tap and its long-press menu can add it to the home screen for good. */
@Composable
private fun PredictedDockTile(vm: HomeViewModel, app: AppInfo, showLabel: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    val locked = LocalIcons.current.look.lockLayout
    Tile(
        label = app.label, showLabel = showLabel, labelStyle = wallpaperLabel,
        onOpen = { vm.launch(app, view, it) },
        dragSource = null,
        shortcuts = rememberShortcutMenu(vm, app),
        hasNotifications = hasDot(app),
        notifications = notePreviews(app),
        menu = {
            buildList {
                if (!locked) add(MenuAction("Add to home") { vm.addToHome(app) })
                add(MenuAction("App info") { SystemActions.appInfo(context, app, it) })
                add(MenuAction("Hide") { vm.setHidden(app, true) })
            }
        },
    ) { AppIconWithDot(app) }
}

private fun moveActions(vm: HomeViewModel, layout: io.github.namanwtf.valence.core.ScreenLayout, itemId: String, rtl: Boolean, perSpread: Int) = buildList {
    for ((way, label) in MOVES) {
        // left and right as seen: on a right-to-left screen the grid's columns run the other way
        val asked = when {
            !rtl -> way
            way == Nudge.Way.LEFT -> Nudge.Way.RIGHT
            way == Nudge.Way.RIGHT -> Nudge.Way.LEFT
            else -> way
        }
        if (Nudge.target(layout, itemId, asked, perSpread) != null) {
            add(androidx.compose.ui.semantics.CustomAccessibilityAction(label) { vm.nudge(itemId, asked); true })
        }
    }
}

private val MOVES = listOf(
    Nudge.Way.LEFT to "Move left",
    Nudge.Way.RIGHT to "Move right",
    Nudge.Way.UP to "Move up",
    Nudge.Way.DOWN to "Move down",
    Nudge.Way.PREVIOUS_PAGE to "Move to the previous page",
    Nudge.Way.NEXT_PAGE to "Move to the next page",
)

@Composable
private fun ItemView(vm: HomeViewModel, item: Item, byKey: Map<io.github.namanwtf.valence.core.AppKey, AppInfo>, showLabel: Boolean, actions: List<androidx.compose.ui.semantics.CustomAccessibilityAction> = emptyList(), place: String? = null) {
    val context = LocalContext.current
    val view = LocalView.current
    // a locked home screen: items open, but are not picked up or removed
    val locked = LocalIcons.current.look.lockLayout
    when (item) {
        is AppItem -> {
            val app = byKey[item.app] ?: return
            Tile(
                label = app.label, showLabel = showLabel, labelStyle = wallpaperLabel, actions = actions, place = place,
                settling = landingFor(item.id, app.key) != null,
                onOpen = { vm.launch(app, view, it) },
                dragSource = if (locked) null else DragSource.HomeItem(item.id),
                shortcuts = rememberShortcutMenu(vm, app),
                hasNotifications = hasDot(app),
                notifications = notePreviews(app),
                menu = {
                    buildList {
                        if (!locked) add(MenuAction("Rename") { vm.startRename(app) })
                        if (!locked) add(MenuAction("Change icon") { vm.startIconChoice(app) })
                        add(MenuAction("App info") { SystemActions.appInfo(context, app, it) })
                        if (!locked) add(MenuAction("Remove from home") { vm.removeFromHome(item.id) })
                        if (SystemActions.canUninstall(app)) add(MenuAction("Uninstall") { SystemActions.uninstall(context, app) })
                    }
                },
            ) { Box(Modifier.settles(item.id, app.key)) { AppIconWithDot(app) } }
        }
        is FolderItem -> {
            val inside = item.apps.mapNotNull { byKey[it] }
            val folderDot = anyHasDot(inside)
            Tile(
                label = item.title.ifEmpty { "Folder" }, showLabel = showLabel, labelStyle = wallpaperLabel, actions = actions, place = place,
                settling = landingFor(item.id) != null,
                onOpen = { vm.openFolder(item.id) },
                dragSource = if (locked) null else DragSource.HomeItem(item.id),
                hasNotifications = folderDot,
                menu = {
                    buildList {
                        // a folder of two apps is also an app pair: both open at once, side by side
                        // the folder itself holds two apps (not two of three that are still installed)
                        if (item.apps.size == 2 && inside.size == 2 && inside.none { it.isWork }) {
                            add(MenuAction("Open side by side") { vm.launchPair(inside[0], inside[1], view, it) })
                        }
                        if (!locked) add(MenuAction("Remove from home") { vm.removeFromHome(item.id) })
                    }
                },
            ) {
                val base = LocalIcons.current.baseSize
                val origins = LocalFolderOrigins.current
                androidx.compose.runtime.DisposableEffect(origins, item.id) { onDispose { origins.remove(item.id) } }
                // its whole box, even while a page half scrolled away clips part of it
                Box(Modifier.size(base).onGloballyPositioned { origins[item.id] = it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false) }.settles(item.id)) {
                    FolderFace(inside, base)
                    // a folder shows a plain dot (no count or one app's colour): which app would it stand for?
                    if (folderDot) NotificationDot(io.github.namanwtf.valence.dots.DotInfo(1, null), Modifier.align(Alignment.TopEnd), base)
                }
            }
        }
        is ShortcutItem -> {
            val owner = remember(byKey, item) { ownerOf(item, byKey) }
            ShortcutTile(
                vm, item, owner, showLabel,
                dragSource = if (locked) null else DragSource.HomeItem(item.id),
                actions = actions,
                place = place,
                menu = {
                    buildList {
                        if (!locked) add(MenuAction("Remove from home") { vm.removeFromHome(item.id) })
                        if (owner != null) add(MenuAction("App info") { SystemActions.appInfo(context, owner, it) })
                    }
                },
            )
        }
        // widgets and widget stacks are drawn by the page itself (WidgetCell), over their whole span; never in the dock. An item
        // from a newer version of Valence is kept as it was, not shown
        is WidgetItem, is WidgetStackItem, is UnknownItem -> Unit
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
                    .background(wallpaperContent.copy(alpha = if (on) 0.95f else 0.45f)),
            )
        }
    }
}

@Composable
private fun SearchPill(onTap: () -> Unit, onAtom: (() -> Unit)?, style: io.github.namanwtf.valence.data.SearchBarStyle, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    // the pill is fully round; the rectangle is softly rounded; the outline is round but transparent with a thin border
    val shape = when (style) {
        io.github.namanwtf.valence.data.SearchBarStyle.RECTANGLE -> RoundedCornerShape(16.dp)
        else -> CircleShape
    }
    val outline = style == io.github.namanwtf.valence.data.SearchBarStyle.OUTLINE
    Row(
        modifier
            .height(56.dp)
            .clip(shape)
            .then(if (outline) Modifier.border(1.dp, scheme.outline, shape) else Modifier.background(scheme.surfaceContainerHigh.copy(alpha = 0.92f)))
            .combinedClickable(onClick = onTap, onLongClick = onAtom, onLongClickLabel = onAtom?.let { "Ask Atom" })
            .semantics { contentDescription = "Open search" }
            .padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Text("Search apps and more", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1)
        if (onAtom != null) {
            // a 48dp touch target around the 40dp circle; named once, as a button
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onAtom)
                    .semantics { contentDescription = "Ask Atom" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_sparkle), contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}


/**
 * The wallpaper follows the home pages, a little at a time, as the launcher tells Android where in the wallpaper the page
 * is (Android moves it; Valence draws nothing). From the first home page at the left to the last at the right; the Now
 * page keeps it at the left. Off, it stays centred. Only while the pages move: nothing runs otherwise.
 */
@Composable
private fun WallpaperScroll(pager: PagerState, off: Int, homePages: Int, on: Boolean, wrapPages: Int = 0) {
    val view = LocalView.current
    val context = LocalContext.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    LaunchedEffect(pager, off, homePages, on, rtl, wrapPages, view) {
        val wm = runCatching { android.app.WallpaperManager.getInstance(context) }.getOrNull() ?: return@LaunchedEffect
        fun place(x: Float, steps: Float) {
            val token = view.windowToken ?: return
            // a wallpaper service gone wrong, or none: the home screen carries on
            runCatching {
                wm.setWallpaperOffsetSteps(steps, 1f)
                wm.setWallpaperOffsets(token, x, 0.5f)
            }
        }
        if (!on) {
            place(0.5f, 1f)
            return@LaunchedEffect
        }
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { raw ->
            // wrapping: the pager slot is a huge virtual index, so fold it back to a real position (off is 0 then). The
            // wallpaper runs edge to edge across the real pages and snaps back at the seam between the last page and the first.
            val position = if (wrapPages > 0) raw.mod(wrapPages.toFloat()) else raw
            val (x, step) = wallpaperOffset(position, off, homePages, rtl)
            place(x, step)
        }
    }
}

/**
 * Where the wallpaper sits (0 = its left edge, 1 = its right) with the pager at [position] (page plus fraction), and the
 * step between pages. [off] pages (the Now page) come before the [homePages]; one home page, or none, keeps it centred.
 * Past the last home page (the empty page while an icon is carried) it stays at the last. Mirrored in right-to-left
 * languages, where the first page is at the right.
 */
internal fun wallpaperOffset(position: Float, off: Int, homePages: Int, rtl: Boolean): Pair<Float, Float> {
    if (homePages <= 1) return 0.5f to 1f
    val last = (homePages - 1).toFloat()
    val x = (position - off).coerceIn(0f, last) / last
    return (if (rtl) 1f - x else x) to 1f / last
}
