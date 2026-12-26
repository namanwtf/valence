package io.github.namanwtf.valence.now

import android.content.Intent
import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.Item

/** What the Now page can show, from whichever source provides cards. */
sealed interface NowResult {
    data class Cards(val cards: List<Card>) : NowResult

    /** No Cosmos memory app is installed: the page explains, quietly, how to get one. */
    data object NoProvider : NowResult

    /**
     * An app answers the Cosmos Link action but Valence does not trust it: its package or its signing certificate is not the
     * release Valence pins (most often a debug or side-loaded build next to a release Valence). The page says so, because
     * otherwise this looks exactly like having no memory app at all.
     */
    data object UntrustedProvider : NowResult

    /** The provider is locked (its own lock screen): nothing is shown until it is opened. */
    data object Locked : NowResult

    /** The provider wants the user to allow Valence to see its cards; [approve] opens its approval screen. */
    data class NeedsApproval(val approve: Intent?) : NowResult

    /** The provider does not allow Valence to see cards and offers no way to ask. */
    data object NotAllowed : NowResult

    /** The provider could not be reached or answered wrongly; [message] is for logs. */
    data class Failed(val message: String) : NowResult
}

/** One page of the Discover feed, or why there is none ([reason] is never [NowResult.Cards]). */
sealed interface FeedResult {
    data class Page(val items: List<Item>, val nextCursor: String?) : FeedResult

    data class Unavailable(val reason: NowResult) : FeedResult

    /** The cursor is no longer known to the provider (it restarted): the feed starts again from its newest. */
    data object Expired : FeedResult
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
    /** The provider's package, opened when the person taps a memory; null for made-up samples. */
    val packageName: String?

    suspend fun cards(): NowResult

    suspend fun act(card: Card, action: CardAction): ActOutcome

    /** A page of memories for the Discover feed, newest first, from [cursor] (null for the first page). */
    suspend fun feed(cursor: String?): FeedResult

    /** Memories matching [query], best first, at most [limit]. */
    suspend fun search(query: String, limit: Int): FeedResult

    /** The bytes of an item's picture ([uri] of one of its attachments), at most [maxBytes]; null if it cannot be read now. */
    suspend fun picture(uri: String, maxBytes: Long): ByteArray?
}
