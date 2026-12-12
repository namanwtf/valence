package io.github.namanwtf.cosmos

/**
 * Carries one Cosmos Link request to a provider and returns its response: on Android, `ICosmosProvider.call` over a Binder
 * bound to a verified provider (see [TrustPolicy]). Blocking, so call it off the main thread. Any exception it throws (a dead
 * Binder, a timeout) reaches the caller of [LinkClient] as [LinkError.Transport]. The result is nullable because an AIDL
 * `String` can be null; [LinkClient] reports a null response as [LinkError.Protocol].
 */
fun interface LinkTransport {
    fun call(request: String): String?
}
