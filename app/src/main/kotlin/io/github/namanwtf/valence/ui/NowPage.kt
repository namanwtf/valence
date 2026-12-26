package io.github.namanwtf.valence.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.CardKind
import io.github.namanwtf.cosmos.CardRules
import io.github.namanwtf.valence.R
import io.github.namanwtf.valence.now.NowModel
import io.github.namanwtf.valence.now.NowResult
import io.github.namanwtf.valence.now.NowUi
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.namanwtf.cosmos.FeedRules
import io.github.namanwtf.cosmos.Item
import io.github.namanwtf.cosmos.ItemKind
import io.github.namanwtf.valence.now.FeedFilter
import kotlinx.coroutines.delay

/**
 * The Now page, left of the first home page: Engram's Discover. A header with the day, at most five cards that need you
 * (each saying why it is here; sensitive ones blurred until tapped), then your memories by day, with what is coming up
 * first, read page by page as you scroll, until the feed ends. Nothing is shown that Engram did not send; pull down to read
 * it again. Unfolded, the cards sit on one side of the hinge and the feed on the other.
 */
@Composable
fun NowPage(model: NowModel, ui: NowUi, ranges: List<ClosedFloatingPointRange<Float>>, glance: State<GlanceInfo>, modifier: Modifier = Modifier) {
    var confirm by remember { mutableStateOf<Pair<Card, CardAction>?>(null) }
    // the feed's filter by kind of memory; kept across a fold, dropped when the feed no longer holds that kind
    var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<ItemKind?>(null) }
    val approve = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.refresh(force = true) }
    val context = LocalContext.current
    LaunchedEffect(ui.note) {
        if (ui.note != null) {
            delay(4000)
            model.clearNote()
        }
    }
    val openProvider: () -> Unit = {
        ui.provider?.let { pkg -> context.packageManager.getLaunchIntentForPackage(pkg)?.let { runCatching { context.startActivity(it) } } }
    }
    val top: LazyListScope.() -> Unit = {
        item(key = "header") { Header(glance) }
        forYou(ui, model, onApprove = { runCatching { approve.launch(it) } }, onConfirm = { confirm = it })
    }
    val kinds = remember(ui.sections) { FeedFilter.kinds(ui.sections) }
    // a kind no longer in the feed is dropped, so it does not come back by itself when a later page holds one
    LaunchedEffect(kinds) { if (kind != null && kind !in kinds) kind = null }
    val feed: LazyListScope.(Boolean) -> Unit = { alone -> feed(ui, model, openProvider, kinds, kind, alone) { kind = it } }
    // When Engram has offered nothing yet — not installed, locked, not allowed, waiting, or failed — there is no
    // feed to stand beside the cards, so splitting at the hinge would leave one side of an unfolded screen blank.
    // Show a single full-width page instead, so the empty state sits centred across the whole panel. A refresh keeps
    // the last result while it loads, so this holds through a pull-to-refresh and the blank side never flashes back.
    val result = ui.result
    val noFeedYet = result != null && result !is NowResult.Cards
    PullToRefreshBox(
        isRefreshing = ui.loading,
        onRefresh = { model.refresh(force = true) },
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).semantics {
            contentDescription = "Now"
            // pulling is a gesture TalkBack cannot make
            customActions = listOf(CustomAccessibilityAction("Refresh") { model.refresh(force = true); true })
        },
    ) {
        if (ranges.size >= 2 && !noFeedYet) {
            // unfolded: what needs you on one side of the hinge, the feed on the other
            Panes(ranges, Modifier.fillMaxSize()) { col ->
                val list = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().fadingEdges(list), state = list, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 32.dp)) {
                    // the filter chips stand level with the greeting, so the first cards on both sides line up
                    if (col == 0) top() else feed(true)
                }
            }
        } else {
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().fadingEdges(list), state = list, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 32.dp)) {
                top()
                feed(false)
            }
        }
    }
    confirm?.let { (card, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(action.label.ifEmpty { "Go ahead?" }) },
            text = { Text("Engram will ask you to confirm before anything is sent.") },
            confirmButton = { TextButton(onClick = { confirm = null; model.act(card, action) }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

/** A greeting for the time of day, under At a Glance (which stays above the pages, so the date is not said twice). */
@Composable
private fun Header(glance: State<GlanceInfo>) {
    val minute = glance.value.now / 60_000L
    val hour = remember(minute) { java.util.Calendar.getInstance().apply { timeInMillis = minute * 60_000L }.get(java.util.Calendar.HOUR_OF_DAY) }
    val greeting = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Good night"
    }
    Box(Modifier.fillMaxWidth().heightIn(min = HEADER_HEIGHT).padding(start = TITLE_START), contentAlignment = Alignment.CenterStart) {
        Text(
            greeting,
            style = wallpaperLabel.copy(
                color = MaterialTheme.colorScheme.onSurface,
                shadow = null,
                fontFamily = io.github.namanwtf.valence.ui.theme.ValenceFonts.Display,
                fontSize = MaterialTheme.typography.titleLarge.fontSize,
                lineHeight = MaterialTheme.typography.titleLarge.lineHeight,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Start,
            ),
            modifier = Modifier.semantics { heading() },
        )
    }
}

/** The cards that need you, or a quiet line saying why there are none. */
private fun LazyListScope.forYou(ui: NowUi, model: NowModel, onApprove: (android.content.Intent) -> Unit, onConfirm: (Pair<Card, CardAction>) -> Unit) {
    val empty: String? = when (ui.result) {
        null -> if (ui.loading) null else ""
        NowResult.NoProvider -> "Replies you owe, things you promised, trips coming up and the things you saved will appear here from Engram, the Cosmos memory app, once it offers them to Valence. Valence reads none of your messages for this."
        NowResult.UntrustedProvider -> "Engram is installed, but this build of Valence does not trust its signature — usually a debug or side-loaded build sitting where the signed release should be. Install the official Engram release and its cards and memories will appear here."
        NowResult.Locked -> "Engram is locked. Open it to see your cards and memories here."
        is NowResult.NeedsApproval -> "Engram is waiting for you to let Valence show its cards and memories."
        NowResult.NotAllowed -> "Engram does not let Valence show its cards. You can change that in Engram's privacy settings."
        is NowResult.Failed -> "Engram did not answer this time."
        is NowResult.Cards -> null
    }
    if (empty != null) {
        if (empty.isNotEmpty()) {
            val r = ui.result
            item(key = "quiet") {
                EmptyNow(empty, modifier = Modifier.fillParentMaxHeight()) {
                    when {
                        r is NowResult.Failed -> TextButton(onClick = { model.refresh(force = true) }) { Text("Try again") }
                        r is NowResult.NeedsApproval && r.approve != null ->
                            FilledTonalButton(onClick = { onApprove(r.approve) }) { Text("Allow in Engram") }
                        else -> {}
                    }
                }
            }
        }
    } else if (ui.cards.isNotEmpty()) {
        item(key = "for-you") { SectionTitle("For you") }
        items(ui.cards, key = { "card:" + it.id }) { card ->
            NowCard(
                card = card,
                hidden = CardRules.isBlurredUntilTapped(card) && card.id !in ui.revealed,
                onReveal = { model.reveal(card.id) },
                onAction = { a -> if (a.needsConfirm) onConfirm(card to a) else model.act(card, a) },
                onDismiss = { model.dismiss(card) },
                onSnooze = { until -> model.snooze(card, until) },
                modifier = Modifier.padding(bottom = CARD_GAP),
            )
        }
    }
    if (ui.note != null) item(key = "note") { Quiet(ui.note) }
}

/** The memories, by section, then the feed's end: the next page is read when the end comes into view. */
private fun LazyListScope.feed(ui: NowUi, model: NowModel, openProvider: () -> Unit, kinds: List<ItemKind>, kind: ItemKind?, ownPane: Boolean, onKind: (ItemKind?) -> Unit) {
    if (ui.result !is NowResult.Cards) return
    val chosen = kind?.takeIf { it in kinds }
    val shown = FeedFilter.only(ui.sections, chosen)
    if (kinds.size >= FeedFilter.MIN_KINDS) item(key = "filter") { KindFilter(kinds, chosen, besideGreeting = ownPane, onKind) }
    else if (ownPane) item(key = "feed-top") { Spacer(Modifier.height(HEADER_HEIGHT)) }
    for (section in shown) {
        item(key = "section:" + section.title) { SectionTitle(section.title) }
        items(section.items, key = { "item:" + it.id }) { item ->
            MemoryCard(item, model, ui.round, onOpen = openProvider, modifier = Modifier.padding(bottom = CARD_GAP))
        }
    }
    item(key = "feed-end") {
        when {
            ui.feedFailed -> Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Engram did not send more just now.", style = wallpaperLabel.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, shadow = null, textAlign = TextAlign.Start), modifier = Modifier.weight(1f))
                TextButton(onClick = { model.retryFeed() }) { Text("Try again") }
            }
            ui.feedMore -> {
                // asked again after each page, even one that added nothing to show
                LaunchedEffect(ui.feedPages, ui.round) { model.loadMore() }
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    if (ui.feedLoading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
            ui.feedLoading -> Unit
            ui.sections.isEmpty() && ui.cards.isEmpty() -> Quiet("Nothing needs you right now, and Engram has nothing to show yet.")
            shown.isNotEmpty() -> Quiet("You're all caught up.")
        }
    }
}

/** Chips to show one kind of memory (notes, photos, saved pages...) or all of them. */
@Composable
private fun KindFilter(kinds: List<ItemKind>, chosen: ItemKind?, besideGreeting: Boolean, onKind: (ItemKind?) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        // beside the greeting, as tall as its row so both sides start level; on its own, only as tall as a chip needs
        modifier = Modifier.fillMaxWidth().heightIn(min = if (besideGreeting) HEADER_HEIGHT else 48.dp),
    ) {
        item(key = "all") { KindChip("All", chosen == null) { onKind(null) } }
        items(kinds, key = { it.name }) { k -> KindChip(kindsLabel(k), chosen == k) { onKind(if (chosen == k) null else k) } }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        // a tick as well as the colour: the two containers are too close to tell apart alone
        leadingIcon = if (selected) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp)) }
        } else null,
        // over the wallpaper: a filled chip reads on any picture
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = cardColor(),
            selectedContainerColor = scheme.secondaryContainer,
        ),
        border = null,
    )
}

internal fun kindsLabel(kind: ItemKind) = when (kind) {
    ItemKind.NOTE -> "Notes"
    ItemKind.MESSAGE -> "Messages"
    ItemKind.SCREENSHOT -> "Screenshots"
    ItemKind.PHOTO -> "Photos"
    ItemKind.VOICE -> "Voice notes"
    ItemKind.WEB -> "Saved pages"
    ItemKind.EVENT -> "Events"
    ItemKind.OTHER -> "Other"
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = wallpaperLabel.copy(
            color = MaterialTheme.colorScheme.onSurface,
            shadow = null,
            fontSize = MaterialTheme.typography.titleMedium.fontSize,
            lineHeight = MaterialTheme.typography.titleMedium.lineHeight,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Start,
        ),
        modifier = Modifier.padding(start = TITLE_START, top = 12.dp, bottom = 10.dp).semantics { heading() },
    )
}

/** The greeting's row, and the filter chips' when they stand beside it on the other side of the hinge. */
private val HEADER_HEIGHT = 64.dp

/** Where the greeting and the section titles start: level with the date above them. */
private val TITLE_START = 8.dp

private val CARD_GAP = 8.dp

private val CARD_SHAPE = RoundedCornerShape(28.dp)

/** A card on the Discover panel: a raised container tone, so it reads as part of the page, not a widget on the wallpaper. */
@Composable
private fun cardColor() = MaterialTheme.colorScheme.surfaceContainerHigh

/**
 * Fades the list out at its edges instead of cutting it off: at the bottom always (above the page dots), at the top once
 * it has scrolled. Drawn in one offscreen layer.
 */
private fun Modifier.fadingEdges(list: androidx.compose.foundation.lazy.LazyListState): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val bottom = 32.dp.toPx().coerceAtMost(size.height / 4)
        // grows with the first few pixels of scrolling rather than appearing at once
        val reach = 24.dp.toPx().coerceAtMost(size.height / 4)
        val top = if (list.firstVisibleItemIndex > 0) reach else list.firstVisibleItemScrollOffset.toFloat().coerceAtMost(reach)
        if (top > 0f) {
            drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = top),
                topLeft = androidx.compose.ui.geometry.Offset.Zero,
                size = androidx.compose.ui.geometry.Size(size.width, top),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - bottom, endY = size.height),
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - bottom),
            size = androidx.compose.ui.geometry.Size(size.width, bottom),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }

internal fun kindLabel(kind: ItemKind) = when (kind) {
    ItemKind.NOTE -> "Note"
    ItemKind.MESSAGE -> "Message"
    ItemKind.SCREENSHOT -> "Screenshot"
    ItemKind.PHOTO -> "Photo"
    ItemKind.VOICE -> "Voice note"
    ItemKind.WEB -> "Saved page"
    ItemKind.EVENT -> "Event"
    ItemKind.OTHER -> "Memory"
}

/** One memory: its picture if it has one, what it is and when, its title and a few lines of it. */
@Composable
private fun MemoryCard(item: Item, model: NowModel, round: Int, onOpen: () -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val widthPx = with(LocalDensity.current) { 360.dp.roundToPx() }
    // asked again each round: from memory at once while it is there; let go of when the screen goes off
    val picture by produceState<ImageBitmap?>(null, item.id, round) {
        value = model.cachedPicture(item)
        if (value == null) value = model.picture(item, widthPx, widthPx * 9 / 16)
    }
    val now = remember { System.currentTimeMillis() }
    val due = item.dueAt
    val meta = buildList {
        add(FeedRules.site(item) ?: kindLabel(item.kind))
        add(if (due != null && due > now) "due " + DateUtils.getRelativeTimeSpanString(due, now, DateUtils.MINUTE_IN_MILLIS) else DateUtils.getRelativeTimeSpanString(item.createdAt, now, DateUtils.MINUTE_IN_MILLIS).toString())
    }.joinToString(" · ")
    val body = item.snippet?.takeIf { it.isNotBlank() } ?: item.text
    Column(
        modifier
            .fillMaxWidth()
            .clip(CARD_SHAPE)
            .background(cardColor())
            .then(if (model.canOpen) Modifier.clickable(onClickLabel = "Open in Engram", onClick = onOpen) else Modifier),
    ) {
        if (FeedRules.picture(item) != null) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(scheme.surfaceContainerHighest)) {
                picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
        }
        Row(Modifier.padding(start = 20.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(meta, style = MaterialTheme.typography.labelMedium, color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ic_more), contentDescription = "More for " + item.title.ifBlank { "this memory" }, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(20.dp)) {
                    if (model.canOpen) DropdownMenuItem(text = { Text("Open in Engram") }, onClick = { menu = false; onOpen() })
                    if (FeedFilter.canShare(item)) DropdownMenuItem(text = { Text("Share") }, onClick = { menu = false; share(context, item) })
                    DropdownMenuItem(text = { Text("Hide from Now") }, onClick = { menu = false; model.hide(item) })
                }
            }
        }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
            if (item.title.isNotBlank()) Text(item.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (body.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (item.people.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("With " + item.people.take(3).joinToString(", "), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Quiet(text: String) {
    Text(text, style = wallpaperLabel.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, shadow = null, fontSize = MaterialTheme.typography.bodyLarge.fontSize, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight, textAlign = androidx.compose.ui.text.style.TextAlign.Start), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

/**
 * The composed empty state for the Discover panel: a soft sparkle mark, a centred line
 * saying why there is nothing yet, and an optional action. Reads as a finished page rather
 * than a stray paragraph on a blank surface.
 */
@Composable
private fun EmptyNow(text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_sparkle),
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(30.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text,
            style = wallpaperLabel.copy(
                color = scheme.onSurfaceVariant,
                shadow = null,
                fontSize = MaterialTheme.typography.bodyLarge.fontSize,
                lineHeight = MaterialTheme.typography.bodyLarge.lineHeight,
                textAlign = TextAlign.Center,
            ),
            modifier = Modifier.widthIn(max = 340.dp),
        )
        Spacer(Modifier.height(20.dp))
        action()
    }
}

private fun cardKindLabel(kind: CardKind) = when (kind) {
    CardKind.REPLY_OWED -> "Reply owed"
    CardKind.FOLLOW_UP -> "Follow-up"
    CardKind.TRAVEL -> "Travel"
    CardKind.OTHER -> "For you"
}

@Composable
private fun NowCard(
    card: Card,
    hidden: Boolean,
    onReveal: () -> Unit,
    onAction: (CardAction) -> Unit,
    onDismiss: () -> Unit,
    onSnooze: (Long) -> Unit,
    modifier: Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .clip(CARD_SHAPE)
            .background(cardColor())
            .animateContentSize()
            .padding(start = 20.dp, end = 4.dp, top = 4.dp, bottom = 18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(cardKindLabel(card.kind), style = MaterialTheme.typography.labelMedium, color = scheme.primary, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ic_more), contentDescription = "Snooze or dismiss", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(20.dp)) {
                    for ((label, until) in remember { NowModel.snoozeChoices(System.currentTimeMillis()) }) {
                        DropdownMenuItem(text = { Text("Snooze ${label.replaceFirstChar { it.lowercase() }}") }, onClick = { menu = false; onSnooze(until) })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Dismiss") }, onClick = { menu = false; onDismiss() })
                }
            }
        }
        Box(Modifier.padding(end = 16.dp)) {
            Column(
                if (hidden) Modifier.blur(14.dp).clearAndSetSemantics { contentDescription = "Sensitive card, tap to show" }.clickable(onClick = onReveal) else Modifier,
            ) {
                Text(card.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                if (card.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(card.subtitle, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                // the reason can say as much as the card itself, so it is blurred (and not read aloud) with the rest
                if (card.reason.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            withStyle(androidx.compose.ui.text.SpanStyle(color = scheme.primary, fontWeight = FontWeight.SemiBold)) { append("Why  ") }
                            append(card.reason)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        // read with a pause after "Why", which the two spaces only show
                        modifier = Modifier.semantics { contentDescription = "Why: " + card.reason },
                    )
                }
            }
            if (hidden) {
                Text(
                    "Sensitive · tap to show",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface,
                    modifier = Modifier.align(Alignment.Center).clickable(onClick = onReveal),
                )
            }
        }
        if (card.actions.isNotEmpty() && !hidden) {
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in card.actions.take(2)) FilledTonalButton(onClick = { onAction(a) }) { Text(a.label.ifEmpty { "Open" }) }
            }
        }
    }
}

/** Hands a memory's title and text to the app the person picks; Valence sends nothing itself (D30). */
private fun share(context: android.content.Context, item: Item) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_TEXT, FeedFilter.shareText(item))
    }
    runCatching { context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
