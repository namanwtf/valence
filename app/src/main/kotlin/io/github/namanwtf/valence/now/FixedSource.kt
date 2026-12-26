package io.github.namanwtf.valence.now

import io.github.namanwtf.cosmos.Card
import io.github.namanwtf.cosmos.CardAction

/**
 * A source with no provider to talk to: every request reports the same [reason]. It lets the Now page explain why there are no
 * cards — for example that an untrusted Cosmos Link app is installed — without opening a connection to anything.
 */
internal class FixedSource(private val reason: NowResult) : NowSource {
    override val packageName: String? = null

    override suspend fun cards(): NowResult = reason

    override suspend fun act(card: Card, action: CardAction): ActOutcome = ActOutcome.Failed("no provider")

    override suspend fun feed(cursor: String?): FeedResult = FeedResult.Unavailable(reason)

    override suspend fun search(query: String, limit: Int): FeedResult = FeedResult.Unavailable(reason)

    override suspend fun picture(uri: String, maxBytes: Long): ByteArray? = null
}
