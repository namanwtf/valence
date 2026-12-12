package io.github.namanwtf.valence.now

import android.content.Intent
import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction

/** What the Now page can show, from whichever source provides cards. */
sealed interface NowResult {
    data class Cards(val cards: List<Card>) : NowResult

    /** No Cosmos memory app is installed (or none Valence trusts): the page explains, quietly, how to get one. */
    data object NoProvider : NowResult

    /** The provider is locked (its own lock screen): nothing is shown until it is opened. */
    data object Locked : NowResult

    /** The provider wants the user to allow Valence to see its cards; [approve] opens its approval screen. */
    data class NeedsApproval(val approve: Intent?) : NowResult

    /** The provider does not allow Valence to see cards and offers no way to ask. */
    data object NotAllowed : NowResult

    /** The provider could not be reached or answered wrongly; [message] is for logs. */
    data class Failed(val message: String) : NowResult
}

/** What acting on a card did. */
sealed interface ActOutcome {
    data object Done : ActOutcome

    /** The provider queued it and asks the user to confirm in its own app. */
    data object ConfirmInProvider : ActOutcome

    data class Failed(val message: String) : ActOutcome
}

/**
 * Where Now cards come from. Valence reads no notifications, messages or calendars itself: cards only ever come from a Cosmos
 * provider over Cosmos Link (Engram), or, in test builds, from [DemoSource]. Sources are asked when the page is shown, never
 * in the background.
 */
interface NowSource {
    suspend fun cards(): NowResult

    suspend fun act(card: Card, action: CardAction): ActOutcome
}
