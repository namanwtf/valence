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
import kotlinx.coroutines.delay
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

    private val sessionLock = Mutex()
    private var session: Session? = null

    private suspend fun session(): LinkResult<Session> = sessionLock.withLock {
        val generation = try {
            connection.connect()
        } catch (e: LinkConnection.Unavailable) {
            return LinkResult.Err(LinkError.Transport(e))
        }
        session?.takeIf { it.generation == generation }?.let { return LinkResult.Ok(it) }
        // requests of this session go out on this binding only; if it ends, they fail and the next session starts afresh
        val client = LinkClient(LinkTransport { request -> runBlocking { connection.call(request, generation) } }, providerPackage)
        when (val r = client.initialize("Valence", BuildConfig.VERSION_NAME)) {
            is LinkResult.Err -> r
            is LinkResult.Ok -> LinkResult.Ok(Session(generation, client).also { session = it })
        }
    }

    override suspend fun cards(): NowResult = withContext(Dispatchers.IO) {
        val client = when (val s = session()) {
            is LinkResult.Err -> return@withContext failure(s.error)
            is LinkResult.Ok -> s.value.client
        }
        when (val r = unlessBusy { client.cardsList(limit = CardRules.NOW_SCREEN_MAX * 2) }) {
            is LinkResult.Ok -> NowResult.Cards(r.value.cards)
            is LinkResult.Err -> failure(r.error)
        }
    }

    override suspend fun act(card: Card, action: CardAction): ActOutcome = withContext(Dispatchers.IO) {
        val client = when (val s = session()) {
            is LinkResult.Err -> return@withContext ActOutcome.Failed(if (s.error is LinkError.Locked) "Engram is locked" else "Engram could not do it")
            is LinkResult.Ok -> s.value.client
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
            is LinkResult.Ok -> s.value.client
        }
        // an empty query is Engram's newest memories, page by page
        when (val r = unlessBusy { client.memorySearch("", limit = FeedRules.PAGE, cursor = cursor) }) {
            is LinkResult.Ok -> FeedResult.Page(r.value.items, r.value.nextCursor)
            // cursors die with Engram's process (spec section 3): one it no longer knows is rejected as a bad argument
            is LinkResult.Err -> if (cursor != null && r.error is LinkError.InvalidParams) FeedResult.Expired else FeedResult.Unavailable(failure(r.error))
        }
    }

    override suspend fun search(query: String, limit: Int): FeedResult = withContext(Dispatchers.IO) {
        val client = when (val s = session()) {
            is LinkResult.Err -> return@withContext FeedResult.Unavailable(failure(s.error))
            is LinkResult.Ok -> s.value.client
        }
        when (val r = unlessBusy { client.memorySearch(query, limit = limit) }) {
            is LinkResult.Ok -> FeedResult.Page(r.value.items, null)
            is LinkResult.Err -> FeedResult.Unavailable(failure(r.error))
        }
    }

    override suspend fun picture(uri: String, maxBytes: Long): ByteArray? = withContext(Dispatchers.IO) {
        // files are read on the binding the session runs on (starting one is a blocking call: never on the main thread)
        when (val s = session()) {
            is LinkResult.Err -> null
            is LinkResult.Ok -> connection.readFile(uri, s.value.generation, maxBytes)
        }
    }

    /**
     * Engram answers one search or card list per app at a time; a request that was given up on here (the page was left)
     * can still be running there for a moment, so a `busy` answer is asked again twice, half a second apart.
     */
    private suspend fun <T> unlessBusy(request: () -> LinkResult<T>): LinkResult<T> = lists.withLock {
        repeat(BUSY_RETRIES) {
            val r = request()
            if (r !is LinkResult.Err || r.error != LinkError.Busy) return@withLock r
            delay(BUSY_WAIT_MS)
        }
        request()
    }

    /**
     * One list or search at a time from this app (the Now page and the drawer's search share it): Engram answers one per
     * caller. A request given up on still holds it until its call returns, so the next one does not meet it there.
     */
    private val lists = Mutex()

    private fun failure(e: LinkError): NowResult = when (e) {
        LinkError.Locked -> NowResult.Locked
        // the approval screen is Engram's own: the intent names its package, so no other app can answer it
        is LinkError.ApprovalRequired -> NowResult.NeedsApproval(Intent(e.approveAction).setPackage(e.providerPackage))
        LinkError.NotAllowed -> NowResult.NotAllowed
        LinkError.Busy -> NowResult.Failed("busy")
        is LinkError.Transport -> NowResult.Failed("unreachable")
        // provider text is for logs only, never shown
        else -> NowResult.Failed(e::class.simpleName ?: "error")
    }

    private companion object {
        const val BUSY_RETRIES = 2
        const val BUSY_WAIT_MS = 500L
    }
}
