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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.CardKind
import io.github.namanwtf.cosmos.CardRules
import io.github.namanwtf.valence.R
import io.github.namanwtf.valence.now.NowModel
import io.github.namanwtf.valence.now.NowResult
import io.github.namanwtf.valence.now.NowUi
import kotlinx.coroutines.delay

/**
 * The Now page, left of the first home page: at most five cards from Engram, each saying why it is here. Sensitive ones stay
 * blurred until tapped. Quiet when there is nothing: no filler, no feed. Two columns when the screen is unfolded.
 */
@Composable
fun NowPage(model: NowModel, ui: NowUi, ranges: List<ClosedFloatingPointRange<Float>>, modifier: Modifier = Modifier) {
    var confirm by remember { mutableStateOf<Pair<Card, CardAction>?>(null) }
    val approve = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.refresh(force = true) }
    LaunchedEffect(ui.note) {
        if (ui.note != null) {
            delay(4000)
            model.clearNote()
        }
    }
    Column(modifier.fillMaxSize().semantics { contentDescription = "Now" }) {
        Text("Now", style = wallpaperLabel.copy(fontSize = MaterialTheme.typography.headlineMedium.fontSize, textAlign = androidx.compose.ui.text.style.TextAlign.Start), modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp))
        val empty: String? = when (val r = ui.result) {
            null -> if (ui.loading) null else ""
            NowResult.NoProvider -> "Replies you owe, things you promised and trips coming up will appear here from Engram, the Cosmos memory app, once it offers them to Valence. Valence reads none of your messages for this."
            NowResult.Locked -> "Engram is locked. Open it to see your cards here."
            is NowResult.NeedsApproval -> "Engram is waiting for you to let Valence show its cards."
            NowResult.NotAllowed -> "Engram does not let Valence show its cards. You can change that in Engram's privacy settings."
            is NowResult.Failed -> "Engram did not answer this time."
            is NowResult.Cards -> if (ui.cards.isEmpty()) "Nothing needs you right now." else null
        }
        if (empty != null) {
            if (empty.isNotEmpty()) Quiet(empty)
            // the last card acted on may have been the only one: what happened still shows
            if (ui.note != null) Quiet(ui.note)
            val r = ui.result
            if (r is NowResult.NeedsApproval && r.approve != null) {
                FilledTonalButton(
                    onClick = { runCatching { approve.launch(r.approve) } },
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) { Text("Allow in Engram") }
            }
        } else {
            // at most five cards: plain columns, one per pane (two either side of the hinge when unfolded)
            Panes(ranges, Modifier.weight(1f).fillMaxWidth()) { col ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ui.cards.filterIndexed { i, _ -> i % ranges.size == col }.forEach { card ->
                        key(card.id) {
                            NowCard(
                                card = card,
                                hidden = CardRules.isBlurredUntilTapped(card) && card.id !in ui.revealed,
                                onReveal = { model.reveal(card.id) },
                                onAction = { a -> if (a.needsConfirm) confirm = card to a else model.act(card, a) },
                                onDismiss = { model.dismiss(card) },
                                onSnooze = { until -> model.snooze(card, until) },
                                modifier = Modifier,
                            )
                        }
                    }
                    if (col == 0 && ui.note != null) Quiet(ui.note)
                    Spacer(Modifier.height(16.dp))
                }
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

@Composable
private fun Quiet(text: String) {
    Text(text, style = wallpaperLabel.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight, textAlign = androidx.compose.ui.text.style.TextAlign.Start), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

private fun kindLabel(kind: CardKind) = when (kind) {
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
            .clip(RoundedCornerShape(24.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.92f))
            .animateContentSize()
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(kindLabel(card.kind), style = MaterialTheme.typography.labelLarge, color = scheme.primary, modifier = Modifier.weight(1f))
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
        Box(Modifier.padding(end = 12.dp)) {
            Column(
                if (hidden) Modifier.blur(14.dp).clearAndSetSemantics { contentDescription = "Sensitive card, tap to show" }.clickable(onClick = onReveal) else Modifier,
            ) {
                Text(card.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                if (card.subtitle.isNotBlank()) Text(card.subtitle, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                // the reason can say as much as the card itself, so it is blurred (and not read aloud) with the rest
                if (card.reason.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Why: ${card.reason}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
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
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in card.actions.take(2)) FilledTonalButton(onClick = { onAction(a) }) { Text(a.label.ifEmpty { "Open" }) }
            }
        }
    }
}
