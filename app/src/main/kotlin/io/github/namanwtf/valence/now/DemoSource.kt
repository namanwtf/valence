package io.github.namanwtf.valence.now

import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.CardKind
import io.github.namanwtf.cosmos.Sensitivity

/** Made-up cards for trying the Now page without Engram (test builds only, behind a setting). Nothing here is real. */
class DemoSource(private val clock: () -> Long = System::currentTimeMillis) : NowSource {
    override suspend fun cards(): NowResult {
        val now = clock()
        val hour = 3_600_000L
        return NowResult.Cards(
            listOf(
                Card(
                    id = "demo-reply", kind = CardKind.REPLY_OWED, title = "Reply to Priya", subtitle = "“Are we still on for Saturday?”",
                    reason = "She asked a question two days ago and you have not answered", sourceRef = "demo:1", priority = 80,
                    sensitivity = Sensitivity.PERSONAL, actions = listOf(CardAction("draft", "Draft a reply", needsConfirm = true)),
                ),
                Card(
                    id = "demo-follow", kind = CardKind.FOLLOW_UP, title = "Send the slides to Arun", subtitle = "You said you would after Tuesday's call",
                    reason = "A promise in your notes, due today", sourceRef = "demo:2", priority = 70, sensitivity = Sensitivity.GENERAL,
                    expiresAt = now + 12 * hour, actions = listOf(CardAction("done", "Mark done")),
                ),
                Card(
                    id = "demo-travel", kind = CardKind.TRAVEL, title = "Flight to Bengaluru, 18:40", subtitle = "Terminal 2 · leave by 16:30",
                    reason = "A booking email you saved, departing in 7 hours", sourceRef = "demo:3", priority = 90,
                    sensitivity = Sensitivity.GENERAL, expiresAt = now + 7 * hour,
                ),
                Card(
                    id = "demo-sensitive", kind = CardKind.OTHER, title = "Results from the clinic", subtitle = "Ready to collect",
                    reason = "A message you marked sensitive", sourceRef = "demo:4", priority = 60, sensitivity = Sensitivity.SENSITIVE,
                ),
            ),
        )
    }

    override suspend fun act(card: Card, action: CardAction): ActOutcome =
        if (action.needsConfirm) ActOutcome.ConfirmInProvider else ActOutcome.Done
}
