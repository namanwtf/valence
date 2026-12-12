package io.github.namanwtf.cosmos

/** Names fixed by the Cosmos Link v1 contract, shared by every Cosmos app. Do not change them unilaterally. */
object CosmosLink {
    const val VERSION = 1
    const val ACTION_LINK = "io.github.namanwtf.cosmos.action.LINK"
    const val META_PROVIDER = "io.github.namanwtf.cosmos.PROVIDER"
    const val MAX_MESSAGE_BYTES = 256 * 1024
}
