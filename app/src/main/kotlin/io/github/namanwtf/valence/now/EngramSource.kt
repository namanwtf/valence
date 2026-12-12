package io.github.namanwtf.valence.now

import android.content.Intent
import io.github.namanwtf.cosmos.ActResult
import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.CardRules
import io.github.namanwtf.cosmos.LinkClient
import io.github.namanwtf.cosmos.LinkError
import io.github.namanwtf.cosmos.LinkResult
import io.github.namanwtf.cosmos.LinkTransport
import io.github.namanwtf.valence.BuildConfig
import io.github.namanwtf.valence.link.LinkConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Now cards from Engram over Cosmos Link (`cards.list`, `cards.act`). The connection binds when the page asks and drops a
 * minute later; Engram decides what is a card, Valence only shows them.
 */
class EngramSource(private val connection: LinkConnection, providerPackage: String) : NowSource {
    private val client = LinkClient(LinkTransport { request -> runBlocking { connection.call(request) } }, providerPackage)
    private var initialized = false

    override suspend fun cards(): NowResult = withContext(Dispatchers.IO) {
        if (!initialized) {
            when (val r = client.initialize("Valence", BuildConfig.VERSION_NAME)) {
                is LinkResult.Err -> return@withContext failure(r.error)
                is LinkResult.Ok -> initialized = true
            }
        }
        when (val r = client.cardsList(limit = CardRules.NOW_SCREEN_MAX * 2)) {
            is LinkResult.Ok -> NowResult.Cards(r.value.cards)
            is LinkResult.Err -> failure(r.error)
        }
    }

    override suspend fun act(card: Card, action: CardAction): ActOutcome = withContext(Dispatchers.IO) {
        when (val r = client.cardsAct(card.id, action.id)) {
            is LinkResult.Ok -> when (r.value) {
                ActResult.Done -> ActOutcome.Done
                is ActResult.PendingConfirmation -> ActOutcome.ConfirmInProvider
            }
            is LinkResult.Err -> ActOutcome.Failed(if (r.error is LinkError.Locked) "Engram is locked" else "Engram could not do it")
        }
    }

    private fun failure(e: LinkError): NowResult = when (e) {
        LinkError.Locked -> NowResult.Locked
        // the approval screen is Engram's own: the intent names its package, so no other app can answer it
        is LinkError.ApprovalRequired -> NowResult.NeedsApproval(Intent(e.approveAction).setPackage(e.providerPackage))
        LinkError.NotAllowed -> NowResult.NotAllowed
        is LinkError.Transport -> { initialized = false; NowResult.Failed("unreachable") }
        // provider text is for logs only, never shown
        else -> NowResult.Failed(e::class.simpleName ?: "error")
    }
}
