package io.github.namanwtf.valence.now

import android.content.Intent
import io.github.namanwtf.cosmos.ActResult
import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction
import io.github.namanwtf.cosmos.CardRules
import io.github.namanwtf.cosmos.FeedRules
import io.github.namanwtf.cosmos.LinkClient
import io.github.namanwtf.cosmos.LinkError
import io.github.namanwtf.cosmos.LinkResult
import io.github.namanwtf.cosmos.LinkTransport
import io.github.namanwtf.valence.BuildConfig
import io.github.namanwtf.valence.link.LinkConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Now cards from Engram over Cosmos Link (`cards.list`, `cards.act`). The connection binds when the page asks and drops a
 * minute later; Engram decides what is a card, Valence only shows them.
 */
class EngramSource(private val connection: LinkConnection, private val providerPackage: String) : NowSource {
    override val packageName: String get() = providerPackage

    /** One Link session per binding: a new binding (after the idle minute, or after Engram restarted) starts with `initialize`. */
    private class Session(val generation: Long, val client: LinkClient)

    /** The binding the current session runs on, for reading files on it. */
    private val generation: Long? get() = session?.generation

    private val sessionLock = Mutex()
    private var session: Session? = null

    private suspend fun session(): LinkResult<LinkClient> = sessionLock.withLock {
        val generation = try {
            connection.connect()
        } catch (e: LinkConnection.Unavailable) {
            return LinkResult.Err(LinkError.Transport(e))
        }
        session?.takeIf { it.generation == generation }?.let { return LinkResult.Ok(it.client) }
        // requests of this session go out on this binding only; if it ends, they fail and the next session starts afresh
        val client = LinkClient(LinkTransport { request -> runBlocking { connection.call(request, generation) } }, providerPackage)
        when (val r = client.initialize("Valence", BuildConfig.VERSION_NAME)) {
            is LinkResult.Err -> r
            is LinkResult.Ok -> {
                session = Session(generation, client)
                LinkResult.Ok(client)
            }
        }
    }

    override suspend fun cards(): NowResult = withContext(Dispatchers.IO) {
        val client = when (val s = session()) {
            is LinkResult.Err -> return@withContext failure(s.error)
            is LinkResult.Ok -> s.value
        }
        when (val r = client.cardsList(limit = CardRules.NOW_SCREEN_MAX * 2)) {
            is LinkResult.Ok -> NowResult.Cards(r.value.cards)
            is LinkResult.Err -> failure(r.error)
        }
    }

    override suspend fun act(card: Card, action: CardAction): ActOutcome = withContext(Dispatchers.IO) {
        val client = when (val s = session()) {
            is LinkResult.Err -> return@withContext ActOutcome.Failed(if (s.error is LinkError.Locked) "Engram is locked" else "Engram could not do it")
            is LinkResult.Ok -> s.value
        }
        when (val r = client.cardsAct(card.id, action.id)) {
            is LinkResult.Ok -> when (r.value) {
                ActResult.Done -> ActOutcome.Done
                is ActResult.PendingConfirmation -> ActOutcome.ConfirmInProvider
            }
            is LinkResult.Err -> ActOutcome.Failed(if (r.error is LinkError.Locked) "Engram is locked" else "Engram could not do it")
        }
    }

    override suspend fun feed(cursor: String?): FeedResult = withContext(Dispatchers.IO) {
        val client = when (val s = session()) {
            is LinkResult.Err -> return@withContext FeedResult.Unavailable(failure(s.error))
            is LinkResult.Ok -> s.value
        }
        // an empty query is Engram's newest memories, page by page
        when (val r = client.memorySearch("", limit = FeedRules.PAGE, cursor = cursor)) {
            is LinkResult.Ok -> FeedResult.Page(r.value.items, r.value.nextCursor)
            is LinkResult.Err -> FeedResult.Unavailable(failure(r.error))
        }
    }

    override suspend fun picture(uri: String, maxBytes: Long): ByteArray? {
        // files are read on the binding the session runs on; with none, there is nothing to read them from yet
        if (session() is LinkResult.Err) return null
        val gen = sessionLock.withLock { generation } ?: return null
        return connection.readFile(uri, gen, maxBytes)
    }

    private fun failure(e: LinkError): NowResult = when (e) {
        LinkError.Locked -> NowResult.Locked
        // the approval screen is Engram's own: the intent names its package, so no other app can answer it
        is LinkError.ApprovalRequired -> NowResult.NeedsApproval(Intent(e.approveAction).setPackage(e.providerPackage))
        LinkError.NotAllowed -> NowResult.NotAllowed
        is LinkError.Transport -> NowResult.Failed("unreachable")
        // provider text is for logs only, never shown
        else -> NowResult.Failed(e::class.simpleName ?: "error")
    }
}
